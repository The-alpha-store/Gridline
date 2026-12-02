package com.willkez.sheets.grid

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
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.willkez.sheets.ui.*

/** Ribbon buttons hidden from students, as "Tab:id". Hidden, not deleted: remove an entry to bring a button back. */
private val HIDDEN = setOf<String>()
private fun shown(tab: String, id: String) = "$tab:$id" !in HIDDEN

private val TABS = listOf("File", "Home", "Insert", "Data", "View")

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
    var colorFor by remember { mutableStateOf<String?>(null) }
    var showFormulaBar by remember { mutableStateOf(true) }
    val clipboard = LocalClipboardManager.current

    Column(Modifier.fillMaxSize().background(Backdrop).imePadding()) {
        TopBar(model, ribbonOpen, onBack, onSave = { onSave("xlsx") }, onToggleRibbon = { ribbonOpen = !ribbonOpen })
        RibbonTabs(tab, onPick = { if (it == "File") fileMenu = true else { tab = it; ribbonOpen = true } }) {
            DropdownMenu(fileMenu, { fileMenu = false }) {
                DropdownMenuItem({ Text("Open a file…") }, { fileMenu = false; onOpenFile() })
                DropdownMenuItem({ Text("Save as Excel (.xlsx)") }, { fileMenu = false; onSave("xlsx") })
                DropdownMenuItem({ Text("Save as CSV (.csv)") }, { fileMenu = false; onSave("csv") })
                DropdownMenuItem({ Text("Close") }, { fileMenu = false; onBack() })
            }
        }
        if (ribbonOpen) {
            Ribbon(tab, model, clipboard, pickColor = { colorFor = it }, showFormulaBar = showFormulaBar, toggleFormulaBar = { showFormulaBar = !showFormulaBar })
        }
        if (showFormulaBar) FormulaBar(model)
        Box(Modifier.weight(1f)) { SheetGrid(model) }
        StatusBar(model)
        QuickBar(model, clipboard, pickColor = { colorFor = it })
    }

    colorFor?.let { which ->
        AppSheet({ colorFor = null }) {
            SheetTitle(if (which == "fill") "Fill colour" else "Text colour", "Home")
            ColorChooser(autoLabel = if (which == "fill") "No fill" else "Automatic") { hex ->
                colorFor = null
                val value = if (hex == "auto") (if (which == "fill") "none" else "#000000") else "#$hex"
                model.color(if (which == "fill") "home.fillColor" else "home.fontColor", value)
            }
        }
    }
}

// ---- chrome ---------------------------------------------------------------------------------------------------------

@Composable
private fun TopBar(model: EditorModel, ribbonOpen: Boolean, onBack: () -> Unit, onSave: () -> Unit, onToggleRibbon: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().background(WordBlue).statusBarsPadding().height(56.dp).padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BarIcon(Icons.Default.ArrowBack, "Back", Color.White, onClick = onBack)
        BarIcon(Icons.Default.Save, "Save", Color.White, onClick = onSave)
        BarIcon(Icons.Default.Undo, "Undo", Color.White, enabled = model.canUndo, onClick = model::undo)
        BarIcon(Icons.Default.Redo, "Redo", Color.White, enabled = model.canRedo, onClick = model::redo)
        Text(model.title, Modifier.weight(1f).padding(horizontal = 8.dp), color = Color.White, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        BarIcon(if (ribbonOpen) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown, "Ribbon", Color.White, onClick = onToggleRibbon)
    }
}

@Composable
private fun BarIcon(icon: ImageVector, desc: String, tint: Color, enabled: Boolean = true, onClick: () -> Unit) {
    IconButton(onClick, enabled = enabled) { Icon(icon, desc, tint = if (enabled) tint else tint.copy(alpha = 0.4f)) }
}

@Composable
private fun RibbonTabs(current: String, onPick: (String) -> Unit, menu: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().background(RibbonBg).horizontalScroll(rememberScrollState())) {
        TABS.forEach { t ->
            Box {
                Text(
                    t, fontSize = 14.sp,
                    color = if (t == current) WordBlue else RibbonInk,
                    fontWeight = if (t == current) FontWeight.SemiBold else FontWeight.Normal,
                    modifier = Modifier.clickable { onPick(t) }.padding(horizontal = 18.dp, vertical = 12.dp),
                )
                if (t == "File") menu()
            }
        }
    }
}

// ---- ribbon ---------------------------------------------------------------------------------------------------------

@Composable
private fun Ribbon(
    tab: String, m: EditorModel, clipboard: androidx.compose.ui.platform.ClipboardManager,
    pickColor: (String) -> Unit, showFormulaBar: Boolean, toggleFormulaBar: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().background(RibbonSurface).horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.Top,
    ) {
        when (tab) {
            "Home" -> {
                Group("Clipboard") {
                    if (shown("Home", "paste")) RBtn(Icons.Default.ContentPaste, "Paste") { m.paste(clipboard.getText()?.text) }
                    if (shown("Home", "cut")) RBtn(Icons.Default.ContentCut, "Cut") { m.copy(cut = true)?.let { clipboard.setText(AnnotatedString(it)) } }
                    if (shown("Home", "copy")) RBtn(Icons.Default.ContentCopy, "Copy") { m.copy(cut = false)?.let { clipboard.setText(AnnotatedString(it)) } }
                    if (shown("Home", "clear")) RBtn(Icons.Default.Delete, "Clear contents") { m.run("edit.clearContents") }
                }
                Group("Font") {
                    if (shown("Home", "bold")) RBtn(Icons.Default.FormatBold, "Bold") { m.run("home.bold") }
                    if (shown("Home", "italic")) RBtn(Icons.Default.FormatItalic, "Italic") { m.run("home.italic") }
                    if (shown("Home", "underline")) RBtn(Icons.Default.FormatUnderlined, "Underline") { m.run("home.underline") }
                    if (shown("Home", "strike")) RBtn(Icons.Default.StrikethroughS, "Strikethrough") { m.run("home.strikethrough") }
                    if (shown("Home", "smaller")) RBtn(Icons.Default.TextDecrease, "Smaller text") { m.run("home.decreaseFontSize") }
                    if (shown("Home", "larger")) RBtn(Icons.Default.TextIncrease, "Larger text") { m.run("home.increaseFontSize") }
                    if (shown("Home", "textColor")) RBtn(Icons.Default.FormatColorText, "Text colour") { pickColor("font") }
                    if (shown("Home", "fill")) RBtn(Icons.Default.FormatColorFill, "Fill colour") { pickColor("fill") }
                }
                Group("Alignment") {
                    if (shown("Home", "left")) RBtn(Icons.Default.FormatAlignLeft, "Align left") { m.run("home.alignLeft") }
                    if (shown("Home", "center")) RBtn(Icons.Default.FormatAlignCenter, "Centre") { m.run("home.alignCenter") }
                    if (shown("Home", "right")) RBtn(Icons.Default.FormatAlignRight, "Align right") { m.run("home.alignRight") }
                    if (shown("Home", "wrap")) RBtn(Icons.Default.WrapText, "Wrap text") { m.run("home.wrapText") }
                    if (shown("Home", "merge")) RBtn(Icons.Default.MergeType, "Merge and centre") { m.run("home.mergeCenter") }
                }
                Group("Number") {
                    if (shown("Home", "percent")) RBtn(Icons.Default.Percent, "Percent") { m.run("home.percent") }
                    if (shown("Home", "comma")) RBtn(null, "Thousands separator", label = "1,000") { m.run("home.comma") }
                    if (shown("Home", "decMore")) RBtn(null, "More decimals", label = ".00→") { m.run("home.increaseDecimal") }
                    if (shown("Home", "decLess")) RBtn(null, "Fewer decimals", label = ".0←") { m.run("home.decreaseDecimal") }
                }
            }
            "Insert" -> Group("Cells") {
                if (shown("Insert", "row")) RBtn(Icons.Default.TableRows, "Insert row above") { m.run("home.insertRows", """{"rows":"${m.rowSpan()}"}""") }
                if (shown("Insert", "col")) RBtn(Icons.Default.ViewColumn, "Insert column left") { m.run("home.insertColumns", """{"cols":"${m.colSpan()}"}""") }
                if (shown("Insert", "delRow")) RBtn(Icons.Default.RemoveCircleOutline, "Delete row") { m.run("home.deleteRows", """{"rows":"${m.rowSpan()}"}""") }
                if (shown("Insert", "delCol")) RBtn(Icons.Default.Close, "Delete column") { m.run("home.deleteColumns", """{"cols":"${m.colSpan()}"}""") }
            }
            "Data" -> Group("Sort") {
                if (shown("Data", "sortAz")) RBtn(Icons.Default.ArrowUpward, "Sort A to Z") { m.run("data.sortAscending") }
                if (shown("Data", "sortZa")) RBtn(Icons.Default.ArrowDownward, "Sort Z to A") { m.run("data.sortDescending") }
            }
            "View" -> Group("Show") {
                if (shown("View", "zoomOut")) RBtn(Icons.Default.ZoomOut, "Zoom out") { m.changeZoom(m.zoom - 0.2f) }
                if (shown("View", "zoomIn")) RBtn(Icons.Default.ZoomIn, "Zoom in") { m.changeZoom(m.zoom + 0.2f) }
                if (shown("View", "formulaBar")) RBtn(Icons.Default.Functions, if (showFormulaBar) "Hide formula bar" else "Show formula bar") { toggleFormulaBar() }
            }
        }
    }
}

@Composable
private fun Group(label: String, content: @Composable RowScope.() -> Unit) {
    Column(Modifier.padding(end = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(content = content)
        Text(label, fontSize = 11.sp, color = Muted, modifier = Modifier.padding(top = 2.dp))
    }
    Box(Modifier.padding(end = 6.dp).width(1.dp).height(46.dp).background(Hairline))
}

@Composable
private fun RBtn(icon: ImageVector?, desc: String, label: String? = null, onClick: () -> Unit) {
    Box(Modifier.size(44.dp).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        if (icon != null) Icon(icon, desc, tint = WordBlue, modifier = Modifier.size(24.dp))
        else Text(label.orEmpty(), color = WordBlue, fontSize = 12.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
    }
}

// ---- formula bar ----------------------------------------------------------------------------------------------------

@Composable
private fun FormulaBar(m: EditorModel) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(m.focusRequest) { if (m.focusRequest > 0) runCatching { focus.requestFocus() } }
    val editing = m.draft != null
    Row(Modifier.fillMaxWidth().background(Surf).padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(addr(m.sel.row, m.sel.col), Modifier.width(52.dp), color = Ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
        Box(Modifier.width(1.dp).height(24.dp).background(Hairline))
        Text("fx", Modifier.padding(horizontal = 10.dp), color = Muted, fontSize = 13.sp, fontWeight = FontWeight.Bold)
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
    val cellW = 96.dp * z
    val cellH = 36.dp * z
    val headW = 44.dp * z
    // Reading `version` makes this whole grid redraw after every engine command.
    @Suppress("UNUSED_VARIABLE") val v = m.version
    Column(Modifier.fillMaxSize()) {
        Row {
            Cell("", headW, cellH, header = true, on = false)
            Row(Modifier.weight(1f).horizontalScroll(hs)) {
                for (c in 0 until GRID_COLS) Cell(columnLabel(c), cellW, cellH, header = true, on = c in m.sel.c0..m.sel.c1)
            }
        }
        LazyColumn(Modifier.fillMaxSize()) {
            items(GRID_ROWS) { r ->
                Row {
                    Cell((r + 1).toString(), headW, cellH, header = true, on = r in m.sel.r0..m.sel.r1)
                    Row(Modifier.weight(1f).horizontalScroll(hs)) {
                        for (c in 0 until GRID_COLS) {
                            val inSel = m.sel.contains(r, c)
                            val active = r == m.sel.row && c == m.sel.col
                            Cell(m.cellText(r, c), cellW, cellH, selected = inSel, active = active, onClick = { m.tap(r, c) })
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Cell(
    text: String, w: Dp, h: Dp, header: Boolean = false, on: Boolean = false,
    selected: Boolean = false, active: Boolean = false, onClick: (() -> Unit)? = null,
) {
    val looksNumeric = text.isNotEmpty() && text.trim().replace(",", "").removeSuffix("%").removePrefix("$").toDoubleOrNull() != null
    var mod = Modifier.width(w).height(h)
        .background(
            when {
                header && on -> SoftOn
                header -> Soft
                selected && !active -> SoftOn.copy(alpha = 0.55f)
                else -> Surf
            },
        )
        .border(0.5.dp, Hairline)
    if (active) mod = mod.border(BorderStroke(2.dp, WordBlue))
    if (onClick != null) mod = mod.clickable(onClick = onClick)
    Box(
        mod.padding(horizontal = 6.dp),
        contentAlignment = when { header -> Alignment.Center; looksNumeric -> Alignment.CenterEnd; else -> Alignment.CenterStart },
    ) {
        Text(text, color = if (header) Muted else Ink, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Clip)
    }
}

// ---- bottom ---------------------------------------------------------------------------------------------------------

@Composable
private fun StatusBar(m: EditorModel) {
    Row(Modifier.fillMaxWidth().background(WordBlue).padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            m.summary.ifEmpty { if (m.extend) "Tap a cell to stretch the selection" else "Ready" },
            Modifier.weight(1f), color = Color.White, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        Text("${(m.zoom * 100).toInt()}%", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun QuickBar(m: EditorModel, clipboard: androidx.compose.ui.platform.ClipboardManager, pickColor: (String) -> Unit) {
    Row(
        Modifier.fillMaxWidth().background(Surf).navigationBarsPadding().horizontalScroll(rememberScrollState()).padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        QBtn(Icons.Default.Keyboard, "Type in the selected cell") { m.startEditing() }
        QBtn(Icons.Default.ContentPaste, "Paste") { m.paste(clipboard.getText()?.text) }
        QDivider()
        QBtn(Icons.Default.Undo, "Undo", enabled = m.canUndo) { m.undo() }
        QBtn(Icons.Default.Redo, "Redo", enabled = m.canRedo) { m.redo() }
        QDivider()
        QBtn(Icons.Default.FormatBold, "Bold") { m.run("home.bold") }
        QBtn(Icons.Default.FormatItalic, "Italic") { m.run("home.italic") }
        QBtn(Icons.Default.FormatUnderlined, "Underline") { m.run("home.underline") }
        QBtn(Icons.Default.FormatColorFill, "Fill colour") { pickColor("fill") }
        QDivider()
        QBtn(Icons.Default.SelectAll, "Select a range", active = m.extend) { m.toggleExtend() }
    }
}

@Composable
private fun QDivider() { Box(Modifier.padding(horizontal = 4.dp).width(1.dp).height(28.dp).background(Hairline)) }

@Composable
private fun QBtn(icon: ImageVector, desc: String, enabled: Boolean = true, active: Boolean = false, onClick: () -> Unit) {
    Box(
        Modifier.padding(vertical = 4.dp).size(48.dp)
            .background(if (active) SoftOn else Color.Transparent, androidx.compose.foundation.shape.RoundedCornerShape(10.dp))
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, desc, tint = if (enabled) Ink else Muted.copy(alpha = 0.5f)) }
}
