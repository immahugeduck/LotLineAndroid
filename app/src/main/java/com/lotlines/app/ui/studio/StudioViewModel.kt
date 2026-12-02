package com.lotlines.app.ui.studio

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.lotlines.app.ai.ArchAiService
import com.lotlines.app.ai.RenderStyle
import com.lotlines.app.data.ChatEntry
import com.lotlines.app.data.PlanSnapshot
import com.lotlines.app.data.ProjectRepository
import com.lotlines.app.data.SavedProject
import com.lotlines.app.data.WorkspaceStore
import com.lotlines.app.export.ExportFormat
import com.lotlines.app.export.buildDrawingModel
import com.lotlines.app.export.exportDxf
import com.lotlines.app.export.exportIfc4
import com.lotlines.app.export.exportObj3D
import com.lotlines.app.export.exportPdfSheet
import com.lotlines.app.export.exportSvg
import com.lotlines.app.export.renderBlueprintPng
import com.lotlines.app.model.Axis
import com.lotlines.app.model.CABIN_LABELS
import com.lotlines.app.model.CameraMode
import com.lotlines.app.model.DOOR_W
import com.lotlines.app.model.GridPoint
import com.lotlines.app.model.Opening
import com.lotlines.app.model.PanMode
import com.lotlines.app.model.RoomLabel
import com.lotlines.app.model.STARTER_LABELS
import com.lotlines.app.model.Tool
import com.lotlines.app.model.ViewMode
import com.lotlines.app.model.WIN_W
import com.lotlines.app.model.Walls
import com.lotlines.app.model.computeRooms
import com.lotlines.app.model.describePlanChanges
import com.lotlines.app.model.doorRunKeys
import com.lotlines.app.model.eraseKeys
import com.lotlines.app.model.eraseRegion
import com.lotlines.app.model.keysAlongPath
import com.lotlines.app.model.labelsFromLayout
import com.lotlines.app.model.makeCabinWalls
import com.lotlines.app.model.makeStarterWalls
import com.lotlines.app.model.openingKeys
import com.lotlines.app.model.renameRoomLabel
import com.lotlines.app.model.runSwing
import com.lotlines.app.model.setSegments
import com.lotlines.app.model.shiftWalls
import com.lotlines.app.model.takeoffQuantities
import com.lotlines.app.model.validateLayout
import com.lotlines.app.model.wallsFromLayout
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

private const val TAG = "StudioViewModel"
private const val UNDO_LIMIT = 60

val ARCH_WELCOME = ChatEntry(
    id = "welcome",
    isUser = false,
    content = "I'm Arch. Describe a house and I'll draft it on the 1 ft grid, trace a sketch photo, or edit the plan on screen (\"make the bedroom wider\", \"add a window to the kitchen\"). Every plan is validated before it lands. No furniture."
)

sealed interface RenderUiState {
    data object Idle : RenderUiState
    data object Loading : RenderUiState
    data class Success(val bitmap: Bitmap, val style: RenderStyle) : RenderUiState
    data class Error(val message: String) : RenderUiState
}

enum class ActiveSheet {
    NONE, ARCH, PROJECTS, EXPORT, RENDER, TAKEOFF
}

data class StudioUiState(
    val loaded: Boolean = false,
    val currentProjectId: String = "",
    val projectName: String = "Starter Cottage",
    val projects: List<SavedProject> = emptyList(),
    val walls: Walls = makeStarterWalls(),
    val roomLabels: List<RoomLabel> = STARTER_LABELS,
    val tool: Tool = Tool.PAN,
    val panMode: PanMode = PanMode.VIEW,
    val viewMode: ViewMode = ViewMode.BLUEPRINT,
    val cameraMode: CameraMode = CameraMode.ORBIT,
    val undoStack: List<PlanSnapshot> = emptyList(),
    val redoStack: List<PlanSnapshot> = emptyList(),
    val fitNonce: Int = 0,
    val hintsOff: Boolean = false,
    val specOpen: Boolean = false,
    val activeSheet: ActiveSheet = ActiveSheet.NONE,
    val toast: String? = null,
    val chatMessages: List<ChatEntry> = listOf(ARCH_WELCOME),
    val archBusy: Boolean = false,
    val archStatus: String = "Reading the plan…",
    val renderStyle: RenderStyle = RenderStyle.MODERN_FARMHOUSE,
    val renderState: RenderUiState = RenderUiState.Idle
)

class StudioViewModel(application: Application) : AndroidViewModel(application) {
    private val repo = ProjectRepository(application)
    private val aiService = ArchAiService()

    private val _uiState = MutableStateFlow(StudioUiState())
    val uiState: StateFlow<StudioUiState> = _uiState.asStateFlow()

    private var saveJob: Job? = null
    private var archJob: Job? = null
    private var renderJob: Job? = null
    private var toastJob: Job? = null
    private var snapshotProvider: (() -> Bitmap)? = null

    init {
        viewModelScope.launch {
            val ws = repo.loadWorkspace()
            val cur = ws.projects.firstOrNull { it.id == ws.currentProjectId } ?: ws.projects.first()
            _uiState.update {
                it.copy(
                    loaded = true,
                    currentProjectId = cur.id,
                    projectName = cur.name,
                    projects = ws.projects,
                    walls = cur.walls,
                    roomLabels = cur.roomLabels,
                    hintsOff = ws.hintsOff,
                    chatMessages = if (cur.chat.isNotEmpty()) cur.chat else listOf(ARCH_WELCOME),
                    fitNonce = it.fitNonce + 1
                )
            }
        }
    }

    fun register3DSnapshotProvider(provider: (() -> Bitmap)?) {
        snapshotProvider = provider
    }

    fun setTool(tool: Tool) = _uiState.update { it.copy(tool = tool) }
    fun setPanMode(mode: PanMode) = _uiState.update { it.copy(panMode = mode) }

    fun setViewMode(mode: ViewMode) = _uiState.update {
        it.copy(
            viewMode = mode,
            cameraMode = if (mode == ViewMode.BLUEPRINT) CameraMode.ORBIT else it.cameraMode
        )
    }

    fun toggleWalkMode() = _uiState.update {
        it.copy(cameraMode = if (it.cameraMode == CameraMode.WALK) CameraMode.ORBIT else CameraMode.WALK)
    }

    fun setCameraMode(mode: CameraMode) = _uiState.update { it.copy(cameraMode = mode) }
    fun toggleSpecCard() = _uiState.update { it.copy(specOpen = !it.specOpen) }
    fun closeSpecCard() = _uiState.update { it.copy(specOpen = false) }
    fun openSheet(sheet: ActiveSheet) = _uiState.update { it.copy(activeSheet = sheet, specOpen = false) }
    fun closeSheet() = _uiState.update { it.copy(activeSheet = ActiveSheet.NONE) }

    fun setHintsOff(off: Boolean) {
        _uiState.update { it.copy(hintsOff = off) }
        schedulePersist()
    }

    fun showToast(msg: String) {
        toastJob?.cancel()
        _uiState.update { it.copy(toast = msg) }
        toastJob = viewModelScope.launch {
            delay(2500L)
            _uiState.update { it.copy(toast = null) }
        }
    }

    private fun commitWalls(nextWalls: Walls, nextLabels: List<RoomLabel> = _uiState.value.roomLabels, refit: Boolean = false, toastMsg: String? = null) {
        val cur = _uiState.value
        if (cur.walls == nextWalls && cur.roomLabels == nextLabels) return
        val newUndo = (cur.undoStack + PlanSnapshot(cur.walls, cur.roomLabels)).takeLast(UNDO_LIMIT)
        _uiState.update {
            it.copy(
                walls = nextWalls,
                roomLabels = nextLabels,
                undoStack = newUndo,
                redoStack = emptyList(),
                fitNonce = if (refit) it.fitNonce + 1 else it.fitNonce
            )
        }
        if (toastMsg != null) showToast(toastMsg)
        schedulePersist()
    }

    fun paintPath(points: List<GridPoint>) {
        val keys = keysAlongPath(points)
        if (keys.isEmpty()) return
        commitWalls(setSegments(_uiState.value.walls, keys, Opening.NONE))
    }

    fun trimWall(keys: List<String>) {
        if (keys.isEmpty()) return
        commitWalls(setSegments(_uiState.value.walls, keys, null))
    }

    fun erasePath(points: List<GridPoint>) {
        val cur = _uiState.value
        val keys = eraseKeys(cur.walls, points)
        val region = eraseRegion(points)
        val nextLabels = if (region != null) {
            cur.roomLabels.filterNot { l -> l.cx > region.x0 && l.cx < region.x1 && l.cy > region.y0 && l.cy < region.y1 }
        } else cur.roomLabels
        if (keys.isEmpty() && nextLabels == cur.roomLabels) return
        commitWalls(setSegments(cur.walls, keys, null), nextLabels)
    }

    fun placeOpening(axis: Axis, x: Int, y: Int, kind: Opening) {
        val width = if (kind == Opening.DOOR) DOOR_W else WIN_W
        val keys = openingKeys(_uiState.value.walls, axis, x, y, width)
        if (keys == null) {
            showToast(if (kind == Opening.DOOR) "Need 2–3 ft of wall for a door" else "Need 2–3 ft of wall for a window")
            return
        }
        commitWalls(setSegments(_uiState.value.walls, keys, kind))
    }

    fun flipDoor(keys: List<String>) {
        val walls = _uiState.value.walls
        val sample = walls[keys.firstOrNull() ?: return] ?: return
        if (sample.opening != Opening.DOOR) return
        val runKeys = doorRunKeys(walls, sample.axis, sample.x, sample.y) ?: keys
        val segs = runKeys.mapNotNull { walls[it] }
        if (segs.isEmpty()) return
        val run = com.lotlines.app.model.WallRun(
            axis = sample.axis,
            x = if (sample.axis == Axis.H) segs.minOf { it.x } else sample.x,
            y = if (sample.axis == Axis.V) segs.minOf { it.y } else sample.y,
            length = runKeys.size,
            opening = Opening.DOOR,
            swing = sample.swing
        )
        val nextSwing = if (runSwing(run, computeRooms(walls)) == 1) -1 else 1
        commitWalls(setSegments(walls, runKeys, Opening.DOOR, nextSwing))
    }

    fun moveParts(keys: List<String>, labelIndices: List<Int>, dx: Int, dy: Int) {
        if ((dx == 0 && dy == 0) || keys.isEmpty()) return
        val cur = _uiState.value
        val idxSet = labelIndices.toHashSet()
        val nextLabels = cur.roomLabels.mapIndexed { i, l ->
            if (i in idxSet) l.copy(cx = l.cx + dx, cy = l.cy + dy) else l
        }
        val nextWalls = shiftWalls(cur.walls, keys, dx, dy)
        commitWalls(nextWalls, nextLabels)
    }

    fun renameRoom(roomId: Int, name: String) {
        val cur = _uiState.value
        val next = renameRoomLabel(cur.roomLabels, computeRooms(cur.walls), roomId, name)
        commitWalls(cur.walls, next)
    }

    fun undo() {
        val cur = _uiState.value
        val prev = cur.undoStack.lastOrNull() ?: return
        _uiState.update {
            it.copy(
                walls = prev.walls,
                roomLabels = prev.roomLabels,
                undoStack = it.undoStack.dropLast(1),
                redoStack = (it.redoStack + PlanSnapshot(cur.walls, cur.roomLabels)).takeLast(UNDO_LIMIT)
            )
        }
        schedulePersist()
    }

    fun redo() {
        val cur = _uiState.value
        val next = cur.redoStack.lastOrNull() ?: return
        _uiState.update {
            it.copy(
                walls = next.walls,
                roomLabels = next.roomLabels,
                redoStack = it.redoStack.dropLast(1),
                undoStack = (it.undoStack + PlanSnapshot(cur.walls, cur.roomLabels)).takeLast(UNDO_LIMIT)
            )
        }
        schedulePersist()
    }

    fun clearLot() {
        if (_uiState.value.walls.isEmpty()) return
        commitWalls(emptyMap(), emptyList(), toastMsg = "Lot cleared — tap Undo to restore")
    }

    fun loadSampleCottage() {
        commitWalls(makeStarterWalls(), STARTER_LABELS, refit = true, toastMsg = "Sample cottage loaded")
    }

    fun loadSampleCabin() {
        commitWalls(makeCabinWalls(), CABIN_LABELS, refit = true, toastMsg = "Sample cabin loaded")
    }

    // --- Projects ---

    fun createProject(rawName: String) {
        val name = rawName.trim().ifEmpty { "Untitled plan" }.take(60)
        val newId = UUID.randomUUID().toString()
        val newProj = SavedProject(
            id = newId,
            name = name,
            walls = emptyMap(),
            roomLabels = emptyList(),
            sqFt = 0,
            updatedAt = System.currentTimeMillis(),
            chat = listOf(ARCH_WELCOME)
        )
        val savedProjects = syncCurrentIntoProjects(_uiState.value) + newProj
        _uiState.update {
            it.copy(
                currentProjectId = newId,
                projectName = name,
                projects = savedProjects,
                walls = emptyMap(),
                roomLabels = emptyList(),
                undoStack = emptyList(),
                redoStack = emptyList(),
                chatMessages = listOf(ARCH_WELCOME),
                fitNonce = it.fitNonce + 1,
                activeSheet = ActiveSheet.NONE
            )
        }
        showToast("Created $name")
        schedulePersist(immediate = true)
    }

    fun openProject(id: String) {
        val cur = _uiState.value
        if (id == cur.currentProjectId) {
            closeSheet()
            return
        }
        val synced = syncCurrentIntoProjects(cur)
        val target = synced.firstOrNull { it.id == id } ?: return
        _uiState.update {
            it.copy(
                currentProjectId = target.id,
                projectName = target.name,
                projects = synced,
                walls = target.walls,
                roomLabels = target.roomLabels,
                undoStack = emptyList(),
                redoStack = emptyList(),
                chatMessages = if (target.chat.isNotEmpty()) target.chat else listOf(ARCH_WELCOME),
                fitNonce = it.fitNonce + 1,
                activeSheet = ActiveSheet.NONE
            )
        }
        showToast("Opened ${target.name}")
        schedulePersist(immediate = true)
    }

    fun renameProject(id: String, newName: String) {
        val clean = newName.trim().ifEmpty { "Untitled plan" }.take(60)
        _uiState.update { st ->
            st.copy(
                projectName = if (st.currentProjectId == id) clean else st.projectName,
                projects = st.projects.map { if (it.id == id) it.copy(name = clean) else it }
            )
        }
        schedulePersist(immediate = true)
    }

    fun deleteProject(id: String) {
        val cur = _uiState.value
        val remaining = syncCurrentIntoProjects(cur).filterNot { it.id == id }
        if (remaining.isEmpty()) {
            val fresh = SavedProject(
                id = UUID.randomUUID().toString(),
                name = "Starter Cottage",
                walls = makeStarterWalls(),
                roomLabels = STARTER_LABELS,
                sqFt = computeRooms(makeStarterWalls()).sumOf { it.area },
                updatedAt = System.currentTimeMillis()
            )
            _uiState.update {
                it.copy(
                    currentProjectId = fresh.id,
                    projectName = fresh.name,
                    projects = listOf(fresh),
                    walls = fresh.walls,
                    roomLabels = fresh.roomLabels,
                    undoStack = emptyList(),
                    redoStack = emptyList(),
                    chatMessages = listOf(ARCH_WELCOME),
                    fitNonce = it.fitNonce + 1
                )
            }
        } else if (cur.currentProjectId == id) {
            val next = remaining.maxBy { it.updatedAt }
            _uiState.update {
                it.copy(
                    currentProjectId = next.id,
                    projectName = next.name,
                    projects = remaining,
                    walls = next.walls,
                    roomLabels = next.roomLabels,
                    undoStack = emptyList(),
                    redoStack = emptyList(),
                    chatMessages = if (next.chat.isNotEmpty()) next.chat else listOf(ARCH_WELCOME),
                    fitNonce = it.fitNonce + 1
                )
            }
        } else {
            _uiState.update { it.copy(projects = remaining) }
        }
        showToast("Project deleted")
        schedulePersist(immediate = true)
    }

    // --- Arch AI ---

    fun resetArchChat() {
        _uiState.update { it.copy(chatMessages = listOf(ARCH_WELCOME)) }
        schedulePersist()
    }

    fun stopArch() {
        archJob?.cancel()
        archJob = null
        _uiState.update {
            it.copy(
                archBusy = false,
                chatMessages = it.chatMessages + ChatEntry(
                    isUser = false,
                    content = "Stopped. Your plan was not changed."
                )
            )
        }
    }

    fun sendArchPrompt(rawText: String) {
        val prompt = rawText.trim().take(600)
        if (prompt.isEmpty() || _uiState.value.archBusy) return
        val cur = _uiState.value
        val history = cur.chatMessages.filter { !it.isError && it.id != "welcome" }.map { it.isUser to it.content }
        _uiState.update {
            it.copy(
                chatMessages = it.chatMessages + ChatEntry(isUser = true, content = prompt),
                archBusy = true,
                archStatus = "Arch is reading the plan…"
            )
        }
        archJob = viewModelScope.launch {
            try {
                val res = aiService.consultArch(prompt, cur.walls, cur.roomLabels, history)
                handleArchResult(prompt, cur.walls, cur.roomLabels, res)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Arch call error", e)
                _uiState.update {
                    it.copy(
                        archBusy = false,
                        chatMessages = it.chatMessages + ChatEntry(
                            isUser = false,
                            content = e.message ?: "Could not reach Arch. Your plan was not changed.",
                            isError = true,
                            retryPrompt = prompt
                        )
                    )
                }
            }
            schedulePersist()
        }
    }

    fun traceSketchFromUri(uri: Uri) {
        if (_uiState.value.archBusy) return
        val cur = _uiState.value
        _uiState.update {
            it.copy(
                chatMessages = it.chatMessages + ChatEntry(isUser = true, content = "Trace this floor-plan sketch photo."),
                archBusy = true,
                archStatus = "Reading your sketch photo…"
            )
        }
        archJob = viewModelScope.launch {
            try {
                val bitmap = withContext(Dispatchers.IO) { decodeScaledBitmap(uri, 1024) }
                    ?: throw IllegalStateException("Could not decode the selected photo.")
                val sketchPrompt = "Trace this floor-plan sketch into rooms, doors, and windows on the 1 ft grid. Ignore furniture. Preserve printed dimensions if readable. Set shouldUpdatePlan = true and raise3d = false."
                val res = aiService.consultArch(sketchPrompt, cur.walls, cur.roomLabels, emptyList(), sketchBitmap = bitmap)
                handleArchResult(sketchPrompt, cur.walls, cur.roomLabels, res)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Sketch trace failed", e)
                _uiState.update {
                    it.copy(
                        archBusy = false,
                        chatMessages = it.chatMessages + ChatEntry(
                            isUser = false,
                            content = e.message ?: "Could not trace that photo. Your plan was not changed.",
                            isError = true
                        )
                    )
                }
            }
            schedulePersist()
        }
    }

    private fun handleArchResult(
        originalPrompt: String,
        beforeWalls: Walls,
        beforeLabels: List<RoomLabel>,
        res: com.lotlines.app.ai.ArchResult
    ) {
        if (res.layout != null) {
            val validation = validateLayout(res.layout)
            val compiled = wallsFromLayout(res.layout)
            if (!validation.ok || compiled == null) {
                val errs = validation.issues.filter { it.isError }.joinToString(" ") { it.text }
                _uiState.update {
                    it.copy(
                        archBusy = false,
                        chatMessages = it.chatMessages + ChatEntry(
                            isUser = false,
                            content = "${res.reply}\n\nPlan check refused this draft so your drawing stayed safe: $errs",
                            isError = true,
                            retryPrompt = originalPrompt
                        )
                    )
                }
                return
            }
            val newLabels = labelsFromLayout(res.layout)
            val changes = describePlanChanges(beforeWalls, beforeLabels, compiled, newLabels)
            commitWalls(compiled, newLabels, refit = true, toastMsg = "Plan drawn from Arch")
            _uiState.update {
                it.copy(
                    archBusy = false,
                    viewMode = if (res.raise3d) ViewMode.THREE_D else it.viewMode,
                    chatMessages = it.chatMessages + ChatEntry(
                        isUser = false,
                        content = res.reply,
                        changes = changes
                    )
                )
            }
        } else {
            _uiState.update {
                it.copy(
                    archBusy = false,
                    viewMode = if (res.raise3d) ViewMode.THREE_D else it.viewMode,
                    chatMessages = it.chatMessages + ChatEntry(isUser = false, content = res.reply)
                )
            }
        }
    }

    private fun decodeScaledBitmap(uri: Uri, maxEdge: Int): Bitmap? {
        val resolver = getApplication<Application>().contentResolver
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, boundsOpts) }
        val maxDim = maxOf(boundsOpts.outWidth, boundsOpts.outHeight)
        if (maxDim <= 0) return null
        var sample = 1
        while (maxDim / sample > maxEdge * 2) sample *= 2
        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
        val bmp = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, decodeOpts) } ?: return null
        val scale = minOf(1f, maxEdge.toFloat() / maxOf(bmp.width, bmp.height).toFloat())
        return if (scale < 1f) {
            Bitmap.createScaledBitmap(bmp, (bmp.width * scale).toInt().coerceAtLeast(1), (bmp.height * scale).toInt().coerceAtLeast(1), true)
        } else bmp
    }

    // --- Photoreal Render (AI) ---

    fun setRenderStyle(style: RenderStyle) = _uiState.update { it.copy(renderStyle = style) }

    fun generatePhotorealRender() {
        val cur = _uiState.value
        if (cur.walls.isEmpty()) {
            _uiState.update { it.copy(renderState = RenderUiState.Error("Draw some walls first.")) }
            return
        }
        val snap = snapshotProvider?.invoke()
            ?: com.lotlines.app.ui.scene3d.renderHouse3DSnapshot(
                cur.walls,
                com.lotlines.app.ui.scene3d.Camera3DState(),
                CameraMode.ORBIT
            )
        renderJob?.cancel()
        _uiState.update { it.copy(renderState = RenderUiState.Loading) }
        renderJob = viewModelScope.launch {
            try {
                val q = takeoffQuantities(cur.walls)
                val roomsCount = computeRooms(cur.walls).size
                val summary = "$roomsCount rooms, ${q.floorSf} sq ft, ${q.exteriorDoors + q.interiorDoors} doors, ${q.windows} windows"
                val bmp = aiService.renderPhotoreal(snap, cur.renderStyle, summary)
                _uiState.update { it.copy(renderState = RenderUiState.Success(bmp, cur.renderStyle)) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Render error", e)
                _uiState.update {
                    it.copy(renderState = RenderUiState.Error(e.message ?: "Photoreal render failed."))
                }
            }
        }
    }

    // --- Export ---

    suspend fun generateExportBytes(format: ExportFormat): Pair<String, ByteArray> = withContext(Dispatchers.Default) {
        val cur = _uiState.value
        val base = cur.projectName.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-').ifEmpty { "lotlines-plan" }
        val drawing = buildDrawingModel(cur.walls, cur.roomLabels, cur.projectName)
        val bytes = when (format) {
            ExportFormat.PDF -> exportPdfSheet(drawing)
            ExportFormat.SVG -> exportSvg(drawing)
            ExportFormat.DXF -> exportDxf(drawing)
            ExportFormat.PNG -> renderBlueprintPng(drawing)
            ExportFormat.OBJ -> exportObj3D(cur.walls, cur.projectName)
            ExportFormat.IFC -> exportIfc4(cur.walls, cur.roomLabels, cur.projectName)
        }
        "$base.${format.ext}" to bytes
    }

    // --- Persistence ---

    private fun syncCurrentIntoProjects(st: StudioUiState): List<SavedProject> {
        val sqFt = computeRooms(st.walls).sumOf { it.area }
        val now = System.currentTimeMillis()
        return st.projects.map { p ->
            if (p.id == st.currentProjectId) {
                p.copy(
                    name = st.projectName,
                    walls = st.walls,
                    roomLabels = st.roomLabels,
                    sqFt = sqFt,
                    updatedAt = now,
                    chat = st.chatMessages.takeLast(40)
                )
            } else p
        }
    }

    private fun schedulePersist(immediate: Boolean = false) {
        saveJob?.cancel()
        saveJob = viewModelScope.launch {
            if (!immediate) delay(350L)
            val st = _uiState.value
            if (!st.loaded) return@launch
            val synced = syncCurrentIntoProjects(st)
            _uiState.update { it.copy(projects = synced) }
            repo.saveWorkspace(WorkspaceStore(st.currentProjectId, synced, st.hintsOff))
        }
    }
}
