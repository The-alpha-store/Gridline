package com.willkez.sheets.ui

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

/** Where things are on screen, so the tour can point at the real buttons. Each screen tags what it wants pointed at. */
object Coach {
    val rects = mutableStateMapOf<String, Rect>()
}

fun Modifier.coachTarget(key: String): Modifier = this.onGloballyPositioned { Coach.rects[key] = it.boundsInRoot() }

/**
 * One stop of the tour. [key] names the tagged element to light up (null centres the card). A [tryIt] step leaves the screen
 * usable: the person does the thing, and the tour moves on by itself when the document changes.
 */
data class CoachStep(val key: String?, val title: String, val text: String, val tryIt: Boolean = false)

/**
 * A live tour drawn over the real screen: the rest dims, the chosen element is lit and pulses, and a card explains it.
 * [edits] is any number that changes whenever the document is edited (the revision), which finishes a try-it step.
 */
@Composable
fun CoachTour(steps: List<CoachStep>, edits: Long, onFinish: () -> Unit) {
    var i by remember { mutableIntStateOf(0) }
    val step = steps[i]
    val last = i == steps.lastIndex
    var origin by remember { mutableStateOf(Offset.Zero) }
    var size by remember { mutableStateOf(IntSize.Zero) }
    val startEdits = remember(i) { edits }

    if (step.tryIt) {
        LaunchedEffect(edits, i) {
            if (edits != startEdits) { delay(900); if (i < steps.lastIndex) i++ else onFinish() }
        }
    }

    val density = LocalDensity.current
    val target = step.key?.let { Coach.rects[it] }?.translate(-origin)
    val pad = with(density) { 6.dp.toPx() }
    val hole = target?.let { Rect(it.left - pad, it.top - pad, it.right + pad, it.bottom + pad) }
    val pulse by rememberInfiniteTransition(label = "pulse").animateFloat(0f, 1f, infiniteRepeatable(tween(1500, easing = LinearEasing)), label = "ring")
    val blocking = !step.tryIt

    Box(
        Modifier.fillMaxSize().onGloballyPositioned { origin = it.boundsInRoot().topLeft; size = it.size },
    ) {
        Canvas(
            Modifier.fillMaxSize().graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                .then(
                    if (blocking) Modifier.pointerInput(i) {
                        awaitEachGesture { awaitFirstDown().consume() } // the dim layer swallows touches; the card has the buttons
                    } else Modifier,
                ),
        ) {
            if (blocking) drawRect(Color.Black.copy(alpha = 0.76f))
            if (hole != null) {
                val corner = CornerRadius(14.dp.toPx())
                if (blocking) drawRoundRect(Color.Black, hole.topLeft, hole.size, corner, blendMode = BlendMode.Clear)
                val grow = pulse * 10.dp.toPx()
                drawRoundRect(
                    Color.White.copy(alpha = 1f - pulse), Offset(hole.left - grow, hole.top - grow),
                    Size(hole.width + grow * 2, hole.height + grow * 2), CornerRadius(14.dp.toPx() + grow), style = Stroke(2.dp.toPx()),
                )
                drawRoundRect(Color.White, hole.topLeft, hole.size, corner, style = Stroke(1.5.dp.toPx()))
            }
        }

        val screenH = size.height.toFloat().coerceAtLeast(1f)
        val tall = hole != null && hole.height > screenH * 0.4f
        val lower = hole != null && !tall && hole.center.y > screenH * 0.55f
        val cardMod = when {
            hole == null -> Modifier.align(Alignment.Center)
            tall -> Modifier.align(Alignment.TopCenter).padding(top = 130.dp)
            lower -> Modifier.align(Alignment.BottomCenter).padding(bottom = with(density) { (screenH - hole.top).toDp() } + 14.dp)
            else -> Modifier.align(Alignment.TopCenter).padding(top = with(density) { hole.bottom.toDp() } + 14.dp)
        }
        Surface(
            cardMod.padding(horizontal = 16.dp).widthIn(max = 420.dp).fillMaxWidth(),
            shape = RoundedCornerShape(22.dp), color = Surf, contentColor = Ink, shadowElevation = 16.dp,
        ) {
            Column(Modifier.padding(horizontal = 18.dp, vertical = 16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    steps.indices.forEach { k ->
                        Box(Modifier.size(width = if (k == i) 18.dp else 6.dp, height = 6.dp).clip(CircleShape).background(if (k == i) WordBlue else Hairline))
                    }
                    Spacer(Modifier.weight(1f))
                    if (step.tryIt) Text("TRY IT", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = WordBlue, letterSpacing = 1.sp)
                }
                Spacer(Modifier.height(10.dp))
                Text(step.title, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(4.dp))
                Text(step.text, fontSize = 14.sp, lineHeight = 20.sp, color = Muted)
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (!last) TextButton(onFinish) { Text("Skip tour", color = Muted) }
                    Spacer(Modifier.weight(1f))
                    Button(
                        { if (last) onFinish() else i++ },
                        shape = RoundedCornerShape(12.dp), colors = ButtonDefaults.buttonColors(containerColor = WordBlue),
                    ) { Text(if (last) "Start writing" else if (step.tryIt) "Skip this" else "Next", fontWeight = FontWeight.SemiBold) }
                }
            }
        }
    }
}
