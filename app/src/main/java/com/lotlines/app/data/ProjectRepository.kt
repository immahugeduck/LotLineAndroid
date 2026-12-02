package com.lotlines.app.data

import android.content.Context
import com.lotlines.app.model.RoomLabel
import com.lotlines.app.model.STARTER_LABELS
import com.lotlines.app.model.Walls
import com.lotlines.app.model.computeRooms
import com.lotlines.app.model.makeStarterWalls
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

@Serializable
data class ChatEntry(
    val id: String = UUID.randomUUID().toString(),
    val isUser: Boolean,
    val content: String,
    val changes: List<String> = emptyList(),
    val isError: Boolean = false,
    val retryPrompt: String? = null
)

@Serializable
data class PlanSnapshot(
    val walls: Walls,
    val roomLabels: List<RoomLabel>
)

@Serializable
data class SavedProject(
    val id: String,
    val name: String,
    val walls: Walls,
    val roomLabels: List<RoomLabel>,
    val sqFt: Int,
    val updatedAt: Long,
    val chat: List<ChatEntry> = emptyList()
)

@Serializable
data class WorkspaceStore(
    val currentProjectId: String,
    val projects: List<SavedProject>,
    val hintsOff: Boolean = false
)

class ProjectRepository(context: Context) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
    private val storeFile = File(context.filesDir, "lotlines_workspace_v1.json")

    suspend fun loadWorkspace(): WorkspaceStore = withContext(Dispatchers.IO) {
        if (storeFile.exists()) {
            runCatching {
                val parsed = json.decodeFromString<WorkspaceStore>(storeFile.readText())
                if (parsed.projects.isNotEmpty()) return@withContext parsed
            }
        }
        val starterWalls = makeStarterWalls()
        val sqFt = computeRooms(starterWalls).sumOf { it.area }
        val first = SavedProject(
            id = UUID.randomUUID().toString(),
            name = "Starter Cottage",
            walls = starterWalls,
            roomLabels = STARTER_LABELS,
            sqFt = sqFt,
            updatedAt = System.currentTimeMillis()
        )
        WorkspaceStore(currentProjectId = first.id, projects = listOf(first)).also {
            saveWorkspace(it)
        }
    }

    suspend fun saveWorkspace(store: WorkspaceStore) = withContext(Dispatchers.IO) {
        runCatching {
            val tmp = File(storeFile.parentFile, "${storeFile.name}.tmp")
            tmp.writeText(json.encodeToString(store))
            tmp.renameTo(storeFile)
        }
    }
}
