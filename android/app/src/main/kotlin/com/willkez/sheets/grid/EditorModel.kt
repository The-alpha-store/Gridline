package com.willkez.sheets.grid

import android.util.Log
import androidx.compose.runtime.*
import androidx.lifecycle.ViewModel
import android.content.Intent
import android.net.Uri
import com.willkez.sheets.bridge.MobileSession
import com.willkez.sheets.bridge.StyledCell
import com.willkez.sheets.ui.Cmd
import com.willkez.sheets.ui.RibbonModel
import com.willkez.sheets.data.Template
import org.json.JSONObject
import kotlin.math.max
import kotlin.math.min

const val GRID_ROWS = 200
const val GRID_COLS = 26

/** The selected area (0-based, inclusive) and the active cell inside it. */
data class Sel(val row: Int, val col: Int, val r0: Int, val c0: Int, val r1: Int, val c1: Int) {
    fun contains(r: Int, c: Int) = r in r0..r1 && c in c0..c1
    val isSingle get() = r0 == r1 && c0 == c1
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
private fun areaAddr(r0: Int, c0: Int, r1: Int, c1: Int) = if (r0 == r1 && c0 == c1) addr(r0, c0) else addr(r0, c0) + ":" + addr(r1, c1)
private fun params(vararg kv: Pair<String, Any>) = JSONObject(mapOf(*kv)).toString()

/**
 * All the editor's state. The UI never touches the workbook: every edit is `session.execute(commandId, json)`,
 * followed by [refresh], which re-reads what the screen needs (selection, visible cells, formula text, status).
 */
class EditorModel : ViewModel() {
    var session by mutableStateOf<MobileSession?>(null); private set
    var title by mutableStateOf("Untitled"); private set
    /** Bumped after every change so the grid redraws. */
    var version by mutableIntStateOf(0); private set
    var sel by mutableStateOf(Sel(0, 0, 0, 0, 0, 0)); private set
    var styled by mutableStateOf<Map<Int, StyledCell>>(emptyMap()); private set
    var colPx by mutableStateOf<List<Float>>(emptyList()); private set
    var rowPx by mutableStateOf<List<Float>>(emptyList()); private set
    var sheets by mutableStateOf<List<String>>(emptyList()); private set
    var activeSheet by mutableIntStateOf(0); private set
    var ribbon by mutableStateOf<RibbonModel?>(null); private set
    var enabled by mutableStateOf<Set<String>>(emptySet()); private set
    var panel by mutableStateOf<Panel?>(null)
    /** Set when the engine asks for a file dialog ("open" / "saveAs"); the screen answers it and clears it. */
    var hostRequest by mutableStateOf<String?>(null)
    var openUrl by mutableStateOf<String?>(null)
    var findWhat by mutableStateOf("")
    var findWith by mutableStateOf("")
    var formulaText by mutableStateOf(""); private set
    var summary by mutableStateOf(""); private set
    var canUndo by mutableStateOf(false); private set
    var canRedo by mutableStateOf(false); private set
    /** Text being typed in the formula bar, or null when not editing. */
    var draft by mutableStateOf<String?>(null); private set
    /** While on, tapping a cell stretches the selection from the anchor instead of moving it. */
    var extend by mutableStateOf(false); private set
    var zoom by mutableFloatStateOf(1f); private set
    var focusRequest by mutableIntStateOf(0); private set
    /** One friendly sentence for the user; the screen shows it once and clears it. */
    var message by mutableStateOf<String?>(null)
    val recents = mutableStateListOf<Recent>()

    private var anchor = 0 to 0
    private var lastCopied: String? = null

    fun cell(r: Int, c: Int): StyledCell? = styled[r * 1000 + c]
    fun cellText(r: Int, c: Int): String = cell(r, c)?.text.orEmpty()
    fun isEnabled(id: String) = id in enabled

    // ---- opening --------------------------------------------------------------------------------------------------

    fun open(s: MobileSession, name: String) {
        session = s
        title = name
        draft = null
        extend = false
        if (recents.none { it.session === s }) recents.add(0, Recent(name, s))
        ribbon = try { RibbonModel.from(s.ribbonCatalog()) } catch (e: Throwable) { Log.e("Gridline", "Catalog failed", e); null }
        panel = null
        refresh()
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
            message = "Gridline could not create that workbook. Please try again."
        }
    }

    fun saveBytes(ext: String): ByteArray? = try {
        session?.saveBytes("$title.$ext")
    } catch (e: Throwable) {
        Log.e("Gridline", "Save failed", e)
        message = "Gridline could not save this workbook."
        null
    }

    // ---- reading ----------------------------------------------------------------------------------------------------

    fun refresh() {
        val s = session ?: return
        try {
            val i = s.selection()
            val now = Sel(i.activeRow.toInt(), i.activeCol.toInt(), i.r0.toInt(), i.c0.toInt(), i.r1.toInt(), i.c1.toInt())
            sel = now
            styled = s.gridStyled(0u, 0u, GRID_ROWS.toUInt(), GRID_COLS.toUInt()).associateBy { it.row.toInt() * 1000 + it.col.toInt() }
            colPx = s.colWidths(GRID_COLS.toUInt())
            rowPx = s.rowHeights(GRID_ROWS.toUInt())
            sheets = s.sheetNames()
            activeSheet = s.activeSheetIndex().toInt()
            enabled = s.enabledCommands().toHashSet()
            formulaText = s.editText(now.row.toUInt(), now.col.toUInt())
            summary = s.summary()
            canUndo = s.canUndo()
            canRedo = s.canRedo()
            version++
        } catch (e: Throwable) {
            Log.e("Gridline", "Refresh failed", e)
        }
    }

    // ---- commands ---------------------------------------------------------------------------------------------------

    /** Runs one engine command on the current selection (unless `json` names a range) and redraws. */
    fun run(id: String, json: String = "{}") {
        val s = session ?: return
        if (draft != null) commit(move = false)
        try {
            s.execute(id, json)
        } catch (e: Throwable) {
            // The detail goes to the log; the user only ever sees a sentence.
            Log.e("Gridline", "Command $id failed: ${e.message}")
            message = "That didn't work. Check the selected cells and try again."
        }
        handleRequests(s)
        refresh()
    }

    /** Commands that need a dialog only *ask* for it; answer the ones the phone can, tell the user about the rest. */
    private fun handleRequests(s: MobileSession) {
        val raw = try { s.takeUiRequests() } catch (e: Throwable) { return }
        for (r in raw) {
            val o = try { JSONObject(r) } catch (e: Throwable) { continue }
            when (val kind = o.keys().asSequence().firstOrNull()) {
                "Message" -> message = o.optString(kind)
                "EditCell" -> { draft = o.optString(kind).takeIf { it.isNotEmpty() && it != "null" } ?: formulaText; focusRequest++ }
                "OpenUrl" -> openUrl = o.optString(kind)
                "Dialog" -> {
                    val name = o.optJSONArray(kind)?.optString(0).orEmpty()
                    when (name) {
                        "open" -> hostRequest = "open"
                        "saveAs" -> hostRequest = "saveAs"
                        "saveChanges" -> Unit
                        "insertFunction" -> panel = Panel.Functions
                        else -> message = "That dialog is not on the phone yet. The ribbon buttons cover the same things."
                    }
                }
            }
        }
    }

    /** A ribbon or search-result tap: runs straight away, or asks for the missing input first. */
    fun exec(c: Cmd) {
        if (c.needsInput) panel = Panel.Form(c) else run(c.id)
    }

    fun submit(c: Cmd, json: String) { panel = null; run(c.id, json) }

    fun insertFunction(name: String) {
        panel = null
        draft = "=$name("
        focusRequest++
    }

    fun find(what: String, matchCase: Boolean, whole: Boolean) = run("edit.find", params("what" to what, "matchCase" to matchCase, "wholeCell" to whole))
    fun replace(what: String, with: String, matchCase: Boolean, whole: Boolean, all: Boolean) =
        run("edit.replace", params("what" to what, "with" to with, "matchCase" to matchCase, "wholeCell" to whole, "all" to all))
    fun activateSheet(i: Int) = run("sheet.activate", params("sheet" to i))
    fun renameSheet(i: Int, name: String) { panel = null; run("sheet.rename", params("sheet" to i, "name" to name)) }

    fun newBlank() {
        try { open(MobileSession(), "Untitled") } catch (e: Throwable) { message = "Gridline could not create a workbook." }
    }

    fun undo() = run("edit.undo")
    fun redo() = run("edit.redo")

    fun tap(r: Int, c: Int) {
        if (draft != null) commit(move = false)
        if (extend) {
            val (ar, ac) = anchor
            runSelect(areaAddr(min(ar, r), min(ac, c), max(ar, r), max(ac, c)), addr(ar, ac))
        } else {
            val again = sel.isSingle && sel.row == r && sel.col == c
            runSelect(addr(r, c), null)
            if (again) startEditing()
        }
    }

    private fun runSelect(range: String, active: String?) {
        val s = session ?: return
        try {
            s.execute("selection.set", if (active == null) params("range" to range) else params("range" to range, "active" to active))
        } catch (e: Throwable) {
            Log.e("Gridline", "Select failed: ${e.message}")
        }
        refresh()
    }

    fun toggleExtend() {
        extend = !extend
        anchor = sel.row to sel.col
    }

    fun changeZoom(z: Float) { zoom = z.coerceIn(0.6f, 1.8f) }

    // ---- typing in the formula bar ------------------------------------------------------------------------------------

    fun startEditing() { if (draft == null) draft = formulaText; focusRequest++ }
    fun beginDraft() { if (draft == null) draft = formulaText }
    fun updateDraft(t: String) { draft = t }
    fun cancel() { draft = null }

    /** Writes the draft into the active cell; Enter-style, the selection then moves down one row. */
    fun commit(move: Boolean = true) {
        val text = draft ?: return
        val s = session ?: return
        draft = null
        try {
            s.execute("cell.set", params("cell" to addr(sel.row, sel.col), "input" to text))
            if (move) s.execute("selection.move", params("dr" to 1, "dc" to 0))
        } catch (e: Throwable) {
            Log.e("Gridline", "Cell edit failed: ${e.message}")
            message = "That entry could not be saved."
        }
        refresh()
    }

    // ---- clipboard ----------------------------------------------------------------------------------------------------

    /** Copies (or cuts) the selection inside the engine and returns its tab-separated text for the system clipboard. */
    fun copy(cut: Boolean): String? {
        val s = session ?: return null
        return try {
            val text = JSONObject(s.execute(if (cut) "edit.cut" else "edit.copy", "{}")).optString("text")
            lastCopied = text
            refresh()
            text
        } catch (e: Throwable) {
            Log.e("Gridline", "Copy failed: ${e.message}")
            message = "Nothing could be copied."
            null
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
    fun color(id: String, hex: String) = run(id, params("color" to hex))
}
