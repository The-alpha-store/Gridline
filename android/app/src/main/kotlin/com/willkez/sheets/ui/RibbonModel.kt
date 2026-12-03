package com.willkez.sheets.ui

import com.willkez.sheets.bridge.CatalogItem

/** One input of a command, read from the engine's free-form `params` text, e.g. `{range?, name: "Calibri"}`. */
enum class FieldKind { TEXT, NUMBER, BOOL, JSON }

data class ParamField(val name: String, val optional: Boolean, val hint: String, val kind: FieldKind, val options: List<String>)

private val NUMBERISH = Regex("^-?\\d+(\\.\\d+)?(\\.\\.-?\\d+(\\.\\d+)?)?$")
private val FIELD = Regex("^([A-Za-z_][A-Za-z0-9_]*)(\\?)?\\s*(?::\\s*(.*))?$", RegexOption.DOT_MATCHES_ALL)

/** The text between the first `{` and its matching `}` (commentary after it is ignored). */
private fun firstObject(p: String): String? {
    val start = p.indexOf('{')
    if (start < 0) return null
    var depth = 0
    var inQuote = false
    for (i in start until p.length) {
        val ch = p[i]
        if (ch == '"') inQuote = !inQuote
        if (inQuote) continue
        if (ch == '{') depth++
        if (ch == '}') { depth--; if (depth == 0) return p.substring(start + 1, i) }
    }
    return null
}

/** Splits on commas that are not inside quotes or brackets. */
private fun splitTop(s: String): List<String> {
    val out = mutableListOf<String>()
    var depth = 0
    var inQuote = false
    val cur = StringBuilder()
    for (ch in s) {
        if (ch == '"') inQuote = !inQuote
        if (!inQuote) {
            if (ch == '{' || ch == '[' || ch == '(') depth++
            if (ch == '}' || ch == ']' || ch == ')') depth--
            if (ch == ',' && depth == 0) { out.add(cur.toString()); cur.clear(); continue }
        }
        cur.append(ch)
    }
    if (cur.isNotBlank()) out.add(cur.toString())
    return out
}

fun parseParams(p: String): List<ParamField> {
    val body = firstObject(p) ?: return emptyList()
    val alternatives = p.contains("} | {") || p.contains("}|{")
    return splitTop(body).mapNotNull { raw ->
        val m = FIELD.find(raw.trim()) ?: return@mapNotNull null
        val name = m.groupValues[1]
        val optional = m.groupValues[2].isNotEmpty() || alternatives
        val hint = m.groupValues[3].trim()
        val parts = hint.split("|").map { it.trim() }
        val options = parts.takeWhile { !it.contains(':') && !it.startsWith("{") && it.isNotEmpty() }.map { it.trim('"') }.filter { it.isNotBlank() }
        val kind = when {
            hint.startsWith("{") || hint.startsWith("[") -> FieldKind.JSON
            hint.startsWith("bool") || hint == "true|false" -> FieldKind.BOOL
            NUMBERISH.matches(hint) || hint == "n" || hint == "index" || hint == "number" -> FieldKind.NUMBER
            else -> FieldKind.TEXT
        }
        ParamField(name, optional, hint, kind, if (options.size >= 2 && kind == FieldKind.TEXT) options else emptyList())
    }
}

/** A command as the ribbon knows it: where Excel puts it (tab, group), its label, and its input. */
data class Cmd(val id: String, val label: String, val tab: String, val group: String, val params: String, val shortcut: String) {
    val fields: List<ParamField> by lazy { parseParams(params) }

    /** `range` and `sheet` default to the selection / active sheet, so they never need asking for. */
    val needsInput: Boolean get() = fields.any { !it.optional && it.name != "range" && it.name != "sheet" && it.name != "cell" }

    /** A command whose only input is a choice from a list (borders preset, chart type…) shows as a menu. */
    val enumField: ParamField? get() = fields.singleOrNull { !it.optional && it.options.size >= 2 }
}

class RibbonGroup(val name: String, val cmds: List<Cmd>)

/**
 * Tabs a student sees. Draw, Automate and Developer (pen input, Office scripts, macros) are left out of the phone app,
 * and so are charts for now (the engine builds them, but the phone cannot draw them yet): see [HIDDEN_GROUPS].
 */
val RIBBON_TABS = listOf("Home", "Insert", "Page Layout", "Formulas", "Data", "Review", "View")

/** Tabs that appear only while they apply (inside a table or a pivot table). */
val CONTEXT_TABS = listOf("Table Design", "PivotTable Analyze", "PivotTable Design")

/** "Tab › Group" pairs left off the phone ribbon until the phone can draw them. */
val HIDDEN_GROUPS = setOf("Insert › Charts", "Insert › Sparklines", "Insert › Illustrations", "Insert › Text")

class RibbonModel(val all: List<Cmd>) {
    private val byTab: Map<String, List<Cmd>> = all.groupBy { it.tab }
    val tabs: List<String> = RIBBON_TABS.filter { byTab.containsKey(it) }
    fun tabCmds(tab: String): List<Cmd> = byTab[tab].orEmpty()
    fun groups(tab: String): List<RibbonGroup> =
        tabCmds(tab).filter { "$tab › ${it.group}" !in HIDDEN_GROUPS }.groupBy { it.group }.map { (g, c) -> RibbonGroup(g, c) }
    fun contextTabs(enabled: Set<String>): List<String> = CONTEXT_TABS.filter { t -> tabCmds(t).any { it.id in enabled } }

    companion object {
        fun from(items: List<CatalogItem>) = RibbonModel(items.map { Cmd(it.id, it.label, it.tab, it.group, it.params, it.shortcut) })
    }
}
