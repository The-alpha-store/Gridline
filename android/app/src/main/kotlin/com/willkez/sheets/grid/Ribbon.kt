package com.willkez.sheets.grid

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.willkez.sheets.ui.*

private val FONTS = listOf("Calibri", "Arial", "Aptos", "Times New Roman", "Georgia", "Verdana", "Courier New", "Cambria", "Consolas", "Roboto")
private val SIZES = listOf(8, 9, 10, 11, 12, 14, 16, 18, 20, 24, 28, 36, 48, 72)
private val NUMBER_FORMATS = listOf("General", "Number", "Currency", "Accounting", "Short Date", "Long Date", "Time", "Percentage", "Fraction", "Scientific", "Text")

/** Home groups drawn by hand (the rest of Excel's Home tab is built from the engine's catalogue). */
private val HOME_CURATED = setOf("Clipboard", "Font", "Alignment", "Number")

fun tabColor(tab: String): Color = when (tab) {
    "Home" -> Color(0xFF2E7D32)
    "Insert" -> Color(0xFF00897B)
    "Page Layout" -> Color(0xFFEF6C00)
    "Formulas" -> Color(0xFF8E24AA)
    "Data" -> Color(0xFF2B579A)
    "Review" -> Color(0xFFC62828)
    "View" -> Color(0xFF00838F)
    else -> Color(0xFFC55A11) // contextual tabs
}

data class MenuEntry(val label: String, val enabled: Boolean = true, val hint: String = "", val onClick: () -> Unit)

// ---- tab strip ------------------------------------------------------------------------------------------------------

@Composable
fun RibbonTabStrip(m: EditorModel, tab: String, expanded: Boolean, onTab: (String) -> Unit, fileMenu: @Composable () -> Unit, onFile: () -> Unit) {
    val ribbon = m.ribbon
    val tabs = ribbon?.tabs ?: listOf("Home")
    val context = ribbon?.contextTabs(m.enabled).orEmpty()
    Column(Modifier.fillMaxWidth().background(RibbonBg)) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
            Box { TabLabel("File", false, tabColor("Home"), bold = true, onClick = onFile); fileMenu() }
            tabs.forEach { t -> TabLabel(t, tab == t && expanded, tabColor(t)) { onTab(t) } }
            context.forEach { t -> TabLabel(t, tab == t && expanded, tabColor(t), contextual = true) { onTab(t) } }
        }
        HorizontalDivider(color = Hairline)
    }
}

@Composable
private fun TabLabel(text: String, selected: Boolean, color: Color, bold: Boolean = false, contextual: Boolean = false, onClick: () -> Unit) {
    Box(Modifier.height(38.dp).clickable(onClick = onClick).padding(horizontal = 14.dp), contentAlignment = Alignment.Center) {
        Text(
            text, fontSize = 13.sp, maxLines = 1,
            color = if (selected || contextual || bold) color else RibbonInk,
            fontWeight = if (selected || bold) FontWeight.SemiBold else FontWeight.Normal,
        )
        if (selected) Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(3.dp).background(color))
    }
}

// ---- ribbon body ----------------------------------------------------------------------------------------------------

@Composable
fun RibbonBody(m: EditorModel, tab: String, d: Dispatcher) {
    val accent = tabColor(tab)
    Surface(color = RibbonSurface, contentColor = RibbonInk) {
        Column {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 4.dp, vertical = 4.dp)) {
                val skip = if (tab == "Home") HOME_CURATED else emptySet()
                if (tab == "Home") HomeGroups(m, d, accent)
                m.ribbon?.groups(tab)?.filter { it.name !in skip }?.forEach { g -> GenericGroup(g, m, d, accent) }
            }
            HorizontalDivider(color = Hairline)
        }
    }
}

private fun Cmd.entry(m: EditorModel, d: Dispatcher) = MenuEntry(label, m.isEnabled(id), shortcut.substringBefore(" / ")) { d(this) }

/** One group as Excel lays it out: one or two big buttons, or stacked small ones (three to a column). Long groups keep the rest under "More". */
@Composable
private fun GenericGroup(g: RibbonGroup, m: EditorModel, d: Dispatcher, accent: Color) {
    val shown = g.cmds.take(9)
    val rest = g.cmds.drop(shown.size)
    GroupBox(g.name) {
        if (shown.size <= 2) {
            shown.forEach { c -> CmdButton(c, m, d, accent, big = true) }
        } else {
            shown.chunked(3).forEach { col -> Column(Modifier.padding(horizontal = 1.dp)) { col.forEach { c -> CmdButton(c, m, d, accent, big = false) } } }
        }
        if (rest.isNotEmpty()) MenuBig("More", "more", true, accent, rest.map { it.entry(m, d) })
    }
}

@Composable
private fun CmdButton(c: Cmd, m: EditorModel, d: Dispatcher, accent: Color, big: Boolean) {
    val enabled = m.isEnabled(c.id)
    val choice = c.enumField
    if (choice != null) {
        val entries = choice.options.map { opt -> MenuEntry(opt, enabled) { d.id(c.id, mapOf(choice.name to opt)) } }
        if (big) MenuBig(c.label, c.id, enabled, accent, entries) else MenuSmall(c.label, c.id, enabled, accent, entries)
    } else if (big) {
        BigBtn(c.label, c.id, enabled, false, accent) { d(c) }
    } else {
        SmallBtn(c.label, c.id, enabled, false, accent) { d(c) }
    }
}

// ---- Home: the hand-drawn groups ------------------------------------------------------------------------------------

@Composable
private fun HomeGroups(m: EditorModel, d: Dispatcher, accent: Color) {
    val cur = m.cell(m.sel.row, m.sel.col)
    fun on(id: String) = m.isEnabled(id)
    val sizeText = cur?.size?.let { if (it % 1f == 0f) it.toInt().toString() else it.toString() } ?: "11"

    GroupBox("Clipboard") {
        BigBtn("Paste", "edit.paste", on("edit.paste"), false, accent) { d.id("edit.paste") }
        Column {
            SmallBtn("Cut", "edit.cut", on("edit.cut"), false, accent) { d.id("edit.cut") }
            SmallBtn("Copy", "edit.copy", on("edit.copy"), false, accent) { d.id("edit.copy") }
            SmallBtn("Format", "edit.formatPainter", on("edit.formatPainter"), false, accent) { d.id("edit.formatPainter") }
        }
    }
    GroupBox("Font") {
        Column(Modifier.padding(horizontal = 2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Combo("Font", 96, FONTS.map { f -> MenuEntry(f) { d.id("home.fontName", mapOf("name" to f)) } })
                Spacer(Modifier.width(4.dp))
                Combo(sizeText, 52, SIZES.map { s -> MenuEntry("$s") { d.id("home.fontSize", mapOf("size" to s)) } })
                MiniBtn("home.increaseFontSize", "Larger text", on("home.increaseFontSize"), false, accent) { d.id("home.increaseFontSize") }
                MiniBtn("home.decreaseFontSize", "Smaller text", on("home.decreaseFontSize"), false, accent) { d.id("home.decreaseFontSize") }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                MiniBtn("home.bold", "Bold", on("home.bold"), cur?.bold == true, accent) { d.id("home.bold") }
                MiniBtn("home.italic", "Italic", on("home.italic"), cur?.italic == true, accent) { d.id("home.italic") }
                MiniBtn("home.underline", "Underline", on("home.underline"), ((cur?.underline?.toInt() ?: 0) != 0), accent) { d.id("home.underline") }
                MiniBtn("home.strikethrough", "Strikethrough", on("home.strikethrough"), cur?.strike == true, accent) { d.id("home.strikethrough") }
                MiniBtn("home.fontColor", "Text colour", on("home.fontColor"), false, accent) { d.id("home.fontColor") }
                MiniBtn("home.fillColor", "Fill colour", on("home.fillColor"), false, accent) { d.id("home.fillColor") }
                val presets = m.ribbon?.all?.firstOrNull { it.id == "home.borders" }?.enumField?.options ?: listOf("all", "outside", "bottom", "none")
                MiniMenu("home.borders", "Borders", on("home.borders"), accent, presets.map { p -> MenuEntry(p) { d.id("home.borders", mapOf("preset" to p)) } })
            }
        }
    }
    GroupBox("Alignment") {
        Column(Modifier.padding(horizontal = 2.dp)) {
            Row {
                MiniBtn("home.alignTop", "Top", on("home.alignTop"), false, accent) { d.id("home.alignTop") }
                MiniBtn("home.alignMiddle", "Middle", on("home.alignMiddle"), false, accent) { d.id("home.alignMiddle") }
                MiniBtn("home.alignBottom", "Bottom", on("home.alignBottom"), false, accent) { d.id("home.alignBottom") }
                MiniBtn("home.wrapText", "Wrap text", on("home.wrapText"), false, accent) { d.id("home.wrapText") }
            }
            Row {
                MiniBtn("home.alignLeft", "Left", on("home.alignLeft"), cur?.halign?.toInt() == 1, accent) { d.id("home.alignLeft") }
                MiniBtn("home.alignCenter", "Centre", on("home.alignCenter"), cur?.halign?.toInt() == 2, accent) { d.id("home.alignCenter") }
                MiniBtn("home.alignRight", "Right", on("home.alignRight"), cur?.halign?.toInt() == 3, accent) { d.id("home.alignRight") }
                MiniBtn("home.mergeCenter", "Merge and centre", on("home.mergeCenter"), false, accent) { d.id("home.mergeCenter") }
            }
        }
    }
    GroupBox("Number") {
        Column(Modifier.padding(horizontal = 2.dp)) {
            Combo("General", 124, NUMBER_FORMATS.map { f -> MenuEntry(f) { d.id("home.numberFormat", mapOf("format" to f)) } })
            Row {
                MiniBtn("home.accounting", "Currency", on("home.accounting"), false, accent) { d.id("home.accounting") }
                MiniBtn("home.percent", "Percent", on("home.percent"), false, accent) { d.id("home.percent") }
                MiniText(",", "Thousands separator", on("home.comma"), accent) { d.id("home.comma") }
                MiniText(".0+", "More decimals", on("home.increaseDecimal"), accent) { d.id("home.increaseDecimal") }
                MiniText(".0-", "Fewer decimals", on("home.decreaseDecimal"), accent) { d.id("home.decreaseDecimal") }
            }
        }
    }
}

// ---- building blocks ------------------------------------------------------------------------------------------------

@Composable
fun GroupBox(title: String, content: @Composable RowScope.() -> Unit) {
    Column(Modifier.padding(horizontal = 3.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.heightIn(min = 72.dp), verticalAlignment = Alignment.Top, content = content)
        Text(title, fontSize = 10.sp, color = Muted, maxLines = 1, modifier = Modifier.padding(top = 2.dp))
    }
    Box(Modifier.padding(horizontal = 3.dp).width(1.dp).height(84.dp).background(Hairline))
}

private fun inkFor(enabled: Boolean, accent: Color) = if (enabled) accent else RibbonInk.copy(alpha = 0.35f)

@Composable
fun BigBtn(label: String, id: String, enabled: Boolean, active: Boolean, accent: Color, onClick: () -> Unit) {
    Column(
        Modifier.width(62.dp).clip(RoundedCornerShape(8.dp)).background(if (active) accent.copy(alpha = 0.2f) else Color.Transparent)
            .clickable(enabled = enabled, onClick = onClick).padding(vertical = 6.dp, horizontal = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        CmdIcon(id, label, inkFor(enabled, accent), 26)
        Spacer(Modifier.height(4.dp))
        Text(
            label, fontSize = 10.sp, lineHeight = 12.sp, maxLines = 2, textAlign = TextAlign.Center, overflow = TextOverflow.Ellipsis,
            color = if (enabled) RibbonInk else RibbonInk.copy(alpha = 0.35f),
        )
    }
}

@Composable
fun SmallBtn(label: String, id: String, enabled: Boolean, active: Boolean, accent: Color, onClick: () -> Unit) {
    Row(
        Modifier.height(30.dp).widthIn(min = 92.dp, max = 138.dp).padding(vertical = 1.dp).clip(RoundedCornerShape(5.dp))
            .background(if (active) accent.copy(alpha = 0.22f) else Color.Transparent)
            .clickable(enabled = enabled, onClick = onClick).padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CmdIcon(id, label, inkFor(enabled, accent), 16)
        Spacer(Modifier.width(6.dp))
        Text(label, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, color = if (enabled) RibbonInk else RibbonInk.copy(alpha = 0.35f))
    }
}

@Composable
fun MenuBig(label: String, id: String, enabled: Boolean, accent: Color, entries: List<MenuEntry>) {
    var open by remember { mutableStateOf(false) }
    Box {
        BigBtn("$label ▾", id, enabled, false, accent) { open = true }
        EntryMenu(open, { open = false }, entries)
    }
}

@Composable
fun MenuSmall(label: String, id: String, enabled: Boolean, accent: Color, entries: List<MenuEntry>) {
    var open by remember { mutableStateOf(false) }
    Box {
        SmallBtn("$label ▾", id, enabled, false, accent) { open = true }
        EntryMenu(open, { open = false }, entries)
    }
}

@Composable
private fun EntryMenu(open: Boolean, onDismiss: () -> Unit, entries: List<MenuEntry>) {
    DropdownMenu(open, onDismiss) {
        entries.forEach { e ->
            DropdownMenuItem(
                text = { Text(e.label, fontSize = 14.sp) },
                trailingIcon = { if (e.hint.isNotEmpty()) Text(e.hint, fontSize = 11.sp, color = Muted) },
                enabled = e.enabled,
                onClick = { onDismiss(); e.onClick() },
            )
        }
    }
}

@Composable
fun MiniBtn(id: String, label: String, enabled: Boolean, active: Boolean, accent: Color, onClick: () -> Unit) {
    Box(
        Modifier.size(34.dp).padding(2.dp).clip(RoundedCornerShape(6.dp)).background(if (active) accent.copy(alpha = 0.25f) else Color.Transparent)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { CmdIcon(id, label, inkFor(enabled, accent), 20) }
}

@Composable
private fun MiniText(text: String, desc: String, enabled: Boolean, accent: Color, onClick: () -> Unit) {
    Box(Modifier.size(34.dp).padding(2.dp).clip(RoundedCornerShape(6.dp)).clickable(enabled = enabled, onClick = onClick), contentAlignment = Alignment.Center) {
        Text(text, color = inkFor(enabled, accent), fontSize = 12.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun MiniMenu(id: String, label: String, enabled: Boolean, accent: Color, entries: List<MenuEntry>) {
    var open by remember { mutableStateOf(false) }
    Box {
        MiniBtn(id, label, enabled, false, accent) { open = true }
        EntryMenu(open, { open = false }, entries)
    }
}

@Composable
private fun Combo(value: String, width: Int, entries: List<MenuEntry>) {
    var open by remember { mutableStateOf(false) }
    Box {
        Row(
            Modifier.width(width.dp).height(32.dp).clip(RoundedCornerShape(6.dp)).border(1.dp, Hairline, RoundedCornerShape(6.dp))
                .background(Surf).clickable { open = true }.padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(value, Modifier.weight(1f), fontSize = 12.sp, color = Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Icon(Icons.Default.KeyboardArrowDown, null, tint = Muted, modifier = Modifier.size(16.dp))
        }
        EntryMenu(open, { open = false }, entries)
    }
}
