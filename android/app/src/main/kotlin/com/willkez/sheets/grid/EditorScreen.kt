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
import com.willkez.sheets.bridge.StyledCell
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
        copy = { cut -> model.copy(cut)?.let { clipboard.setText(AnnotatedString(it)) } },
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
        Box(Modifier.weight(1f)) { SheetGrid(model) }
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
        Text(addr(m.sel.row, m.sel.col), Modifier.width(52.dp), color = Ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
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
            IconButton({ m.commit() }, Modifier.size(40.dp)) { Icon(Icons.Default.Check, "Done", tint = WordBlue) }
        }
    }
    HorizontalDivider(color = Hairline)
}

// ---- grid -----------------------------------------------------------------------------------------------------------

@Composable
private fun SheetGrid(m: EditorModel) {
    val hs = rememberScrollState()
    val z = m.zoom
    fun colW(c: Int): Dp = ((m.colPx.getOrNull(c) ?: 64f) * 1.3f * z).dp
    fun rowH(r: Int): Dp {
        val px = m.rowPx.getOrNull(r) ?: 20f
        return if (px <= 0f) 0.dp else (max(px * 1.6f, 30f) * z).dp
    }
    val headW = 44.dp * z
    Column(Modifier.fillMaxSize()) {
        Row {
            HeaderCell("", headW, 30.dp * z, on = false)
            Row(Modifier.weight(1f).horizontalScroll(hs)) {
                for (c in 0 until GRID_COLS) HeaderCell(columnLabel(c), colW(c), 30.dp * z, on = c in m.sel.c0..m.sel.c1)
            }
        }
        LazyColumn(Modifier.fillMaxSize()) {
            items(GRID_ROWS) { r ->
                val h = rowH(r)
                if (h > 0.dp) {
                    Row {
                        HeaderCell((r + 1).toString(), headW, h, on = r in m.sel.r0..m.sel.r1)
                        Row(Modifier.weight(1f).horizontalScroll(hs)) {
                            for (c in 0 until GRID_COLS) {
                                GridCell(
                                    m.cell(r, c), colW(c), h, z,
                                    selected = m.sel.contains(r, c), active = r == m.sel.row && c == m.sel.col,
                                    onClick = { m.tap(r, c) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HeaderCell(text: String, w: Dp, h: Dp, on: Boolean) {
    Box(
        Modifier.width(w).height(h).background(if (on) SoftOn else Soft).border(0.5.dp, Hairline),
        contentAlignment = Alignment.Center,
    ) { Text(text, color = if (on) Ink else Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Clip) }
}

@Composable
private fun GridCell(st: StyledCell?, w: Dp, h: Dp, z: Float, selected: Boolean, active: Boolean, onClick: () -> Unit) {
    val text = st?.text.orEmpty()
    val fill = st?.bg?.takeIf { it >= 0 }?.let { Color(0xFF000000.toInt() or it) }
    val ink = st?.fg?.takeIf { it >= 0 }?.let { Color(0xFF000000.toInt() or it) } ?: Ink
    val numeric = text.isNotEmpty() && text.trim().replace(",", "").removeSuffix("%").removePrefix("$").toDoubleOrNull() != null
    val align = when (st?.align?.toInt()) {
        1 -> Alignment.CenterStart
        2 -> Alignment.Center
        3 -> Alignment.CenterEnd
        else -> if (numeric) Alignment.CenterEnd else Alignment.CenterStart
    }
    var mod = Modifier.width(w).height(h).background(fill ?: Surf)
    if (selected && !active) mod = mod.background(SoftOn.copy(alpha = 0.45f))
    mod = mod.border(0.5.dp, Hairline)
    if (active) mod = mod.border(BorderStroke(2.dp, WordBlue))
    Box(mod.clickable(onClick = onClick).padding(horizontal = 6.dp), contentAlignment = align) {
        if (text.isNotEmpty()) {
            val decoration = when {
                st?.underline == true && st.strike -> TextDecoration.combine(listOf(TextDecoration.Underline, TextDecoration.LineThrough))
                st?.underline == true -> TextDecoration.Underline
                st?.strike == true -> TextDecoration.LineThrough
                else -> null
            }
            Text(
                text, color = ink, maxLines = 1, overflow = TextOverflow.Clip,
                fontSize = ((st?.size ?: 11f) * 1.2f * z).coerceIn(8f, 44f).sp,
                fontWeight = if (st?.bold == true) FontWeight.Bold else FontWeight.Normal,
                fontStyle = if (st?.italic == true) FontStyle.Italic else FontStyle.Normal,
                textDecoration = decoration,
            )
        }
    }
}

// ---- bottom ---------------------------------------------------------------------------------------------------------

@Composable
private fun StatusBar(m: EditorModel) {
    Row(Modifier.fillMaxWidth().background(WordBlue).padding(horizontal = 16.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            m.summary.ifEmpty { if (m.extend) "Tap a cell to stretch the selection" else "Ready" },
            Modifier.weight(1f), color = Color.White, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        Text("${(m.zoom * 100).toInt()}%", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun QuickBar(m: EditorModel, d: Dispatcher, actions: EditorActions) {
    val cur = m.cell(m.sel.row, m.sel.col)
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
        QBtn(Icons.Default.FormatUnderlined, "Underline", active = cur?.underline == true) { d.id("home.underline") }
        QBtn(Icons.Default.FormatColorFill, "Fill colour") { d.id("home.fillColor") }
        QDivider()
        QBtn(Icons.Default.Functions, "Insert function") { m.panel = Panel.Functions }
        QBtn(Icons.Default.Search, "Find and replace") { m.panel = Panel.Find }
        QBtn(Icons.Default.FilterList, "Filter", enabled = m.isEnabled("data.filter")) { d.id("data.filter") }
        QBtn(Icons.Default.Sort, "Sort A to Z", enabled = m.isEnabled("data.sortAscending")) { d.id("data.sortAscending") }
        QDivider()
        QBtn(Icons.Default.SelectAll, "Select a range", active = m.extend) { m.toggleExtend() }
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
