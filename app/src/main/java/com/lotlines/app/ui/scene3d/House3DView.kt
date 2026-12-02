package com.lotlines.app.ui.scene3d

import android.graphics.Bitmap
import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.lotlines.app.R
import com.lotlines.app.model.Axis
import com.lotlines.app.model.CameraMode
import com.lotlines.app.model.DOOR_H
import com.lotlines.app.model.EXTERIOR_T
import com.lotlines.app.model.EYE_H
import com.lotlines.app.model.INTERIOR_T
import com.lotlines.app.model.Opening
import com.lotlines.app.model.WALL_H
import com.lotlines.app.model.WIN_HEAD
import com.lotlines.app.model.WIN_SILL
import com.lotlines.app.model.WallRole
import com.lotlines.app.model.Walls
import com.lotlines.app.model.collidesWall
import com.lotlines.app.model.computeRooms
import com.lotlines.app.model.decomposeRectangles
import com.lotlines.app.model.mergeRuns
import com.lotlines.app.model.planBounds
import com.lotlines.app.model.segKey
import com.lotlines.app.model.spawnPoint
import com.lotlines.app.model.wallRoles
import com.lotlines.app.ui.theme.LotLinesPalette
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.tan

data class Vec3(val x: Float, val y: Float, val z: Float)

data class Face3D(
    val pts: List<Vec3>,
    val fill: Color,
    val stroke: Color,
    val isGlass: Boolean = false
)

data class Camera3DState(
    val yaw: Float = 0.68f,
    val pitch: Float = 0.56f,
    val distance: Float = 44f,
    val targetX: Float = 20f,
    val targetZ: Float = 18f,
    val walkX: Float = 20f,
    val walkZ: Float = 18f,
    val walkYaw: Float = 0f,
    val walkPitch: Float = 0f
)

private fun buildHouseMesh(walls: Walls): List<Face3D> {
    val rooms = computeRooms(walls)
    val roles = wallRoles(walls, rooms)
    val runs = mergeRuns(walls) { k, o -> roles[k] == roles[o] }
    val faces = mutableListOf<Face3D>()

    fun addBox(cx: Float, y0: Float, cz: Float, dx: Float, dy: Float, dz: Float, baseColor: Color, stroke: Color, glass: Boolean = false) {
        val hx = dx / 2f
        val hz = dz / 2f
        val x0 = cx - hx; val x1 = cx + hx
        val y1 = y0 + dy
        val z0 = cz - hz; val z1 = cz + hz
        val p000 = Vec3(x0, y0, z0); val p100 = Vec3(x1, y0, z0); val p101 = Vec3(x1, y0, z1); val p001 = Vec3(x0, y0, z1)
        val p010 = Vec3(x0, y1, z0); val p110 = Vec3(x1, y1, z0); val p111 = Vec3(x1, y1, z1); val p011 = Vec3(x0, y1, z1)

        fun shade(factor: Float): Color = Color(
            red = (baseColor.red * factor).coerceIn(0f, 1f),
            green = (baseColor.green * factor).coerceIn(0f, 1f),
            blue = (baseColor.blue * factor).coerceIn(0f, 1f),
            alpha = baseColor.alpha
        )

        // Top
        faces.add(Face3D(listOf(p010, p110, p111, p011), shade(1.06f), stroke, glass))
        // North (-Z)
        faces.add(Face3D(listOf(p000, p100, p110, p010), shade(0.84f), stroke, glass))
        // South (+Z)
        faces.add(Face3D(listOf(p001, p101, p111, p011), shade(0.95f), stroke, glass))
        // West (-X)
        faces.add(Face3D(listOf(p000, p001, p011, p010), shade(0.76f), stroke, glass))
        // East (+X)
        faces.add(Face3D(listOf(p100, p101, p111, p110), shade(0.90f), stroke, glass))
    }

    // Floor slabs
    val floorColor = Color(0xFFD5C8B1)
    val floorStroke = Color(0xFF9C907D)
    for (r in rooms) {
        for (rect in decomposeRectangles(r.cells)) {
            val w = (rect.maxX - rect.minX).toFloat()
            val d = (rect.maxY - rect.minY).toFloat()
            addBox(rect.minX + w / 2f, -0.35f, rect.minY + d / 2f, w, 0.35f, d, floorColor, floorStroke)
        }
    }

    val extColor = Color(0xFFEDE6D8)
    val intColor = Color(0xFFE0D7C5)
    val wallStroke = Color(0xFF3E3A33)
    val doorColor = Color(0xFF8C6952)
    val glassColor = Color(0x887BB2C7)

    for (run in runs) {
        val ext = roles[segKey(run.axis, run.x, run.y)] == WallRole.EXTERIOR
        val t = (if (ext) EXTERIOR_T else INTERIOR_T).toFloat()
        val color = if (ext) extColor else intColor

        fun wallPart(y0: Float, h: Float, pad: Float) {
            val len = run.length + pad * 2f
            if (run.axis == Axis.H) {
                addBox(run.x + run.length / 2f, y0, run.y.toFloat(), len, h, t, color, wallStroke)
            } else {
                addBox(run.x.toFloat(), y0, run.y + run.length / 2f, t, h, len, color, wallStroke)
            }
        }

        when (run.opening) {
            Opening.NONE -> wallPart(0f, WALL_H.toFloat(), t / 2f)
            Opening.DOOR -> {
                wallPart(DOOR_H.toFloat(), (WALL_H - DOOR_H).toFloat(), 0f)
                // Door jamb/panel slightly ajar
                if (run.axis == Axis.H) {
                    addBox(run.x + 0.12f, 0f, run.y + run.length * 0.45f, 0.16f, DOOR_H.toFloat(), run.length * 0.85f, doorColor, wallStroke)
                } else {
                    addBox(run.x + run.length * 0.45f, 0f, run.y + 0.12f, run.length * 0.85f, DOOR_H.toFloat(), 0.16f, doorColor, wallStroke)
                }
            }
            Opening.WINDOW -> {
                wallPart(0f, WIN_SILL.toFloat(), 0f)
                wallPart(WIN_HEAD.toFloat(), (WALL_H - WIN_HEAD).toFloat(), 0f)
                val winH = (WIN_HEAD - WIN_SILL).toFloat()
                if (run.axis == Axis.H) {
                    addBox(run.x + run.length / 2f, WIN_SILL.toFloat(), run.y.toFloat(), run.length.toFloat(), winH, 0.14f, glassColor, LotLinesPalette.Window, glass = true)
                } else {
                    addBox(run.x.toFloat(), WIN_SILL.toFloat(), run.y + run.length / 2f, 0.14f, winH, run.length.toFloat(), glassColor, LotLinesPalette.Window, glass = true)
                }
            }
        }
    }
    return faces
}

private data class ProjectedFace(
    val points: List<Offset>,
    val depth: Float,
    val fill: Color,
    val stroke: Color
)

private fun computeCameraBasis(cam: Camera3DState, mode: CameraMode): Array<Vec3> {
    val eye: Vec3
    val forward: Vec3
    if (mode == CameraMode.ORBIT) {
        val cp = cos(cam.pitch)
        val sp = sin(cam.pitch)
        val cy = cos(cam.yaw)
        val sy = sin(cam.yaw)
        eye = Vec3(
            cam.targetX + cam.distance * cp * sy,
            3.5f + cam.distance * sp,
            cam.targetZ + cam.distance * cp * cy
        )
        val fx = cam.targetX - eye.x
        val fy = 3.5f - eye.y
        val fz = cam.targetZ - eye.z
        val fl = hypot(hypot(fx, fy), fz).coerceAtLeast(1e-4f)
        forward = Vec3(fx / fl, fy / fl, fz / fl)
    } else {
        eye = Vec3(cam.walkX, EYE_H.toFloat(), cam.walkZ)
        val cp = cos(cam.walkPitch)
        forward = Vec3(sin(cam.walkYaw) * cp, sin(cam.walkPitch), -cos(cam.walkYaw) * cp)
    }
    // right = normalize(forward x worldUp)
    val rx = -forward.z
    val rz = forward.x
    val rl = hypot(rx, rz).coerceAtLeast(1e-4f)
    val right = Vec3(rx / rl, 0f, rz / rl)
    // up = right x forward
    val up = Vec3(
        right.y * forward.z - right.z * forward.y,
        right.z * forward.x - right.x * forward.z,
        right.x * forward.y - right.y * forward.x
    )
    return arrayOf(eye, right, up, forward)
}

private fun projectFaces(
    faces: List<Face3D>,
    cam: Camera3DState,
    mode: CameraMode,
    width: Float,
    height: Float
): List<ProjectedFace> {
    val (eye, right, up, forward) = computeCameraBasis(cam, mode)
    val fov = (52.0 * PI / 180.0).toFloat()
    val fScale = (minOf(width, height) / 2f) / tan(fov / 2f)
    val cx = width / 2f
    val cy = height / 2f
    val out = ArrayList<ProjectedFace>(faces.size)

    for (face in faces) {
        val pts2 = ArrayList<Offset>(face.pts.size)
        var depthSum = 0f
        var clipped = false
        for (p in face.pts) {
            val dx = p.x - eye.x
            val dy = p.y - eye.y
            val dz = p.z - eye.z
            val zCam = dx * forward.x + dy * forward.y + dz * forward.z
            if (zCam < 0.4f) {
                clipped = true
                break
            }
            val xCam = dx * right.x + dy * right.y + dz * right.z
            val yCam = dx * up.x + dy * up.y + dz * up.z
            val sx = cx + (xCam / zCam) * fScale
            val sy = cy - (yCam / zCam) * fScale
            pts2.add(Offset(sx, sy))
            depthSum += zCam
        }
        if (!clipped && pts2.size >= 3) {
            out.add(ProjectedFace(pts2, depthSum / pts2.size, face.fill, face.stroke))
        }
    }
    out.sortByDescending { it.depth }
    return out
}

fun renderHouse3DSnapshot(
    walls: Walls,
    cam: Camera3DState,
    mode: CameraMode,
    widthPx: Int = 1024,
    heightPx: Int = 768
): Bitmap {
    val bmp = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
    val c = android.graphics.Canvas(bmp)
    // Sky-to-ground architectural gradient background
    c.drawColor(android.graphics.Color.parseColor("#1D1B18"))
    val skyPaint = Paint().apply { color = android.graphics.Color.parseColor("#2A2824") }
    c.drawRect(0f, 0f, widthPx.toFloat(), heightPx * 0.45f, skyPaint)

    val faces = buildHouseMesh(walls)
    val projected = projectFaces(faces, cam, mode, widthPx.toFloat(), heightPx.toFloat())
    val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1.6f }
    val path = android.graphics.Path()
    for (pf in projected) {
        path.reset()
        path.moveTo(pf.points[0].x, pf.points[0].y)
        for (i in 1 until pf.points.size) path.lineTo(pf.points[i].x, pf.points[i].y)
        path.close()
        fillPaint.color = pf.fill.toArgb()
        strokePaint.color = pf.stroke.toArgb()
        c.drawPath(path, fillPaint)
        c.drawPath(path, strokePaint)
    }
    return bmp
}

@Composable
fun House3DView(
    walls: Walls,
    cameraMode: CameraMode,
    onExitWalk: () -> Unit,
    onCameraSnapshotProviderChanged: ((() -> Bitmap)?) -> Unit,
    modifier: Modifier = Modifier
) {
    val rooms = remember(walls) { computeRooms(walls) }
    val faces = remember(walls) { buildHouseMesh(walls) }
    var cam by remember { mutableStateOf(Camera3DState()) }
    var stickX by remember { mutableFloatStateOf(0f) }
    var stickY by remember { mutableFloatStateOf(0f) }

    // Frame house when walls first load or change significantly
    LaunchedEffect(walls.isEmpty()) {
        val b = planBounds(walls, rooms)
        if (b != null) {
            val cx = (b.minX + b.maxX) / 2f
            val cz = (b.minY + b.maxY) / 2f
            val span = max(b.maxX - b.minX, b.maxY - b.minY).coerceAtLeast(16)
            val spawn = spawnPoint(rooms, walls)
            cam = cam.copy(
                targetX = cx,
                targetZ = cz,
                distance = (span * 1.45f).coerceIn(18f, 95f),
                walkX = spawn.first.toFloat(),
                walkZ = spawn.second.toFloat()
            )
        }
    }

    LaunchedEffect(cameraMode) {
        if (cameraMode == CameraMode.WALK) {
            val spawn = spawnPoint(rooms, walls)
            cam = cam.copy(walkX = spawn.first.toFloat(), walkZ = spawn.second.toFloat(), walkPitch = 0f)
        }
    }

    val latestCam by rememberUpdatedState(cam)
    val latestWalls by rememberUpdatedState(walls)
    val latestMode by rememberUpdatedState(cameraMode)

    LaunchedEffect(Unit) {
        onCameraSnapshotProviderChanged {
            renderHouse3DSnapshot(latestWalls, latestCam, latestMode)
        }
    }

    // Continuous walk movement loop when joystick is deflected
    LaunchedEffect(cameraMode) {
        if (cameraMode != CameraMode.WALK) return@LaunchedEffect
        var lastNs = 0L
        while (true) {
            withFrameNanos { ns ->
                if (lastNs != 0L && (stickX != 0f || stickY != 0f)) {
                    val dt = ((ns - lastNs) / 1e9f).coerceAtMost(0.08f)
                    val speed = 11f
                    val yaw = cam.walkYaw
                    val fx = sin(yaw)
                    val fz = -cos(yaw)
                    val rx = cos(yaw)
                    val rz = sin(yaw)
                    val vx = (fx * stickY + rx * stickX) * speed * dt
                    val vz = (fz * stickY + rz * stickX) * speed * dt
                    var nx = cam.walkX + vx
                    var nz = cam.walkZ + vz
                    if (collidesWall(latestWalls, nx.toDouble(), cam.walkZ.toDouble(), 0.55)) nx = cam.walkX
                    if (collidesWall(latestWalls, nx.toDouble(), nz.toDouble(), 0.55)) nz = cam.walkZ
                    cam = cam.copy(walkX = nx, walkZ = nz)
                }
                lastNs = ns
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(LotLinesPalette.Bg)
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .testTag("house_3d_canvas")
                .pointerInput(cameraMode) {
                    awaitEachGesture {
                        val first = awaitFirstDown(requireUnconsumed = false)
                        var prevPos = first.position
                        var prevPinchDist = 0f
                        while (true) {
                            val ev = awaitPointerEvent()
                            val pressed = ev.changes.filter { it.pressed }
                            if (pressed.isEmpty()) break
                            if (pressed.size >= 2 && cameraMode == CameraMode.ORBIT) {
                                val d = hypot(
                                    pressed[1].position.x - pressed[0].position.x,
                                    pressed[1].position.y - pressed[0].position.y
                                ).coerceAtLeast(1f)
                                if (prevPinchDist > 0f) {
                                    cam = cam.copy(distance = (cam.distance * (prevPinchDist / d)).coerceIn(10f, 140f))
                                }
                                prevPinchDist = d
                                pressed.forEach { it.consume() }
                                continue
                            }
                            prevPinchDist = 0f
                            val p = pressed.first().position
                            val delta = p - prevPos
                            prevPos = p
                            if (cameraMode == CameraMode.ORBIT) {
                                cam = cam.copy(
                                    yaw = cam.yaw - delta.x * 0.007f,
                                    pitch = (cam.pitch + delta.y * 0.006f).coerceIn(0.14f, 1.38f)
                                )
                            } else {
                                cam = cam.copy(
                                    walkYaw = cam.walkYaw + delta.x * 0.005f,
                                    walkPitch = (cam.walkPitch - delta.y * 0.004f).coerceIn(-0.6f, 0.6f)
                                )
                            }
                            pressed.first().consume()
                        }
                    }
                }
        ) {
            draw3DBackdrop()
            drawGroundGrid(cam, cameraMode)
            val projected = projectFaces(faces, cam, cameraMode, size.width, size.height)
            val path = Path()
            for (pf in projected) {
                path.reset()
                path.moveTo(pf.points[0].x, pf.points[0].y)
                for (i in 1 until pf.points.size) path.lineTo(pf.points[i].x, pf.points[i].y)
                path.close()
                drawPath(path, color = pf.fill)
                drawPath(path, color = pf.stroke, style = Stroke(width = 1.6f))
            }
        }

        // Mode hint pill
        Surface(
            color = LotLinesPalette.Bg.copy(alpha = 0.78f),
            shape = RoundedCornerShape(8.dp),
            modifier = Modifier
                .align(if (cameraMode == CameraMode.ORBIT) Alignment.BottomCenter else Alignment.TopCenter)
                .padding(14.dp)
        ) {
            Text(
                text = if (cameraMode == CameraMode.ORBIT) stringResource(R.string.hint_3d_orbit) else stringResource(R.string.hint_3d_walk),
                style = MaterialTheme.typography.bodySmall,
                color = LotLinesPalette.Fg,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
            )
        }

        if (cameraMode == CameraMode.WALK) {
            WalkJoystick(
                onMove = { x, y -> stickX = x; stickY = y },
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(18.dp)
            )
            Button(
                onClick = onExitWalk,
                colors = ButtonDefaults.buttonColors(
                    containerColor = LotLinesPalette.Surface,
                    contentColor = LotLinesPalette.Fg
                ),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(14.dp)
                    .testTag("exit_walk_button")
            ) {
                Text("Exit walk")
            }
        }
    }
}

private fun DrawScope.draw3DBackdrop() {
    drawRect(Color(0xFF1D1B18), Offset.Zero, size)
    drawRect(Color(0xFF282622), Offset.Zero, androidx.compose.ui.geometry.Size(size.width, size.height * 0.44f))
}

private fun DrawScope.drawGroundGrid(cam: Camera3DState, mode: CameraMode) {
    val (eye, right, up, forward) = computeCameraBasis(cam, mode)
    val fov = (52.0 * PI / 180.0).toFloat()
    val fScale = (minOf(size.width, size.height) / 2f) / tan(fov / 2f)
    val cx = size.width / 2f
    val cy = size.height / 2f
    fun proj(x: Float, z: Float): Offset? {
        val dx = x - eye.x; val dy = -0.35f - eye.y; val dz = z - eye.z
        val zc = dx * forward.x + dy * forward.y + dz * forward.z
        if (zc < 0.8f) return null
        val xc = dx * right.x + dy * right.y + dz * right.z
        val yc = dx * up.x + dy * up.y + dz * up.z
        return Offset(cx + (xc / zc) * fScale, cy - (yc / zc) * fScale)
    }

    val gx0 = (cam.targetX / 4f).roundToInt() * 4 - 32
    val gz0 = (cam.targetZ / 4f).roundToInt() * 4 - 32
    val gridColor = Color(0xFF35322C)
    for (i in 0..16) {
        val x = (gx0 + i * 4).toFloat()
        val p0 = proj(x, gz0.toFloat())
        val p1 = proj(x, (gz0 + 64).toFloat())
        if (p0 != null && p1 != null) drawLine(gridColor, p0, p1, strokeWidth = 1f)
        val z = (gz0 + i * 4).toFloat()
        val q0 = proj(gx0.toFloat(), z)
        val q1 = proj((gx0 + 64).toFloat(), z)
        if (q0 != null && q1 != null) drawLine(gridColor, q0, q1, strokeWidth = 1f)
    }
}

@Composable
private fun WalkJoystick(
    onMove: (Float, Float) -> Unit,
    modifier: Modifier = Modifier
) {
    var knobX by remember { mutableFloatStateOf(0f) }
    var knobY by remember { mutableFloatStateOf(0f) }
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(112.dp)
            .background(LotLinesPalette.Surface.copy(alpha = 0.72f), CircleShape)
            .border(1.dp, LotLinesPalette.Border, CircleShape)
            .testTag("walk_joystick")
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    val radius = size.width / 2f
                    while (true) {
                        val ev = awaitPointerEvent()
                        val ch = ev.changes.firstOrNull() ?: break
                        if (!ch.pressed) break
                        var nx = (ch.position.x - radius) / radius
                        var ny = (ch.position.y - radius) / radius
                        val mag = hypot(nx, ny)
                        if (mag > 1f) { nx /= mag; ny /= mag }
                        knobX = nx
                        knobY = ny
                        onMove(nx, -ny)
                        ch.consume()
                    }
                    knobX = 0f
                    knobY = 0f
                    onMove(0f, 0f)
                }
            }
    ) {
        Box(
            modifier = Modifier
                .offset { IntOffset((knobX * 28.dp.toPx()).roundToInt(), (knobY * 28.dp.toPx()).roundToInt()) }
                .size(44.dp)
                .background(LotLinesPalette.Accent, CircleShape)
        )
    }
}
