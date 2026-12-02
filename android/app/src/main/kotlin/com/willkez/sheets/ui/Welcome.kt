package com.willkez.sheets.ui

import androidx.compose.animation.core.*
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.willkez.sheets.R
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The first screen after the system splash. It starts on the same colour, so the hand-over is seamless: the logo settles in
 * with a small overshoot, the name and tagline fade up, then the whole thing fades away.
 */
@Composable
fun SheetsSplash(onDone: () -> Unit) {
    val pop = remember { Animatable(0.6f) }
    val fade = remember { Animatable(0f) }
    val out = remember { Animatable(1f) }
    LaunchedEffect(Unit) {
        launch { pop.animateTo(1f, spring(dampingRatio = 0.55f, stiffness = 220f)) }
        delay(180)
        fade.animateTo(1f, tween(450))
        delay(650)
        out.animateTo(0f, tween(320))
        onDone()
    }
    Box(
        Modifier.fillMaxSize().graphicsLayer { alpha = out.value }.background(colorResource(R.color.sheets_splash)),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Image(painterResource(R.drawable.sheets_logo), "Gridline", Modifier.size(132.dp).scale(pop.value).graphicsLayer { alpha = (pop.value - 0.6f) / 0.4f })
            Spacer(Modifier.height(18.dp))
            Column(Modifier.graphicsLayer { alpha = fade.value; translationY = (1f - fade.value) * 18f }, horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Gridline", fontSize = 32.sp, fontWeight = FontWeight.Bold, color = Color(0xFF14573A), letterSpacing = 0.5.sp)
                Spacer(Modifier.height(4.dp))
                Text("Numbers, made simple.", fontSize = 14.sp, color = Color(0xFF4F6B5C))
            }
        }
    }
}

private data class Page(val icon: ImageVector, val title: String, val text: String)

private val PAGES = listOf(
    Page(Icons.Default.EditNote, "Welcome to Gridline", "A spreadsheet in your pocket. Budgets, marks, timetables and charts, anywhere you are."),
    Page(Icons.Default.AutoAwesome, "Write with AI", "Ask the assistant to build a table, write a formula or tidy your data. One Undo takes it all back."),
    Page(Icons.Default.Dashboard, "Every tool you need", "Formulas, formatting, sorting and charts, in tabs you know, with the most used ones under your thumb."),
    Page(Icons.Default.FolderOpen, "Your files, your way", "Open Excel and CSV files, save to any folder, export when you are done. Everything works offline."),
)

/** Shown once, on first launch (and again from the menu on the home screen). */
@Composable
fun OnboardingScreen(onFinish: () -> Unit) {
    val pager = rememberPagerState { PAGES.size }
    val scope = rememberCoroutineScope()
    val last = pager.currentPage == PAGES.lastIndex
    Box(Modifier.fillMaxSize().background(Brush.linearGradient(ThemeGradient))) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 24.dp)) {
            Row(Modifier.fillMaxWidth().height(48.dp), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                if (!last) TextButton(onFinish) { Text("Skip", color = Color.White.copy(alpha = 0.85f)) }
            }
            HorizontalPager(pager, Modifier.weight(1f)) { n ->
                val p = PAGES[n]
                val bob by rememberInfiniteTransition(label = "bob").animateFloat(-6f, 6f, infiniteRepeatable(tween(2200, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "y")
                Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    Box(
                        Modifier.size(168.dp).graphicsLayer { translationY = bob * density }.clip(CircleShape).background(Color.White.copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(Modifier.size(116.dp).clip(CircleShape).background(Color.White), contentAlignment = Alignment.Center) {
                            Icon(p.icon, null, Modifier.size(58.dp), tint = WordBlue)
                        }
                    }
                    Spacer(Modifier.height(40.dp))
                    Text(p.title, color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(14.dp))
                    Text(p.text, color = Color.White.copy(alpha = 0.88f), fontSize = 16.sp, lineHeight = 24.sp, textAlign = TextAlign.Center, modifier = Modifier.widthIn(max = 360.dp))
                }
            }
            Row(Modifier.fillMaxWidth().padding(vertical = 14.dp), horizontalArrangement = Arrangement.Center) {
                PAGES.indices.forEach { k ->
                    val on = k == pager.currentPage
                    Box(Modifier.padding(horizontal = 3.dp).size(width = if (on) 24.dp else 8.dp, height = 8.dp).clip(CircleShape).background(Color.White.copy(alpha = if (on) 1f else 0.4f)))
                }
            }
            Button(
                { if (last) onFinish() else scope.launch { pager.animateScrollToPage(pager.currentPage + 1) } },
                Modifier.fillMaxWidth().heightIn(min = 54.dp).padding(bottom = 12.dp), shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = WordBlueDark),
            ) { Text(if (last) "Get started" else "Continue", fontSize = 16.sp, fontWeight = FontWeight.SemiBold) }
        }
    }
}
