package com.willkez.sheets.grid

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.willkez.sheets.ui.*
import kotlin.math.max

@Composable
fun EditorScreen(
    model: EditorModel,
    onBack: () -> Unit,
    onOpenFile: () -> Unit,
    onSave: (ext: String) -> Unit,
) {
    var tab by remember { mutableStateOf("Home") }
    var ribbonOpen by remember { mutableStateOf(true) }
    var fileMenu by remember { mutableStateOf(false) }
    var showFormulaBar by remember { mutableStateOf(true) }
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current

    val actions = EditorActions(
        openFile = onOpenFile, save = onSave, close = onBack,
        copy = { cut -> model.copy(cut) { text -> clipboard.setText(AnnotatedString(text)) } },
        paste = { model.paste(clipboard.getText()?.text) },
    )
    val d = Dispatcher(model, actions)

    // File dialogs and links that the engine asked for.
    LaunchedEffect(model.hostRequest) {
        when (model.hostRequest) {
            "open" -> onOpenFile()
            "saveAs" -> onSave("xlsx")
        }
        model.hostRequest = null
    }
    LaunchedEffect(model.openUrl) {
        model.openUrl?.let { url -> runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }
        model.openUrl = null
    }
    // A contextual tab (Table Design…) closes itself when its table is no longer selected.
    val contextTabs = model.ribbon?.contextTabs(model.enabled).orEmpty()
    LaunchedEffect(contextTabs) { if (tab !in (model.ribbon?.tabs.orEmpty() + contextTabs)) tab = "Home" }

    Column(Modifier.fillMaxSize().background(Backdrop).imePadding()) {
        TopBar(model, ribbonOpen, onBack, onSave = { onSave("xlsx") }, onToggleRibbon = { ribbonOpen = !ribbonOpen })
        RibbonTabStrip(
            model, tab, ribbonOpen,
            onTab = { tab = it; ribbonOpen = true },
            onFile = { fileMenu = true },
            fileMenu = {
                DropdownMenu(fileMenu, { fileMenu = false }) {
                    DropdownMenuItem({ Text("New workbook") }, { fileMenu = false; d.id("file.new") })
                    DropdownMenuItem({ Text("Open a file…") }, { fileMenu = false; onOpenFile() })
                    DropdownMenuItem({ Text("Save as Excel (.xlsx)") }, { fileMenu = false; onSave("xlsx") })
                    DropdownMenuItem({ Text("Save as CSV (.csv)") }, { fileMenu = false; onSave("csv") })
                    DropdownMenuItem({ Text("Close") }, { fileMenu = false; onBack() })
                }
            },
        )
        if (ribbonOpen) RibbonBody(model, tab, d)
        if (showFormulaBar) FormulaBar(model)
        Box(Modifier.weight(1f)) { GridArea(model, d, actions) }
        SheetTabs(model)
        StatusBar(model)
        QuickBar(model, d, actions)
    }
    PanelHost(model, d)
}

// ---- chrome ---------------------------------------------------------------------------------------------------------

@Composable
private fun TopBar(model: EditorModel, ribbonOpen: Boolean, onBack: () -> Unit, onSave: () -> Unit, onToggleRibbon: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().background(WordBlue).statusBarsPadding().height(52.dp).padding(horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BarIcon(Icons.Default.ArrowBack, "Back", onClick = onBack)
        BarIcon(Icons.Default.Save, "Save", onClick = onSave)
        BarIcon(Icons.Default.Undo, "Undo", enabled = model.canUndo, onClick = model::undo)
        BarIcon(Icons.Default.Redo, "Redo", enabled = model.canRedo, onClick = model::redo)
        Text(model.title, Modifier.weight(1f).padding(horizontal = 8.dp), color = Color.White, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        BarIcon(Icons.Default.Search, "Tell me what you want to do", onClick = { model.panel = Panel.TellMe })
        BarIcon(if (ribbonOpen) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown, "Show or hide the ribbon", onClick = onToggleRibbon)
    }
}

@Composable
private fun BarIcon(icon: ImageVector, desc: String, enabled: Boolean = true, onClick: () -> Unit) {
    IconButton(onClick, Modifier.size(42.dp), enabled = enabled) {
        Icon(icon, desc, tint = if (enabled) Color.White else Color.White.copy(alpha = 0.4f))
    }
}

// ---- formula bar ----------------------------------------------------------------------------------------------------

@Composable
private fun FormulaBar(m: EditorModel) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(m.focusRequest) { if (m.focusRequest > 0) runCatching { focus.requestFocus() } }
    val editing = m.draft != null
    Row(Modifier.fillMaxWidth().background(Surf).padding(horizontal = 8.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            addr(m.sel.row, m.sel.col), Modifier.width(60.dp).clickable { m.panel = Panel.GoTo }.padding(vertical = 10.dp),
            color = Ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center,
        )
        Box(Modifier.width(1.dp).height(24.dp).background(Hairline))
        Text(
            "fx", Modifier.clickable { m.panel = Panel.Functions }.padding(horizontal = 12.dp, vertical = 10.dp),
            color = tabColor("Formulas"), fontSize = 14.sp, fontWeight = FontWeight.Bold,
        )
        BasicTextField(
            value = m.draft ?: m.formulaText,
            onValueChange = { m.updateDraft(it) },
            singleLine = true,
            textStyle = TextStyle(color = Ink, fontSize = 15.sp),
            cursorBrush = SolidColor(WordBlue),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { m.commit() }),
            modifier = Modifier.weight(1f).heightIn(min = 40.dp).focusRequester(focus).onFocusChanged { if (it.isFocused) m.beginDraft() },
            decorationBox = { inner -> Box(Modifier.heightIn(min = 40.dp), contentAlignment = Alignment.CenterStart) { inner() } },
        )
        if (editing) {
            IconButton({ m.cancel() }, Modifier.size(40.dp)) { Icon(Icons.Default.Close, "Cancel", tint = Muted) }
            IconButton({ m.commit(move = true, right = true) }, Modifier.size(40.dp)) { Icon(Icons.Default.ArrowForward, "Enter and go right", tint = WordBlue) }
            IconButton({ m.commit() }, Modifier.size(40.dp)) { Icon(Icons.Default.Check, "Enter", tint = WordBlue) }
        }
    }
    HorizontalDivider(color = Hairline)
}

// ---- grid -----------------------------------------------------------------------------------------------------------

@Composable
private fun GridArea(m: EditorModel, d: Dispatcher, actions: EditorActions) {
    var menu by remember { mutableStateOf<MenuTarget?>(null) }
    Box(Modifier.fillMaxSize()) {
        SheetCanvas(m, onMenu = { menu = it })
        menu?.let { t ->
            Box(Modifier.offset { androidx.compose.ui.unit.IntOffset(t.x.toInt(), t.y.toInt()) }) {
                DropdownMenu(true, { menu = null }) {
                    val close = { menu = null }
                    when (t) {
                        is MenuTarget.Cell -> {
                            MenuItem("Edit") { close(); m.startEditing() }
                            MenuItem("Cut") { close(); actions.copy(true) }
                            MenuItem("Copy") { close(); actions.copy(false) }
                            MenuItem("Paste") { close(); actions.paste() }
                            MenuItem("Clear contents") { close(); d.id("edit.clearContents") }
                            HorizontalDivider()
                            MenuItem("Insert row") { close(); m.run("home.insertRows", """{"rows":"${m.rowSpan()}"}""") }
                            MenuItem("Insert column") { close(); m.run("home.insertColumns", """{"cols":"${m.colSpan()}"}""") }
                            MenuItem("Delete row") { close(); m.run("home.deleteRows", """{"rows":"${m.rowSpan()}"}""") }
                            MenuItem("Delete column") { close(); m.run("home.deleteColumns", """{"cols":"${m.colSpan()}"}""") }
                            MenuItem("Fill down") { close(); d.id("edit.fillDown") }
                        }
                        is MenuTarget.Column -> {
                            MenuItem("Cut") { close(); actions.copy(true) }
                            MenuItem("Copy") { close(); actions.copy(false) }
                            MenuItem("Paste") { close(); actions.paste() }
                            HorizontalDivider()
                            MenuItem("Insert column") { close(); m.run("home.insertColumns", """{"cols":"${m.colSpan()}"}""") }
                            MenuItem("Delete column") { close(); m.run("home.deleteColumns", """{"cols":"${m.colSpan()}"}""") }
                            MenuItem("Hide") { close(); m.run("home.hideColumns", """{"cols":"${m.colSpan()}"}""") }
                            MenuItem("Column width…") { close(); m.panel = Panel.Form(Cmd("home.columnWidth", "Column width", "Home", "Cells", "{cols?, width: 64}", "")) }
                        }
                        is MenuTarget.Row -> {
                            MenuItem("Cut") { close(); actions.copy(true) }
                            MenuItem("Copy") { close(); actions.copy(false) }
                            MenuItem("Paste") { close(); actions.paste() }
                            HorizontalDivider()
                            MenuItem("Insert row") { close(); m.run("home.insertRows", """{"rows":"${m.rowSpan()}"}""") }
                            MenuItem("Delete row") { close(); m.run("home.deleteRows", """{"rows":"${m.rowSpan()}"}""") }
                            MenuItem("Hide") { close(); m.run("home.hideRows", """{"rows":"${m.rowSpan()}"}""") }
                            MenuItem("Row height…") { close(); m.panel = Panel.Form(Cmd("home.rowHeight", "Row height", "Home", "Cells", "{rows?, height: 20}", "")) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MenuItem(label: String, onClick: () -> Unit) = DropdownMenuItem({ Text(label, fontSize = 14.sp) }, onClick)

// ---- bottom ---------------------------------------------------------------------------------------------------------

@Composable
private fun StatusBar(m: EditorModel) {
    Row(Modifier.fillMaxWidth().background(WordBlue).padding(horizontal = 16.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            m.summary.ifEmpty { "Ready" },
            Modifier.weight(1f), color = Color.White, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        Text("${(m.zoom * 100).toInt()}%", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun QuickBar(m: EditorModel, d: Dispatcher, actions: EditorActions) {
    val cur = m.active
    Row(
        Modifier.fillMaxWidth().background(Surf).navigationBarsPadding().horizontalScroll(rememberScrollState()).padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        QBtn(Icons.Default.Keyboard, "Type in the selected cell") { m.startEditing() }
        QBtn(Icons.Default.ContentPaste, "Paste") { actions.paste() }
        QDivider()
        QBtn(Icons.Default.Undo, "Undo", enabled = m.canUndo) { m.undo() }
        QBtn(Icons.Default.Redo, "Redo", enabled = m.canRedo) { m.redo() }
        QDivider()
        QBtn(Icons.Default.FormatBold, "Bold", active = cur?.bold == true) { d.id("home.bold") }
        QBtn(Icons.Default.FormatItalic, "Italic", active = cur?.italic == true) { d.id("home.italic") }
        QBtn(Icons.Default.FormatUnderlined, "Underline", active = (cur?.underline?.toInt() ?: 0) != 0) { d.id("home.underline") }
        QBtn(Icons.Default.FormatColorFill, "Fill colour") { d.id("home.fillColor") }
        QDivider()
        QBtn(Icons.Default.Functions, "Insert function") { m.panel = Panel.Functions }
        QBtn(Icons.Default.Search, "Find and replace") { m.panel = Panel.Find }
        QBtn(Icons.Default.FilterList, "Filter", enabled = m.isEnabled("data.filter")) { d.id("data.filter") }
        QBtn(Icons.Default.Sort, "Sort A to Z", enabled = m.isEnabled("data.sortAscending")) { d.id("data.sortAscending") }
        QDivider()
        QBtn(Icons.Default.SelectAll, "Select all") { m.select(0, 0, MAX_ROW, MAX_COL, 0, 0) }
    }
}

@Composable
private fun QDivider() { Box(Modifier.padding(horizontal = 4.dp).width(1.dp).height(28.dp).background(Hairline)) }

@Composable
private fun QBtn(icon: ImageVector, desc: String, enabled: Boolean = true, active: Boolean = false, onClick: () -> Unit) {
    Box(
        Modifier.padding(vertical = 4.dp).size(46.dp)
            .background(if (active) SoftOn else Color.Transparent, androidx.compose.foundation.shape.RoundedCornerShape(10.dp))
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, desc, tint = if (enabled) Ink else Muted.copy(alpha = 0.5f)) }
}
