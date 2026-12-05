package com.willkez.sheets.grid

import android.util.Log
import androidx.compose.runtime.*
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.willkez.sheets.bridge.Frame
import com.willkez.sheets.bridge.MobileSession
import com.willkez.sheets.bridge.RenderCell
import com.willkez.sheets.data.Template
import com.willkez.sheets.ui.Cmd
import com.willkez.sheets.ui.RibbonModel
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.util.concurrent.Executors
import kotlin.math.max
import kotlin.math.min

/** Phone pixels per sheet pixel at 100% zoom (a sheet pixel is Excel's 96-dpi pixel). */
const val BASE_SCALE = 1.15f
const val MAX_ROW = 1_048_575
const val MAX_COL = 16_383

/** The selected area (0-based, inclusive) and the active cell inside it. */
data class Sel(val row: Int, val col: Int, val r0: Int, val c0: Int, val r1: Int, val c1: Int) {
    fun contains(r: Int, c: Int) = r in r0..r1 && c in c0..c1
    val isSingle get() = r0 == r1 && c0 == c1
    val wholeColumns get() = r0 == 0 && r1 >= MAX_ROW
    val wholeRows get() = c0 == 0 && c1 >= MAX_COL
}

/** A workbook opened or created during this run of the app, listed under "Recent" on the Home screen. */
class Recent(val title: String, val session: MobileSession)

/** What is open over the editor, if anything. */
sealed interface Panel {
    data class Form(val cmd: Cmd) : Panel
    data class Color(val kind: String) : Panel
    data class Rename(val index: Int, val name: String) : Panel
    data object Find : Panel
    data object TellMe : Panel
    data object Functions : Panel
    data object GoTo : Panel
}

fun columnLabel(index: Int): String {
    var n = index
    val sb = StringBuilder()
    do {
        sb.insert(0, 'A' + (n % 26))
        n = n / 26 - 1
    } while (n >= 0)
    return sb.toString()
}

fun addr(r: Int, c: Int) = columnLabel(c) + (r + 1)
private fun areaAddr(r0: Int, c0: Int, r1: Int, c1: Int) = when {
    r0 == r1 && c0 == c1 -> addr(r0, c0)
    c0 == 0 && c1 >= MAX_COL -> "${r0 + 1}:${r1 + 1}"
    r0 == 0 && r1 >= MAX_ROW -> "${columnLabel(c0)}:${columnLabel(c1)}"
    else -> addr(r0, c0) + ":" + addr(r1, c1)
}
private fun params(vararg kv: Pair<String, Any>) = JSONObject(mapOf(*kv)).toString()
private fun cleanError(e: Throwable): String {
    val raw = (e.message ?: "").replace(Regex("^(v1|msg)="), "").trim()
    return if (raw.isEmpty()) "That did not work." else raw.take(160)
}

/**
 * Where everything is in the current picture of the sheet: line positions in sheet pixels and the painted cells by
 * address. Built once per [Frame], off the main thread, so drawing and hit-testing are only array look-ups.
 */
class Layout(val f: Frame) {
    val firstRow = f.firstRow.toInt()
    val firstCol = f.firstCol.toInt()
    val colPos = FloatArray(f.colSizes.size + 1)
    val rowPos = FloatArray(f.rowSizes.size + 1)
    val cells = HashMap<Long, RenderCell>(f.cells.size * 2)

    init {
        colPos[0] = f.colStart
        f.colSizes.forEachIndexed { i, w -> colPos[i + 1] = colPos[i] + w }
        rowPos[0] = f.rowStart
        f.rowSizes.forEachIndexed { i, h -> rowPos[i + 1] = rowPos[i] + h }
        for (c in f.cells) cells[key(c.row.toInt(), c.col.toInt())] = c
    }

    val lastCol get() = firstCol + f.colSizes.size - 1
    val lastRow get() = firstRow + f.rowSizes.size - 1

    fun cell(r: Int, c: Int): RenderCell? = cells[key(r, c)]

    /** Start of column `c` in sheet pixels; outside the picture it is estimated with the default width. */
    fun colX(c: Int): Float = when {
        c < firstCol -> colPos[0] - (firstCol - c) * DEFAULT_W
        c > lastCol + 1 -> colPos[colPos.size - 1] + (c - lastCol - 1) * DEFAULT_W
        else -> colPos[c - firstCol]
    }
    fun rowY(r: Int): Float = when {
        r < firstRow -> rowPos[0] - (firstRow - r) * DEFAULT_H
        r > lastRow + 1 -> rowPos[rowPos.size - 1] + (r - lastRow - 1) * DEFAULT_H
        else -> rowPos[r - firstRow]
    }
    fun colW(c: Int): Float = colX(c + 1) - colX(c)
    fun rowH(r: Int): Float = rowY(r + 1) - rowY(r)

    fun colAt(x: Float): Int = lineAt(x, colPos, firstCol, DEFAULT_W, MAX_COL)
    fun rowAt(y: Float): Int = lineAt(y, rowPos, firstRow, DEFAULT_H, MAX_ROW)

    private fun lineAt(p: Float, pos: FloatArray, first: Int, default: Float, limit: Int): Int {
        if (p < pos[0]) return max(0, first - ((pos[0] - p) / default).toInt() - 1)
        if (p >= pos[pos.size - 1]) return min(limit, first + pos.size - 1 + ((p - pos[pos.size - 1]) / default).toInt())
        var lo = 0
        var hi = pos.size - 2
        while (lo < hi) {
            val mid = (lo + hi + 1) / 2
            if (pos[mid] <= p) lo = mid else hi = mid - 1
        }
        return first + lo
    }

    companion object {
        const val DEFAULT_W = 64f
        const val DEFAULT_H = 20f
        fun key(r: Int, c: Int): Long = (r.toLong() shl 20) or c.toLong()
    }
}

/**
 * All the editor's state. Every engine call runs on one background thread, in order, and each ends by fetching a new
 * [Frame] (a complete snapshot: cells with their look, selection, formula text, status). The UI only draws frames and
 * sends commands: `session.execute(commandId, json)`.
 */
class EditorModel : ViewModel() {
    private val engineThread: CoroutineDispatcher = Executors.newSingleThreadExecutor { r -> Thread(r, "gridline-engine") }.asCoroutineDispatcher()

    var session by mutableStateOf<MobileSession?>(null); private set
    var title by mutableStateOf("Untitled"); private set
    var layout by mutableStateOf<Layout?>(null); private set
    val frame: Frame? get() = layout?.f
    var sel by mutableStateOf(Sel(0, 0, 0, 0, 0, 0))
    /** While a selection handle is being dragged: the area it would select. */
    var preview by mutableStateOf<Sel?>(null)
    var formulaText by mutableStateOf(""); private set
    var summary by mutableStateOf(""); private set
    var canUndo by mutableStateOf(false); private set
    var canRedo by mutableStateOf(false); private set
    var sheets by mutableStateOf<List<String>>(emptyList()); private set
    var activeSheet by mutableIntStateOf(0); private set
    var ribbon by mutableStateOf<RibbonModel?>(null); private set
    var enabled by mutableStateOf<Set<String>>(emptySet()); private set

    /** Scroll position of the top-left of the view, in sheet pixels, and the view's size in sheet pixels. */
    var scrollX by mutableFloatStateOf(0f)
    var scrollY by mutableFloatStateOf(0f)
    var viewW by mutableFloatStateOf(400f)
    var viewH by mutableFloatStateOf(600f)
    var zoom by mutableFloatStateOf(1f); private set

    /** Text being typed in the formula bar, or null when not editing. */
    var draft by mutableStateOf<String?>(null); private set
    var focusRequest by mutableIntStateOf(0); private set
    var panel by mutableStateOf<Panel?>(null)
    var hostRequest by mutableStateOf<String?>(null)
    var openUrl by mutableStateOf<String?>(null)
    var findWhat by mutableStateOf("")
    var findWith by mutableStateOf("")
    /** One sentence for the user; the screen shows it once and clears it. */
    var message by mutableStateOf<String?>(null)
    val recents = mutableStateListOf<Recent>()
    /** Bumped when the view should scroll to show the active cell. */
    var revealTick by mutableIntStateOf(0); private set

    @Volatile private var frameQueued = false
    private var lastCopied: String? = null

    val scale: Float get() = BASE_SCALE * zoom
    val active: RenderCell? get() = layout?.cell(sel.row, sel.col)
    fun isEnabled(id: String) = id in enabled
    fun cell(r: Int, c: Int): RenderCell? = layout?.cell(r, c)

    /** Pinch zoom: changes the scale without fetching a new picture for every finger movement. */
    fun setZoomLive(z: Float) { zoom = z.coerceIn(0.4f, 3f) }

    // ---- opening --------------------------------------------------------------------------------------------------

    fun open(s: MobileSession, name: String) {
        session = s
        title = name
        draft = null
        panel = null
        scrollX = 0f
        scrollY = 0f
        layout = null
        if (recents.none { it.session === s }) recents.add(0, Recent(name, s))
        ribbon = try { RibbonModel.from(s.ribbonCatalog()) } catch (e: Throwable) { Log.e("Gridline", "Catalog failed", e); null }
        requestFrame()
    }

    fun newBlank() {
        try { open(MobileSession(), "Untitled") } catch (e: Throwable) { message = "Gridline could not create a workbook: ${cleanError(e)}" }
    }

    fun newFromTemplate(t: Template) {
        try {
            val s = MobileSession()
            for ((cell, input) in t.cells) s.execute("cell.set", params("cell" to cell, "input" to input))
            t.headerRange?.let { s.execute("home.bold", params("range" to it)) }
            s.execute("selection.set", params("range" to "A1"))
            s.resetHistory()
            open(s, if (t.id == "blank") "Untitled" else t.name)
        } catch (e: Throwable) {
            Log.e("Gridline", "Template failed", e)
            message = "Gridline could not create that workbook: ${cleanError(e)}"
        }
    }

    fun saveBytes(ext: String): ByteArray? = try {
        session?.saveBytes("$title.$ext")
    } catch (e: Throwable) {
        Log.e("Gridline", "Save failed", e)
        message = "Gridline could not save this workbook: ${cleanError(e)}"
        null
    }

    // ---- the engine thread ----------------------------------------------------------------------------------------

    private fun launchEngine(block: () -> Unit) {
        viewModelScope.launch(engineThread) {
            try { block() } catch (e: Throwable) { Log.e("Gridline", "Engine job failed", e); post { message = cleanError(e) } }
        }
    }

    private fun post(block: () -> Unit) { viewModelScope.launch(Dispatchers.Main) { block() } }

    /** Fetches a new picture around the current scroll position; calls made while one is queued are folded into it. */
    fun requestFrame() {
        val s = session ?: return
        if (frameQueued) return
        frameQueued = true
        launchEngine {
            frameQueued = false
            val f = s.frame(scrollX, scrollY, viewW, viewH)
            val lay = Layout(f)
            val on = try { s.enabledCommands().toHashSet() } catch (e: Throwable) { emptySet() }
            post {
                layout = lay
                val i = f.sel
                sel = Sel(i.activeRow.toInt(), i.activeCol.toInt(), i.r0.toInt(), i.c0.toInt(), i.r1.toInt(), i.c1.toInt())
                formulaText = f.editText
                summary = f.summary
                canUndo = f.canUndo
                canRedo = f.canRedo
                sheets = f.sheets
                activeSheet = f.activeSheet.toInt()
                enabled = on
            }
        }
    }

    /** True if the picture on hand still covers what is on screen (with a margin), so scrolling needs no new one. */
    fun frameCovers(): Boolean {
        val l = layout ?: return false
        val m = 0.25f
        val left = l.colPos[0]
        val right = l.colPos[l.colPos.size - 1]
        val top = l.rowPos[0]
        val bottom = l.rowPos[l.rowPos.size - 1]
        val needLeft = scrollX - viewW * m
        val needTop = scrollY - viewH * m
        val leftOk = l.firstCol == 0 || needLeft >= left
        val topOk = l.firstRow == 0 || needTop >= top
        return leftOk && topOk && scrollX + viewW * (1 + m) <= right && scrollY + viewH * (1 + m) <= bottom
    }

    // ---- commands -------------------------------------------------------------------------------------------------

    /** Runs one engine command on the current selection (unless `json` names a range), then redraws. */
    fun run(id: String, json: String = "{}") {
        val s = session ?: return
        if (draft != null) commit(move = false)
        launchEngine {
            try {
                s.execute(id, json)
            } catch (e: Throwable) {
                Log.e("Gridline", "Command $id failed: ${e.message}")
                post { message = cleanError(e) }
            }
            handleRequests(s)
            frameQueued = false
            val f = s.frame(scrollX, scrollY, viewW, viewH)
            val lay = Layout(f)
            val on = try { s.enabledCommands().toHashSet() } catch (e: Throwable) { emptySet() }
            post { apply(lay, on) }
        }
    }

    private fun apply(lay: Layout, on: Set<String>) {
        val f = lay.f
        layout = lay
        val i = f.sel
        sel = Sel(i.activeRow.toInt(), i.activeCol.toInt(), i.r0.toInt(), i.c0.toInt(), i.r1.toInt(), i.c1.toInt())
        formulaText = f.editText
        summary = f.summary
        canUndo = f.canUndo
        canRedo = f.canRedo
        sheets = f.sheets
        activeSheet = f.activeSheet.toInt()
        enabled = on
    }

    /** Commands that need a dialog only *ask* for it; answer the ones the phone can, tell the user about the rest. */
    private fun handleRequests(s: MobileSession) {
        val raw = try { s.takeUiRequests() } catch (e: Throwable) { return }
        for (r in raw) {
            val o = try { JSONObject(r) } catch (e: Throwable) { continue }
            when (val kind = o.keys().asSequence().firstOrNull()) {
                "Message" -> post { message = o.optString(kind) }
                "EditCell" -> post { draft = o.optString(kind).takeIf { it.isNotEmpty() && it != "null" } ?: formulaText; focusRequest++ }
                "OpenUrl" -> post { openUrl = o.optString(kind) }
                "Dialog" -> {
                    when (o.optJSONArray(kind)?.optString(0).orEmpty()) {
                        "open" -> post { hostRequest = "open" }
                        "saveAs" -> post { hostRequest = "saveAs" }
                        "saveChanges" -> Unit
                        "insertFunction" -> post { panel = Panel.Functions }
                        else -> post { message = "That dialog is not on the phone yet. The ribbon buttons cover the same things." }
                    }
                }
            }
        }
    }

    fun undo() = run("edit.undo")
    fun redo() = run("edit.redo")

    /** A ribbon or search-result tap: runs straight away, or asks for the missing input first. */
    fun exec(c: Cmd) { if (c.needsInput) panel = Panel.Form(c) else run(c.id) }
    fun submit(c: Cmd, json: String) { panel = null; run(c.id, json) }
    fun color(id: String, hex: String) = run(id, params("color" to hex))

    fun insertFunction(name: String) { panel = null; draft = "=$name("; focusRequest++ }
    fun find(what: String, matchCase: Boolean, whole: Boolean) = run("edit.find", params("what" to what, "matchCase" to matchCase, "wholeCell" to whole))
    fun replace(what: String, with: String, matchCase: Boolean, whole: Boolean, all: Boolean) =
        run("edit.replace", params("what" to what, "with" to with, "matchCase" to matchCase, "wholeCell" to whole, "all" to all))
    fun activateSheet(i: Int) = run("sheet.activate", params("sheet" to i))
    fun renameSheet(i: Int, name: String) { panel = null; run("sheet.rename", params("sheet" to i, "name" to name)) }
    fun goTo(ref: String) { panel = null; run("edit.goTo", params("reference" to ref)); revealTick++ }

    // ---- selection (updated at once for a snappy feel, then confirmed by the engine) ----------------------------------

    fun select(r0: Int, c0: Int, r1: Int, c1: Int, activeR: Int = r0, activeC: Int = c0) {
        if (draft != null) commit(move = false)
        val a = min(r0, r1); val b = max(r0, r1); val c = min(c0, c1); val d = max(c0, c1)
        sel = Sel(activeR, activeC, a, c, b, d)
        val range = areaAddr(a, c, b, d)
        val active = addr(activeR, activeC)
        run("selection.set", if (a == b && c == d) params("range" to range) else params("range" to range, "active" to active))
    }

    fun selectCell(r: Int, c: Int) = select(r, c, r, c)
    fun selectColumns(c0: Int, c1: Int) = select(0, c0, MAX_ROW, c1, 0, c0)
    fun selectRows(r0: Int, r1: Int) = select(r0, 0, r1, MAX_COL, r0, 0)

    fun move(dr: Int, dc: Int) { run("selection.move", params("dr" to dr, "dc" to dc)); revealTick++ }

    fun changeZoom(z: Float) { zoom = z.coerceIn(0.4f, 3f); requestFrame() }

    // ---- sizes and fill, committed when a drag ends -------------------------------------------------------------------

    fun resizeColumn(c: Int, widthPx: Float) {
        val range = if (sel.wholeColumns && c in sel.c0..sel.c1) "${columnLabel(sel.c0)}:${columnLabel(sel.c1)}" else "${columnLabel(c)}:${columnLabel(c)}"
        run("home.columnWidth", params("cols" to range, "width" to widthPx.toInt().coerceAtLeast(0)))
    }
    fun resizeRow(r: Int, heightPx: Float) {
        val range = if (sel.wholeRows && r in sel.r0..sel.r1) "${sel.r0 + 1}:${sel.r1 + 1}" else "${r + 1}:${r + 1}"
        run("home.rowHeight", params("rows" to range, "height" to heightPx.toInt().coerceAtLeast(0)))
    }
    fun autoFill(source: Sel, target: Sel) =
        run("edit.autoFill", params("source" to areaAddr(source.r0, source.c0, source.r1, source.c1), "target" to areaAddr(target.r0, target.c0, target.r1, target.c1), "mode" to "series"))

    // ---- typing in the formula bar ------------------------------------------------------------------------------------

    fun startEditing() { if (draft == null) draft = formulaText; focusRequest++ }
    fun beginDraft() { if (draft == null) draft = formulaText }
    fun updateDraft(t: String) { draft = t }
    fun cancel() { draft = null }

    /** Writes the draft into the active cell; like Enter (down), Tab (right) or staying put. */
    fun commit(move: Boolean = true, right: Boolean = false) {
        val text = draft ?: return
        val s = session ?: return
        val cell = addr(sel.row, sel.col)
        draft = null
        launchEngine {
            try {
                s.execute("cell.set", params("cell" to cell, "input" to text))
                if (move) s.execute("selection.move", if (right) params("dr" to 0, "dc" to 1) else params("dr" to 1, "dc" to 0))
            } catch (e: Throwable) {
                Log.e("Gridline", "Cell edit failed: ${e.message}")
                post { message = cleanError(e) }
            }
            val f = s.frame(scrollX, scrollY, viewW, viewH)
            val lay = Layout(f)
            val on = try { s.enabledCommands().toHashSet() } catch (e: Throwable) { emptySet() }
            post { apply(lay, on); if (move) revealTick++ }
        }
    }

    // ---- clipboard ----------------------------------------------------------------------------------------------------

    /** Copies (or cuts) inside the engine and hands the tab-separated text to `onText` for the system clipboard. */
    fun copy(cut: Boolean, onText: (String) -> Unit) {
        val s = session ?: return
        launchEngine {
            try {
                val text = JSONObject(s.execute(if (cut) "edit.cut" else "edit.copy", "{}")).optString("text")
                lastCopied = text
                post { onText(text) }
            } catch (e: Throwable) {
                post { message = cleanError(e) }
            }
            val f = s.frame(scrollX, scrollY, viewW, viewH)
            val lay = Layout(f)
            post { apply(lay, enabled) }
        }
    }

    /** Text we copied ourselves pastes with formulas and formatting; text from another app pastes as plain cells. */
    fun paste(systemText: String?) {
        if (systemText.isNullOrEmpty()) { message = "The clipboard is empty."; return }
        if (systemText == lastCopied) run("edit.paste") else run("edit.paste", params("text" to systemText))
    }

    // ---- row / column helpers -----------------------------------------------------------------------------------------

    fun rowSpan() = "${sel.r0 + 1}:${sel.r1 + 1}"
    fun colSpan() = "${columnLabel(sel.c0)}:${columnLabel(sel.c1)}"
    fun fullSel(): Sel = sel
}
