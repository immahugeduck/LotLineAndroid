package com.lotlines.app.export

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import androidx.core.content.FileProvider
import com.lotlines.app.model.Axis
import com.lotlines.app.model.DOOR_H
import com.lotlines.app.model.EXTERIOR_T
import com.lotlines.app.model.INTERIOR_T
import com.lotlines.app.model.Opening
import com.lotlines.app.model.RoomLabel
import com.lotlines.app.model.WALL_H
import com.lotlines.app.model.WIN_HEAD
import com.lotlines.app.model.WIN_SILL
import com.lotlines.app.model.WallRole
import com.lotlines.app.model.WallRun
import com.lotlines.app.model.Walls
import com.lotlines.app.model.assignRoomLabels
import com.lotlines.app.model.computeRooms
import com.lotlines.app.model.decomposeRectangles
import com.lotlines.app.model.feetLabel
import com.lotlines.app.model.mergeRuns
import com.lotlines.app.model.planBounds
import com.lotlines.app.model.roomSpan
import com.lotlines.app.model.runSwing
import com.lotlines.app.model.segKey
import com.lotlines.app.model.wallBounds
import com.lotlines.app.model.wallRoles
import java.io.ByteArrayOutputStream
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.round
import kotlin.math.sin

enum class ExportFormat(
    val title: String,
    val subtitle: String,
    val ext: String,
    val mime: String,
    val category: String
) {
    PDF("Plan sheet (PDF)", "Letter landscape, to scale, title block + dimensions", "pdf", "application/pdf", "Blueprint"),
    SVG("SVG vector", "Scaled 1/4\" = 1'-0\" vector floor plan", "svg", "image/svg+xml", "Blueprint"),
    DXF("DXF for CAD", "AutoCAD / SketchUp / LibreCAD R12, units: feet", "dxf", "application/dxf", "Blueprint"),
    PNG("Blueprint print (PNG)", "High-resolution warm drafting paper image", "png", "image/png", "Blueprint"),
    OBJ("OBJ 3D mesh", "Universal 3D wall/opening mesh in metres", "obj", "text/plain", "3D Model"),
    IFC("IFC4 BIM", "Revit / ArchiCAD / BlenderBIM — walls, doors, windows, rooms", "ifc", "application/octet-stream", "BIM")
}

data class Pt(val x: Double, val y: Double)
data class ExtentD(val minX: Double, val minY: Double, val maxX: Double, val maxY: Double)
data class WallRect(val x: Double, val y: Double, val w: Double, val h: Double, val exterior: Boolean)
data class WindowMark(val a: Pt, val b: Pt, val t: Double, val axis: Axis)
data class DoorMark(
    val hinge: Pt,
    val leaf: Pt,
    val r: Double,
    val a0: Double,
    val a1: Double,
    val t: Double,
    val axis: Axis
)
data class RoomMark(
    val name: String?,
    val x: Double,
    val y: Double,
    val w: Int,
    val d: Int,
    val area: Int,
    val rectangular: Boolean
)
data class DimMark(
    val axis: Axis,
    val a: Double,
    val b: Double,
    val at: Double,
    val from: Double,
    val text: String
)

data class DrawingModel(
    val name: String,
    val extent: ExtentD,
    val walls: List<WallRect>,
    val windows: List<WindowMark>,
    val doors: List<DoorMark>,
    val rooms: List<RoomMark>,
    val dims: List<DimMark>,
    val totalArea: Int
)

private fun arcPoint(d: DoorMark, deg: Double): Pt {
    val rad = deg * PI / 180.0
    return Pt(d.hinge.x + d.r * cos(rad), d.hinge.y + d.r * sin(rad))
}

private fun asciiSafe(text: String): String = text
    .replace("×", "x")
    .replace("′", "'")
    .replace("″", "\"")
    .replace("–", "-")
    .replace("—", "-")
    .filter { it.code in 32..126 }

private fun fmtNum(v: Double): String {
    val r = round(v * 1000.0) / 1000.0
    return if (r == 0.0) "0" else if (r % 1.0 == 0.0) r.toLong().toString() else r.toString()
}

fun buildDrawingModel(walls: Walls, labels: List<RoomLabel>, projectName: String): DrawingModel {
    val rooms = computeRooms(walls)
    val roles = wallRoles(walls, rooms)
    val runs = mergeRuns(walls) { k, o -> roles[k] == roles[o] }
    val wallRects = mutableListOf<WallRect>()
    val windows = mutableListOf<WindowMark>()
    val doors = mutableListOf<DoorMark>()

    for (run in runs) {
        val ext = roles[segKey(run.axis, run.x, run.y)] == WallRole.EXTERIOR
        val t = if (ext) EXTERIOR_T else INTERIOR_T
        val h = t / 2.0
        val end = if (run.axis == Axis.H) Pt((run.x + run.length).toDouble(), run.y.toDouble())
        else Pt(run.x.toDouble(), (run.y + run.length).toDouble())

        when (run.opening) {
            Opening.NONE -> {
                if (run.axis == Axis.H) {
                    wallRects.add(WallRect(run.x - h, run.y - h, run.length + t, t, ext))
                } else {
                    wallRects.add(WallRect(run.x - h, run.y - h, t, run.length + t, ext))
                }
            }
            Opening.WINDOW -> {
                windows.add(WindowMark(Pt(run.x.toDouble(), run.y.toDouble()), end, t, run.axis))
            }
            Opening.DOOR -> {
                val dir = runSwing(run, rooms)
                val len = run.length.toDouble()
                if (run.axis == Axis.H) {
                    doors.add(
                        DoorMark(
                            hinge = Pt(run.x.toDouble(), run.y.toDouble()),
                            leaf = Pt(run.x.toDouble(), run.y + dir * len),
                            r = len,
                            a0 = 0.0,
                            a1 = dir * 90.0,
                            t = t,
                            axis = Axis.H
                        )
                    )
                } else {
                    doors.add(
                        DoorMark(
                            hinge = Pt(run.x.toDouble(), run.y.toDouble()),
                            leaf = Pt(run.x + dir * len, run.y.toDouble()),
                            r = len,
                            a0 = 90.0,
                            a1 = if (dir > 0) 0.0 else 180.0,
                            t = t,
                            axis = Axis.V
                        )
                    )
                }
            }
        }
    }

    val assigned = assignRoomLabels(rooms, labels)
    val roomMarks = rooms.map { r ->
        val (w, d, rect) = roomSpan(r)
        val name = assigned[r.id]?.let { labels[it].name }
        RoomMark(name, r.cx, r.cy, w, d, r.area, rect)
    }
    val totalArea = rooms.sumOf { it.area }

    val hb = planBounds(walls, rooms)
    val all = wallBounds(walls)
    val dims = mutableListOf<DimMark>()
    if (hb != null) {
        val xs = sortedSetOf(hb.minX, hb.maxX)
        val ys = sortedSetOf(hb.minY, hb.maxY)
        for (s in walls.values) {
            if (s.axis == Axis.V && s.y == hb.minY && s.x > hb.minX && s.x < hb.maxX) xs.add(s.x)
            if (s.axis == Axis.H && s.x == hb.minX && s.y > hb.minY && s.y < hb.maxY) ys.add(s.y)
        }
        val sx = xs.toList()
        val sy = ys.toList()
        val top = ((all?.minY ?: hb.minY) - 2).toDouble()
        val left = ((all?.minX ?: hb.minX) - 2).toDouble()
        var overallTop = top
        var overallLeft = left
        if (sx.size > 2) {
            for (i in 1 until sx.size) {
                dims.add(DimMark(Axis.H, sx[i - 1].toDouble(), sx[i].toDouble(), top, hb.minY.toDouble(), feetLabel(sx[i] - sx[i - 1])))
            }
            overallTop = top - 1.5
        }
        if (sy.size > 2) {
            for (i in 1 until sy.size) {
                dims.add(DimMark(Axis.V, sy[i - 1].toDouble(), sy[i].toDouble(), left, hb.minX.toDouble(), feetLabel(sy[i] - sy[i - 1])))
            }
            overallLeft = left - 1.5
        }
        dims.add(DimMark(Axis.H, hb.minX.toDouble(), hb.maxX.toDouble(), overallTop, hb.minY.toDouble(), feetLabel(hb.maxX - hb.minX)))
        dims.add(DimMark(Axis.V, hb.minY.toDouble(), hb.maxY.toDouble(), overallLeft, hb.minX.toDouble(), feetLabel(hb.maxY - hb.minY)))
    }

    val extB = all ?: hb
    val extent = if (extB != null) {
        var minX = extB.minX - 1.0
        var minY = extB.minY - 1.0
        for (dm in dims) {
            if (dm.axis == Axis.H) minY = min(minY, dm.at - 1.2)
            else minX = min(minX, dm.at - 1.2)
        }
        ExtentD(minX, minY, extB.maxX + 1.0, extB.maxY + 1.0)
    } else {
        ExtentD(0.0, 0.0, 10.0, 10.0)
    }

    return DrawingModel(
        name = projectName.trim().ifEmpty { "Untitled plan" },
        extent = extent,
        walls = wallRects,
        windows = windows,
        doors = doors,
        rooms = roomMarks,
        dims = dims,
        totalArea = totalArea
    )
}

fun exportSvg(d: DrawingModel): ByteArray {
    fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
    val dateStr = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
    val e = d.extent
    val minY = e.minY - 3.0
    val w = e.maxX - e.minX
    val h = e.maxY - minY
    val sb = StringBuilder()
    sb.appendLine("""<?xml version="1.0" encoding="UTF-8"?>""")
    sb.appendLine("""<svg xmlns="http://www.w3.org/2000/svg" width="${fmtNum(w * 0.25)}in" height="${fmtNum(h * 0.25)}in" viewBox="${fmtNum(e.minX)} ${fmtNum(minY)} ${fmtNum(w)} ${fmtNum(h)}">""")
    sb.appendLine("""<title>${esc(d.name)} - floor plan</title>""")
    sb.appendLine("""<style>text{font-family:Helvetica,Arial,sans-serif;fill:#1d2733;text-anchor:middle;dominant-baseline:middle}.name{font-size:0.75px;font-weight:700}.sub{font-size:0.5px;fill:#4a5866}.dimt{font-size:0.55px;dominant-baseline:auto}.title{font-size:1.1px;font-weight:700;text-anchor:start}.tsub{font-size:0.6px;text-anchor:start;fill:#4a5866}</style>""")
    sb.appendLine("""<rect x="${fmtNum(e.minX)}" y="${fmtNum(minY)}" width="${fmtNum(w)}" height="${fmtNum(h)}" fill="#ffffff"/>""")
    sb.appendLine("""<text x="${fmtNum(e.minX + 0.6)}" y="${fmtNum(minY + 1.1)}" class="title">${esc(d.name)}</text>""")
    sb.appendLine("""<text x="${fmtNum(e.minX + 0.6)}" y="${fmtNum(minY + 2.2)}" class="tsub">Floor plan - 1/4" = 1'-0" - ${d.totalArea} sq ft - $dateStr</text>""")

    sb.appendLine("""<g id="A-WALL" fill="#1d2733">""")
    for (r in d.walls) {
        val fill = if (r.exterior) "" else """ fill="#3a4654""""
        sb.appendLine("""<rect x="${fmtNum(r.x)}" y="${fmtNum(r.y)}" width="${fmtNum(r.w)}" height="${fmtNum(r.h)}"$fill/>""")
    }
    sb.appendLine("</g>")

    sb.appendLine("""<g id="A-GLAZ" fill="none" stroke="#1d2733" stroke-width="0.05">""")
    for (wi in d.windows) {
        val h2 = wi.t / 2.0
        if (wi.axis == Axis.H) {
            sb.appendLine("""<rect x="${fmtNum(wi.a.x)}" y="${fmtNum(wi.a.y - h2)}" width="${fmtNum(wi.b.x - wi.a.x)}" height="${fmtNum(wi.t)}" fill="#e8f1f6"/>""")
        } else {
            sb.appendLine("""<rect x="${fmtNum(wi.a.x - h2)}" y="${fmtNum(wi.a.y)}" width="${fmtNum(wi.t)}" height="${fmtNum(wi.b.y - wi.a.y)}" fill="#e8f1f6"/>""")
        }
        sb.appendLine("""<line x1="${fmtNum(wi.a.x)}" y1="${fmtNum(wi.a.y)}" x2="${fmtNum(wi.b.x)}" y2="${fmtNum(wi.b.y)}"/>""")
    }
    sb.appendLine("</g>")

    sb.appendLine("""<g id="A-DOOR" fill="none" stroke="#1d2733" stroke-width="0.06">""")
    for (door in d.doors) {
        val p0 = arcPoint(door, door.a0)
        val sweep = if (door.a1 > door.a0) 1 else 0
        sb.appendLine("""<line x1="${fmtNum(door.hinge.x)}" y1="${fmtNum(door.hinge.y)}" x2="${fmtNum(door.leaf.x)}" y2="${fmtNum(door.leaf.y)}" stroke-width="0.1"/>""")
        sb.appendLine("""<path d="M ${fmtNum(p0.x)} ${fmtNum(p0.y)} A ${fmtNum(door.r)} ${fmtNum(door.r)} 0 0 $sweep ${fmtNum(door.leaf.x)} ${fmtNum(door.leaf.y)}" stroke-dasharray="0.25 0.15"/>""")
    }
    sb.appendLine("</g>")

    sb.appendLine("""<g id="A-ANNO-DIMS" fill="none" stroke="#4a5866" stroke-width="0.04">""")
    for (dim in d.dims) {
        if (dim.axis == Axis.H) {
            sb.appendLine("""<line x1="${fmtNum(dim.a)}" y1="${fmtNum(dim.at)}" x2="${fmtNum(dim.b)}" y2="${fmtNum(dim.at)}"/>""")
            sb.appendLine("""<text x="${fmtNum((dim.a + dim.b) / 2.0)}" y="${fmtNum(dim.at - 0.3)}" class="dimt">${esc(dim.text)}</text>""")
        } else {
            sb.appendLine("""<line x1="${fmtNum(dim.at)}" y1="${fmtNum(dim.a)}" x2="${fmtNum(dim.at)}" y2="${fmtNum(dim.b)}"/>""")
            val my = (dim.a + dim.b) / 2.0
            sb.appendLine("""<text x="${fmtNum(dim.at - 0.3)}" y="${fmtNum(my)}" class="dimt" transform="rotate(-90 ${fmtNum(dim.at - 0.3)} ${fmtNum(my)})">${esc(dim.text)}</text>""")
        }
    }
    sb.appendLine("</g>")

    sb.appendLine("""<g id="A-ANNO-TEXT">""")
    for (r in d.rooms) {
        val lines = buildList {
            if (!r.name.isNullOrBlank()) add("name" to r.name)
            if (r.rectangular) add("sub" to "${feetLabel(r.w)} x ${feetLabel(r.d)}")
            add("sub" to "${r.area} sq ft")
        }
        lines.forEachIndexed { i, (cls, text) ->
            val y = r.y + (i - (lines.size - 1) / 2.0) * 0.8
            sb.appendLine("""<text x="${fmtNum(r.x)}" y="${fmtNum(y)}" class="$cls">${esc(text)}</text>""")
        }
    }
    sb.appendLine("</g></svg>")
    return sb.toString().toByteArray(Charsets.UTF_8)
}

fun exportDxf(d: DrawingModel): ByteArray {
    val rows = mutableListOf<String>()
    fun pair(code: Int, value: Any) {
        rows.add(code.toString())
        rows.add(if (value is Double) fmtNum(value) else value.toString())
    }
    fun line(layer: String, x0: Double, y0: Double, x1: Double, y1: Double) {
        pair(0, "LINE"); pair(8, layer)
        pair(10, x0); pair(20, -y0); pair(30, 0.0)
        pair(11, x1); pair(21, -y1); pair(31, 0.0)
    }
    fun poly(layer: String, pts: List<Pt>, closed: Boolean) {
        pair(0, "POLYLINE"); pair(8, layer); pair(66, 1)
        pair(10, 0.0); pair(20, 0.0); pair(30, 0.0); pair(70, if (closed) 1 else 0)
        for (p in pts) {
            pair(0, "VERTEX"); pair(8, layer); pair(10, p.x); pair(20, -p.y); pair(30, 0.0)
        }
        pair(0, "SEQEND"); pair(8, layer)
    }
    fun text(layer: String, x: Double, y: Double, h: Double, value: String, rot: Double = 0.0) {
        val v = asciiSafe(value)
        if (v.isEmpty()) return
        pair(0, "TEXT"); pair(8, layer); pair(10, x); pair(20, -y); pair(30, 0.0)
        pair(40, h); pair(1, v)
        if (rot != 0.0) pair(50, rot)
        pair(72, 1); pair(11, x); pair(21, -y); pair(31, 0.0); pair(73, 2)
    }

    val layers = listOf(
        "0" to 7, "A-WALL" to 7, "A-WALL-PRTN" to 8,
        "A-DOOR" to 3, "A-GLAZ" to 5, "A-ANNO-TEXT" to 2, "A-ANNO-DIMS" to 1
    )
    pair(0, "SECTION"); pair(2, "HEADER")
    pair(9, "\$ACADVER"); pair(1, "AC1009")
    pair(9, "\$LUNITS"); pair(70, 4)
    pair(0, "ENDSEC")

    pair(0, "SECTION"); pair(2, "TABLES")
    pair(0, "TABLE"); pair(2, "LAYER"); pair(70, layers.size)
    for ((name, color) in layers) {
        pair(0, "LAYER"); pair(2, name); pair(70, 0); pair(62, color); pair(6, "CONTINUOUS")
    }
    pair(0, "ENDTAB"); pair(0, "ENDSEC")

    pair(0, "SECTION"); pair(2, "ENTITIES")
    for (r in d.walls) {
        poly(
            if (r.exterior) "A-WALL" else "A-WALL-PRTN",
            listOf(Pt(r.x, r.y), Pt(r.x + r.w, r.y), Pt(r.x + r.w, r.y + r.h), Pt(r.x, r.y + r.h)),
            true
        )
    }
    for (w in d.windows) {
        val h2 = w.t / 2.0
        val pts = if (w.axis == Axis.H) {
            listOf(Pt(w.a.x, w.a.y - h2), Pt(w.b.x, w.b.y - h2), Pt(w.b.x, w.b.y + h2), Pt(w.a.x, w.a.y + h2))
        } else {
            listOf(Pt(w.a.x - h2, w.a.y), Pt(w.a.x + h2, w.a.y), Pt(w.b.x + h2, w.b.y), Pt(w.b.x - h2, w.b.y))
        }
        poly("A-GLAZ", pts, true)
        line("A-GLAZ", w.a.x, w.a.y, w.b.x, w.b.y)
    }
    for (door in d.doors) {
        line("A-DOOR", door.hinge.x, door.hinge.y, door.leaf.x, door.leaf.y)
        val s = (((-door.a0) % 360.0) + 360.0) % 360.0
        val e = (((-door.a1) % 360.0) + 360.0) % 360.0
        val ccw = (e - s + 360.0) % 360.0 <= 180.0
        pair(0, "ARC"); pair(8, "A-DOOR")
        pair(10, door.hinge.x); pair(20, -door.hinge.y); pair(30, 0.0)
        pair(40, door.r); pair(50, if (ccw) s else e); pair(51, if (ccw) e else s)
    }
    for (dim in d.dims) {
        if (dim.axis == Axis.H) {
            line("A-ANNO-DIMS", dim.a, dim.at, dim.b, dim.at)
            text("A-ANNO-DIMS", (dim.a + dim.b) / 2.0, dim.at - 0.5, 0.45, dim.text)
        } else {
            line("A-ANNO-DIMS", dim.at, dim.a, dim.at, dim.b)
            text("A-ANNO-DIMS", dim.at - 0.5, (dim.a + dim.b) / 2.0, 0.45, dim.text, 90.0)
        }
    }
    for (r in d.rooms) {
        if (!r.name.isNullOrBlank()) text("A-ANNO-TEXT", r.x, r.y - 0.4, 0.6, r.name)
        text("A-ANNO-TEXT", r.x, r.y + 0.4, 0.4, "${r.area} sq ft")
    }
    pair(0, "ENDSEC"); pair(0, "EOF")
    return (rows.joinToString("\r\n") + "\r\n").toByteArray(Charsets.UTF_8)
}

fun exportPdfSheet(d: DrawingModel): ByteArray {
    // Letter landscape at 72 pt/in = 792 x 612
    val pageW = 792
    val pageH = 612
    val pdf = PdfDocument()
    val pageInfo = PdfDocument.PageInfo.Builder(pageW, pageH, 1).create()
    val page = pdf.startPage(pageInfo)
    val c = page.canvas

    c.drawColor(Color.WHITE)
    val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#1D2733")
        style = Paint.Style.STROKE
        strokeWidth = 1.5f
    }
    val margin = 28f
    val titleBarH = 54f
    c.drawRect(margin, margin, pageW - margin, pageH - margin, borderPaint)
    c.drawLine(margin, pageH - margin - titleBarH, pageW - margin, pageH - margin - titleBarH, borderPaint)

    // Drawing viewport
    val drawLeft = margin + 24f
    val drawTop = margin + 24f
    val drawW = pageW - margin * 2 - 48f
    val drawH = pageH - margin * 2 - titleBarH - 48f
    val extW = (d.extent.maxX - d.extent.minX).coerceAtLeast(1.0)
    val extH = (d.extent.maxY - d.extent.minY).coerceAtLeast(1.0)
    val scale = min(drawW / extW.toFloat(), drawH / extH.toFloat())
    val ox = drawLeft + (drawW - extW.toFloat() * scale) / 2f - d.extent.minX.toFloat() * scale
    val oy = drawTop + (drawH - extH.toFloat() * scale) / 2f - d.extent.minY.toFloat() * scale
    fun sx(x: Double) = ox + x.toFloat() * scale
    fun sy(y: Double) = oy + y.toFloat() * scale

    val extWallPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#1D2733"); style = Paint.Style.FILL }
    val intWallPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#3A4654"); style = Paint.Style.FILL }
    for (r in d.walls) {
        c.drawRect(sx(r.x), sy(r.y), sx(r.x + r.w), sy(r.y + r.h), if (r.exterior) extWallPaint else intWallPaint)
    }

    val glassFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#E8F1F6"); style = Paint.Style.FILL }
    val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#1D2733"); style = Paint.Style.STROKE; strokeWidth = 1f }
    for (wi in d.windows) {
        val h2 = wi.t / 2.0
        if (wi.axis == Axis.H) {
            c.drawRect(sx(wi.a.x), sy(wi.a.y - h2), sx(wi.b.x), sy(wi.a.y + h2), glassFill)
            c.drawRect(sx(wi.a.x), sy(wi.a.y - h2), sx(wi.b.x), sy(wi.a.y + h2), linePaint)
        } else {
            c.drawRect(sx(wi.a.x - h2), sy(wi.a.y), sx(wi.a.x + h2), sy(wi.b.y), glassFill)
            c.drawRect(sx(wi.a.x - h2), sy(wi.a.y), sx(wi.a.x + h2), sy(wi.b.y), linePaint)
        }
        c.drawLine(sx(wi.a.x), sy(wi.a.y), sx(wi.b.x), sy(wi.b.y), linePaint)
    }

    val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#4A5866")
        style = Paint.Style.STROKE
        strokeWidth = 0.8f
        pathEffect = DashPathEffect(floatArrayOf(4f, 3f), 0f)
    }
    val leafPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#1D2733"); style = Paint.Style.STROKE; strokeWidth = 1.6f }
    for (door in d.doors) {
        c.drawLine(sx(door.hinge.x), sy(door.hinge.y), sx(door.leaf.x), sy(door.leaf.y), leafPaint)
        val rPx = door.r.toFloat() * scale
        val oval = RectF(sx(door.hinge.x) - rPx, sy(door.hinge.y) - rPx, sx(door.hinge.x) + rPx, sy(door.hinge.y) + rPx)
        val sweep = (door.a1 - door.a0).toFloat()
        c.drawArc(oval, door.a0.toFloat(), sweep, false, arcPaint)
    }

    val dimLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#4A5866"); style = Paint.Style.STROKE; strokeWidth = 0.7f }
    val dimTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#4A5866")
        textSize = 8f
        textAlign = Paint.Align.CENTER
        typeface = Typeface.MONOSPACE
    }
    for (dim in d.dims) {
        if (dim.axis == Axis.H) {
            c.drawLine(sx(dim.a), sy(dim.at), sx(dim.b), sy(dim.at), dimLinePaint)
            c.drawText(dim.text, sx((dim.a + dim.b) / 2.0), sy(dim.at) - 3f, dimTextPaint)
        } else {
            c.drawLine(sx(dim.at), sy(dim.a), sx(dim.at), sy(dim.b), dimLinePaint)
            c.save()
            val tx = sx(dim.at) - 4f
            val ty = sy((dim.a + dim.b) / 2.0)
            c.rotate(-90f, tx, ty)
            c.drawText(dim.text, tx, ty, dimTextPaint)
            c.restore()
        }
    }

    val roomTitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#1D2733")
        textSize = 9.5f
        textAlign = Paint.Align.CENTER
        typeface = Typeface.DEFAULT_BOLD
    }
    val roomSubPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#4A5866")
        textSize = 7.5f
        textAlign = Paint.Align.CENTER
    }
    for (r in d.rooms) {
        val cx = sx(r.x)
        val cy = sy(r.y)
        if (!r.name.isNullOrBlank()) c.drawText(r.name, cx, cy - 2f, roomTitlePaint)
        val sub = if (r.rectangular) "${feetLabel(r.w)} × ${feetLabel(r.d)} (${r.area} sf)" else "${r.area} sq ft"
        c.drawText(sub, cx, cy + 9f, roomSubPaint)
    }

    // Title block
    val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#1D2733")
        textSize = 15f
        typeface = Typeface.create(Typeface.SERIF, Typeface.ITALIC)
    }
    val metaPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#4A5866")
        textSize = 9f
        typeface = Typeface.MONOSPACE
    }
    val dateStr = SimpleDateFormat("MMM d, yyyy", Locale.US).format(Date())
    c.drawText("LotLines — ${d.name}", margin + 14f, pageH - margin - 30f, titlePaint)
    c.drawText(
        "ARCHITECTURAL FLOOR PLAN  ·  ${d.totalArea} SQ FT ENCLOSED  ·  8'-0\" CEILING  ·  $dateStr",
        margin + 14f,
        pageH - margin - 14f,
        metaPaint
    )

    // North arrow in top-right
    val nx = pageW - margin - 26f
    val ny = margin + 32f
    c.drawCircle(nx, ny, 12f, dimLinePaint)
    c.drawLine(nx, ny + 8f, nx, ny - 8f, leafPaint)
    c.drawText("N", nx, ny - 15f, dimTextPaint)

    pdf.finishPage(page)
    val bos = ByteArrayOutputStream()
    pdf.writeTo(bos)
    pdf.close()
    return bos.toByteArray()
}

fun exportObj3D(walls: Walls, projectName: String): ByteArray {
    val ftToM = 0.3048
    val rooms = computeRooms(walls)
    val roles = wallRoles(walls, rooms)
    val runs = mergeRuns(walls) { k, o -> roles[k] == roles[o] }
    val sb = StringBuilder()
    sb.appendLine("# LotLines 3D Model: ${asciiSafe(projectName)}")
    sb.appendLine("# Units: metres (1 ft = 0.3048 m)")
    var vCount = 0

    fun addBox(cx: Double, cy: Double, cz: Double, dx: Double, dy: Double, dz: Double) {
        val x0 = (cx - dx / 2.0) * ftToM
        val x1 = (cx + dx / 2.0) * ftToM
        val y0 = cy * ftToM
        val y1 = (cy + dy) * ftToM
        val z0 = (cz - dz / 2.0) * ftToM
        val z1 = (cz + dz / 2.0) * ftToM
        val pts = listOf(
            Triple(x0, y0, z0), Triple(x1, y0, z0), Triple(x1, y0, z1), Triple(x0, y0, z1),
            Triple(x0, y1, z0), Triple(x1, y1, z0), Triple(x1, y1, z1), Triple(x0, y1, z1)
        )
        for ((x, y, z) in pts) sb.appendLine("v ${fmtNum(x)} ${fmtNum(y)} ${fmtNum(z)}")
        val o = vCount
        val faces = listOf(
            intArrayOf(1, 2, 3, 4), intArrayOf(5, 8, 7, 6),
            intArrayOf(1, 5, 6, 2), intArrayOf(2, 6, 7, 3),
            intArrayOf(3, 7, 8, 4), intArrayOf(4, 8, 5, 1)
        )
        for (f in faces) sb.appendLine("f ${o + f[0]} ${o + f[1]} ${o + f[2]} ${o + f[3]}")
        vCount += 8
    }

    sb.appendLine("g Walls")
    for (run in runs) {
        val ext = roles[segKey(run.axis, run.x, run.y)] == WallRole.EXTERIOR
        val t = if (ext) EXTERIOR_T else INTERIOR_T
        fun addRunBox(z0: Double, h: Double, pad: Double) {
            val len = run.length + pad * 2.0
            if (run.axis == Axis.H) {
                addBox(run.x + run.length / 2.0, z0, run.y.toDouble(), len, h, t)
            } else {
                addBox(run.x.toDouble(), z0, run.y + run.length / 2.0, t, h, len)
            }
        }
        when (run.opening) {
            Opening.NONE -> addRunBox(0.0, WALL_H, t / 2.0)
            Opening.DOOR -> addRunBox(DOOR_H, WALL_H - DOOR_H, 0.0)
            Opening.WINDOW -> {
                addRunBox(0.0, WIN_SILL, 0.0)
                addRunBox(WIN_HEAD, WALL_H - WIN_HEAD, 0.0)
            }
        }
    }

    sb.appendLine("g Floor")
    for (r in rooms) {
        for (rect in decomposeRectangles(r.cells)) {
            val w = (rect.maxX - rect.minX).toDouble()
            val d = (rect.maxY - rect.minY).toDouble()
            addBox(rect.minX + w / 2.0, -0.35, rect.minY + d / 2.0, w, 0.35, d)
        }
    }
    return sb.toString().toByteArray(Charsets.UTF_8)
}

private const val IFC_GUID_CHARS = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz_$"

private fun ifcGuid(seed: String, counter: Int): String {
    var h = 0x811c9dc5.toInt()
    for (ch in seed) h = (h xor ch.code) * 16777619
    val sb = StringBuilder(22)
    sb.append(IFC_GUID_CHARS[(h ushr 0).toUInt().toInt().and(3)])
    for (i in 1 until 16) {
        h = ((h xor (h ushr 15)) * 2246822519.toInt()) + i
        sb.append(IFC_GUID_CHARS[h and 63])
    }
    var c = counter
    val tail = CharArray(6)
    for (i in 5 downTo 0) {
        tail[i] = IFC_GUID_CHARS[c and 63]
        c /= 64
    }
    sb.append(tail)
    return sb.toString()
}

fun exportIfc4(walls: Walls, labels: List<RoomLabel>, projectName: String): ByteArray {
    val lines = mutableListOf<String>()
    var id = 0
    fun add(body: String): String {
        lines.add("#${++id}=$body;")
        return "#$id"
    }
    fun str(s: String) = "'${asciiSafe(s).replace("\\", "\\\\").replace("'", "''")}'"
    fun real(v: Double): String {
        val s = fmtNum(v)
        return if ('.' in s || 'E' in s || 'e' in s) s else "$s."
    }

    val name = projectName.trim().ifEmpty { "LotLines plan" }
    var g = 0
    fun guid() = str(ifcGuid(name, g++))

    fun pt3(x: Double, y: Double, z: Double) = add("IFCCARTESIANPOINT((${real(x)},${real(y)},${real(z)}))")
    val origin = pt3(0.0, 0.0, 0.0)
    val zDir = add("IFCDIRECTION((0.,0.,1.))")
    val xDir = add("IFCDIRECTION((1.,0.,0.))")
    val world = add("IFCAXIS2PLACEMENT3D($origin,$zDir,$xDir)")
    val ctx = add("IFCGEOMETRICREPRESENTATIONCONTEXT($,'Model',3,1.E-05,$world,$)")
    val body = add("IFCGEOMETRICREPRESENTATIONSUBCONTEXT('Body','Model',*,*,*,*,$ctx,$,.MODEL_VIEW.,$)")
    val origin2 = add("IFCCARTESIANPOINT((0.,0.))")
    val xDir2 = add("IFCDIRECTION((1.,0.))")
    val center2 = add("IFCAXIS2PLACEMENT2D($origin2,$xDir2)")

    val metre = add("IFCSIUNIT(*,.LENGTHUNIT.,$,.METRE.)")
    val sqm = add("IFCSIUNIT(*,.AREAUNIT.,$,.SQUARE_METRE.)")
    val rad = add("IFCSIUNIT(*,.PLANEANGLEUNIT.,$,.RADIAN.)")
    val lenDim = add("IFCDIMENSIONALEXPONENTS(1,0,0,0,0,0,0)")
    val areaDim = add("IFCDIMENSIONALEXPONENTS(2,0,0,0,0,0,0)")
    val ftFactor = add("IFCMEASUREWITHUNIT(IFCLENGTHMEASURE(0.3048),$metre)")
    val foot = add("IFCCONVERSIONBASEDUNIT($lenDim,.LENGTHUNIT.,'FOOT',$ftFactor)")
    val sqftFactor = add("IFCMEASUREWITHUNIT(IFCAREAMEASURE(0.09290304),$sqm)")
    val sqft = add("IFCCONVERSIONBASEDUNIT($areaDim,.AREAUNIT.,'SQUARE FOOT',$sqftFactor)")
    val units = add("IFCUNITASSIGNMENT(($foot,$sqft,$rad))")

    val project = add("IFCPROJECT(${guid()},$,${str(name)},'Created with LotLines Android',$,$,$,($ctx),$units)")
    val sitePl = add("IFCLOCALPLACEMENT($,$world)")
    val site = add("IFCSITE(${guid()},$,'Site',$,$,$sitePl,$,$,.ELEMENT.,$,$,$,$,$)")
    val bldgPl = add("IFCLOCALPLACEMENT($sitePl,$world)")
    val building = add("IFCBUILDING(${guid()},$,${str(name)},$,$,$bldgPl,$,$,.ELEMENT.,$,$,$)")
    val storeyPl = add("IFCLOCALPLACEMENT($bldgPl,$world)")
    val storey = add("IFCBUILDINGSTOREY(${guid()},$,'Level 1',$,$,$storeyPl,$,$,.ELEMENT.,0.)")
    add("IFCRELAGGREGATES(${guid()},$,$,$,$project,($site))")
    add("IFCRELAGGREGATES(${guid()},$,$,$,$site,($building))")
    add("IFCRELAGGREGATES(${guid()},$,$,$,$building,($storey))")

    data class Box(val cx: Double, val cy: Double, val dx: Double, val dy: Double, val z0: Double, val h: Double)
    fun boxShape(boxes: List<Box>): String {
        val solids = boxes.map { b ->
            val prof = add("IFCRECTANGLEPROFILEDEF(.AREA.,$,$center2,${real(b.dx)},${real(b.dy)})")
            val pos = add("IFCAXIS2PLACEMENT3D(${pt3(b.cx, -b.cy, b.z0)},$zDir,$xDir)")
            add("IFCEXTRUDEDAREASOLID($prof,$pos,$zDir,${real(b.h)})")
        }
        val rep = add("IFCSHAPEREPRESENTATION($body,'Body','SweptSolid',(${solids.joinToString(",")}))")
        return add("IFCPRODUCTDEFINITIONSHAPE($,$,($rep))")
    }
    fun place() = add("IFCLOCALPLACEMENT($storeyPl,$world)")
    fun along(run: WallRun, from: Double, to: Double, t: Double, z0: Double, h: Double): Box {
        val len = to - from
        return if (run.axis == Axis.H) Box(run.x + from + len / 2.0, run.y.toDouble(), len, t, z0, h)
        else Box(run.x.toDouble(), run.y + from + len / 2.0, t, len, z0, h)
    }

    val rooms = computeRooms(walls)
    val roles = wallRoles(walls, rooms)
    val runs = mergeRuns(walls) { k, o -> roles[k] == roles[o] }
    val contained = mutableListOf<String>()
    for (run in runs) {
        val ext = roles[segKey(run.axis, run.x, run.y)] == WallRole.EXTERIOR
        val t = if (ext) EXTERIOR_T else INTERIOR_T
        val kind = if (ext) "Exterior wall" else "Interior wall"
        fun wall(boxes: List<Box>, label: String) {
            contained.add(add("IFCWALL(${guid()},$,${str(label)},$,$,${place()},${boxShape(boxes)},$,.STANDARD.)"))
        }
        when (run.opening) {
            Opening.NONE -> wall(listOf(along(run, -t / 2.0, run.length + t / 2.0, t, 0.0, WALL_H)), kind)
            Opening.DOOR -> {
                wall(listOf(along(run, 0.0, run.length.toDouble(), t, DOOR_H, WALL_H - DOOR_H)), "$kind (door head)")
                contained.add(
                    add("IFCDOOR(${guid()},$,'Door',$,$,${place()},${boxShape(listOf(along(run, 0.1, run.length - 0.1, 0.15, 0.0, DOOR_H - 0.05)))},$,${real(DOOR_H)},${real(run.length.toDouble())},.DOOR.,.SINGLE_SWING_LEFT.,$)")
                )
            }
            Opening.WINDOW -> {
                wall(
                    listOf(
                        along(run, 0.0, run.length.toDouble(), t, 0.0, WIN_SILL),
                        along(run, 0.0, run.length.toDouble(), t, WIN_HEAD, WALL_H - WIN_HEAD)
                    ),
                    "$kind (window sill + head)"
                )
                contained.add(
                    add("IFCWINDOW(${guid()},$,'Window',$,$,${place()},${boxShape(listOf(along(run, 0.1, run.length - 0.1, 0.1, WIN_SILL, WIN_HEAD - WIN_SILL)))},$,${real(WIN_HEAD - WIN_SILL)},${real(run.length.toDouble())},.WINDOW.,.SINGLE_PANEL.,$)")
                )
            }
        }
    }

    val assigned = assignRoomLabels(rooms, labels)
    val spaces = rooms.map { r ->
        val label = assigned[r.id]?.let { labels[it].name } ?: "Room ${r.id + 1}"
        val boxes = decomposeRectangles(r.cells).map { b ->
            val w = (b.maxX - b.minX).toDouble()
            val d = (b.maxY - b.minY).toDouble()
            Box(b.minX + w / 2.0, b.minY + d / 2.0, w, d, 0.0, WALL_H)
        }
        add("IFCSPACE(${guid()},$,${str(label.take(60))},${str("${r.area} sq ft")},$,${place()},${boxShape(boxes)},${str(label.take(60))},.ELEMENT.,.INTERNAL.,$)")
    }
    if (spaces.isNotEmpty()) add("IFCRELAGGREGATES(${guid()},$,$,$,$storey,(${spaces.joinToString(",")}))")
    if (contained.isNotEmpty()) add("IFCRELCONTAINEDINSPATIALSTRUCTURE(${guid()},$,$,$,(${contained.joinToString(",")}),$storey)")

    val stamp = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).format(Date())
    val header = listOf(
        "ISO-10303-21;",
        "HEADER;",
        "FILE_DESCRIPTION(('ViewDefinition [ReferenceView_V1.2]'),'2;1');",
        "FILE_NAME(${str("$name.ifc")},'$stamp',(''),(''),'LotLines','LotLines','');",
        "FILE_SCHEMA(('IFC4'));",
        "ENDSEC;",
        "DATA;"
    )
    return (header + lines + listOf("ENDSEC;", "END-ISO-10303-21;", "")).joinToString("\n").toByteArray(Charsets.UTF_8)
}

fun renderBlueprintPng(d: DrawingModel, widthPx: Int = 1600, heightPx: Int = 1200): ByteArray {
    val bmp = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
    val c = Canvas(bmp)
    c.drawColor(Color.parseColor("#EFE6D4"))

    val pad = 96f
    val extW = (d.extent.maxX - d.extent.minX).coerceAtLeast(1.0)
    val extH = (d.extent.maxY - d.extent.minY).coerceAtLeast(1.0)
    val scale = min((widthPx - pad * 2) / extW.toFloat(), (heightPx - pad * 2 - 70f) / extH.toFloat())
    val ox = (widthPx - extW.toFloat() * scale) / 2f - d.extent.minX.toFloat() * scale
    val oy = (heightPx - 60f - extH.toFloat() * scale) / 2f - d.extent.minY.toFloat() * scale
    fun sx(x: Double) = ox + x.toFloat() * scale
    fun sy(y: Double) = oy + y.toFloat() * scale

    // Grid
    val gridPaint = Paint().apply { color = Color.parseColor("#D4CBB6"); strokeWidth = 1f }
    val majorPaint = Paint().apply { color = Color.parseColor("#B9AE96"); strokeWidth = 1.5f }
    val xStart = d.extent.minX.toInt() - 4
    val xEnd = d.extent.maxX.toInt() + 4
    val yStart = d.extent.minY.toInt() - 4
    val yEnd = d.extent.maxY.toInt() + 4
    for (x in xStart..xEnd) {
        c.drawLine(sx(x.toDouble()), 0f, sx(x.toDouble()), heightPx.toFloat(), if (x % 4 == 0) majorPaint else gridPaint)
    }
    for (y in yStart..yEnd) {
        c.drawLine(0f, sy(y.toDouble()), widthPx.toFloat(), sy(y.toDouble()), if (y % 4 == 0) majorPaint else gridPaint)
    }

    val extPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#2A2722"); style = Paint.Style.FILL }
    val intPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#423D36"); style = Paint.Style.FILL }
    for (r in d.walls) c.drawRect(sx(r.x), sy(r.y), sx(r.x + r.w), sy(r.y + r.h), if (r.exterior) extPaint else intPaint)

    val winPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#4F6D78"); style = Paint.Style.STROKE; strokeWidth = 4f }
    for (wi in d.windows) c.drawLine(sx(wi.a.x), sy(wi.a.y), sx(wi.b.x), sy(wi.b.y), winPaint)

    val doorPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#6B5344"); style = Paint.Style.STROKE; strokeWidth = 4f }
    val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#6B5344")
        style = Paint.Style.STROKE
        strokeWidth = 2f
        pathEffect = DashPathEffect(floatArrayOf(10f, 8f), 0f)
    }
    for (door in d.doors) {
        c.drawLine(sx(door.hinge.x), sy(door.hinge.y), sx(door.leaf.x), sy(door.leaf.y), doorPaint)
        val rPx = door.r.toFloat() * scale
        val oval = RectF(sx(door.hinge.x) - rPx, sy(door.hinge.y) - rPx, sx(door.hinge.x) + rPx, sy(door.hinge.y) + rPx)
        c.drawArc(oval, door.a0.toFloat(), (door.a1 - door.a0).toFloat(), false, arcPaint)
    }

    val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#1C1A16")
        textSize = 24f
        textAlign = Paint.Align.CENTER
        typeface = Typeface.DEFAULT_BOLD
    }
    val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#575046")
        textSize = 18f
        textAlign = Paint.Align.CENTER
        typeface = Typeface.MONOSPACE
    }
    for (r in d.rooms) {
        if (!r.name.isNullOrBlank()) c.drawText(r.name, sx(r.x), sy(r.y) - 6f, labelPaint)
        val dimText = if (r.rectangular) "${feetLabel(r.w)} × ${feetLabel(r.d)}" else "${r.area} sq ft"
        c.drawText(dimText, sx(r.x), sy(r.y) + 20f, subPaint)
    }

    val footerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#1C1A16")
        textSize = 22f
        typeface = Typeface.MONOSPACE
    }
    c.drawText("LotLines · ${d.name} · ${d.totalArea} sq ft", 40f, heightPx - 28f, footerPaint)

    val bos = ByteArrayOutputStream()
    bmp.compress(Bitmap.CompressFormat.PNG, 95, bos)
    bmp.recycle()
    return bos.toByteArray()
}

fun shareExportBytes(
    context: Context,
    bytes: ByteArray,
    fileName: String,
    mimeType: String
): Intent {
    val dir = File(context.cacheDir, "exports").apply { mkdirs() }
    val clean = fileName.replace(Regex("[^a-zA-Z0-9._-]+"), "_")
    val file = File(dir, clean)
    file.writeBytes(bytes)
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    val send = Intent(Intent.ACTION_SEND).apply {
        type = mimeType
        putExtra(Intent.EXTRA_STREAM, uri)
        putExtra(Intent.EXTRA_SUBJECT, clean)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    return Intent.createChooser(send, "Share $clean")
}
