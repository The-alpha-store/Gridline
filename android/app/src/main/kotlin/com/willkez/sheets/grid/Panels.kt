package com.willkez.sheets.grid

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.willkez.sheets.ui.*
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener

/** Shows whichever panel the model has open (colour chooser, input form, Find, Tell me, function list, rename). */
@Composable
fun PanelHost(m: EditorModel, d: Dispatcher) {
    val p = m.panel ?: return
    val close = { m.panel = null }
    when (p) {
        is Panel.Color -> AppSheet(close) {
            SheetTitle(if (p.kind == "fill") "Fill colour" else "Text colour", "Home")
            ColorChooser(autoLabel = if (p.kind == "fill") "No fill" else "Automatic") { hex ->
                close()
                val value = if (hex == "auto") (if (p.kind == "fill") "none" else "#000000") else "#$hex"
                m.color(if (p.kind == "fill") "home.fillColor" else "home.fontColor", value)
            }
        }
        is Panel.Form -> FormSheet(p.cmd, onSubmit = { json -> m.submit(p.cmd, json) }, onDismiss = close)
        is Panel.Find -> FindSheet(m, close)
        is Panel.TellMe -> TellMeSheet(m, d, close)
        is Panel.Functions -> FunctionsSheet(m, close)
        is Panel.Rename -> RenameSheet(p, m, close)
        is Panel.GoTo -> GoToSheet(m, close)
    }
}

// ---- generic input form for any command that needs parameters ---------------------------------------------------------

@Composable
private fun FormSheet(cmd: Cmd, onSubmit: (String) -> Unit, onDismiss: () -> Unit) {
    val fields = cmd.fields.filterNot { it.optional && it.name in setOf("range", "sheet", "cell") }
    val values = remember { mutableStateMapOf<String, String>() }
    val ready = fields.all { it.optional || !values[it.name].isNullOrBlank() || it.kind == FieldKind.BOOL }
    AppSheet(onDismiss) {
        SheetTitle(cmd.label, "${cmd.tab} › ${cmd.group}")
        SheetScroll(0.7f) {
            fields.forEach { f ->
                val label = f.name + if (f.optional) " (optional)" else ""
                when {
                    f.kind == FieldKind.BOOL -> SwitchRow(label, values[f.name] == "true") { values[f.name] = it.toString() }
                    f.options.isNotEmpty() -> {
                        SectionLabel(label)
                        PillRow {
                            f.options.forEach { o ->
                                FilterChip(values[f.name] == o, { values[f.name] = o }, { Text(o, fontSize = 12.sp) })
                            }
                        }
                    }
                    else -> OutlinedTextField(
                        value = values[f.name].orEmpty(), onValueChange = { values[f.name] = it },
                        label = { Text(label) }, supportingText = { if (f.hint.isNotBlank()) Text("e.g. ${f.hint}", fontSize = 11.sp) },
                        singleLine = f.kind != FieldKind.JSON, minLines = if (f.kind == FieldKind.JSON) 3 else 1,
                        keyboardOptions = KeyboardOptions(keyboardType = if (f.kind == FieldKind.NUMBER) KeyboardType.Number else KeyboardType.Text),
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                    )
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        PrimaryButton("Apply", enabled = ready) { onSubmit(buildJson(fields, values)) }
    }
}

private fun buildJson(fields: List<ParamField>, values: Map<String, String>): String {
    val o = JSONObject()
    for (f in fields) {
        val v = values[f.name]
        if (f.kind == FieldKind.BOOL) { if (v != null) o.put(f.name, v == "true"); continue }
        if (v.isNullOrBlank()) continue
        when (f.kind) {
            FieldKind.NUMBER -> v.trim().toDoubleOrNull()?.let { n -> if (n % 1.0 == 0.0) o.put(f.name, n.toLong()) else o.put(f.name, n) } ?: o.put(f.name, v)
            FieldKind.JSON -> o.put(f.name, runCatching { JSONTokener(v).nextValue() }.getOrDefault(v))
            else -> o.put(f.name, v)
        }
    }
    return o.toString()
}

// ---- Find & Replace ---------------------------------------------------------------------------------------------------

@Composable
private fun FindSheet(m: EditorModel, onDismiss: () -> Unit) {
    var matchCase by remember { mutableStateOf(false) }
    var whole by remember { mutableStateOf(false) }
    AppSheet(onDismiss) {
        SheetTitle("Find and replace", "Home › Editing")
        OutlinedTextField(m.findWhat, { m.findWhat = it }, label = { Text("Find") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(m.findWith, { m.findWith = it }, label = { Text("Replace with") }, singleLine = true, modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
        SwitchRow("Match case", matchCase) { matchCase = it }
        SwitchRow("Match entire cell", whole) { whole = it }
        Spacer(Modifier.height(8.dp))
        PrimaryButton("Find next", enabled = m.findWhat.isNotEmpty()) { onDismiss(); m.find(m.findWhat, matchCase, whole) }
        QuietButton("Replace this one", enabled = m.findWhat.isNotEmpty()) { onDismiss(); m.replace(m.findWhat, m.findWith, matchCase, whole, all = false) }
        QuietButton("Replace all", enabled = m.findWhat.isNotEmpty()) { onDismiss(); m.replace(m.findWhat, m.findWith, matchCase, whole, all = true) }
    }
}

// ---- Tell me what you want to do --------------------------------------------------------------------------------------

@Composable
private fun TellMeSheet(m: EditorModel, d: Dispatcher, onDismiss: () -> Unit) {
    var q by remember { mutableStateOf("") }
    val all = remember { m.session?.allCommands().orEmpty() }
    val hits = remember(q) {
        val t = q.trim().lowercase()
        if (t.isEmpty()) emptyList() else all.filter { it.label.lowercase().contains(t) || it.id.lowercase().contains(t) }.sortedByDescending { it.enabled }.take(30)
    }
    AppSheet(onDismiss) {
        SheetTitle("Tell me what you want to do", "Search every command")
        OutlinedTextField(q, { q = it }, label = { Text("e.g. sort, borders, remove duplicates") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        SheetScroll(0.6f) {
            hits.forEach { h ->
                Column(
                    Modifier.fillMaxWidth().clickable(enabled = h.enabled) {
                        onDismiss()
                        val parts = h.location.split(" › ")
                        d(Cmd(h.id, h.label, parts.firstOrNull().orEmpty(), parts.getOrNull(1).orEmpty(), h.params, ""))
                    }.padding(vertical = 10.dp, horizontal = 4.dp),
                ) {
                    Text(h.label, fontSize = 15.sp, color = if (h.enabled) Ink else Muted)
                    Text(h.location.ifEmpty { h.id }, fontSize = 11.sp, color = Muted)
                }
            }
            if (q.isNotBlank() && hits.isEmpty()) Text("Nothing matches.", color = Muted, modifier = Modifier.padding(8.dp))
        }
    }
}

// ---- Insert function --------------------------------------------------------------------------------------------------

@Composable
private fun FunctionsSheet(m: EditorModel, onDismiss: () -> Unit) {
    var q by remember { mutableStateOf("") }
    val list = remember(q) { loadFunctions(m, q) }
    AppSheet(onDismiss) {
        SheetTitle("Insert function", "Formulas › Function Library")
        OutlinedTextField(q, { q = it }, label = { Text("Search functions (SUM, IF, VLOOKUP…)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        SheetScroll(0.6f) {
            list.forEach { f ->
                Column(Modifier.fillMaxWidth().clickable { m.insertFunction(f.first) }.padding(vertical = 8.dp, horizontal = 4.dp)) {
                    Text(f.second.ifEmpty { f.first }, fontSize = 14.sp, color = Ink)
                    if (f.third.isNotEmpty()) Text(f.third, fontSize = 11.sp, color = Muted)
                }
            }
        }
    }
}

/** (name, signature, description) from the engine's own function list. */
private fun loadFunctions(m: EditorModel, q: String): List<Triple<String, String, String>> = try {
    val params = JSONObject().apply { if (q.isNotBlank()) put("search", q.trim()) }.toString()
    val arr = JSONArray(m.session?.execute("formulas.functions", params) ?: "[]")
    (0 until minOf(arr.length(), 40)).map { i ->
        val o = arr.getJSONObject(i)
        Triple(o.optString("name"), o.optString("signature"), o.optString("description"))
    }
} catch (e: Throwable) { emptyList() }

// ---- rename sheet -----------------------------------------------------------------------------------------------------

@Composable
private fun RenameSheet(p: Panel.Rename, m: EditorModel, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf(p.name) }
    AppSheet(onDismiss) {
        SheetTitle("Rename sheet", "Home › Cells")
        OutlinedTextField(name, { name = it }, label = { Text("Sheet name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(8.dp))
        PrimaryButton("Rename", enabled = name.isNotBlank()) { m.renameSheet(p.index, name.trim()) }
    }
}

// ---- sheet tabs ---------------------------------------------------------------------------------------------------------

/** Excel's sheet tabs: tap to switch, long-press for rename / delete / hide, plus a button to add a sheet. */
@Composable
fun SheetTabs(m: EditorModel) {
    var menuFor by remember { mutableIntStateOf(-1) }
    Row(
        Modifier.fillMaxWidth().background(RibbonBg).horizontalScroll(rememberScrollState()).padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        m.sheets.forEachIndexed { i, name ->
            val active = i == m.activeSheet
            Box {
                Text(
                    name, fontSize = 13.sp, color = if (active) tabColor("Home") else RibbonInk,
                    modifier = Modifier.padding(horizontal = 2.dp, vertical = 4.dp).clip(RoundedCornerShape(6.dp))
                        .background(if (active) Surf else RibbonBg)
                        .pointerInput(i) { detectTapGestures(onTap = { m.activateSheet(i) }, onLongPress = { menuFor = i }) }
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                )
                DropdownMenu(menuFor == i, { menuFor = -1 }) {
                    DropdownMenuItem({ Text("Rename") }, { menuFor = -1; m.panel = Panel.Rename(i, name) })
                    DropdownMenuItem({ Text("Hide") }, { menuFor = -1; m.run("sheet.hide", JSONObject().put("sheet", i).toString()) })
                    DropdownMenuItem({ Text("Delete") }, { menuFor = -1; m.run("home.deleteSheet", JSONObject().put("sheet", i).toString()) }, enabled = m.sheets.size > 1)
                }
            }
        }
        IconButton({ m.run("home.insertSheet") }, Modifier.size(36.dp)) { Icon(Icons.Default.Add, "Add sheet", tint = tabColor("Home")) }
    }
}

// ---- Go to (the Name Box) ----------------------------------------------------------------------------------------------

@Composable
private fun GoToSheet(m: EditorModel, onDismiss: () -> Unit) {
    var ref by remember { mutableStateOf("") }
    AppSheet(onDismiss) {
        SheetTitle("Go to", "A cell, a range, or a name")
        OutlinedTextField(ref, { ref = it }, label = { Text("e.g. D25, B2:E9, Sales") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(8.dp))
        PrimaryButton("Go", enabled = ref.isNotBlank()) { m.goTo(ref.trim()) }
    }
}
