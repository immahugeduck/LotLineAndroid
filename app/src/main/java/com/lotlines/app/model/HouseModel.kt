package com.lotlines.app.model

import kotlinx.serialization.Serializable
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

const val WORLD_MIN = -8000
const val WORLD_MAX = 8000
const val WALL_H = 8.0
const val WALL_T = 0.42
const val EXTERIOR_T = 6.5 / 12.0
const val INTERIOR_T = 3.5 / 12.0
const val DOOR_H = 6.8
const val DOOR_W = 3
const val WIN_W = 3
const val WIN_SILL = 2.6
const val WIN_HEAD = 6.5
const val EYE_H = 5.5
const val ROOM_NAME_MAX = 40
private const val ROOM_SPAN_CAP = 480
private const val ERASE_CORNER_CAP = 8

@Serializable
enum class Opening { NONE, DOOR, WINDOW }

@Serializable
enum class Axis { H, V }

enum class Tool { WALL, DOOR, WINDOW, ERASE, PAN }
enum class ViewMode { BLUEPRINT, THREE_D }
enum class CameraMode { ORBIT, WALK }
enum class PanMode { VIEW, ROOM, PLAN, TAPE }
enum class WallRole { EXTERIOR, INTERIOR, OPEN }

@Serializable
data class WallSegment(
    val axis: Axis,
    val x: Int,
    val y: Int,
    val opening: Opening = Opening.NONE,
    val swing: Int? = null // 1 or -1
)

typealias Walls = Map<String, WallSegment>

data class WallRun(
    val axis: Axis,
    val x: Int,
    val y: Int,
    val length: Int,
    val opening: Opening,
    val swing: Int? = null
)

@Serializable
data class GridPoint(val x: Int, val y: Int)

@Serializable
data class RoomLabel(val name: String, val cx: Double, val cy: Double)

data class Room(
    val id: Int,
    val cells: List<GridPoint>,
    val area: Int,
    val cx: Double,
    val cy: Double
)

data class Bounds(val minX: Int, val minY: Int, val maxX: Int, val maxY: Int)

data class HouseStats(
    val wallFt: Int,
    val doors: Int,
    val windows: Int,
    val rooms: Int,
    val area: Int
)

data class RoomSpan(
    val id: Int,
    val name: String?,
    val area: Int,
    val w: Int,
    val d: Int,
    val rectangular: Boolean
)

data class Schedule(
    val width: Int,
    val depth: Int,
    val area: Int,
    val ceiling: Double,
    val exteriorFt: Int,
    val interiorFt: Int,
    val openFt: Int,
    val doors: Int,
    val windows: Int,
    val rooms: List<RoomSpan>
)

data class TakeoffQuantities(
    val exteriorWallLf: Int,
    val interiorWallLf: Int,
    val floorSf: Int,
    val exteriorDoors: Int,
    val interiorDoors: Int,
    val windows: Int
)

data class PlanNote(val isWarning: Boolean, val text: String)

enum class EraseSide { XMIN, XMAX, YMIN, YMAX }

data class EraseRect(
    val x0: Int,
    val y0: Int,
    val x1: Int,
    val y1: Int,
    val isBox: Boolean,
    val open: EraseSide?
)

data class MagnetResult(val x: Int, val y: Int, val snapped: Boolean)
data class ElbowResult(val points: List<GridPoint>, val axis: Axis?)

fun hKey(x: Int, y: Int): String = "h:$x:$y"
fun vKey(x: Int, y: Int): String = "v:$x:$y"
fun segKey(axis: Axis, x: Int, y: Int): String = if (axis == Axis.H) hKey(x, y) else vKey(x, y)
fun segKey(s: WallSegment): String = segKey(s.axis, s.x, s.y)

fun parseKey(key: String): Triple<Axis, Int, Int>? {
    val parts = key.split(":")
    if (parts.size != 3) return null
    val axis = when (parts[0]) {
        "h" -> Axis.H
        "v" -> Axis.V
        else -> return null
    }
    val x = parts[1].toIntOrNull() ?: return null
    val y = parts[2].toIntOrNull() ?: return null
    return Triple(axis, x, y)
}

fun snapVertex(x: Double, y: Double): GridPoint = GridPoint(
    x = x.roundToInt().coerceIn(WORLD_MIN, WORLD_MAX),
    y = y.roundToInt().coerceIn(WORLD_MIN, WORLD_MAX)
)

fun feetLabel(ft: Double): String {
    val whole = ft.roundToInt()
    val sign = if (whole < 0) "-" else ""
    return "$sign${abs(whole)}'-0\""
}

fun feetLabel(ft: Int): String {
    val sign = if (ft < 0) "-" else ""
    return "$sign${abs(ft)}'-0\""
}

fun tapeReadout(x0: Int, y0: Int, x1: Int, y1: Int): String {
    val dx = abs(x1 - x0)
    val dy = abs(y1 - y0)
    if (dx == 0 && dy == 0) return "0'-0\""
    if (dx == 0 || dy == 0) return feetLabel(dx + dy)
    val diag = (hypot(dx.toDouble(), dy.toDouble()) * 10.0).roundToInt() / 10.0
    val diagText = if (diag % 1.0 == 0.0) diag.toInt().toString() else String.format("%.1f", diag)
    return "$dx' × $dy' · $diagText'"
}

fun wallVertices(walls: Walls): List<GridPoint> {
    val found = LinkedHashMap<String, GridPoint>()
    for (s in walls.values) {
        val start = GridPoint(s.x, s.y)
        val end = if (s.axis == Axis.H) GridPoint(s.x + 1, s.y) else GridPoint(s.x, s.y + 1)
        found["${start.x},${start.y}"] = start
        found["${end.x},${end.y}"] = end
    }
    return found.values.toList()
}

fun isJoinVertex(walls: Walls, x: Int, y: Int): Boolean {
    val left = walls.containsKey(hKey(x - 1, y))
    val right = walls.containsKey(hKey(x, y))
    val up = walls.containsKey(vKey(x, y - 1))
    val down = walls.containsKey(vKey(x, y))
    val n = listOf(left, right, up, down).count { it }
    if (n == 0) return false
    if (n != 2) return true
    return !((left && right) || (up && down))
}

fun magnetVertex(
    x: Double,
    y: Double,
    walls: Walls,
    radius: Double,
    ignore: GridPoint? = null
): MagnetResult {
    var best: GridPoint? = null
    var bestD = Double.POSITIVE_INFINITY
    for (v in wallVertices(walls)) {
        if (ignore != null && v.x == ignore.x && v.y == ignore.y) continue
        val join = isJoinVertex(walls, v.x, v.y)
        val limit = if (join) radius else min(radius, 0.62)
        val d = hypot(v.x - x, v.y - y)
        if (d > limit || d >= bestD) continue
        best = v
        bestD = d
    }
    if (best != null) return MagnetResult(best.x, best.y, true)
    val g = snapVertex(x, y)
    return MagnetResult(g.x, g.y, false)
}

fun elbowPath(
    start: GridPoint,
    target: GridPoint,
    axis: Axis?,
    slop: Int = 0
): ElbowResult {
    val dx = target.x - start.x
    val dy = target.y - start.y
    val adx = abs(dx)
    val ady = abs(dy)
    if (adx == 0 && ady == 0) return ElbowResult(listOf(start), axis)

    val sloppyH = ady in 1..slop && adx > ady
    val sloppyV = adx in 1..slop && ady > adx
    if (ady == 0 || sloppyH) {
        val end = GridPoint(target.x, start.y)
        return if (end.x == start.x) ElbowResult(listOf(start), Axis.H)
        else ElbowResult(listOf(start, end), Axis.H)
    }
    if (adx == 0 || sloppyV) {
        val end = GridPoint(start.x, target.y)
        return if (end.y == start.y) ElbowResult(listOf(start), Axis.V)
        else ElbowResult(listOf(start, end), Axis.V)
    }

    var leg = axis
    leg = when {
        leg == Axis.H && ady >= adx + 1 -> Axis.V
        leg == Axis.V && adx >= ady + 1 -> Axis.H
        leg == null -> if (adx >= ady) Axis.H else Axis.V
        else -> leg
    }
    val corner = if (leg == Axis.H) GridPoint(target.x, start.y) else GridPoint(start.x, target.y)
    return if (corner == target) ElbowResult(listOf(start, target), leg)
    else ElbowResult(listOf(start, corner, target), leg)
}

fun keysAlong(x0: Int, y0: Int, x1: Int, y1: Int): List<String> {
    val keys = mutableListOf<String>()
    if (y0 == y1) {
        for (x in min(x0, x1) until max(x0, x1)) keys.add(hKey(x, y0))
    } else if (x0 == x1) {
        for (y in min(y0, y1) until max(y0, y1)) keys.add(vKey(x0, y))
    }
    return keys
}

fun keysAlongPath(points: List<GridPoint>): List<String> {
    val out = LinkedHashSet<String>()
    for (i in 1 until points.size) {
        val a = points[i - 1]
        val b = points[i]
        out.addAll(keysAlong(a.x, a.y, b.x, b.y))
    }
    return out.toList()
}

private fun simplifyOrtho(points: List<GridPoint>): List<GridPoint> {
    val out = mutableListOf<GridPoint>()
    for (p in points) {
        val last = out.lastOrNull()
        if (last == p) continue
        val prev = if (out.size >= 2) out[out.size - 2] else null
        if (last != null && prev != null &&
            ((prev.x == last.x && last.x == p.x) || (prev.y == last.y && last.y == p.y))
        ) {
            out[out.lastIndex] = p
            continue
        }
        out.add(p)
    }
    return out
}

private fun closeErase(points: List<GridPoint>): List<GridPoint> {
    if (points.size < 4) return points
    val start = points.first()
    val end = points.last()
    if (start == end) return points
    val prev = points[points.size - 2]
    val aligned = prev.x == start.x || prev.y == start.y
    val near = max(abs(start.x - end.x), abs(start.y - end.y)) <= 1
    if (!aligned || !near) return points
    val closed = points.dropLast(1) + start
    return simplifyOrtho(closed)
}

fun eraseTrail(points: List<GridPoint>, target: GridPoint, slop: Int): List<GridPoint> {
    val next = (if (points.isNotEmpty()) points else listOf(target)).toMutableList()
    if (next.size == 1) next.add(next[0])

    val origin = next[next.size - 2]
    val live = next[next.size - 1]
    var axis: Axis? = null
    if (live.x != origin.x) axis = Axis.H
    else if (live.y != origin.y) axis = Axis.V
    else if (next.size >= 3) {
        val prev = next[next.size - 3]
        if (prev.y == origin.y && prev.x != origin.x) axis = Axis.V
        else if (prev.x == origin.x && prev.y != origin.y) axis = Axis.H
    }

    val adx = abs(target.x - origin.x)
    val ady = abs(target.y - origin.y)
    val limit = max(0, slop)
    fun finish() = closeErase(simplifyOrtho(next))

    if (axis == null) {
        if (adx == 0 && ady == 0) {
            next[next.lastIndex] = origin
            return finish()
        }
        if (ady <= limit && adx >= ady) {
            next[next.lastIndex] = GridPoint(target.x, origin.y)
            return finish()
        }
        if (adx <= limit && ady > adx) {
            next[next.lastIndex] = GridPoint(origin.x, target.y)
            return finish()
        }
        if (adx >= ady) {
            next[next.lastIndex] = GridPoint(target.x, origin.y)
            next.add(target)
        } else {
            next[next.lastIndex] = GridPoint(origin.x, target.y)
            next.add(target)
        }
        return finish()
    }

    val across = if (axis == Axis.H) ady else adx
    if (across <= limit) {
        next[next.lastIndex] =
            if (axis == Axis.H) GridPoint(target.x, origin.y) else GridPoint(origin.x, target.y)
        return finish()
    }

    val corner =
        if (axis == Axis.H) GridPoint(target.x, origin.y) else GridPoint(origin.x, target.y)
    if (corner == origin) {
        if (next.size >= 3) {
            val prev = next[next.size - 3]
            val prevH = prev.y == origin.y && prev.x != origin.x
            val back = if (prevH) abs(target.y - origin.y) <= limit else abs(target.x - origin.x) <= limit
            if (back) {
                next.removeAt(next.lastIndex)
                next[next.lastIndex] =
                    if (prevH) GridPoint(target.x, origin.y) else GridPoint(origin.x, target.y)
                return finish()
            }
        }
        next[next.lastIndex] =
            if (axis == Axis.H) GridPoint(origin.x, target.y) else GridPoint(target.x, origin.y)
        return finish()
    }

    if (next.size >= ERASE_CORNER_CAP) {
        next[next.lastIndex] =
            if (axis == Axis.H) GridPoint(target.x, origin.y) else GridPoint(origin.x, target.y)
        return finish()
    }

    next[next.lastIndex] = corner
    val end = if (axis == Axis.H) GridPoint(corner.x, target.y) else GridPoint(target.x, corner.y)
    if (end != corner) next.add(end)
    return finish()
}

fun eraseRegion(points: List<GridPoint>): EraseRect? {
    val pts = simplifyOrtho(points)
    if (pts.size < 4) return null
    val x0 = pts.minOf { it.x }
    val y0 = pts.minOf { it.y }
    val x1 = pts.maxOf { it.x }
    val y1 = pts.maxOf { it.y }
    val width = x1 - x0
    val depth = y1 - y0
    if (width < 2 || depth < 2) return null

    val mark = EraseSide.entries.associateWith { mutableSetOf<Int>() }
    for (i in 1 until pts.size) {
        val a = pts[i - 1]
        val b = pts[i]
        if (a.y == b.y && (a.y == y0 || a.y == y1)) {
            val side = if (a.y == y0) EraseSide.YMIN else EraseSide.YMAX
            for (x in min(a.x, b.x) until max(a.x, b.x)) {
                if (x in x0 until x1) mark[side]!!.add(x)
            }
        } else if (a.x == b.x && (a.x == x0 || a.x == x1)) {
            val side = if (a.x == x0) EraseSide.XMIN else EraseSide.XMAX
            for (y in min(a.y, b.y) until max(a.y, b.y)) {
                if (y in y0 until y1) mark[side]!!.add(y)
            }
        }
    }
    val ratio = mapOf(
        EraseSide.YMIN to mark[EraseSide.YMIN]!!.size.toDouble() / width,
        EraseSide.YMAX to mark[EraseSide.YMAX]!!.size.toDouble() / width,
        EraseSide.XMIN to mark[EraseSide.XMIN]!!.size.toDouble() / depth,
        EraseSide.XMAX to mark[EraseSide.XMAX]!!.size.toDouble() / depth
    )
    val hit = EraseSide.entries.filter { (ratio[it] ?: 0.0) >= 0.75 }
    val closed = pts.first() == pts.last()
    if (hit.size >= 4 || (closed && hit.size >= 3)) {
        return EraseRect(x0, y0, x1, y1, isBox = true, open = null)
    }
    if (hit.size == 3) {
        val openSide = EraseSide.entries.firstOrNull { (ratio[it] ?: 0.0) < 0.75 }
        return EraseRect(x0, y0, x1, y1, isBox = false, open = openSide)
    }
    return null
}

fun eraseKeys(walls: Walls, points: List<GridPoint>): List<String> {
    val seen = LinkedHashSet<String>(keysAlongPath(points))
    val region = eraseRegion(points) ?: return seen.toList()
    for ((key, seg) in walls) {
        if (!region.isBox && region.open != null) {
            val onOpen = when (region.open) {
                EraseSide.XMIN -> seg.axis == Axis.V && seg.x == region.x0
                EraseSide.XMAX -> seg.axis == Axis.V && seg.x == region.x1
                EraseSide.YMIN -> seg.axis == Axis.H && seg.y == region.y0
                EraseSide.YMAX -> seg.axis == Axis.H && seg.y == region.y1
            }
            if (onOpen) continue
        }
        val hits = if (seg.axis == Axis.H) {
            seg.y in region.y0..region.y1 && seg.x < region.x1 && seg.x + 1 > region.x0
        } else {
            seg.x in region.x0..region.x1 && seg.y < region.y1 && seg.y + 1 > region.y0
        }
        if (hits) seen.add(key)
    }
    return seen.toList()
}

fun setSegments(
    walls: Walls,
    keys: List<String>,
    opening: Opening?,
    swing: Int? = null
): Walls {
    val next = walls.toMutableMap()
    for (key in keys) {
        if (opening == null) {
            next.remove(key)
            continue
        }
        val parsed = parseKey(key) ?: continue
        val (axis, x, y) = parsed
        if (axis == Axis.H) {
            if (x < WORLD_MIN || x >= WORLD_MAX || y < WORLD_MIN || y > WORLD_MAX) continue
        } else {
            if (x < WORLD_MIN || x > WORLD_MAX || y < WORLD_MIN || y >= WORLD_MAX) continue
        }
        val cleanSwing = if (opening == Opening.DOOR && (swing == 1 || swing == -1)) swing else null
        next[key] = WallSegment(axis, x, y, opening, cleanSwing)
    }
    return next
}

fun mergeRuns(
    walls: Walls,
    compatible: ((key: String, originKey: String) -> Boolean)? = null
): List<WallRun> {
    val used = HashSet<String>()
    val runs = mutableListOf<WallRun>()

    fun ok(axis: Axis, x: Int, y: Int, opening: Opening, origin: String): Boolean {
        val k = segKey(axis, x, y)
        val seg = walls[k] ?: return false
        if (seg.opening != opening) return false
        if ((seg.swing ?: 0) != (walls[origin]?.swing ?: 0)) return false
        if (compatible != null && !compatible(k, origin)) return false
        return true
    }

    for (s in walls.values) {
        val origin = segKey(s)
        if (!used.contains(origin)) {
            if (s.axis == Axis.H) {
                var x = s.x
                while (ok(Axis.H, x - 1, s.y, s.opening, origin)) x -= 1
                var len = 0
                while (ok(Axis.H, x + len, s.y, s.opening, origin)) {
                    used.add(hKey(x + len, s.y))
                    len += 1
                }
                runs.add(WallRun(Axis.H, x, s.y, len, s.opening, s.swing))
            } else {
                var y = s.y
                while (ok(Axis.V, s.x, y - 1, s.opening, origin)) y -= 1
                var len = 0
                while (ok(Axis.V, s.x, y + len, s.opening, origin)) {
                    used.add(vKey(s.x, y + len))
                    len += 1
                }
                runs.add(WallRun(Axis.V, s.x, y, len, s.opening, s.swing))
            }
        }
    }
    return runs
}

fun hitSegment(walls: Walls, px: Double, py: Double, maxDist: Double): WallSegment? {
    var best: WallSegment? = null
    var bestD = maxDist
    for (s in walls.values) {
        val d = if (s.axis == Axis.H) {
            val qx = px.coerceIn(s.x.toDouble(), (s.x + 1).toDouble())
            hypot(px - qx, py - s.y)
        } else {
            val qy = py.coerceIn(s.y.toDouble(), (s.y + 1).toDouble())
            hypot(px - s.x, py - qy)
        }
        if (d < bestD) {
            bestD = d
            best = s
        }
    }
    return best
}

fun openingKeys(walls: Walls, axis: Axis, x: Int, y: Int, width: Int): List<String>? {
    fun exists(xx: Int, yy: Int) = walls.containsKey(segKey(axis, xx, yy))
    if (!exists(x, y)) return null

    if (axis == Axis.H) {
        var x0 = x
        while (exists(x0 - 1, y)) x0 -= 1
        var x1 = x
        while (exists(x1 + 1, y)) x1 += 1
        val runLen = x1 - x0 + 1
        val w = min(width, runLen)
        if (w < 2) return null
        val start = (x - (w - 1) / 2).coerceIn(x0, x1 - w + 1)
        return (0 until w).map { hKey(start + it, y) }
    }
    var y0 = y
    while (exists(x, y0 - 1)) y0 -= 1
    var y1 = y
    while (exists(x, y1 + 1)) y1 += 1
    val runLen = y1 - y0 + 1
    val w = min(width, runLen)
    if (w < 2) return null
    val start = (y - (w - 1) / 2).coerceIn(y0, y1 - w + 1)
    return (0 until w).map { vKey(x, start + it) }
}

fun doorRunKeys(walls: Walls, axis: Axis, x: Int, y: Int): List<String>? {
    val here = walls[segKey(axis, x, y)] ?: return null
    if (here.opening != Opening.DOOR) return null
    if (axis == Axis.H) {
        var x0 = x
        while (walls[hKey(x0 - 1, y)]?.opening == Opening.DOOR) x0 -= 1
        var x1 = x
        while (walls[hKey(x1 + 1, y)]?.opening == Opening.DOOR) x1 += 1
        return (x0..x1).map { hKey(it, y) }
    }
    var y0 = y
    while (walls[vKey(x, y0 - 1)]?.opening == Opening.DOOR) y0 -= 1
    var y1 = y
    while (walls[vKey(x, y1 + 1)]?.opening == Opening.DOOR) y1 += 1
    return (y0..y1).map { vKey(x, it) }
}

private fun clusterKeyGroups(walls: Walls): List<List<String>> {
    val entries = walls.entries.toList()
    val n = entries.size
    if (n == 0) return emptyList()
    val parent = IntArray(n) { it }
    fun find(i: Int): Int {
        var p = i
        while (parent[p] != p) p = parent[p]
        var c = i
        while (parent[c] != p) {
            val nxt = parent[c]
            parent[c] = p
            c = nxt
        }
        return p
    }
    fun union(a: Int, b: Int) {
        val ra = find(a)
        val rb = find(b)
        if (ra != rb) parent[rb] = ra
    }
    val at = HashMap<Long, Int>()
    fun touch(vx: Int, vy: Int, idx: Int) {
        val k = (vx.toLong() shl 32) xor (vy.toLong() and 0xffffffffL)
        val prev = at[k]
        if (prev == null) at[k] = idx else union(prev, idx)
    }
    entries.forEachIndexed { idx, (_, s) ->
        if (s.axis == Axis.H) {
            touch(s.x, s.y, idx)
            touch(s.x + 1, s.y, idx)
        } else {
            touch(s.x, s.y, idx)
            touch(s.x, s.y + 1, idx)
        }
    }
    val groups = LinkedHashMap<Int, MutableList<String>>()
    entries.forEachIndexed { idx, (key, _) ->
        groups.getOrPut(find(idx)) { mutableListOf() }.add(key)
    }
    return groups.values.toList()
}

private fun boundsOfKeys(walls: Walls, keys: List<String>): Bounds? {
    var minX = Int.MAX_VALUE
    var minY = Int.MAX_VALUE
    var maxX = Int.MIN_VALUE
    var maxY = Int.MIN_VALUE
    for (k in keys) {
        val s = walls[k] ?: continue
        if (s.axis == Axis.H) {
            minX = min(minX, s.x)
            maxX = max(maxX, s.x + 1)
            minY = min(minY, s.y)
            maxY = max(maxY, s.y)
        } else {
            minX = min(minX, s.x)
            maxX = max(maxX, s.x)
            minY = min(minY, s.y)
            maxY = max(maxY, s.y + 1)
        }
    }
    return if (minX == Int.MAX_VALUE) null else Bounds(minX, minY, maxX, maxY)
}

private fun edgeFromOutside(walls: Walls, ox: Int, oy: Int, cx: Int, cy: Int): Boolean = when {
    ox == cx - 1 && oy == cy -> walls.containsKey(vKey(cx, cy))
    ox == cx + 1 && oy == cy -> walls.containsKey(vKey(cx + 1, cy))
    oy == cy - 1 && ox == cx -> walls.containsKey(hKey(cx, cy))
    oy == cy + 1 && ox == cx -> walls.containsKey(hKey(cx, cy + 1))
    else -> true
}

private fun blockedBetween(
    walls: Walls,
    x1: Int,
    y1: Int,
    x2: Int,
    y2: Int,
    minX: Int,
    minY: Int,
    maxX: Int,
    maxY: Int
): Boolean {
    val aIn = x1 in minX until maxX && y1 in minY until maxY
    val bIn = x2 in minX until maxX && y2 in minY until maxY
    if (!aIn && !bIn) return false
    if (!aIn && bIn) return edgeFromOutside(walls, x1, y1, x2, y2)
    if (aIn && !bIn) return edgeFromOutside(walls, x2, y2, x1, y1)
    return when {
        x2 == x1 + 1 && y2 == y1 -> walls.containsKey(vKey(x1 + 1, y1))
        x2 == x1 - 1 && y2 == y1 -> walls.containsKey(vKey(x1, y1))
        y2 == y1 + 1 && x2 == x1 -> walls.containsKey(hKey(x1, y1 + 1))
        y2 == y1 - 1 && x2 == x1 -> walls.containsKey(hKey(x1, y1))
        else -> true
    }
}

private fun roomsInRect(walls: Walls, b: Bounds, idStart: Int): List<Room> {
    val w = b.maxX - b.minX
    val h = b.maxY - b.minY
    if (w <= 0 || h <= 0 || w > ROOM_SPAN_CAP || h > ROOM_SPAN_CAP) return emptyList()
    val exterior = BooleanArray(w * h)
    fun idx(x: Int, y: Int) = (x - b.minX) + (y - b.minY) * w

    val seenOut = HashSet<Long>()
    val q = ArrayDeque<GridPoint>()
    fun push(x: Int, y: Int) {
        val k = (x.toLong() shl 32) xor (y.toLong() and 0xffffffffL)
        if (seenOut.add(k)) q.addLast(GridPoint(x, y))
    }
    for (x in (b.minX - 1)..b.maxX) {
        push(x, b.minY - 1)
        push(x, b.maxY)
    }
    for (y in b.minY until b.maxY) {
        push(b.minX - 1, y)
        push(b.maxX, y)
    }
    val dirs = arrayOf(intArrayOf(1, 0), intArrayOf(-1, 0), intArrayOf(0, 1), intArrayOf(0, -1))
    while (q.isNotEmpty()) {
        val p = q.removeFirst()
        for (d in dirs) {
            val nx = p.x + d[0]
            val ny = p.y + d[1]
            if (nx < b.minX - 1 || ny < b.minY - 1 || nx > b.maxX || ny > b.maxY) continue
            if (blockedBetween(walls, p.x, p.y, nx, ny, b.minX, b.minY, b.maxX, b.maxY)) continue
            val k = (nx.toLong() shl 32) xor (ny.toLong() and 0xffffffffL)
            if (!seenOut.add(k)) continue
            q.addLast(GridPoint(nx, ny))
            if (nx in b.minX until b.maxX && ny in b.minY until b.maxY) {
                exterior[idx(nx, ny)] = true
            }
        }
    }

    val seen = BooleanArray(w * h)
    val rooms = mutableListOf<Room>()
    var id = idStart
    for (x in b.minX until b.maxX) {
        for (y in b.minY until b.maxY) {
            val idc = idx(x, y)
            if (exterior[idc] || seen[idc]) continue
            val cells = mutableListOf<GridPoint>()
            val rq = ArrayDeque<GridPoint>()
            seen[idc] = true
            rq.addLast(GridPoint(x, y))
            while (rq.isNotEmpty()) {
                val c = rq.removeFirst()
                cells.add(c)
                for (d in dirs) {
                    val nx = c.x + d[0]
                    val ny = c.y + d[1]
                    if (nx !in b.minX until b.maxX || ny !in b.minY until b.maxY) continue
                    val ni = idx(nx, ny)
                    if (seen[ni] || exterior[ni]) continue
                    if (blockedBetween(walls, c.x, c.y, nx, ny, b.minX, b.minY, b.maxX, b.maxY)) continue
                    seen[ni] = true
                    rq.addLast(GridPoint(nx, ny))
                }
            }
            var sx = 0.0
            var sy = 0.0
            for (c in cells) {
                sx += c.x + 0.5
                sy += c.y + 0.5
            }
            rooms.add(Room(id++, cells, cells.size, sx / cells.size, sy / cells.size))
        }
    }
    return rooms
}

fun computeRooms(walls: Walls): List<Room> {
    val rooms = mutableListOf<Room>()
    for (group in clusterKeyGroups(walls)) {
        val b = boundsOfKeys(walls, group) ?: continue
        if (b.maxX <= b.minX || b.maxY <= b.minY) continue
        rooms.addAll(roomsInRect(walls, b, rooms.size))
    }
    return rooms
}

fun roomAt(rooms: List<Room>, x: Double, y: Double): Room? {
    val cx = floor(x).toInt()
    val cy = floor(y).toInt()
    return rooms.firstOrNull { room -> room.cells.any { it.x == cx && it.y == cy } }
}

fun roomBoundaryKeys(walls: Walls, room: Room): List<String> {
    val seen = LinkedHashSet<String>()
    fun add(k: String) {
        if (walls.containsKey(k)) seen.add(k)
    }
    for (c in room.cells) {
        add(hKey(c.x, c.y))
        add(hKey(c.x, c.y + 1))
        add(vKey(c.x, c.y))
        add(vKey(c.x + 1, c.y))
    }
    return seen.toList()
}

fun projectKeysAt(walls: Walls, x: Double, y: Double): List<String>? {
    val groups = clusterKeyGroups(walls)
    val hit = hitSegment(walls, x, y, 1.4)
    if (hit != null) {
        val key = segKey(hit)
        return groups.firstOrNull { key in it }
    }
    val room = roomAt(computeRooms(walls), x, y) ?: return null
    val boundary = roomBoundaryKeys(walls, room)
    val seed = boundary.firstOrNull() ?: return null
    return groups.firstOrNull { seed in it } ?: boundary
}

fun shiftWalls(
    walls: Walls,
    keys: List<String>,
    dx: Int,
    dy: Int,
    copyKeys: List<String> = emptyList()
): Walls {
    if ((dx == 0 && dy == 0) || (keys.isEmpty() && copyKeys.isEmpty())) return walls
    val moving = keys.toHashSet()
    val next = LinkedHashMap<String, WallSegment>()
    for ((k, seg) in walls) {
        if (k !in moving) next[k] = seg
    }
    fun place(seg: WallSegment) {
        val x = seg.x + dx
        val y = seg.y + dy
        if (seg.axis == Axis.H) {
            if (x < WORLD_MIN || x >= WORLD_MAX || y < WORLD_MIN || y > WORLD_MAX) return
            val k = hKey(x, y)
            if (!next.containsKey(k)) next[k] = seg.copy(x = x, y = y)
        } else {
            if (x < WORLD_MIN || x > WORLD_MAX || y < WORLD_MIN || y >= WORLD_MAX) return
            val k = vKey(x, y)
            if (!next.containsKey(k)) next[k] = seg.copy(x = x, y = y)
        }
    }
    keys.forEach { walls[it]?.let(::place) }
    copyKeys.forEach { walls[it]?.let(::place) }
    return next
}

fun isInteriorCell(rooms: List<Room>, x: Int, y: Int): Boolean =
    rooms.any { r -> r.cells.any { it.x == x && it.y == y } }

fun swingDir(run: WallRun, rooms: List<Room>): Int {
    if (run.axis == Axis.H) {
        val mx = run.x + run.length / 2
        val north = isInteriorCell(rooms, mx, run.y - 1)
        val south = isInteriorCell(rooms, mx, run.y)
        return if (north && !south) -1 else 1
    }
    val my = run.y + run.length / 2
    val west = isInteriorCell(rooms, run.x - 1, my)
    val east = isInteriorCell(rooms, run.x, my)
    return if (west && !east) -1 else 1
}

fun runSwing(run: WallRun, rooms: List<Room>): Int =
    if (run.swing == 1 || run.swing == -1) run.swing else swingDir(run, rooms)

fun wallBounds(walls: Walls): Bounds? {
    if (walls.isEmpty()) return null
    var minX = Int.MAX_VALUE
    var minY = Int.MAX_VALUE
    var maxX = Int.MIN_VALUE
    var maxY = Int.MIN_VALUE
    for (s in walls.values) {
        if (s.axis == Axis.H) {
            minX = min(minX, s.x)
            maxX = max(maxX, s.x + 1)
            minY = min(minY, s.y)
            maxY = max(maxY, s.y)
        } else {
            minX = min(minX, s.x)
            maxX = max(maxX, s.x)
            minY = min(minY, s.y)
            maxY = max(maxY, s.y + 1)
        }
    }
    return Bounds(minX, minY, maxX, maxY)
}

fun planBounds(walls: Walls, rooms: List<Room>): Bounds? {
    if (rooms.isEmpty()) return wallBounds(walls)
    var minX = Int.MAX_VALUE
    var minY = Int.MAX_VALUE
    var maxX = Int.MIN_VALUE
    var maxY = Int.MIN_VALUE
    for (room in rooms) {
        for (c in room.cells) {
            if (c.x < minX) minX = c.x
            if (c.y < minY) minY = c.y
            if (c.x + 1 > maxX) maxX = c.x + 1
            if (c.y + 1 > maxY) maxY = c.y + 1
        }
    }
    return Bounds(minX, minY, maxX, maxY)
}

fun assignRoomLabels(rooms: List<Room>, labels: List<RoomLabel>): Map<Int, Int> {
    val out = HashMap<Int, Int>()
    val used = HashSet<Int>()
    val homeless = mutableListOf<Int>()
    labels.forEachIndexed { index, label ->
        val room = roomAt(rooms, label.cx, label.cy)
        if (room == null) {
            homeless.add(index)
        } else {
            val prev = out[room.id]
            val d = hypot(label.cx - room.cx, label.cy - room.cy)
            if (prev == null || d < hypot(labels[prev].cx - room.cx, labels[prev].cy - room.cy)) {
                out[room.id] = index
            }
        }
    }
    used.addAll(out.values)
    for (room in rooms) {
        if (out.containsKey(room.id)) continue
        var best = -1
        var bestD = 8.0
        for (index in homeless) {
            if (index in used) continue
            val d = hypot(labels[index].cx - room.cx, labels[index].cy - room.cy)
            if (d < bestD) {
                bestD = d
                best = index
            }
        }
        if (best >= 0) {
            out[room.id] = best
            used.add(best)
        }
    }
    return out
}

fun renameRoomLabel(
    labels: List<RoomLabel>,
    rooms: List<Room>,
    roomId: Int,
    name: String
): List<RoomLabel> {
    val clean = name.replace(Regex("\\s+"), " ").trim().take(ROOM_NAME_MAX)
    val room = rooms.firstOrNull { it.id == roomId } ?: return labels
    val index = assignRoomLabels(rooms, labels)[roomId]
    if (index == null) {
        return if (clean.isNotEmpty()) labels + RoomLabel(clean, room.cx, room.cy) else labels
    }
    if (clean.isEmpty()) return labels.filterIndexed { i, _ -> i != index }
    return labels.mapIndexed { i, l -> if (i == index) l.copy(name = clean) else l }
}

fun wallRoles(walls: Walls, rooms: List<Room>): Map<String, WallRole> {
    val inside = HashSet<Long>()
    for (r in rooms) {
        for (c in r.cells) inside.add((c.x.toLong() shl 32) xor (c.y.toLong() and 0xffffffffL))
    }
    fun has(x: Int, y: Int) = inside.contains((x.toLong() shl 32) xor (y.toLong() and 0xffffffffL))
    return walls.mapValues { (_, s) ->
        val a = if (s.axis == Axis.H) has(s.x, s.y - 1) else has(s.x - 1, s.y)
        val b = has(s.x, s.y)
        val hits = (if (a) 1 else 0) + (if (b) 1 else 0)
        when (hits) {
            2 -> WallRole.INTERIOR
            1 -> WallRole.EXTERIOR
            else -> WallRole.OPEN
        }
    }
}

fun roomSpan(room: Room): Triple<Int, Int, Boolean> {
    val minX = room.cells.minOf { it.x }
    val minY = room.cells.minOf { it.y }
    val maxX = room.cells.maxOf { it.x + 1 }
    val maxY = room.cells.maxOf { it.y + 1 }
    val w = maxX - minX
    val d = maxY - minY
    return Triple(w, d, w * d == room.area)
}

fun houseStats(walls: Walls, rooms: List<Room>): HouseStats {
    val runs = mergeRuns(walls)
    return HouseStats(
        wallFt = walls.size,
        doors = runs.count { it.opening == Opening.DOOR },
        windows = runs.count { it.opening == Opening.WINDOW },
        rooms = rooms.size,
        area = rooms.sumOf { it.area }
    )
}

fun structuralSchedule(
    walls: Walls,
    rooms: List<Room>,
    labels: List<RoomLabel>
): Schedule? {
    val bounds = planBounds(walls, rooms) ?: return null
    val roles = wallRoles(walls, rooms)
    val owner = assignRoomLabels(rooms, labels)
    var exteriorFt = 0
    var interiorFt = 0
    var openFt = 0
    for (role in roles.values) {
        when (role) {
            WallRole.EXTERIOR -> exteriorFt++
            WallRole.INTERIOR -> interiorFt++
            WallRole.OPEN -> openFt++
        }
    }
    val stats = houseStats(walls, rooms)
    val rows = rooms.filter { it.area >= 6 }.map { r ->
        val (w, d, rect) = roomSpan(r)
        val name = owner[r.id]?.let { labels[it].name }
        RoomSpan(r.id, name, r.area, w, d, rect)
    }.sortedByDescending { it.area }

    return Schedule(
        width = bounds.maxX - bounds.minX,
        depth = bounds.maxY - bounds.minY,
        area = stats.area,
        ceiling = WALL_H,
        exteriorFt = exteriorFt,
        interiorFt = interiorFt,
        openFt = openFt,
        doors = stats.doors,
        windows = stats.windows,
        rooms = rows
    )
}

fun takeoffQuantities(walls: Walls): TakeoffQuantities {
    val rooms = computeRooms(walls)
    val roles = wallRoles(walls, rooms)
    var extLf = 0
    var intLf = 0
    var extDoors = 0
    var intDoors = 0
    var windows = 0
    for (run in mergeRuns(walls) { k, o -> roles[k] == roles[o] }) {
        val ext = roles[segKey(run.axis, run.x, run.y)] == WallRole.EXTERIOR
        if (ext) extLf += run.length else intLf += run.length
        when (run.opening) {
            Opening.DOOR -> if (ext) extDoors++ else intDoors++
            Opening.WINDOW -> windows++
            Opening.NONE -> {}
        }
    }
    return TakeoffQuantities(
        exteriorWallLf = extLf,
        interiorWallLf = intLf,
        floorSf = rooms.sumOf { it.area },
        exteriorDoors = extDoors,
        interiorDoors = intDoors,
        windows = windows
    )
}

fun trimFromFreeEnd(walls: Walls, start: GridPoint, target: GridPoint): List<String>? {
    fun deg(x: Int, y: Int): IntArray {
        val l = if (walls.containsKey(hKey(x - 1, y))) 1 else 0
        val r = if (walls.containsKey(hKey(x, y))) 1 else 0
        val u = if (walls.containsKey(vKey(x, y - 1))) 1 else 0
        val d = if (walls.containsKey(vKey(x, y))) 1 else 0
        return intArrayOf(l, r, u, d, l + r + u + d)
    }
    val d = deg(start.x, start.y)
    if (d[4] != 1) return null
    val dx = when {
        d[0] == 1 -> -1
        d[1] == 1 -> 1
        else -> 0
    }
    val dy = when {
        d[2] == 1 -> -1
        d[3] == 1 -> 1
        else -> 0
    }
    val along = if (dx != 0) (target.x - start.x) * dx else (target.y - start.y) * dy
    val off = if (dx != 0) target.y - start.y else target.x - start.x
    if (off != 0 || along <= 0) return null
    val keys = mutableListOf<String>()
    var x = start.x
    var y = start.y
    for (step in 0 until along) {
        val key = when {
            dx == 1 -> hKey(x, y)
            dx == -1 -> hKey(x - 1, y)
            dy == 1 -> vKey(x, y)
            else -> vKey(x, y - 1)
        }
        if (!walls.containsKey(key)) break
        keys.add(key)
        x += dx
        y += dy
        val nxt = deg(x, y)
        val straight = nxt[4] == 2 && ((nxt[0] == 1 && nxt[1] == 1) || (nxt[2] == 1 && nxt[3] == 1))
        if (!straight) break
    }
    return keys.takeIf { it.isNotEmpty() }
}

fun collidesWall(walls: Walls, px: Double, pz: Double, radius: Double): Boolean {
    val r = radius + WALL_T / 2.0
    val r2 = r * r
    for (s in walls.values) {
        if (s.opening == Opening.DOOR) continue
        val dx: Double
        val dz: Double
        if (s.axis == Axis.H) {
            val qx = px.coerceIn(s.x.toDouble(), (s.x + 1).toDouble())
            dx = px - qx
            dz = pz - s.y
        } else {
            val qz = pz.coerceIn(s.y.toDouble(), (s.y + 1).toDouble())
            dx = px - s.x
            dz = pz - qz
        }
        if (dx * dx + dz * dz < r2) return true
    }
    return false
}

fun spawnPoint(rooms: List<Room>, walls: Walls): Pair<Double, Double> {
    if (rooms.isEmpty()) {
        val b = wallBounds(walls) ?: return 0.0 to 0.0
        return ((b.minX + b.maxX) / 2.0) to ((b.minY + b.maxY) / 2.0)
    }
    val largest = rooms.maxBy { it.area }
    return largest.cx to largest.cy
}

fun checkPlan(walls: Walls, labels: List<RoomLabel>): List<PlanNote> {
    if (walls.isEmpty()) return listOf(PlanNote(true, "Nothing is drawn yet."))
    val notes = mutableListOf<PlanNote>()
    val rooms = computeRooms(walls)
    val roles = wallRoles(walls, rooms)
    val runs = mergeRuns(walls)
    val doors = runs.filter { it.opening == Opening.DOOR }
    val windows = runs.filter { it.opening == Opening.WINDOW }

    fun runHasRole(run: WallRun, role: WallRole): Boolean = (0 until run.length).any { i ->
        val k = if (run.axis == Axis.H) hKey(run.x + i, run.y) else vKey(run.x, run.y + i)
        roles[k] == role
    }
    fun nameFor(room: Room): String {
        val owner = assignRoomLabels(rooms, labels)[room.id]
        return owner?.let { labels[it].name } ?: "An unnamed room"
    }

    if (rooms.isEmpty()) notes.add(PlanNote(true, "Walls do not close a room yet."))
    if (doors.isEmpty()) {
        notes.add(PlanNote(true, "There is no door. Add one so the plan can be entered."))
    } else if (doors.none { runHasRole(it, WallRole.EXTERIOR) }) {
        notes.add(PlanNote(true, "There is no door on an exterior wall."))
    }
    if (windows.any { runHasRole(it, WallRole.INTERIOR) }) {
        notes.add(PlanNote(true, "A window sits on an interior wall. Windows belong on the outside."))
    }
    for (r in rooms) {
        if (notes.size >= 6) break
        val (w, d, _) = roomSpan(r)
        val narrow = min(w, d)
        if (narrow < 5 && r.area >= 12) {
            notes.add(PlanNote(true, "${nameFor(r)} is only $narrow ft across."))
        }
    }
    for (r in rooms) {
        if (notes.size >= 6) break
        if (r.area < 90) continue
        val hasWin = roomBoundaryKeys(walls, r).any { k ->
            walls[k]?.opening == Opening.WINDOW && roles[k] == WallRole.EXTERIOR
        }
        if (!hasWin) {
            notes.add(PlanNote(true, "${nameFor(r)} is ${r.area} sq ft with no exterior window."))
        }
    }
    if (notes.isEmpty()) {
        notes.add(
            PlanNote(
                false,
                "Plan check passed: exterior entry present, rooms well-proportioned, and large rooms have daylight."
            )
        )
    }
    return notes.take(6)
}

// --- Starter templates ---

val STARTER_LABELS = listOf(
    RoomLabel("Living", 15.0, 15.0),
    RoomLabel("Kitchen", 26.0, 15.0),
    RoomLabel("Bedroom", 13.0, 23.0),
    RoomLabel("Bath", 21.0, 23.0),
    RoomLabel("Hall", 28.0, 23.0)
)

val CABIN_LABELS = listOf(
    RoomLabel("Living", 16.0, 19.0),
    RoomLabel("Sleeping", 25.0, 16.0)
)

fun makeStarterWalls(): Walls {
    val w = LinkedHashMap<String, WallSegment>()
    fun setH(x: Int, y: Int, o: Opening = Opening.NONE) { w[hKey(x, y)] = WallSegment(Axis.H, x, y, o) }
    fun setV(x: Int, y: Int, o: Opening = Opening.NONE) { w[vKey(x, y)] = WallSegment(Axis.V, x, y, o) }
    fun spanH(x: Int, y: Int, len: Int, o: Opening) { repeat(len) { setH(x + it, y, o) } }
    fun spanV(x: Int, y: Int, len: Int, o: Opening) { repeat(len) { setV(x, y + it, o) } }

    val x = 8
    val y = 10
    val width = 24
    val depth = 16
    for (i in 0 until width) { setH(x + i, y); setH(x + i, y + depth) }
    for (j in 0 until depth) { setV(x, y + j); setV(x + width, y + j) }
    for (j in 0 until 10) setV(x + 14, y + j)
    for (i in 0 until width) setH(x + i, y + 10)
    for (j in 0 until 6) setV(x + 10, y + 10 + j)
    for (j in 0 until 6) setV(x + 16, y + 10 + j)

    spanH(x + 4, y, 3, Opening.DOOR)
    spanV(x + 14, y + 4, 3, Opening.DOOR)
    spanH(x + 3, y + 10, 3, Opening.DOOR)
    spanH(x + 18, y + 10, 3, Opening.DOOR)
    spanV(x + 16, y + 12, 3, Opening.DOOR)
    spanH(x + 19, y + depth, 3, Opening.DOOR)

    spanV(x, y + 3, 3, Opening.WINDOW)
    spanH(x + 9, y, 3, Opening.WINDOW)
    spanH(x + 16, y, 3, Opening.WINDOW)
    spanV(x + width, y + 3, 3, Opening.WINDOW)
    spanV(x, y + 12, 3, Opening.WINDOW)
    spanH(x + 3, y + depth, 3, Opening.WINDOW)
    spanH(x + 11, y + depth, 3, Opening.WINDOW)
    spanV(x + width, y + 12, 3, Opening.WINDOW)
    return w
}

fun makeCabinWalls(): Walls {
    val w = LinkedHashMap<String, WallSegment>()
    fun setH(x: Int, y: Int, o: Opening = Opening.NONE) { w[hKey(x, y)] = WallSegment(Axis.H, x, y, o) }
    fun setV(x: Int, y: Int, o: Opening = Opening.NONE) { w[vKey(x, y)] = WallSegment(Axis.V, x, y, o) }
    fun spanH(x: Int, y: Int, len: Int, o: Opening) { repeat(len) { setH(x + it, y, o) } }
    fun spanV(x: Int, y: Int, len: Int, o: Opening) { repeat(len) { setV(x, y + it, o) } }

    val x = 10
    val y = 12
    for (i in 0 until 18) { setH(x + i, y); setH(x + i, y + 14) }
    for (j in 0 until 14) { setV(x, y + j); setV(x + 18, y + j) }
    for (j in 0 until 8) setV(x + 12, y + j)

    spanH(x + 3, y, 3, Opening.DOOR)
    spanV(x + 12, y + 3, 3, Opening.DOOR)
    spanV(x, y + 4, 3, Opening.WINDOW)
    spanH(x + 6, y, 3, Opening.WINDOW)
    spanV(x + 18, y + 4, 3, Opening.WINDOW)
    spanH(x + 4, y + 14, 3, Opening.WINDOW)
    spanH(x + 13, y + 14, 3, Opening.WINDOW)
    return w
}
