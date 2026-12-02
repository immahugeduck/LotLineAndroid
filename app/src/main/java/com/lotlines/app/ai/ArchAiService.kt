package com.lotlines.app.ai

import android.graphics.Bitmap
import android.util.Log
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.ImagePart
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.ResponseModality
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import com.lotlines.app.model.Axis
import com.lotlines.app.model.HouseLayout
import com.lotlines.app.model.LayoutRoom
import com.lotlines.app.model.LayoutSpan
import com.lotlines.app.model.RoomLabel
import com.lotlines.app.model.Walls
import com.lotlines.app.model.buildPlanBriefText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import org.json.JSONObject

private const val TAG = "ArchAiService"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded",
)

enum class RenderStyle(val id: String, val label: String, val promptStyle: String) {
    MODERN_FARMHOUSE("modern", "Modern farmhouse", "modern farmhouse architecture with white board-and-batten siding, black metal window mullions, warm timber porch beams, standing-seam metal roof, golden-hour daylight"),
    RUSTIC_CABIN("cabin", "Rustic cabin", "rustic architectural timber cabin with natural cedar siding, stone foundation plinth, dark bronze window frames, soft pine forest backdrop, natural daylight"),
    CONTEMPORARY("contemporary", "Contemporary", "minimalist contemporary residential architecture with architectural concrete, vertical slatted wood accent cladding, floor-to-ceiling black-framed windows, crisp daylight"),
    CRAFTSMAN("craftsman", "Craftsman", "classic American craftsman bungalow with tapered stone porch columns, warm sage shingle siding, exposed rafters, manicured lawn, warm afternoon sun")
}

data class ArchResult(
    val reply: String,
    val layout: HouseLayout?,
    val raise3d: Boolean
)

class ArchAiService {

    private val archSchema: Schema by lazy {
        val roomSchema = Schema.obj(
            properties = mapOf(
                "name" to Schema.string(description = "Short room label, e.g. Living, Kitchen, Primary Bed, Bath, Hall"),
                "type" to Schema.enumeration(
                    values = listOf("living", "kitchen", "dining", "bedroom", "bath", "hall", "closet", "laundry", "office", "garage", "entry", "other"),
                    description = "Room functional type"
                ),
                "x" to Schema.integer(description = "West edge X coordinate in integer feet (0..80)"),
                "y" to Schema.integer(description = "North edge Y coordinate in integer feet (0..80)"),
                "w" to Schema.integer(description = "Room width east-west in integer feet (4..48)"),
                "h" to Schema.integer(description = "Room depth north-south in integer feet (4..48)")
            )
        )
        val spanSchema = Schema.obj(
            properties = mapOf(
                "axis" to Schema.enumeration(values = listOf("h", "v"), description = "h for horizontal wall, v for vertical wall"),
                "x" to Schema.integer(description = "Starting grid X in integer feet"),
                "y" to Schema.integer(description = "Starting grid Y in integer feet"),
                "len" to Schema.integer(description = "Opening width in feet, typically 3")
            )
        )
        val layoutSchema = Schema.obj(
            properties = mapOf(
                "rooms" to Schema.array(items = roomSchema, description = "Axis-aligned touching rectangles forming the floor plan (1..12 rooms)"),
                "doors" to Schema.array(items = spanSchema, description = "3 ft doors lying exactly on room wall edges, including at least one exterior entry door"),
                "windows" to Schema.array(items = spanSchema, description = "3 ft windows lying strictly on exterior wall edges; every bedroom must have an exterior window")
            ),
            nullable = true
        )
        Schema.obj(
            properties = mapOf(
                "reply" to Schema.string(description = "Concise, helpful architectural explanation in plain English (2-4 sentences)."),
                "shouldUpdatePlan" to Schema.boolean(description = "True only when designing a new house, editing the plan, or tracing a sketch; false when merely reading, reviewing, or raising to 3D."),
                "raise3d" to Schema.boolean(description = "True if the user asked to raise or view the plan in 3D."),
                "layout" to layoutSchema
            ),
            optionalProperties = listOf("layout")
        )
    }

    private val archSystemInstruction by lazy {
        content {
            text(
                """
                You are Arch, the senior residential architect inside LotLines (a 1 ft grid floor-plan studio).
                Grid coordinates: +X goes east (right), +Y goes south (down). All coordinates are integer feet.
                STRICT ARCHITECTURAL RULES when shouldUpdatePlan = true:
                1. Rooms MUST be axis-aligned rectangles packed tightly edge-to-edge with ZERO overlaps and ZERO unlabeled voids between rooms.
                2. Never include furniture. Every room has 4..48 ft width/depth; max 12 rooms.
                3. Bedrooms must be >= 10x10 ft whenever footprint allows (absolute IRC minimum >= 70 sq ft and >= 7 ft wide) and MUST have at least one 3 ft exterior window.
                4. Bathrooms should be >= 5x7 ft; habitable rooms >= 7 ft wide; halls 3-4 ft wide.
                5. Every door and window span MUST sit directly on an existing wall edge of the rooms you output:
                   - For a room (x, y, w, h): north edge is axis="h" at y (x..x+w-1); south edge is axis="h" at y+h; west edge is axis="v" at x (y..y+h-1); east edge is axis="v" at x+w.
                6. Include at least one exterior entry door (3 ft wide) and interior doors connecting every single room so no room is trapped.
                7. Windows MUST ONLY sit on exterior walls (never between two adjacent rooms).
                8. If the user asks to "read", "check", or "raise to 3D" without modifying the plan, set shouldUpdatePlan = false and omit layout.
                """.trimIndent()
            )
        }
    }

    private fun createArchModel(modelName: String, level: ThinkingLevel): GenerativeModel =
        Firebase.ai.generativeModel(
            modelName = modelName,
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = archSchema
                maxOutputTokens = 8192
                thinkingConfig = thinkingConfig {
                    thinkingLevel = level
                }
            },
            systemInstruction = archSystemInstruction
        )

    private val primaryArchModel: GenerativeModel by lazy {
        createArchModel("gemini-4-hydrogen", ThinkingLevel.LOW)
    }

    private val fallbackArchModel: GenerativeModel by lazy {
        createArchModel("gemini-3.5-flash-lite", ThinkingLevel.MINIMAL)
    }

    private val renderModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-nano-banana-2.1",
            generationConfig = generationConfig {
                responseModalities = listOf(ResponseModality.IMAGE)
            }
        )
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) {
            return true
        }
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
        }
        return false
    }

    private suspend fun <T> runWithFallback(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        block: suspend (GenerativeModel) -> T
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primary) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out after ${PRIMARY_TIMEOUT_MS}ms; falling back", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) {
                throw e
            }
            Log.w(TAG, "Primary model hit transient error; falling back", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallback) }
    }

    suspend fun consultArch(
        prompt: String,
        walls: Walls,
        labels: List<RoomLabel>,
        recentHistory: List<Pair<Boolean, String>>,
        sketchBitmap: Bitmap? = null
    ): ArchResult {
        val brief = buildPlanBriefText(walls, labels)
        val historyBlock = if (recentHistory.isEmpty()) "" else {
            "Recent conversation:\n" + recentHistory.takeLast(6).joinToString("\n") { (isUser, msg) ->
                "${if (isUser) "User" else "Arch"}: ${msg.take(300)}"
            } + "\n\n"
        }
        val fullPrompt = buildString {
            appendLine(brief)
            append(historyBlock)
            append("User request: ")
            append(prompt)
        }

        val rawJson = try {
            runWithFallback(primaryArchModel, fallbackArchModel) { model ->
                val jsonBuffer = StringBuilder()
                val stream = if (sketchBitmap != null) {
                    model.generateContentStream(
                        content {
                            image(sketchBitmap)
                            text(fullPrompt)
                        }
                    )
                } else {
                    model.generateContentStream(fullPrompt)
                }
                stream.collect { chunk ->
                    val delta = chunk.text
                    if (!delta.isNullOrEmpty()) {
                        jsonBuffer.append(delta)
                    }
                }
                jsonBuffer.toString()
            }
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Arch request timed out", e)
            throw IllegalStateException("Arch timed out. Please try again.", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Arch generation failed", e)
            throw IllegalStateException(e.localizedMessage ?: "Arch could not complete the request.", e)
        }

        if (rawJson.isBlank()) {
            throw IllegalStateException("Arch returned an empty response.")
        }
        return parseArchResponse(rawJson)
    }

    suspend fun renderPhotoreal(
        snapshot3D: Bitmap,
        style: RenderStyle,
        planSummary: String
    ): Bitmap {
        val prompt = """
            Transform this 3D architectural massing view into a photorealistic architectural photograph.
            Architectural style: ${style.promptStyle}.
            Building summary: $planSummary.
            Preserve the exact wall footprint, window openings, door positions, and camera perspective from the input 3D model.
            Add realistic exterior siding, subtle architectural landscaping, pitched or clean roof overhang, soft natural shadows, and clear sky.
            Do not add text or watermarks.
        """.trimIndent()

        val response = try {
            withTimeout(60_000L) {
                renderModel.generateContent(
                    content {
                        image(snapshot3D)
                        text(prompt)
                    }
                )
            }
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Photoreal render timed out", e)
            throw IllegalStateException("Photoreal render timed out after 60 seconds. Please try again.", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Photoreal render failed", e)
            throw IllegalStateException(e.localizedMessage ?: "Photoreal render failed.", e)
        }

        val imagePart = response.candidates.firstOrNull()
            ?.content?.parts?.filterIsInstance<ImagePart>()
            ?.firstOrNull()
        return imagePart?.image ?: throw IllegalStateException("No rendered image was returned by the model.")
    }

    private fun parseArchResponse(jsonString: String): ArchResult {
        val obj = JSONObject(jsonString)
        val reply = obj.optString("reply", "Done.").trim().ifEmpty { "Done." }
        val shouldUpdate = obj.optBoolean("shouldUpdatePlan", false)
        val raise3d = obj.optBoolean("raise3d", false)
        val layoutObj = if (shouldUpdate && !obj.isNull("layout")) obj.optJSONObject("layout") else null
        val layout = layoutObj?.let { lo ->
            val roomsArr = lo.optJSONArray("rooms") ?: return@let null
            val rooms = buildList {
                for (i in 0 until roomsArr.length()) {
                    val r = roomsArr.optJSONObject(i) ?: continue
                    add(
                        LayoutRoom(
                            name = r.optString("name", "Room"),
                            type = r.optString("type", "other"),
                            x = r.optInt("x", 8),
                            y = r.optInt("y", 10),
                            w = r.optInt("w", 10),
                            h = r.optInt("h", 10)
                        )
                    )
                }
            }
            if (rooms.isEmpty()) return@let null
            fun parseSpans(key: String): List<LayoutSpan> {
                val arr = lo.optJSONArray(key) ?: return emptyList()
                return buildList {
                    for (i in 0 until arr.length()) {
                        val s = arr.optJSONObject(i) ?: continue
                        val axis = if (s.optString("axis").equals("v", ignoreCase = true)) Axis.V else Axis.H
                        add(
                            LayoutSpan(
                                axis = axis,
                                x = s.optInt("x", 0),
                                y = s.optInt("y", 0),
                                len = s.optInt("len", 3)
                            )
                        )
                    }
                }
            }
            HouseLayout(
                rooms = rooms,
                doors = parseSpans("doors"),
                windows = parseSpans("windows")
            )
        }
        return ArchResult(reply = reply, layout = layout, raise3d = raise3d)
    }
}
