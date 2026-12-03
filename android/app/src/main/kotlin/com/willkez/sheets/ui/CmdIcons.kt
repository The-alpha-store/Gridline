package com.willkez.sheets.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val BY_ID: Map<String, ImageVector> = mapOf(
    "file.new" to Icons.Default.NoteAdd, "file.open" to Icons.Default.FolderOpen, "file.save" to Icons.Default.Save,
    "file.print" to Icons.Default.Print, "file.exportPdf" to Icons.Default.PictureAsPdf, "file.properties" to Icons.Default.Info,
    "edit.paste" to Icons.Default.ContentPaste, "edit.cut" to Icons.Default.ContentCut, "edit.copy" to Icons.Default.ContentCopy,
    "edit.formatPainter" to Icons.Default.FormatPaint, "edit.find" to Icons.Default.Search, "edit.replace" to Icons.Default.FindReplace,
    "edit.selectAll" to Icons.Default.SelectAll, "edit.clearAll" to Icons.Default.Delete, "edit.clearContents" to Icons.Default.Backspace,
    "edit.undo" to Icons.Default.Undo, "edit.redo" to Icons.Default.Redo,
    "home.bold" to Icons.Default.FormatBold, "home.italic" to Icons.Default.FormatItalic, "home.underline" to Icons.Default.FormatUnderlined,
    "home.strikethrough" to Icons.Default.StrikethroughS, "home.superscript" to Icons.Default.Superscript, "home.subscript" to Icons.Default.Subscript,
    "home.fillColor" to Icons.Default.FormatColorFill, "home.fontColor" to Icons.Default.FormatColorText, "home.borders" to Icons.Default.BorderAll,
    "home.increaseFontSize" to Icons.Default.TextIncrease, "home.decreaseFontSize" to Icons.Default.TextDecrease, "home.fontSize" to Icons.Default.FormatSize,
    "home.alignLeft" to Icons.Default.FormatAlignLeft, "home.alignCenter" to Icons.Default.FormatAlignCenter, "home.alignRight" to Icons.Default.FormatAlignRight,
    "home.alignTop" to Icons.Default.VerticalAlignTop, "home.alignMiddle" to Icons.Default.VerticalAlignCenter, "home.alignBottom" to Icons.Default.VerticalAlignBottom,
    "home.wrapText" to Icons.Default.WrapText, "home.mergeCenter" to Icons.Default.MergeType, "home.mergeCells" to Icons.Default.MergeType,
    "home.increaseIndent" to Icons.Default.FormatIndentIncrease, "home.decreaseIndent" to Icons.Default.FormatIndentDecrease,
    "home.percent" to Icons.Default.Percent, "home.accounting" to Icons.Default.AttachMoney, "home.increaseDecimal" to Icons.Default.Add, "home.decreaseDecimal" to Icons.Default.Remove,
    "home.conditionalFormat" to Icons.Default.Rule, "home.formatAsTable" to Icons.Default.TableChart,
    "home.insertRows" to Icons.Default.TableRows, "home.insertColumns" to Icons.Default.ViewColumn, "home.insertSheet" to Icons.Default.NoteAdd,
    "home.deleteRows" to Icons.Default.RemoveCircleOutline, "home.deleteColumns" to Icons.Default.RemoveCircleOutline, "home.deleteSheet" to Icons.Default.Delete,
    "data.sortAscending" to Icons.Default.ArrowUpward, "data.sortDescending" to Icons.Default.ArrowDownward, "data.sort" to Icons.Default.Sort,
    "data.filter" to Icons.Default.FilterList, "data.removeDuplicates" to Icons.Default.Layers, "data.refreshAll" to Icons.Default.Refresh,
    "formulas.insertFunction" to Icons.Default.Functions, "formulas.autoSum" to Icons.Default.Functions, "formulas.calculateNow" to Icons.Default.Calculate,
    "formulas.calculateSheet" to Icons.Default.Calculate, "formulas.defineName" to Icons.Default.Label,
    "insert.table" to Icons.Default.TableChart, "insert.pivotTable" to Icons.Default.PivotTableChart, "insert.link" to Icons.Default.Link,
    "insert.comment" to Icons.Default.Comment, "insert.picture" to Icons.Default.Image,
    "review.spelling" to Icons.Default.Spellcheck, "review.protectSheet" to Icons.Default.Lock, "review.unprotectSheet" to Icons.Default.LockOpen,
    "review.comment" to Icons.Default.Comment, "review.thesaurus" to Icons.Default.MenuBook,
    "view.zoomIn" to Icons.Default.ZoomIn, "view.zoomOut" to Icons.Default.ZoomOut, "view.gridlines" to Icons.Default.GridOn, "view.headings" to Icons.Default.ViewColumn,
    "view.freezePanes" to Icons.Default.AcUnit, "view.freezeTopRow" to Icons.Default.AcUnit, "view.freezeFirstColumn" to Icons.Default.AcUnit,
    "sheet.rename" to Icons.Default.Edit, "sheet.hide" to Icons.Default.VisibilityOff, "sheet.unhide" to Icons.Default.Visibility, "sheet.tabColor" to Icons.Default.Palette,
)

/** Keyword fallbacks, so every command in Excel's tree gets a sensible icon without a hand-made table of 300 entries. */
private val KEYWORDS: List<Pair<String, ImageVector>> = listOf(
    "sort" to Icons.Default.Sort, "filter" to Icons.Default.FilterList, "table" to Icons.Default.TableChart, "pivot" to Icons.Default.PivotTableChart,
    "chart" to Icons.Default.BarChart, "format" to Icons.Default.FormatPaint, "color" to Icons.Default.Palette, "border" to Icons.Default.BorderAll,
    "date" to Icons.Default.DateRange, "time" to Icons.Default.Schedule, "text" to Icons.Default.TextFields, "name" to Icons.Default.Label,
    "link" to Icons.Default.Link, "comment" to Icons.Default.Comment, "note" to Icons.Default.Notes, "protect" to Icons.Default.Lock,
    "hide" to Icons.Default.VisibilityOff, "show" to Icons.Default.Visibility, "zoom" to Icons.Default.ZoomIn, "print" to Icons.Default.Print,
    "insert" to Icons.Default.Add, "delete" to Icons.Default.Delete, "remove" to Icons.Default.Delete, "clear" to Icons.Default.Backspace,
    "calculate" to Icons.Default.Calculate, "function" to Icons.Default.Functions, "sum" to Icons.Default.Functions, "trace" to Icons.Default.Timeline,
    "validation" to Icons.Default.Rule, "forecast" to Icons.Default.Timeline, "group" to Icons.Default.Layers, "refresh" to Icons.Default.Refresh,
    "page" to Icons.Default.Description, "margin" to Icons.Default.Description, "undo" to Icons.Default.Undo, "redo" to Icons.Default.Redo,
)

fun iconFor(id: String, label: String): ImageVector? {
    BY_ID[id]?.let { return it }
    val l = label.lowercase()
    return KEYWORDS.firstOrNull { l.contains(it.first) }?.second
}

/** The command's icon, or two letters of its label on a tinted tile when nothing fits. */
@Composable
fun CmdIcon(id: String, label: String, tint: Color, size: Int = 24) {
    val icon = iconFor(id, label)
    if (icon != null) {
        Icon(icon, label, tint = tint, modifier = Modifier.size(size.dp))
    } else {
        Box(Modifier.size(size.dp).background(tint.copy(alpha = 0.18f), RoundedCornerShape(6.dp)), contentAlignment = Alignment.Center) {
            Text(label.filter { it.isLetter() }.take(2), color = tint, fontSize = (size * 0.42f).sp, fontWeight = FontWeight.Bold)
        }
    }
}
