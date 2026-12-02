package com.willkez.sheets.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.willkez.sheets.R
import com.willkez.sheets.data.TEMPLATES
import com.willkez.sheets.data.Template
import com.willkez.sheets.grid.Recent
import java.util.Calendar

private fun greeting(): String = when (Calendar.getInstance().get(Calendar.HOUR_OF_DAY)) {
    in 5..11 -> "Good morning"
    in 12..17 -> "Good afternoon"
    else -> "Good evening"
}

/** The first screen after onboarding: greeting, search, starter templates, recent workbooks and a New button. */
@Composable
fun HomeScreen(
    recents: List<Recent>,
    onNew: (Template) -> Unit,
    onOpenFile: () -> Unit,
    onOpenRecent: (Recent) -> Unit,
) {
    var query by remember { mutableStateOf("") }
    var menu by remember { mutableStateOf(false) }
    val shown = recents.filter { it.title.contains(query, ignoreCase = true) }

    Box(Modifier.fillMaxSize().background(WashBrush)) {
        Column(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxWidth().background(HomeSlate).statusBarsPadding().padding(horizontal = 16.dp, vertical = 14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(52.dp).clip(RoundedCornerShape(14.dp)).background(Color.White), contentAlignment = Alignment.Center) {
                        Image(painterResource(R.drawable.sheets_logo), "Gridline", Modifier.size(40.dp))
                    }
                    Column(Modifier.weight(1f).padding(start = 14.dp)) {
                        Text(greeting(), color = Color.White.copy(alpha = 0.75f), fontSize = 13.sp)
                        Text("Gridline", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
                    }
                    IconButton(onOpenFile) { Icon(Icons.Default.FolderOpen, "Open a file", tint = Color.White) }
                    Box {
                        IconButton({ menu = true }) { Icon(Icons.Default.MoreVert, "More", tint = Color.White) }
                        DropdownMenu(menu, { menu = false }) {
                            DropdownMenuItem({ Text("Follow system theme") }, { Pal.mode = Pal.SYSTEM; menu = false })
                            DropdownMenuItem({ Text("Light theme") }, { Pal.mode = Pal.LIGHT; menu = false })
                            DropdownMenuItem({ Text("Dark theme") }, { Pal.mode = Pal.DARK; menu = false })
                        }
                    }
                }
                Spacer(Modifier.height(14.dp))
                Row(
                    Modifier.fillMaxWidth().height(52.dp).clip(CircleShape).background(Color.White).padding(horizontal = 18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Default.Search, "Search", tint = Color(0xFF475467))
                    BasicTextField(
                        query, { query = it }, singleLine = true,
                        textStyle = TextStyle(color = Color(0xFF1B1B1B), fontSize = 16.sp),
                        cursorBrush = SolidColor(HomeSlate),
                        modifier = Modifier.weight(1f).padding(start = 12.dp),
                        decorationBox = { inner ->
                            Box(contentAlignment = Alignment.CenterStart) {
                                if (query.isEmpty()) Text("Search recent workbooks", color = Color(0xFF667085), fontSize = 16.sp)
                                inner()
                            }
                        },
                    )
                }
            }

            LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 110.dp)) {
                item { Text("Start something new", Modifier.padding(start = 16.dp, top = 22.dp, bottom = 12.dp), color = Ink, fontSize = 17.sp) }
                item {
                    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        items(TEMPLATES) { t -> TemplateCard(t) { onNew(t) } }
                    }
                }
                item { Text("Recent", Modifier.padding(start = 16.dp, top = 26.dp, bottom = 8.dp), color = Ink, fontSize = 17.sp) }
                if (shown.isEmpty()) {
                    item { EmptyRecent(searching = query.isNotEmpty(), onOpenFile = onOpenFile) }
                } else {
                    items(shown) { r -> RecentRow(r) { onOpenRecent(r) } }
                }
            }
        }
        ExtendedFloatingActionButton(
            onClick = { onNew(TEMPLATES.first()) },
            modifier = Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(20.dp),
            containerColor = HomeSlate, contentColor = Color.White,
            shape = RoundedCornerShape(18.dp),
        ) {
            Icon(Icons.Default.Add, null)
            Spacer(Modifier.width(10.dp))
            Text("New workbook")
        }
    }
}

@Composable
private fun TemplateCard(t: Template, onClick: () -> Unit) {
    Column(Modifier.width(112.dp).clickable(onClick = onClick)) {
        val shape = RoundedCornerShape(14.dp)
        Box(Modifier.fillMaxWidth().height(128.dp).clip(shape).background(Soft).border(2.dp, HomeSlate, shape), contentAlignment = Alignment.Center) {
            if (t.id == "blank") {
                Box(Modifier.size(48.dp).background(Outline.copy(alpha = 0.5f), CircleShape), contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.Add, "Blank", tint = Muted, modifier = Modifier.size(28.dp))
                }
            } else {
                MiniSheet()
            }
        }
        Text(t.name, Modifier.padding(top = 8.dp), color = Ink, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(t.subtitle, color = Muted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** A tiny drawn spreadsheet (header band, rules) used as every template's thumbnail. */
@Composable
private fun MiniSheet() {
    val band = HomeSlate
    val line = Muted.copy(alpha = 0.45f)
    Canvas(Modifier.fillMaxSize().padding(14.dp)) {
        val w = size.width
        val h = size.height
        val rows = 6
        val cols = 3
        drawRect(band.copy(alpha = 0.35f), topLeft = Offset(0f, 0f), size = androidx.compose.ui.geometry.Size(w, h / rows))
        for (r in 0..rows) drawLine(line, Offset(0f, h * r / rows), Offset(w, h * r / rows), strokeWidth = 2f)
        for (c in 0..cols) drawLine(line, Offset(w * c / cols, 0f), Offset(w * c / cols, h), strokeWidth = 2f)
    }
}

@Composable
private fun EmptyRecent(searching: Boolean, onOpenFile: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(vertical = 30.dp, horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(Icons.Default.Description, null, tint = Outline, modifier = Modifier.size(64.dp))
        Spacer(Modifier.height(14.dp))
        Text(if (searching) "Nothing matches" else "No workbooks yet", color = Ink, fontSize = 17.sp)
        Text(
            if (searching) "Try a different name." else "Workbooks you create or open show up here.",
            color = Muted, fontSize = 13.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp),
        )
        if (!searching) TextButton(onOpenFile, Modifier.padding(top = 8.dp)) { Text("Open a file", color = Muted) }
    }
}

@Composable
private fun RecentRow(r: Recent, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Default.GridOn, null, tint = WordBlue, modifier = Modifier.size(30.dp))
        Column(Modifier.padding(start = 14.dp)) {
            Text(r.title, color = Ink, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("Open in this session", color = Muted, fontSize = 12.sp)
        }
    }
}
