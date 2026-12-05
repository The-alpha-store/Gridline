package com.willkez.sheets.grid

import android.graphics.Paint
import android.graphics.Typeface
import android.text.Layout as TextLayout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.willkez.sheets.bridge.RenderCell
import com.willkez.sheets.ui.*
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** Where a long press or a tap on the selection wants a menu. Pixel position inside the canvas. */
sealed interface MenuTarget {
    val x: Float
    val y: Float
    data class Cell(override val x: Float, override val y: Float) : MenuTarget
    data class Column(val c: Int, override val x: Float, override val y: Float) : MenuTarget
    data class Row(val r: Int, override val x: Float, override val y: Float) : MenuTarget
}

private sealed interface Hit {
    data class Cell(val r: Int, val c: Int) : Hit
    data class ColHead(val c: Int) : Hit
    data class RowHead(val r: Int) : Hit
    data class ColEdge(val c: Int) : Hit
    data class RowEdge(val r: Int) : Hit
    /** 0 = top-left selection handle, 1 = bottom-right one, 2 = fill handle. */
    data class Handle(val kind: Int) : Hit
    data object Corner : Hit
    data object None : Hit
}

private class Resize(val isCol: Boolean, val index: Int, var sizePx: Float)

/**
 * The sheet. It paints only what the engine says is visible (borders, fills, merges, conditional formats, number-format
 * colours…) and turns touches into engine commands: tap selects, tap again or double-tap edits, drag scrolls, two
 * fingers zoom, header taps select whole columns/rows, header edges resize, handles extend the selection or fill.
 */
@Composable
fun SheetCanvas(m: EditorModel, onMenu: (MenuTarget) -> Unit, modifier: Modifier = Modifier) {
    val density = LocalDensity.current.density
    val scope = rememberCoroutineScope()
    val headW = 44f * density
    val headH = 28f * density
    var size by remember { mutableStateOf(IntSize.Zero) }
    var resize by remember { mutableStateOf<Resize?>(null) }
    val paint = remember { TextPaint(Paint.ANTI_ALIAS_FLAG) }
    val flingJob = remember { arrayOfNulls<Job>(1) }

    // Colours (read here so the canvas redraws when the theme changes).
    val cInk = Ink; val cSurf = Surf; val cHair = Hairline; val cSoft = Soft; val cSoftOn = SoftOn; val cMuted = Muted; val cAccent = WordBlue

    val pxPerSheet = density * m.scale

    // The size of the view in sheet pixels tells the engine how much to send.
    LaunchedEffect(size, m.zoom, density) {
        if (size.width > 0) {
            m.viewW = (size.width - headW) / pxPerSheet
            m.viewH = (size.height - headH) / pxPerSheet
            m.requestFrame()
        }
    }
    LaunchedEffect(m.scrollX, m.scrollY) { if (!m.frameCovers()) m.requestFrame() }

    // Keep the active cell in view after a keyboard-style move.
    var handledTick by remember { mutableIntStateOf(m.revealTick) }
    LaunchedEffect(m.sel, m.layout) {
        if (m.revealTick != handledTick) {
            handledTick = m.revealTick
            val lay = m.layout ?: return@LaunchedEffect
            val x0 = lay.colX(m.sel.col); val x1 = lay.colX(m.sel.col + 1)
            val y0 = lay.rowY(m.sel.row); val y1 = lay.rowY(m.sel.row + 1)
            if (x0 < m.scrollX) m.scrollX = max(0f, x0 - 8f) else if (x1 > m.scrollX + m.viewW) m.scrollX = x1 - m.viewW + 8f
            if (y0 < m.scrollY) m.scrollY = max(0f, y0 - 4f) else if (y1 > m.scrollY + m.viewH) m.scrollY = y1 - m.viewH + 4f
        }
    }

    fun maxScrollX() = max(0f, (m.frame?.extentW ?: 0f) - m.viewW)
    fun maxScrollY() = max(0f, (m.frame?.extentH ?: 0f) - m.viewH)
    fun scrollByPx(dx: Float, dy: Float) {
        m.scrollX = (m.scrollX + dx / pxPerSheet).coerceIn(0f, maxScrollX())
        m.scrollY = (m.scrollY + dy / pxPerSheet).coerceIn(0f, maxScrollY())
    }
    fun sxOf(x: Float) = headW + (x - m.scrollX) * pxPerSheet
    fun syOf(y: Float) = headH + (y - m.scrollY) * pxPerSheet

    fun hit(p: Offset): Hit {
        val lay = m.layout
        val s = m.preview ?: m.sel
        if (lay != null && m.draft == null) {
            val l = sxOf(lay.colX(s.c0)); val r = sxOf(lay.colX(s.c1 + 1))
            val t = syOf(lay.rowY(s.r0)); val b = syOf(lay.rowY(s.r1 + 1))
            val reach = 20f * density
            fun near(cx: Float, cy: Float) = (p - Offset(cx, cy)).getDistance() < reach
            if (!s.wholeColumns && !s.wholeRows) {
                if (near(r + 14f * density, b + 14f * density)) return Hit.Handle(2)
                if (near(r, b)) return Hit.Handle(1)
                if (!s.isSingle && near(l, t)) return Hit.Handle(0)
            }
        }
        if (lay == null) return Hit.None
        val edge = 11f * density
        if (p.y < headH && p.x < headW) return Hit.Corner
        if (p.y < headH) {
            val c = lay.colAt(m.scrollX + (p.x - headW) / pxPerSheet)
            if (abs(p.x - sxOf(lay.colX(c + 1))) < edge) return Hit.ColEdge(c)
            if (c > 0 && abs(p.x - sxOf(lay.colX(c))) < edge) return Hit.ColEdge(c - 1)
            return Hit.ColHead(c)
        }
        if (p.x < headW) {
            val r = lay.rowAt(m.scrollY + (p.y - headH) / pxPerSheet)
            if (abs(p.y - syOf(lay.rowY(r + 1))) < edge) return Hit.RowEdge(r)
            if (r > 0 && abs(p.y - syOf(lay.rowY(r))) < edge) return Hit.RowEdge(r - 1)
            return Hit.RowHead(r)
        }
        return Hit.Cell(lay.rowAt(m.scrollY + (p.y - headH) / pxPerSheet), lay.colAt(m.scrollX + (p.x - headW) / pxPerSheet))
    }

    var lastTapAt = remember { longArrayOf(0L) }
    var lastTapCell = remember { intArrayOf(-1, -1) }

    Canvas(
        modifier.fillMaxSize().onSizeChanged { size = it }.pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                flingJob[0]?.cancel()
                val start = down.position
                val h = hit(start)
                val slop = viewConfiguration.touchSlop
                val lay = m.layout

                // ---- gestures that start on a handle or a header edge: they own the touch from the first moment
                when (h) {
                    is Hit.Handle -> {
                        down.consume()
                        val s0 = m.sel
                        dragUntilUp(down) { pos ->
                            val l = m.layout ?: return@dragUntilUp
                            val r = l.rowAt(m.scrollY + (pos.y - headH) / pxPerSheet).coerceAtLeast(0)
                            val c = l.colAt(m.scrollX + (pos.x - headW) / pxPerSheet).coerceAtLeast(0)
                            m.preview = when (h.kind) {
                                0 -> Sel(s0.row, s0.col, min(r, s0.r1), min(c, s0.c1), s0.r1, s0.c1)
                                1 -> Sel(s0.row, s0.col, s0.r0, s0.c0, max(r, s0.r0), max(c, s0.c0))
                                else -> fillTarget(m, s0, pos, ::sxOf, ::syOf, r, c)
                            }
                        }
                        val target = m.preview
                        m.preview = null
                        if (target != null) {
                            if (h.kind == 2) { if (target != s0) m.autoFill(s0, target) }
                            else {
                                val keepActive = target.contains(s0.row, s0.col)
                                m.select(target.r0, target.c0, target.r1, target.c1, if (keepActive) s0.row else target.r0, if (keepActive) s0.col else target.c0)
                            }
                        }
                        return@awaitEachGesture
                    }
                    is Hit.ColEdge -> {
                        down.consume()
                        val x0 = sxOf(lay?.colX(h.c) ?: 0f)
                        val rz = Resize(true, h.c, lay?.colW(h.c) ?: 64f)
                        resize = rz
                        dragUntilUp(down) { pos -> rz.sizePx = max(0f, (pos.x - x0) / pxPerSheet); resize = Resize(true, h.c, rz.sizePx) }
                        resize = null
                        m.resizeColumn(h.c, rz.sizePx)
                        return@awaitEachGesture
                    }
                    is Hit.RowEdge -> {
                        down.consume()
                        val y0 = syOf(lay?.rowY(h.r) ?: 0f)
                        val rz = Resize(false, h.r, lay?.rowH(h.r) ?: 20f)
                        resize = rz
                        dragUntilUp(down) { pos -> rz.sizePx = max(0f, (pos.y - y0) / pxPerSheet); resize = Resize(false, h.r, rz.sizePx) }
                        resize = null
                        m.resizeRow(h.r, rz.sizePx)
                        return@awaitEachGesture
                    }
                    else -> Unit
                }

                // ---- otherwise: tap, long press, scroll, or pinch. Wait to see which.
                val tracker = VelocityTracker()
                tracker.addPosition(down.uptimeMillis, start)
                // 1 = released, 2 = moved past the slop, 3 = a second finger came down, null = held long enough
                val first: Int? = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                    var result = 0
                    while (result == 0) {
                        val e = awaitPointerEvent()
                        if (e.changes.count { it.pressed } >= 2) { result = 3; break }
                        val ch = e.changes.firstOrNull { it.id == down.id } ?: break
                        if (!ch.pressed) { result = 1; break }
                        if ((ch.position - start).getDistance() > slop) result = 2
                    }
                    result
                }

                when (first) {
                    null -> { // long press
                        down.consume()
                        when (h) {
                            is Hit.Cell -> {
                                if (!m.sel.contains(h.r, h.c)) m.selectCell(h.r, h.c)
                                var moved = false
                                val a = Offset(h.c.toFloat(), h.r.toFloat())
                                dragUntilUp(down) { pos ->
                                    val l = m.layout ?: return@dragUntilUp
                                    if ((pos - start).getDistance() > slop) moved = true
                                    if (moved) {
                                        val r = l.rowAt(m.scrollY + (pos.y - headH) / pxPerSheet)
                                        val c = l.colAt(m.scrollX + (pos.x - headW) / pxPerSheet)
                                        m.preview = Sel(a.y.toInt(), a.x.toInt(), min(a.y.toInt(), r), min(a.x.toInt(), c), max(a.y.toInt(), r), max(a.x.toInt(), c))
                                    }
                                }
                                val p = m.preview
                                m.preview = null
                                if (moved && p != null) m.select(p.r0, p.c0, p.r1, p.c1, a.y.toInt(), a.x.toInt())
                                else onMenu(MenuTarget.Cell(start.x, start.y))
                            }
                            is Hit.ColHead -> { if (!(m.sel.wholeColumns && h.c in m.sel.c0..m.sel.c1)) m.selectColumns(h.c, h.c); awaitUp(down); onMenu(MenuTarget.Column(h.c, start.x, start.y)) }
                            is Hit.RowHead -> { if (!(m.sel.wholeRows && h.r in m.sel.r0..m.sel.r1)) m.selectRows(h.r, h.r); awaitUp(down); onMenu(MenuTarget.Row(h.r, start.x, start.y)) }
                            else -> Unit
                        }
                    }
                    1 -> { // tap
                        val now = System.currentTimeMillis()
                        when (h) {
                            is Hit.Cell -> {
                                val double = now - lastTapAt[0] < 320 && lastTapCell[0] == h.r && lastTapCell[1] == h.c
                                val already = m.sel.isSingle && m.sel.row == h.r && m.sel.col == h.c
                                when {
                                    double -> { m.selectCell(h.r, h.c); m.startEditing() }
                                    already -> onMenu(MenuTarget.Cell(start.x, start.y))
                                    else -> m.selectCell(h.r, h.c)
                                }
                                lastTapAt[0] = now; lastTapCell[0] = h.r; lastTapCell[1] = h.c
                            }
                            is Hit.ColHead -> m.selectColumns(h.c, h.c)
                            is Hit.RowHead -> m.selectRows(h.r, h.r)
                            is Hit.Corner -> m.select(0, 0, MAX_ROW, MAX_COL, 0, 0)
                            else -> Unit
                        }
                    }
                    else -> { // 2 or 3: a drag on the headers selects several; anywhere else scrolls and zooms
                        if (first == 2 && (h is Hit.ColHead || h is Hit.RowHead)) {
                            val anchor = if (h is Hit.ColHead) h.c else (h as Hit.RowHead).r
                            dragUntilUp(down) { pos ->
                                val l = m.layout ?: return@dragUntilUp
                                if (h is Hit.ColHead) {
                                    val c = l.colAt(m.scrollX + (pos.x - headW) / pxPerSheet)
                                    m.preview = Sel(0, min(anchor, c), 0, min(anchor, c), MAX_ROW, max(anchor, c))
                                } else {
                                    val r = l.rowAt(m.scrollY + (pos.y - headH) / pxPerSheet)
                                    m.preview = Sel(min(anchor, r), 0, min(anchor, r), 0, max(anchor, r), MAX_COL)
                                }
                            }
                            val p = m.preview
                            m.preview = null
                            if (p != null) { if (h is Hit.ColHead) m.selectColumns(p.c0, p.c1) else m.selectRows(p.r0, p.r1) }
                        } else {
                            var lastSpan = 0f
                            var anyPinch = false
                            while (true) {
                                val e = awaitPointerEvent()
                                val pressed = e.changes.filter { it.pressed }
                                if (pressed.isEmpty()) break
                                if (pressed.size >= 2) {
                                    val a = pressed[0].position; val b = pressed[1].position
                                    val span = (a - b).getDistance()
                                    val centre = (a + b) / 2f
                                    if (lastSpan > 0f && span > 0f) {
                                        val oldScale = pxPerSheet
                                        val sheetX = m.scrollX + (centre.x - headW) / oldScale
                                        val sheetY = m.scrollY + (centre.y - headH) / oldScale
                                        m.setZoomLive(m.zoom * span / lastSpan)
                                        val newScale = density * m.scale
                                        m.scrollX = (sheetX - (centre.x - headW) / newScale).coerceIn(0f, maxScrollX())
                                        m.scrollY = (sheetY - (centre.y - headH) / newScale).coerceIn(0f, maxScrollY())
                                    }
                                    lastSpan = span
                                    anyPinch = true
                                    e.changes.forEach { it.consume() }
                                } else {
                                    lastSpan = 0f
                                    val ch = pressed[0]
                                    tracker.addPosition(ch.uptimeMillis, ch.position)
                                    val d = ch.position - ch.previousPosition
                                    if (d != Offset.Zero) { scrollByPx(-d.x, -d.y); ch.consume() }
                                }
                            }
                            if (anyPinch) m.requestFrame()
                            else {
                                val v = tracker.calculateVelocity()
                                flingJob[0] = scope.launch {
                                    var vx = v.x; var vy = v.y
                                    var last = androidx.compose.runtime.withFrameNanos { it }
                                    while (abs(vx) > 60f || abs(vy) > 60f) {
                                        val now = androidx.compose.runtime.withFrameNanos { it }
                                        val dt = (now - last) / 1_000_000_000f
                                        last = now
                                        scrollByPx(-vx * dt, -vy * dt)
                                        val k = exp(-3.4f * dt)
                                        vx *= k; vy *= k
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
    ) {
        val lay = m.layout
        drawRect(cSurf)
        if (lay == null) return@Canvas
        drawSheet(m, lay, density, pxPerSheet, headW, headH, paint, cInk, cSurf, cHair, cSoft, cSoftOn, cMuted, cAccent, resize)
    }
}

// ---- touch helpers ----------------------------------------------------------------------------------------------------

/** Follows the pointer that went down until it lifts, calling `onMove` with each position. */
private suspend fun AwaitPointerEventScope.dragUntilUp(down: PointerInputChange, onMove: (Offset) -> Unit) {
    while (true) {
        val e = awaitPointerEvent()
        val ch = e.changes.firstOrNull { it.id == down.id } ?: return
        if (!ch.pressed) { ch.consume(); return }
        onMove(ch.position)
        ch.consume()
    }
}

private suspend fun AwaitPointerEventScope.awaitUp(down: PointerInputChange) = dragUntilUp(down) { }

/** The area an AutoFill drag would fill: down or right (or up/left) from the selection, whichever the finger went further. */
private fun fillTarget(m: EditorModel, s: Sel, pos: Offset, sx: (Float) -> Float, sy: (Float) -> Float, r: Int, c: Int): Sel? {
    val lay = m.layout ?: return null
    val right = sx(lay.colX(s.c1 + 1)); val bottom = sy(lay.rowY(s.r1 + 1))
    val left = sx(lay.colX(s.c0)); val top = sy(lay.rowY(s.r0))
    val dRight = pos.x - right; val dDown = pos.y - bottom
    val dLeft = left - pos.x; val dUp = top - pos.y
    val best = maxOf(dRight, dDown, dLeft, dUp)
    if (best <= 0f) return null
    return when (best) {
        dDown -> Sel(s.row, s.col, s.r0, s.c0, max(r, s.r1), s.c1)
        dRight -> Sel(s.row, s.col, s.r0, s.c0, s.r1, max(c, s.c1))
        dUp -> Sel(s.row, s.col, min(r, s.r0), s.c0, s.r1, s.c1)
        else -> Sel(s.row, s.col, s.r0, min(c, s.c0), s.r1, s.c1)
    }
}

// ---- painting ----------------------------------------------------------------------------------------------------------

private fun argb(rgb: Int, fallback: Color): Color = if (rgb < 0) fallback else Color(0xFF000000.toInt() or rgb)

private fun DrawScope.drawSheet(
    m: EditorModel, lay: Layout, density: Float, k: Float, headW: Float, headH: Float, paint: TextPaint,
    ink: Color, surf: Color, hair: Color, soft: Color, softOn: Color, muted: Color, accent: Color, resize: Resize?,
) {
    val f = lay.f
    val w = size.width; val h = size.height
    fun sx(x: Float) = headW + (x - m.scrollX) * k
    fun sy(y: Float) = headH + (y - m.scrollY) * k
    val sel = m.preview ?: m.sel
    val hairPx = max(1f, density * 0.6f)

    clipRect(headW, headH, w, h) {
        // gridlines
        if (f.gridlines) {
            for (i in 0..f.colSizes.size) { val x = sx(lay.colPos[i]); if (x in headW..w) drawLine(hair, Offset(x, headH), Offset(x, h), hairPx) }
            for (i in 0..f.rowSizes.size) { val y = sy(lay.rowPos[i]); if (y in headH..h) drawLine(hair, Offset(headW, y), Offset(w, y), hairPx) }
        }
        // fills, then data bars
        for (c in f.cells) {
            val r0 = c.row.toInt(); val c0 = c.col.toInt()
            val l = sx(lay.colX(c0)); val t = sy(lay.rowY(r0))
            val rr = sx(lay.colX(c0 + c.spanCols.toInt())); val b = sy(lay.rowY(r0 + c.spanRows.toInt()))
            if (rr < headW || l > w || b < headH || t > h) continue
            if (c.bg >= 0) drawRect(argb(c.bg, surf), Offset(l, t), Size(rr - l, b - t))
            if (c.barFrac > 0f) drawRect(argb(c.barColor, accent).copy(alpha = 0.55f), Offset(l + 2 * density, t + 3 * density), Size((rr - l - 4 * density) * c.barFrac, b - t - 6 * density))
        }
        // text, icons
        drawIntoCanvas { canvas ->
            val nc = canvas.nativeCanvas
            for (c in f.cells) paintCell(nc, lay, c, ::sx, ::sy, density, k, paint, ink, w, h, headW, headH)
        }
        // borders
        for (c in f.cells) {
            val r0 = c.row.toInt(); val c0 = c.col.toInt()
            val l = sx(lay.colX(c0)); val t = sy(lay.rowY(r0))
            val rr = sx(lay.colX(c0 + c.spanCols.toInt())); val b = sy(lay.rowY(r0 + c.spanRows.toInt()))
            if (rr < headW || l > w || b < headH || t > h) continue
            drawEdge(c.left, Offset(l, t), Offset(l, b), density, ink)
            drawEdge(c.right, Offset(rr, t), Offset(rr, b), density, ink)
            drawEdge(c.top, Offset(l, t), Offset(rr, t), density, ink)
            drawEdge(c.bottom, Offset(l, b), Offset(rr, b), density, ink)
        }
        // selection
        val l = sx(lay.colX(sel.c0)); val rr = sx(lay.colX(sel.c1 + 1))
        val t = sy(lay.rowY(sel.r0)); val b = sy(lay.rowY(sel.r1 + 1))
        if (!sel.isSingle) drawRect(accent.copy(alpha = 0.14f), Offset(l, t), Size(rr - l, b - t))
        drawRect(accent, Offset(l, t), Size(rr - l, b - t), style = androidx.compose.ui.graphics.drawscope.Stroke(width = 2f * density))
        if (m.preview != null) drawRect(accent, Offset(l, t), Size(rr - l, b - t), style = androidx.compose.ui.graphics.drawscope.Stroke(width = 2f * density, pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f, 10f))))
        if (!sel.wholeColumns && !sel.wholeRows && m.draft == null) {
            val rad = 7f * density
            if (!sel.isSingle) { drawCircle(Color.White, rad + 1.5f * density, Offset(l, t)); drawCircle(accent, rad, Offset(l, t)) }
            drawCircle(Color.White, rad + 1.5f * density, Offset(rr, b)); drawCircle(accent, rad, Offset(rr, b))
            val fx = rr + 14f * density; val fy = b + 14f * density
            drawRect(Color.White, Offset(fx - rad - 1.5f * density, fy - rad - 1.5f * density), Size((rad + 1.5f * density) * 2, (rad + 1.5f * density) * 2))
            drawRect(accent, Offset(fx - rad, fy - rad), Size(rad * 2, rad * 2))
        }
        // resize guide
        if (resize != null) {
            if (resize.isCol) { val x = sx(lay.colX(resize.index)) + resize.sizePx * k; drawLine(accent, Offset(x, headH), Offset(x, h), 2f * density) }
            else { val y = sy(lay.rowY(resize.index)) + resize.sizePx * k; drawLine(accent, Offset(headW, y), Offset(w, y), 2f * density) }
        }
    }

    // headers, drawn over the cells so they stay put while the sheet scrolls under them
    if (f.headings) {
        drawRect(soft, Offset(0f, 0f), Size(w, headH))
        drawRect(soft, Offset(0f, 0f), Size(headW, h))
        paint.typeface = Typeface.DEFAULT
        paint.isUnderlineText = false; paint.isStrikeThruText = false
        paint.textSize = 12f * density
        paint.textAlign = Paint.Align.CENTER
        drawIntoCanvas { canvas ->
            val nc = canvas.nativeCanvas
            for (i in 0 until f.colSizes.size) {
                val c = lay.firstCol + i
                val l = sx(lay.colPos[i]); val rr = sx(lay.colPos[i + 1])
                if (rr < headW || l > w) continue
                val on = c in sel.c0..sel.c1
                if (on) drawRect(softOn, Offset(l, 0f), Size(rr - l, headH))
                paint.color = (if (on) ink else muted).toArgb()
                nc.drawText(columnLabel(c), (l + rr) / 2, headH / 2 - (paint.fontMetrics.ascent + paint.fontMetrics.descent) / 2, paint)
            }
            for (i in 0 until f.rowSizes.size) {
                val r = lay.firstRow + i
                val t = sy(lay.rowPos[i]); val b = sy(lay.rowPos[i + 1])
                if (b < headH || t > h || b - t < 1f) continue
                val on = r in sel.r0..sel.r1
                if (on) drawRect(softOn, Offset(0f, t), Size(headW, b - t))
                paint.color = (if (on) ink else muted).toArgb()
                nc.drawText((r + 1).toString(), headW / 2, (t + b) / 2 - (paint.fontMetrics.ascent + paint.fontMetrics.descent) / 2, paint)
            }
        }
        for (i in 0..f.colSizes.size) { val x = sx(lay.colPos[i]); if (x in headW..w) drawLine(hair, Offset(x, 0f), Offset(x, headH), hairPx) }
        for (i in 0..f.rowSizes.size) { val y = sy(lay.rowPos[i]); if (y in headH..h) drawLine(hair, Offset(0f, y), Offset(headW, y), hairPx) }
        drawLine(hair, Offset(0f, headH), Offset(w, headH), hairPx * 2)
        drawLine(hair, Offset(headW, 0f), Offset(headW, h), hairPx * 2)
        // the selected columns / rows get an accent edge on the header
        drawLine(accent, Offset(max(headW, sx(lay.colX(sel.c0))), headH), Offset(min(w, sx(lay.colX(sel.c1 + 1))), headH), 3f * density)
        drawLine(accent, Offset(headW, max(headH, sy(lay.rowY(sel.r0)))), Offset(headW, min(h, sy(lay.rowY(sel.r1 + 1)))), 3f * density)
    }
}

private fun DrawScope.drawEdge(e: com.willkez.sheets.bridge.Edge, a: Offset, b: Offset, density: Float, ink: Color) {
    val style = e.style.toInt()
    if (style == 0) return
    val color = argb(e.color, ink)
    val width = when (style) { 2 -> 2f; 3 -> 3f; else -> 1f } * density
    val effect = when (style) {
        4 -> PathEffect.dashPathEffect(floatArrayOf(6f * density, 3f * density))
        5 -> PathEffect.dashPathEffect(floatArrayOf(1.5f * density, 2.5f * density))
        else -> null
    }
    if (style == 6) {
        val o = 1.5f * density
        if (a.x == b.x) { drawLine(color, Offset(a.x - o, a.y), Offset(b.x - o, b.y), density); drawLine(color, Offset(a.x + o, a.y), Offset(b.x + o, b.y), density) }
        else { drawLine(color, Offset(a.x, a.y - o), Offset(b.x, b.y - o), density); drawLine(color, Offset(a.x, a.y + o), Offset(b.x, b.y + o), density) }
    } else drawLine(color, a, b, width, pathEffect = effect)
}

private fun paintCell(
    nc: android.graphics.Canvas, lay: Layout, c: RenderCell, sx: (Float) -> Float, sy: (Float) -> Float, density: Float, k: Float,
    paint: TextPaint, ink: Color, viewW: Float, viewH: Float, headW: Float, headH: Float,
) {
    val r0 = c.row.toInt(); val c0 = c.col.toInt()
    val l = sx(lay.colX(c0)); val t = sy(lay.rowY(r0))
    val rr = sx(lay.colX(c0 + c.spanCols.toInt())); val b = sy(lay.rowY(r0 + c.spanRows.toInt()))
    if (rr < headW || l > viewW || b < headH || t > viewH || rr - l < 2f || b - t < 2f) return
    val pad = 3f * density

    // icon sets: a coloured dot, red (low) to green (high)
    if (c.iconIndex >= 0) {
        val n = c.iconSet.firstOrNull { it.isDigit() }?.digitToInt()?.coerceAtLeast(2) ?: 3
        val frac = c.iconIndex.toFloat() / (n - 1)
        val col = when { frac < 0.34f -> 0xE53935; frac < 0.67f -> 0xFDD835; else -> 0x43A047 }
        paint.color = Color(0xFF000000.toInt() or col).toArgb()
        paint.style = Paint.Style.FILL
        nc.drawCircle(l + pad + (b - t) * 0.22f, (t + b) / 2, (b - t) * 0.2f, paint)
    }
    if (c.text.isEmpty()) return

    val style = (if (c.bold) Typeface.BOLD else 0) or (if (c.italic) Typeface.ITALIC else 0)
    paint.typeface = Typeface.create(Typeface.SANS_SERIF, style)
    paint.textSize = (c.size * 1.3333f * k * density).coerceIn(5f, 160f)
    paint.color = argb(c.fg, ink).toArgb()
    paint.isUnderlineText = c.underline.toInt() != 0
    paint.isStrikeThruText = c.strike
    paint.textAlign = Paint.Align.LEFT
    paint.style = Paint.Style.FILL
    val fm = paint.fontMetrics
    val indent = c.indent.toInt() * 8f * density

    val rot = c.rotation.toInt()
    if (rot != 0 && rot != 255) {
        val deg = if (rot <= 90) rot else 90 - rot
        val tw = paint.measureText(c.text)
        nc.save()
        nc.clipRect(l, t, rr, b)
        nc.rotate(-deg.toFloat(), (l + rr) / 2, (t + b) / 2)
        nc.drawText(c.text, (l + rr) / 2 - tw / 2, (t + b) / 2 - (fm.ascent + fm.descent) / 2, paint)
        nc.restore()
        return
    }

    val halign = when (c.halign.toInt()) { 0 -> if (c.numeric) 3 else 1; else -> c.halign.toInt() }
    val innerW = rr - l - 2 * pad - indent

    if (c.wrap) {
        val layoutAlign = when (halign) { 2 -> TextLayout.Alignment.ALIGN_CENTER; 3 -> TextLayout.Alignment.ALIGN_OPPOSITE; else -> TextLayout.Alignment.ALIGN_NORMAL }
        val sl = StaticLayout.Builder.obtain(c.text, 0, c.text.length, paint, max(1, innerW.toInt())).setAlignment(layoutAlign).build()
        val y = when (c.valign.toInt()) { 0 -> t + pad; 1 -> (t + b) / 2 - sl.height / 2f; else -> b - pad - sl.height }
        nc.save()
        nc.clipRect(l, t, rr, b)
        nc.translate(l + pad + (if (halign == 1) indent else 0f), max(t, y).coerceAtMost(b - 1f))
        sl.draw(nc)
        nc.restore()
        return
    }

    val tw = paint.measureText(c.text)
    val baseline = when (c.valign.toInt()) { 0 -> t + pad - fm.ascent; 1 -> (t + b) / 2 - (fm.ascent + fm.descent) / 2; else -> b - pad - fm.descent }
    // Text runs on into empty neighbours, as in Excel (numbers do not: they would show ####).
    var clipL = l; var clipR = rr
    if (!c.numeric && tw > innerW) {
        if (halign == 1) {
            var x = rr; var col = c0 + c.spanCols.toInt()
            while (x - l < tw + 2 * pad + indent && col <= lay.lastCol && lay.cell(r0, col)?.text.isNullOrEmpty()) { x = sx(lay.colX(col + 1)); col++ }
            clipR = x
        } else if (halign == 3) {
            var x = l; var col = c0 - 1
            while (rr - x < tw + 2 * pad && col >= lay.firstCol && lay.cell(r0, col)?.text.isNullOrEmpty()) { x = sx(lay.colX(col)); col-- }
            clipL = x
        }
    }
    val x = when (halign) {
        3 -> rr - pad - tw
        2 -> (l + rr) / 2 - tw / 2
        else -> l + pad + indent
    }
    nc.save()
    nc.clipRect(max(clipL, headW), t, clipR, b)
    nc.drawText(c.text, if (halign == 3 && tw > innerW) clipL + pad else x, baseline, paint)
    nc.restore()
}
