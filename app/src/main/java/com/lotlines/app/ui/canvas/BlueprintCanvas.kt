package com.lotlines.app.ui.canvas

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FitScreen
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.lotlines.app.R
import com.lotlines.app.model.Axis
import com.lotlines.app.model.GridPoint
import com.lotlines.app.model.Opening
import com.lotlines.app.model.PanMode
import com.lotlines.app.model.Room
import com.lotlines.app.model.RoomLabel
import com.lotlines.app.model.Tool
import com.lotlines.app.model.WallRole
import com.lotlines.app.model.WallRun
import com.lotlines.app.model.Walls
import com.lotlines.app.model.assignRoomLabels
import com.lotlines.app.model.computeRooms
import com.lotlines.app.model.doorRunKeys
import com.lotlines.app.model.elbowPath
import com.lotlines.app.model.eraseRegion
import com.lotlines.app.model.eraseTrail
import com.lotlines.app.model.feetLabel
import com.lotlines.app.model.hitSegment
import com.lotlines.app.model.magnetVertex
import com.lotlines.app.model.mergeRuns
import com.lotlines.app.model.planBounds
import com.lotlines.app.model.projectKeysAt
import com.lotlines.app.model.roomAt
import com.lotlines.app.model.roomBoundaryKeys
import com.lotlines.app.model.roomSpan
import com.lotlines.app.model.runSwing
import com.lotlines.app.model.segKey
import com.lotlines.app.model.snapVertex
import com.lotlines.app.model.tapeReadout
import com.lotlines.app.model.trimFromFreeEnd
import com.lotlines.app.model.wallRoles
import com.lotlines.app.ui.theme.LotLinesPalette
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private const val MIN_SCALE = 5f
private const val MAX_SCALE = 110f

private sealed interface ActiveDrag {
    data class Draw(
        val start: GridPoint,
        val points: List<GridPoint>,
        val axis: Axis?,
        val trimKeys: List<String>? = null
    ) : ActiveDrag

    data class Erase(val points: List<GridPoint>) : ActiveDrag
    data class Tape(val start: GridPoint, val end: GridPoint) : ActiveDrag
    data class Move(
        val keys: List<String>,
        val labelIndices: List<Int>,
        val originWorld: Offset,
        val dx: Int = 0,
        val dy: Int = 0
    ) : ActiveDrag
}

@Composable
fun BlueprintCanvas(
    walls: Walls,
    roomLabels: List<RoomLabel>,
    tool: Tool,
    panMode: PanMode,
    fitNonce: Int,
    hintsOff: Boolean,
    canUndo: Boolean,
    canRedo: Boolean,
    onSetPanMode: (PanMode) -> Unit,
    onPaintPath: (List<GridPoint>) -> Unit,
    onTrimWall: (List<String>) -> Unit,
    onErasePath: (List<GridPoint>) -> Unit,
    onPlaceOpening: (Axis, Int, Int, Opening) -> Unit,
    onFlipDoor: (List<String>) -> Unit,
    onMoveParts: (List<String>, List<Int>, Int, Int) -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onDismissHints: () -> Unit,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    var viewSize by remember { mutableStateOf(IntSize.Zero) }
    var panX by remember { mutableFloatStateOf(20f) }
    var panY by remember { mutableFloatStateOf(18f) }
    var scale by remember { mutableFloatStateOf(24f) }
    var activeDrag by remember { mutableStateOf<ActiveDrag?>(null) }

    val rooms = remember(walls) { computeRooms(walls) }
    val roles = remember(walls, rooms) { wallRoles(walls, rooms) }
    val runs = remember(walls, roles) { mergeRuns(walls) { k, o -> roles[k] == roles[o] } }
    val labelOwner = remember(rooms, roomLabels) { assignRoomLabels(rooms, roomLabels) }

    fun fitToHouse() {
        if (viewSize.width <= 0 || viewSize.height <= 0) return
        val bounds = planBounds(walls, rooms)
        if (bounds == null) {
            panX = 20f
            panY = 18f
            scale = (min(viewSize.width, viewSize.height) / 36f).coerceIn(MIN_SCALE, MAX_SCALE)
            return
        }
        val pad = with(density) { 72.dp.toPx() }
        val spanW = max(bounds.maxX - bounds.minX, 10).toFloat()
        val spanH = max(bounds.maxY - bounds.minY, 10).toFloat()
        val usableW = max(viewSize.width - pad * 2f, 120f)
        val usableH = max(viewSize.height - pad * 2f, 120f)
        panX = (bounds.minX + bounds.maxX) / 2f
        panY = (bounds.minY + bounds.maxY) / 2f
        scale = min(usableW / spanW, usableH / spanH).coerceIn(MIN_SCALE, MAX_SCALE)
    }

    LaunchedEffect(fitNonce, viewSize.width > 0 && viewSize.height > 0) {
        if (viewSize.width > 0 && viewSize.height > 0) {
            fitToHouse()
        }
    }

    val latestWalls by rememberUpdatedState(walls)
    val latestRooms by rememberUpdatedState(rooms)
    val latestLabels by rememberUpdatedState(roomLabels)
    val latestTool by rememberUpdatedState(tool)
    val latestPanMode by rememberUpdatedState(panMode)

    fun screenToWorld(pos: Offset): Offset {
        val wx = panX + (pos.x - viewSize.width / 2f) / scale
        val wy = panY + (pos.y - viewSize.height / 2f) / scale
        return Offset(wx, wy)
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(LotLinesPalette.Paper)
            .onSizeChanged { viewSize = it }
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .testTag("blueprint_canvas")
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val firstDown = awaitFirstDown(requireUnconsumed = false)
                        val startPos = firstDown.position
                        val startWorld = screenToWorld(startPos)
                        var isMultiTouch = false
                        var prevPinchDist = 0f
                        var prevPinchMid = Offset.Zero
                        var prevSinglePos = startPos

                        val curTool = latestTool
                        val curPanMode = latestPanMode
                        val curWalls = latestWalls
                        val curRooms = latestRooms
                        val curLabels = latestLabels
                        var dragState: ActiveDrag? = null
                        var moved = false

                        // Initialize single-finger tool action
                        when (curTool) {
                            Tool.WALL -> {
                                val mag = magnetVertex(startWorld.x.toDouble(), startWorld.y.toDouble(), curWalls, 1.8)
                                val sp = GridPoint(mag.x, mag.y)
                                dragState = ActiveDrag.Draw(sp, listOf(sp), null)
                            }
                            Tool.ERASE -> {
                                val mag = magnetVertex(startWorld.x.toDouble(), startWorld.y.toDouble(), curWalls, 1.3)
                                dragState = ActiveDrag.Erase(listOf(GridPoint(mag.x, mag.y)))
                            }
                            Tool.PAN -> {
                                when (curPanMode) {
                                    PanMode.TAPE -> {
                                        val sp = snapVertex(startWorld.x.toDouble(), startWorld.y.toDouble())
                                        dragState = ActiveDrag.Tape(sp, sp)
                                    }
                                    PanMode.ROOM -> {
                                        val room = roomAt(curRooms, startWorld.x.toDouble(), startWorld.y.toDouble())
                                        if (room != null) {
                                            val keys = roomBoundaryKeys(curWalls, room)
                                            val lblIdx = assignRoomLabels(curRooms, curLabels)[room.id]?.let { listOf(it) } ?: emptyList()
                                            dragState = ActiveDrag.Move(keys, lblIdx, startWorld)
                                        }
                                    }
                                    PanMode.PLAN -> {
                                        val keys = projectKeysAt(curWalls, startWorld.x.toDouble(), startWorld.y.toDouble())
                                        if (keys != null) {
                                            val allLbls = curLabels.indices.toList()
                                            dragState = ActiveDrag.Move(keys, allLbls, startWorld)
                                        }
                                    }
                                    PanMode.VIEW -> {}
                                }
                            }
                            Tool.DOOR, Tool.WINDOW -> {}
                        }
                        activeDrag = dragState

                        while (true) {
                            val event = awaitPointerEvent()
                            val pressed = event.changes.filter { it.pressed }
                            if (pressed.isEmpty()) break

                            if (pressed.size >= 2) {
                                // Two-finger pinch-to-zoom & pan always overrides tool drawing
                                isMultiTouch = true
                                dragState = null
                                activeDrag = null
                                val p0 = pressed[0].position
                                val p1 = pressed[1].position
                                val mid = Offset((p0.x + p1.x) / 2f, (p0.y + p1.y) / 2f)
                                val dist = hypot(p1.x - p0.x, p1.y - p0.y).coerceAtLeast(1f)
                                if (prevPinchDist > 0f) {
                                    val factor = dist / prevPinchDist
                                    val worldAtMid = screenToWorld(prevPinchMid)
                                    val newScale = (scale * factor).coerceIn(MIN_SCALE, MAX_SCALE)
                                    scale = newScale
                                    panX = worldAtMid.x - (mid.x - viewSize.width / 2f) / newScale
                                    panY = worldAtMid.y - (mid.y - viewSize.height / 2f) / newScale
                                }
                                prevPinchDist = dist
                                prevPinchMid = mid
                                pressed.forEach { it.consume() }
                                continue
                            }

                            if (isMultiTouch) {
                                prevPinchDist = 0f
                                continue
                            }

                            val change = pressed.first()
                            val pos = change.position
                            if (hypot(pos.x - startPos.x, pos.y - startPos.y) > 8f) moved = true
                            val wPos = screenToWorld(pos)
                            val slop = max(0, (20f / max(scale, 1f)).toInt())

                            when (val d = dragState) {
                                is ActiveDrag.Draw -> {
                                    val mag = magnetVertex(wPos.x.toDouble(), wPos.y.toDouble(), curWalls, 1.6, d.start)
                                    val target = GridPoint(mag.x, mag.y)
                                    val trim = trimFromFreeEnd(curWalls, d.start, target)
                                    dragState = if (trim != null) {
                                        d.copy(points = listOf(d.start, target), trimKeys = trim)
                                    } else {
                                        val el = elbowPath(d.start, target, d.axis, slop)
                                        d.copy(points = el.points, axis = el.axis, trimKeys = null)
                                    }
                                    activeDrag = dragState
                                    change.consume()
                                }
                                is ActiveDrag.Erase -> {
                                    val target = snapVertex(wPos.x.toDouble(), wPos.y.toDouble())
                                    dragState = ActiveDrag.Erase(eraseTrail(d.points, target, slop))
                                    activeDrag = dragState
                                    change.consume()
                                }
                                is ActiveDrag.Tape -> {
                                    val target = snapVertex(wPos.x.toDouble(), wPos.y.toDouble())
                                    dragState = d.copy(end = target)
                                    activeDrag = dragState
                                    change.consume()
                                }
                                is ActiveDrag.Move -> {
                                    val dx = (wPos.x - d.originWorld.x).roundToInt()
                                    val dy = (wPos.y - d.originWorld.y).roundToInt()
                                    dragState = d.copy(dx = dx, dy = dy)
                                    activeDrag = dragState
                                    change.consume()
                                }
                                null -> {
                                    if (curTool == Tool.PAN && curPanMode == PanMode.VIEW) {
                                        val delta = pos - prevSinglePos
                                        panX -= delta.x / scale
                                        panY -= delta.y / scale
                                        change.consume()
                                    }
                                }
                            }
                            prevSinglePos = pos
                        }

                        // Gesture ended: commit action
                        if (!isMultiTouch) {
                            when (val d = dragState) {
                                is ActiveDrag.Draw -> {
                                    if (d.trimKeys != null && d.trimKeys.isNotEmpty()) {
                                        onTrimWall(d.trimKeys)
                                    } else if (d.points.size >= 2) {
                                        onPaintPath(d.points)
                                    }
                                }
                                is ActiveDrag.Erase -> {
                                    if (d.points.size >= 2) {
                                        onErasePath(d.points)
                                    } else {
                                        val hit = hitSegment(curWalls, startWorld.x.toDouble(), startWorld.y.toDouble(), 1.1)
                                        if (hit != null) onTrimWall(listOf(segKey(hit)))
                                    }
                                }
                                is ActiveDrag.Move -> {
                                    if (d.dx != 0 || d.dy != 0) {
                                        onMoveParts(d.keys, d.labelIndices, d.dx, d.dy)
                                    }
                                }
                                is ActiveDrag.Tape -> {}
                                null -> {
                                    if (!moved && (curTool == Tool.DOOR || curTool == Tool.WINDOW)) {
                                        val hit = hitSegment(curWalls, startWorld.x.toDouble(), startWorld.y.toDouble(), 1.5)
                                        if (hit != null) {
                                            if (curTool == Tool.DOOR && hit.opening == Opening.DOOR) {
                                                val dk = doorRunKeys(curWalls, hit.axis, hit.x, hit.y)
                                                if (dk != null) onFlipDoor(dk)
                                            } else {
                                                val opening = if (curTool == Tool.DOOR) Opening.DOOR else Opening.WINDOW
                                                onPlaceOpening(hit.axis, hit.x, hit.y, opening)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        activeDrag = null
                    }
                }
        ) {
            drawBlueprintScene(
                panX = panX,
                panY = panY,
                scale = scale,
                walls = walls,
                rooms = rooms,
                roles = roles,
                runs = runs,
                roomLabels = roomLabels,
                labelOwner = labelOwner,
                activeDrag = activeDrag
            )
        }

        // Bottom-left Undo/Redo + Zoom controls
        Row(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(start = 12.dp, bottom = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.Bottom
        ) {
            Surface(
                color = LotLinesPalette.Surface.copy(alpha = 0.92f),
                shape = RoundedCornerShape(10.dp),
                shadowElevation = 4.dp,
                modifier = Modifier.border(1.dp, LotLinesPalette.Border, RoundedCornerShape(10.dp))
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = onUndo,
                        enabled = canUndo,
                        modifier = Modifier.size(44.dp).testTag("canvas_undo_button")
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.Undo,
                            contentDescription = stringResource(R.string.action_undo),
                            tint = if (canUndo) LotLinesPalette.Fg else LotLinesPalette.Faint,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    IconButton(
                        onClick = onRedo,
                        enabled = canRedo,
                        modifier = Modifier.size(44.dp).testTag("canvas_redo_button")
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.Redo,
                            contentDescription = stringResource(R.string.action_redo),
                            tint = if (canRedo) LotLinesPalette.Fg else LotLinesPalette.Faint,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }

        // Bottom-right Zoom In / Out / Fit buttons
        Surface(
            color = LotLinesPalette.Surface.copy(alpha = 0.92f),
            shape = RoundedCornerShape(10.dp),
            shadowElevation = 4.dp,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 12.dp, bottom = 12.dp)
                .border(1.dp, LotLinesPalette.Border, RoundedCornerShape(10.dp))
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                IconButton(
                    onClick = { scale = (scale * 1.25f).coerceIn(MIN_SCALE, MAX_SCALE) },
                    modifier = Modifier.size(44.dp).testTag("zoom_in_button")
                ) {
                    Icon(Icons.Default.Add, contentDescription = stringResource(R.string.action_zoom_in), tint = LotLinesPalette.Fg, modifier = Modifier.size(20.dp))
                }
                IconButton(
                    onClick = { scale = (scale / 1.25f).coerceIn(MIN_SCALE, MAX_SCALE) },
                    modifier = Modifier.size(44.dp).testTag("zoom_out_button")
                ) {
                    Icon(Icons.Default.Remove, contentDescription = stringResource(R.string.action_zoom_out), tint = LotLinesPalette.Fg, modifier = Modifier.size(20.dp))
                }
                IconButton(
                    onClick = { fitToHouse() },
                    modifier = Modifier.size(44.dp).testTag("zoom_fit_button")
                ) {
                    Icon(Icons.Default.FitScreen, contentDescription = stringResource(R.string.action_fit), tint = LotLinesPalette.Fg, modifier = Modifier.size(20.dp))
                }
            }
        }

        // Bottom-center Pan sub-mode switch (Pan / Room / Plan / Tape) when Pan tool is active
        if (tool == Tool.PAN) {
            Surface(
                color = LotLinesPalette.Surface.copy(alpha = 0.94f),
                shape = RoundedCornerShape(10.dp),
                shadowElevation = 6.dp,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 14.dp)
                    .border(1.dp, LotLinesPalette.Border, RoundedCornerShape(10.dp))
            ) {
                Row(
                    modifier = Modifier.padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    listOf(
                        PanMode.VIEW to R.string.pan_mode_view,
                        PanMode.ROOM to R.string.pan_mode_room,
                        PanMode.PLAN to R.string.pan_mode_plan,
                        PanMode.TAPE to R.string.pan_mode_tape
                    ).forEach { (mode, resId) ->
                        val active = panMode == mode
                        Surface(
                            onClick = { onSetPanMode(mode) },
                            color = if (active) LotLinesPalette.Accent else Color.Transparent,
                            shape = RoundedCornerShape(7.dp),
                            modifier = Modifier.testTag("pan_mode_${mode.name.lowercase()}")
                        ) {
                            Text(
                                text = stringResource(resId),
                                style = MaterialTheme.typography.labelLarge,
                                color = if (active) LotLinesPalette.AccentFg else LotLinesPalette.Muted,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                            )
                        }
                    }
                }
            }
        } else if (!hintsOff) {
            // Dismissible contextual drafting tip pill
            val tipText = when (tool) {
                Tool.WALL -> stringResource(R.string.hint_wall)
                Tool.DOOR -> stringResource(R.string.hint_door)
                Tool.WINDOW -> stringResource(R.string.hint_window)
                Tool.ERASE -> stringResource(R.string.hint_erase)
                Tool.PAN -> stringResource(R.string.hint_pan)
            }
            Surface(
                color = LotLinesPalette.Surface.copy(alpha = 0.90f),
                shape = RoundedCornerShape(10.dp),
                shadowElevation = 4.dp,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 68.dp, vertical = 14.dp)
                    .widthIn(max = 340.dp)
                    .border(1.dp, LotLinesPalette.Border, RoundedCornerShape(10.dp))
            ) {
                Row(
                    modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = tipText,
                        style = MaterialTheme.typography.bodySmall,
                        color = LotLinesPalette.Fg,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(
                        onClick = onDismissHints,
                        modifier = Modifier.size(32.dp).testTag("dismiss_tip_button")
                    ) {
                        Icon(
                            Icons.Default.Close,
                            contentDescription = stringResource(R.string.action_close),
                            tint = LotLinesPalette.Muted,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        }
    }
}

private fun DrawScope.drawBlueprintScene(
    panX: Float,
    panY: Float,
    scale: Float,
    walls: Walls,
    rooms: List<Room>,
    roles: Map<String, WallRole>,
    runs: List<WallRun>,
    roomLabels: List<RoomLabel>,
    labelOwner: Map<Int, Int>,
    activeDrag: ActiveDrag?
) {
    val ox = size.width / 2f - panX * scale
    val oy = size.height / 2f - panY * scale
    fun sx(x: Float) = ox + x * scale
    fun sy(y: Float) = oy + y * scale

    // 1. Adaptive Grid
    val step = listOf(1, 2, 4, 8, 16, 32).firstOrNull { it * scale >= 14f } ?: 32
    val major = step * 4
    val xMin = (-ox / scale).toInt() - step
    val xMax = ((size.width - ox) / scale).toInt() + step
    val yMin = (-oy / scale).toInt() - step
    val yMax = ((size.height - oy) / scale).toInt() + step

    val startX = ceil(xMin.toDouble() / step).toInt() * step
    for (x in startX..xMax step step) {
        val px = sx(x.toFloat())
        val isMaj = x % major == 0
        drawLine(
            color = if (isMaj) LotLinesPalette.GridMajor else LotLinesPalette.Grid,
            start = Offset(px, 0f),
            end = Offset(px, size.height),
            strokeWidth = if (isMaj) 1.5f else 1f
        )
    }
    val startY = ceil(yMin.toDouble() / step).toInt() * step
    for (y in startY..yMax step step) {
        val py = sy(y.toFloat())
        val isMaj = y % major == 0
        drawLine(
            color = if (isMaj) LotLinesPalette.GridMajor else LotLinesPalette.Grid,
            start = Offset(0f, py),
            end = Offset(size.width, py),
            strokeWidth = if (isMaj) 1.5f else 1f
        )
    }

    // 2. Room fills
    for (room in rooms) {
        for (c in room.cells) {
            drawRect(
                color = LotLinesPalette.RoomFill,
                topLeft = Offset(sx(c.x.toFloat()), sy(c.y.toFloat())),
                size = Size(scale + 0.5f, scale + 0.5f)
            )
        }
    }

    // 3. Walls, Windows, Doors
    val extThick = (scale * (6.5f / 12f)).coerceIn(5f, 26f)
    val intThick = (extThick * (3.5f / 6.5f)).coerceAtLeast(3.5f)

    for (run in runs) {
        val role = roles[segKey(run.axis, run.x, run.y)] ?: WallRole.EXTERIOR
        val thick = if (role == WallRole.INTERIOR) intThick else extThick
        val half = thick / 2f

        when (run.opening) {
            Opening.NONE -> {
                val color = if (role == WallRole.INTERIOR) LotLinesPalette.WallInterior else LotLinesPalette.Wall
                if (run.axis == Axis.H) {
                    val x0 = sx(run.x.toFloat()) - half
                    val x1 = sx((run.x + run.length).toFloat()) + half
                    drawRect(color, Offset(x0, sy(run.y.toFloat()) - half), Size(x1 - x0, thick))
                } else {
                    val y0 = sy(run.y.toFloat()) - half
                    val y1 = sy((run.y + run.length).toFloat()) + half
                    drawRect(color, Offset(sx(run.x.toFloat()) - half, y0), Size(thick, y1 - y0))
                }
            }
            Opening.WINDOW -> {
                val x0 = sx(run.x.toFloat())
                val y0 = sy(run.y.toFloat())
                val x1 = if (run.axis == Axis.H) sx((run.x + run.length).toFloat()) else x0
                val y1 = if (run.axis == Axis.V) sy((run.y + run.length).toFloat()) else y0
                if (run.axis == Axis.H) {
                    drawRect(Color(0xFFE3EEF2), Offset(x0, y0 - half), Size(x1 - x0, thick))
                    drawRect(LotLinesPalette.Window, Offset(x0, y0 - half), Size(x1 - x0, thick), style = Stroke(2f))
                } else {
                    drawRect(Color(0xFFE3EEF2), Offset(x0 - half, y0), Size(thick, y1 - y0))
                    drawRect(LotLinesPalette.Window, Offset(x0 - half, y0), Size(thick, y1 - y0), style = Stroke(2f))
                }
                drawLine(LotLinesPalette.Window, Offset(x0, y0), Offset(x1, y1), strokeWidth = 2.5f)
            }
            Opening.DOOR -> {
                val dir = runSwing(run, rooms)
                val hx = sx(run.x.toFloat())
                val hy = sy(run.y.toFloat())
                val rPx = run.length * scale
                val leafEnd = if (run.axis == Axis.H) Offset(hx, hy + dir * rPx) else Offset(hx + dir * rPx, hy)
                drawLine(LotLinesPalette.Door, Offset(hx, hy), leafEnd, strokeWidth = 4f, cap = StrokeCap.Round)
                val startAngle = if (run.axis == Axis.H) 0f else 90f
                val sweepAngle = if (run.axis == Axis.H) dir * 90f else if (dir > 0) -90f else 90f
                drawArc(
                    color = LotLinesPalette.Door.copy(alpha = 0.72f),
                    startAngle = startAngle,
                    sweepAngle = sweepAngle,
                    useCenter = false,
                    topLeft = Offset(hx - rPx, hy - rPx),
                    size = Size(rPx * 2f, rPx * 2f),
                    style = Stroke(width = 2f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f)))
                )
            }
        }
    }

    // 4. Overall exterior dimension callouts + Room labels via nativeCanvas
    val nc = drawContext.canvas.nativeCanvas
    val monoPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = LotLinesPalette.Ghost.toArgb()
        textSize = 26f
        textAlign = Paint.Align.CENTER
        typeface = Typeface.MONOSPACE
    }
    val roomTitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = LotLinesPalette.PaperInk.toArgb()
        textAlign = Paint.Align.CENTER
        typeface = Typeface.DEFAULT_BOLD
    }
    val roomSubPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color(0xFF5A5349).toArgb()
        textAlign = Paint.Align.CENTER
        typeface = Typeface.MONOSPACE
    }

    val bounds = planBounds(walls, rooms)
    if (bounds != null && scale >= 8f) {
        val topY = sy(bounds.minY.toFloat()) - 28f
        val leftX = sx(bounds.minX.toFloat()) - 28f
        val dimColor = LotLinesPalette.Ghost
        drawLine(dimColor, Offset(sx(bounds.minX.toFloat()), topY), Offset(sx(bounds.maxX.toFloat()), topY), strokeWidth = 1.5f)
        nc.drawText(feetLabel(bounds.maxX - bounds.minX), sx((bounds.minX + bounds.maxX) / 2f), topY - 8f, monoPaint)

        drawLine(dimColor, Offset(leftX, sy(bounds.minY.toFloat())), Offset(leftX, sy(bounds.maxY.toFloat())), strokeWidth = 1.5f)
        nc.save()
        val midY = sy((bounds.minY + bounds.maxY) / 2f)
        nc.rotate(-90f, leftX - 8f, midY)
        nc.drawText(feetLabel(bounds.maxY - bounds.minY), leftX - 8f, midY, monoPaint)
        nc.restore()
    }

    for (r in rooms) {
        val (w, d, rect) = roomSpan(r)
        val boxW = w * scale
        val boxH = d * scale
        if (boxW < 42f || boxH < 28f) continue
        val cx = sx(r.cx.toFloat())
        val cy = sy(r.cy.toFloat())
        val name = labelOwner[r.id]?.let { roomLabels[it].name }
        val sizeText = if (rect) "${w}'×${d}'" else "${r.area} sf"
        roomTitlePaint.textSize = (scale * 0.72f).coerceIn(22f, 36f)
        roomSubPaint.textSize = (scale * 0.56f).coerceIn(18f, 28f)
        if (!name.isNullOrBlank()) {
            val fitsBoth = boxH > roomTitlePaint.textSize * 2.4f && roomTitlePaint.measureText(name) < boxW - 10f
            if (fitsBoth) {
                nc.drawText(name, cx, cy - 4f, roomTitlePaint)
                nc.drawText(sizeText, cx, cy + roomSubPaint.textSize + 2f, roomSubPaint)
            } else if (roomTitlePaint.measureText(name) < boxW - 6f) {
                nc.drawText(name, cx, cy + roomTitlePaint.textSize * 0.35f, roomTitlePaint)
            }
        } else {
            nc.drawText(sizeText, cx, cy + roomSubPaint.textSize * 0.35f, roomSubPaint)
        }
    }

    // 5. Active interactive drag preview
    when (activeDrag) {
        is ActiveDrag.Draw -> {
            val isTrim = !activeDrag.trimKeys.isNullOrEmpty()
            val previewColor = if (isTrim) LotLinesPalette.Danger else LotLinesPalette.PaperInk.copy(alpha = 0.75f)
            for (i in 1 until activeDrag.points.size) {
                val a = activeDrag.points[i - 1]
                val b = activeDrag.points[i]
                val p0 = Offset(sx(a.x.toFloat()), sy(a.y.toFloat()))
                val p1 = Offset(sx(b.x.toFloat()), sy(b.y.toFloat()))
                drawLine(previewColor, p0, p1, strokeWidth = extThick, cap = StrokeCap.Round)
                val len = abs(b.x - a.x) + abs(b.y - a.y)
                if (len > 0) {
                    val mid = Offset((p0.x + p1.x) / 2f, (p0.y + p1.y) / 2f - 18f)
                    val tag = if (isTrim) "Shorten $len ft" else feetLabel(len)
                    monoPaint.color = if (isTrim) LotLinesPalette.Danger.toArgb() else LotLinesPalette.PaperInk.toArgb()
                    nc.drawText(tag, mid.x, mid.y, monoPaint)
                }
            }
            val head = activeDrag.points.last()
            drawCircle(previewColor, radius = 9f, center = Offset(sx(head.x.toFloat()), sy(head.y.toFloat())))
        }
        is ActiveDrag.Erase -> {
            val reg = eraseRegion(activeDrag.points)
            if (reg != null) {
                drawRect(
                    color = LotLinesPalette.Danger.copy(alpha = 0.22f),
                    topLeft = Offset(sx(reg.x0.toFloat()), sy(reg.y0.toFloat())),
                    size = Size((reg.x1 - reg.x0) * scale, (reg.y1 - reg.y0) * scale)
                )
            }
            for (i in 1 until activeDrag.points.size) {
                val a = activeDrag.points[i - 1]
                val b = activeDrag.points[i]
                drawLine(
                    LotLinesPalette.Danger,
                    Offset(sx(a.x.toFloat()), sy(a.y.toFloat())),
                    Offset(sx(b.x.toFloat()), sy(b.y.toFloat())),
                    strokeWidth = extThick * 0.9f,
                    cap = StrokeCap.Round
                )
            }
        }
        is ActiveDrag.Tape -> {
            val p0 = Offset(sx(activeDrag.start.x.toFloat()), sy(activeDrag.start.y.toFloat()))
            val p1 = Offset(sx(activeDrag.end.x.toFloat()), sy(activeDrag.end.y.toFloat()))
            drawLine(
                LotLinesPalette.Window,
                p0,
                p1,
                strokeWidth = 4f,
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 8f))
            )
            drawCircle(LotLinesPalette.Window, 8f, p0)
            drawCircle(LotLinesPalette.Window, 8f, p1)
            val readout = tapeReadout(activeDrag.start.x, activeDrag.start.y, activeDrag.end.x, activeDrag.end.y)
            monoPaint.color = LotLinesPalette.PaperInk.toArgb()
            nc.drawText(readout, (p0.x + p1.x) / 2f, (p0.y + p1.y) / 2f - 20f, monoPaint)
        }
        is ActiveDrag.Move -> {
            val dx = activeDrag.dx
            val dy = activeDrag.dy
            for (k in activeDrag.keys) {
                val seg = walls[k] ?: continue
                val x0 = sx((seg.x + dx).toFloat())
                val y0 = sy((seg.y + dy).toFloat())
                val x1 = if (seg.axis == Axis.H) sx((seg.x + dx + 1).toFloat()) else x0
                val y1 = if (seg.axis == Axis.V) sy((seg.y + dy + 1).toFloat()) else y0
                drawLine(LotLinesPalette.Window.copy(alpha = 0.8f), Offset(x0, y0), Offset(x1, y1), strokeWidth = extThick)
            }
        }
        null -> {}
    }
}
