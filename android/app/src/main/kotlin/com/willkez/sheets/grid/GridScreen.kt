package com.willkez.sheets.grid

import android.util.Log
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.willkez.sheets.bridge.MobileSession
import com.willkez.sheets.ui.Backdrop
import com.willkez.sheets.ui.Hairline
import com.willkez.sheets.ui.Danger
import com.willkez.sheets.ui.Ink
import com.willkez.sheets.ui.Muted
import com.willkez.sheets.ui.Soft
import com.willkez.sheets.ui.Surf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * STEP 1 PLACEHOLDER (see docs/KICKOFF_PROMPT.md): a read-only grid whose text comes from the Rust engine, to prove the
 * bridge works end to end. The real touch grid (selection, formula bar, editing) replaces this in step 2.
 * The UI never touches the workbook model: it only calls MobileSession.execute(...) and MobileSession.grid(...).
 */
private const val ROWS = 40
private const val COLS = 12
private val CELL_W = 88.dp
private val CELL_H = 34.dp
private val HEAD_W = 44.dp

private sealed interface GridState {
    data object Loading : GridState
    data class Ready(val cells: Map<Pair<Int, Int>, String>) : GridState
    data class Failed(val message: String) : GridState
}

private fun colName(index: Int): String {
    var n = index
    val sb = StringBuilder()
    do {
        sb.insert(0, 'A' + (n % 26))
        n = n / 26 - 1
    } while (n >= 0)
    return sb.toString()
}

/** Starts the engine, fills a few demo cells with engine commands, then reads the visible window back. */
private fun loadDemo(): GridState = try {
    val session = MobileSession()
    val demo = listOf(
        "A1" to "Item", "B1" to "Cost",
        "A2" to "Books", "B2" to "25",
        "A3" to "Pens", "B3" to "4",
        "A4" to "Total", "B4" to "=SUM(B2:B3)",
    )
    for ((cell, input) in demo) {
        // Parameter names follow the engine's control protocol: {"cell":"B2","input":"=SUM(A1:A9)"}.
        session.execute("cell.set", """{"cell":"$cell","input":"$input"}""")
    }
    val cells = session.grid(0u, 0u, ROWS.toUInt(), COLS.toUInt())
        .associate { (it.row.toInt() to it.col.toInt()) to it.text }
    GridState.Ready(cells)
} catch (t: Throwable) {
    // Friendly sentence for the user; the technical detail goes to the log for whoever reads CI/adb output.
    Log.e("Gridline", "Engine start failed", t)
    GridState.Failed("Gridline could not start its spreadsheet engine. Please close the app and open it again.")
}

@Composable
fun GridScreen() {
    val state by produceState<GridState>(GridState.Loading) {
        value = withContext(Dispatchers.Default) { loadDemo() }
    }
    Column(Modifier.fillMaxSize().background(Backdrop).systemBarsPadding()) {
        Text(
            "Gridline",
            color = Ink, fontSize = 18.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.fillMaxWidth().background(Surf).padding(horizontal = 16.dp, vertical = 12.dp),
        )
        when (val s = state) {
            GridState.Loading -> Centered("Starting…", Muted)
            is GridState.Failed -> Centered(s.message, Danger)
            is GridState.Ready -> Grid(s.cells)
        }
    }
}

@Composable
private fun Centered(text: String, color: androidx.compose.ui.graphics.Color) {
    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Text(text, color = color, fontSize = 15.sp)
    }
}

@Composable
private fun Grid(cells: Map<Pair<Int, Int>, String>) {
    Box(
        Modifier.fillMaxSize()
            .verticalScroll(rememberScrollState())
            .horizontalScroll(rememberScrollState()),
    ) {
        Column {
            Row {
                Cell("", HEAD_W, header = true)
                for (c in 0 until COLS) Cell(colName(c), CELL_W, header = true)
            }
            for (r in 0 until ROWS) {
                Row {
                    Cell((r + 1).toString(), HEAD_W, header = true)
                    for (c in 0 until COLS) Cell(cells[r to c].orEmpty(), CELL_W)
                }
            }
        }
    }
}

@Composable
private fun Cell(text: String, width: androidx.compose.ui.unit.Dp, header: Boolean = false) {
    Box(
        Modifier.width(width).height(CELL_H)
            .background(if (header) Soft else Surf)
            .border(0.5.dp, Hairline)
            .padding(horizontal = 6.dp),
        contentAlignment = if (header) Alignment.Center else Alignment.CenterStart,
    ) {
        Text(
            text,
            color = if (header) Muted else Ink,
            fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Clip,
        )
    }
}
