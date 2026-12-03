package com.willkez.sheets.grid

import com.willkez.sheets.ui.Cmd
import org.json.JSONObject

/** The things only the screen can do: the system clipboard, the file picker, leaving the editor. */
class EditorActions(
    val openFile: () -> Unit,
    val save: (ext: String) -> Unit,
    val close: () -> Unit,
    val copy: (cut: Boolean) -> Unit,
    val paste: () -> Unit,
)

/**
 * Routes a ribbon tap. A few commands need the phone (clipboard, file picker, zoom, our own Find and function sheets);
 * everything else goes to the engine, which asks for input or a dialog by itself when it needs one.
 */
class Dispatcher(private val m: EditorModel, private val actions: EditorActions) {
    operator fun invoke(c: Cmd) {
        if (!special(c.id)) m.exec(c)
    }

    /** Run by id with known parameters (never asks for input). */
    fun id(id: String, params: Map<String, Any?> = emptyMap()) {
        if (params.isNotEmpty()) m.run(id, JSONObject(params).toString())
        else if (!special(id)) m.run(id)
    }

    private fun special(id: String): Boolean {
        when (id) {
            "file.new" -> m.newBlank()
            "file.open" -> actions.openFile()
            "file.save", "file.saveAs" -> actions.save("xlsx")
            "file.exportCsv" -> actions.save("csv")
            "file.close" -> actions.close()
            "file.exportPdf", "file.print" -> m.message = "Printing and PDF export are coming in a later version."
            "edit.undo" -> m.undo()
            "edit.redo" -> m.redo()
            "edit.copy" -> actions.copy(false)
            "edit.cut" -> actions.copy(true)
            "edit.paste" -> actions.paste()
            "home.fillColor" -> m.panel = Panel.Color("fill")
            "home.fontColor" -> m.panel = Panel.Color("font")
            "edit.find", "edit.replace" -> m.panel = Panel.Find
            "formulas.insertFunction" -> m.panel = Panel.Functions
            "view.zoomIn" -> m.changeZoom(m.zoom + 0.2f)
            "view.zoomOut" -> m.changeZoom(m.zoom - 0.2f)
            "view.zoom100" -> m.changeZoom(1f)
            "insert.picture", "insert.pictureFromFile" -> m.message = "Pictures are coming in a later version."
            else -> return false
        }
        return true
    }
}
