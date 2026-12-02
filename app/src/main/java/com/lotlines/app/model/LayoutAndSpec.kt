package com.lotlines.app.model

import kotlinx.serialization.Serializable
import kotlin.math.min
import kotlin.math.roundToInt

@Serializable
data class LayoutRoom(
    val name: String,
    val type: String = "other",
    val x: Int,
    val y: Int,
    val w: Int,
    val h: Int
)

@Serializable
data class LayoutSpan(
    val axis: Axis,
    val x: Int,
    val y: Int,
    val len: Int = 3
)

@Serializable
data class HouseLayout(
    val rooms: List<LayoutRoom>,
    val doors: List<LayoutSpan> = emptyList(),
    val windows: List<LayoutSpan> = emptyList()
)

data class ValidationIssue(val isError: Boolean, val text: String)

data class ValidationResult(
    val ok: Boolean,
    val issues: List<ValidationIssue>,
    val enclosedSqFt: Int,
    val roomCount: Int
)

private const val PLACE_MIN = -120
private const val PLACE_MAX = 200
private const val ROOM_MAX = 48

fun wallsFromLayout(layout: HouseLayout): Walls? {
    if (layout.rooms.isEmpty()) return null
    val walls = LinkedHashMap<String, WallSegment>()
    fun setH(x: Int, y: Int, o: Opening = Opening.NONE) {
        if (x in PLACE_MIN until PLACE_MAX && y in PLACE_MIN..PLACE_MAX) {
            walls[hKey(x, y)] = WallSegment(Axis.H, x, y, o)
        }
    }
    fun setV(x: Int, y: Int, o: Opening = Opening.NONE) {
        if (x in PLACE_MIN..PLACE_MAX && y in PLACE_MIN until PLACE_MAX) {
            walls[vKey(x, y)] = WallSegment(Axis.V, x, y, o)
        }
    }

    var any = false
    for (r in layout.rooms.take(12)) {
        val x = r.x.coerceIn(PLACE_MIN, PLACE_MAX - 8)
        val y = r.y.coerceIn(PLACE_MIN, PLACE_MAX - 8)
        val w = r.w.coerceIn(4, min(ROOM_MAX, PLACE_MAX - x))
        val h = r.h.coerceIn(4, min(ROOM_MAX, PLACE_MAX - y))
        if (w < 4 || h < 4) continue
        for (i in 0 until w) {
            setH(x + i, y)
            setH(x + i, y + h)
        }
        for (j in 0 until h) {
            setV(x, y + j)
            setV(x + w, y + j)
        }
        any = true
    }
    if (!any) return null

    fun applySpan(span: LayoutSpan, opening: Opening) {
        val len = span.len.coerceIn(2, 8)
        if (span.axis == Axis.H) {
            for (i in 0 until len) {
                if (walls.containsKey(hKey(span.x + i, span.y))) {
                    setH(span.x + i, span.y, opening)
                }
            }
        } else {
            for (i in 0 until len) {
                if (walls.containsKey(vKey(span.x, span.y + i))) {
                    setV(span.x, span.y + i, opening)
                }
            }
        }
    }

    layout.doors.take(24).forEach { applySpan(it, Opening.DOOR) }
    layout.windows.take(24).forEach { applySpan(it, Opening.WINDOW) }
    return walls
}

fun labelsFromLayout(layout: HouseLayout): List<RoomLabel> =
    layout.rooms.take(12).map { r ->
        val x = r.x.coerceIn(PLACE_MIN, PLACE_MAX - 8)
        val y = r.y.coerceIn(PLACE_MIN, PLACE_MAX - 8)
        val w = r.w.coerceIn(4, min(ROOM_MAX, PLACE_MAX - x))
        val h = r.h.coerceIn(4, min(ROOM_MAX, PLACE_MAX - y))
        RoomLabel(
            name = r.name.ifBlank { "Room" }.take(24),
            cx = x + w / 2.0,
            cy = y + h / 2.0
        )
    }

fun validateLayout(layout: HouseLayout): ValidationResult {
    val issues = mutableListOf<ValidationIssue>()
    val walls = wallsFromLayout(layout)
        ?: return ValidationResult(false, listOf(ValidationIssue(true, "Layout has no valid rooms.")), 0, 0)
    val rooms = computeRooms(walls)
    val roles = wallRoles(walls, rooms)
    val runs = mergeRuns(walls)
    val doors = runs.filter { it.opening == Opening.DOOR }
    val enclosed = rooms.sumOf { it.area }

    if (rooms.isEmpty()) {
        issues.add(ValidationIssue(true, "Walls do not enclose any rooms."))
    }
    if (doors.none { run ->
            (0 until run.length).any { i ->
                val k = if (run.axis == Axis.H) hKey(run.x + i, run.y) else vKey(run.x, run.y + i)
                roles[k] == WallRole.EXTERIOR
            }
        }
    ) {
        issues.add(ValidationIssue(true, "Plan must include at least one exterior entry door."))
    }

    for (r in layout.rooms) {
        val minDim = min(r.w, r.h)
        val area = r.w * r.h
        val type = r.type.lowercase()
        if (type == "bedroom" && (area < 70 || minDim < 7)) {
            issues.add(ValidationIssue(true, "${r.name} is ${r.w}×${r.h}; bedrooms need at least 70 sq ft and 7 ft width."))
        } else if (type in setOf("living", "dining", "office") && minDim < 7) {
            issues.add(ValidationIssue(true, "${r.name} is only $minDim ft wide (minimum 7 ft)."))
        } else if (type == "bedroom" && minDim < 10) {
            issues.add(ValidationIssue(false, "${r.name} is snug (${r.w}×${r.h}); 10×10+ is more comfortable."))
        }
    }

    val ok = issues.none { it.isError }
    return ValidationResult(ok, issues, enclosed, rooms.size)
}

fun buildPlanBriefText(walls: Walls, labels: List<RoomLabel>): String {
    val rooms = computeRooms(walls)
    val schedule = structuralSchedule(walls, rooms, labels) ?: return "Empty lot (0 walls, 0 rooms)."
    val sb = StringBuilder()
    sb.appendLine("Current floor plan: ${schedule.width} ft × ${schedule.depth} ft, ${schedule.area} sq ft enclosed, ${schedule.ceiling.roundToInt()} ft ceiling.")
    sb.appendLine("Walls: ${schedule.exteriorFt} ft exterior (2x6), ${schedule.interiorFt} ft interior (2x4). Openings: ${schedule.doors} doors, ${schedule.windows} windows.")
    val owner = assignRoomLabels(rooms, labels)
    if (rooms.isNotEmpty()) {
        sb.appendLine("Rooms:")
        for (r in rooms) {
            val minX = r.cells.minOf { it.x }
            val minY = r.cells.minOf { it.y }
            val (w, d, _) = roomSpan(r)
            val name = owner[r.id]?.let { labels[it].name } ?: "Room ${r.id + 1}"
            sb.appendLine("- $name at ($minX,$minY) size ${w}x${d} (${r.area} sq ft)")
        }
    }
    val notes = checkPlan(walls, labels).filter { it.isWarning }
    if (notes.isNotEmpty()) {
        sb.appendLine("Notes: " + notes.joinToString("; ") { it.text })
    }
    return sb.toString()
}

fun describePlanChanges(oldWalls: Walls, oldLabels: List<RoomLabel>, newWalls: Walls, newLabels: List<RoomLabel>): List<String> {
    val oldRooms = computeRooms(oldWalls)
    val newRooms = computeRooms(newWalls)
    val oldStats = houseStats(oldWalls, oldRooms)
    val newStats = houseStats(newWalls, newRooms)
    val changes = mutableListOf<String>()
    if (oldStats.area != newStats.area) {
        changes.add("Enclosed area: ${oldStats.area} → ${newStats.area} sq ft")
    }
    if (oldStats.rooms != newStats.rooms) {
        changes.add("Rooms: ${oldStats.rooms} → ${newStats.rooms}")
    }
    val oldNames = oldLabels.map { it.name }.toSet()
    val newNames = newLabels.map { it.name }.toSet()
    val added = newNames - oldNames
    val removed = oldNames - newNames
    if (added.isNotEmpty()) changes.add("Added: ${added.joinToString(", ")}")
    if (removed.isNotEmpty()) changes.add("Removed: ${removed.joinToString(", ")}")
    if (oldStats.doors != newStats.doors) changes.add("Doors: ${oldStats.doors} → ${newStats.doors}")
    if (oldStats.windows != newStats.windows) changes.add("Windows: ${oldStats.windows} → ${newStats.windows}")
    if (changes.isEmpty()) changes.add("Updated room dimensions and wall geometry")
    return changes
}

/** Decompose grid cells into axis-aligned rectangles (used for IFC4 IfcSpace solids). */
fun decomposeRectangles(cells: List<GridPoint>): List<Bounds> {
    val grid = cells.toHashSet()
    val rects = mutableListOf<Bounds>()
    val sorted = cells.sortedWith(compareBy<GridPoint> { it.y }.thenBy { it.x })
    for (start in sorted) {
        if (start !in grid) continue
        var w = 1
        while (GridPoint(start.x + w, start.y) in grid) w++
        var h = 1
        outer@ while (true) {
            for (dx in 0 until w) {
                if (GridPoint(start.x + dx, start.y + h) !in grid) break@outer
            }
            h++
        }
        for (dy in 0 until h) {
            for (dx in 0 until w) {
                grid.remove(GridPoint(start.x + dx, start.y + dy))
            }
        }
        rects.add(Bounds(start.x, start.y, start.x + w, start.y + h))
    }
    return rects
}
