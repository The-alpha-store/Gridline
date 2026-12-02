package com.willkez.sheets.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

/** Colours picked this session, newest first, so a favourite is one tap away next time. */
object RecentColors {
    val list = mutableStateListOf<String>()
    fun add(hex: String) {
        list.remove(hex); list.add(0, hex)
        while (list.size > 12) list.removeAt(list.size - 1)
    }
}

internal fun hexToColor(hex: String): Color? = hex.takeIf { it.length == 6 }?.toLongOrNull(16)?.let { Color(0xFF000000 or it) }
internal fun colorToHex(c: Color): String = "%02X%02X%02X".format((c.red * 255).roundToInt(), (c.green * 255).roundToInt(), (c.blue * 255).roundToInt())

/** Twelve everyday colours: ink and greys first, then one clear shade of each hue. */
private val BASIC = listOf("000000", "595959", "A6A6A6", "FFFFFF", "C00000", "ED7D31", "FFC000", "00B050", "00A3A3", "2B579A", "7030A0", "E83E8C")

@Composable
private fun Swatch(hex: String, size: Dp, onClick: (String) -> Unit) {
    val shape = RoundedCornerShape(4.dp)
    Box(
        Modifier.size(size).clip(shape).background(hexToColor(hex) ?: Color.Transparent)
            .border(1.dp, Color(0x33000000), shape).clickable { onClick(hex) },
    )
}

@Composable
private fun ChooserLabel(text: String) =
    Text(text, Modifier.padding(top = 6.dp, bottom = 2.dp), fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = Muted)

/**
 * The colour list used for text, shading, page colour, borders and shapes: a full grid of hues and shades,
 * standard colours, recently used colours and a custom picker. `autoLabel` adds the "Automatic" / "No colour" entry,
 * which reports `"auto"`.
 */
@Composable
fun ColorChooser(autoLabel: String?, onPick: (String) -> Unit) {
    var custom by remember { mutableStateOf(false) }
    fun pick(hex: String) { if (hex != "auto") RecentColors.add(hex); onPick(hex) }
    Column(Modifier.width(260.dp).padding(horizontal = 10.dp, vertical = 4.dp)) {
        if (autoLabel != null) {
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)).clickable { pick("auto") }.padding(vertical = 8.dp, horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(18.dp).border(1.dp, Muted, CircleShape))
                Text(autoLabel, Modifier.padding(start = 10.dp), fontSize = 14.sp)
            }
        }
        // A short, calm set: enough for everyday work, with "Custom colour" for anything else.
        ChooserLabel("Colours")
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            BASIC.chunked(6).forEach { row -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { row.forEach { Swatch(it, 36.dp, ::pick) } } }
        }
        if (RecentColors.list.isNotEmpty()) {
            ChooserLabel("Recent")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { RecentColors.list.take(6).forEach { Swatch(it, 36.dp, ::pick) } }
        }
        TextButton({ custom = true }, Modifier.padding(top = 4.dp)) { Text("Custom colour…") }
    }
    if (custom) CustomColorDialog("2B579A", { custom = false }) { custom = false; pick(it) }
}

/** Any colour: hue, saturation and brightness sliders, or a hex code. */
@Composable
fun CustomColorDialog(initial: String = "2B579A", onDismiss: () -> Unit, onPick: (String) -> Unit) {
    val hsv = remember { FloatArray(3).also { android.graphics.Color.colorToHSV((hexToColor(initial) ?: Color.Red).toArgb(), it) } }
    var h by remember { mutableFloatStateOf(hsv[0]) }
    var s by remember { mutableFloatStateOf(hsv[1]) }
    var v by remember { mutableFloatStateOf(hsv[2]) }
    val color = Color.hsv(h.coerceIn(0f, 359.9f), s.coerceIn(0f, 1f), v.coerceIn(0f, 1f))
    var hex by remember { mutableStateOf(colorToHex(color)) }
    fun fromSliders() { hex = colorToHex(Color.hsv(h.coerceIn(0f, 359.9f), s.coerceIn(0f, 1f), v.coerceIn(0f, 1f))) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Custom colour") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Box(Modifier.fillMaxWidth().height(48.dp).clip(RoundedCornerShape(10.dp)).background(hexToColor(hex) ?: color).border(1.dp, Color(0x33000000), RoundedCornerShape(10.dp)))
                Text("Hue", fontSize = 12.sp)
                Slider(h, { h = it; fromSliders() }, valueRange = 0f..359f)
                Text("Saturation", fontSize = 12.sp)
                Slider(s, { s = it; fromSliders() })
                Text("Brightness", fontSize = 12.sp)
                Slider(v, { v = it; fromSliders() })
                OutlinedTextField(
                    hex, { raw ->
                        val clean = raw.filter { it.isLetterOrDigit() }.uppercase().take(6)
                        hex = clean
                        hexToColor(clean)?.let { c ->
                            val a = FloatArray(3); android.graphics.Color.colorToHSV(c.toArgb(), a); h = a[0]; s = a[1]; v = a[2]
                        }
                    },
                    singleLine = true, label = { Text("Hex") }, prefix = { Text("#") },
                )
            }
        },
        confirmButton = { TextButton({ hexToColor(hex)?.let { onPick(hex) } }, enabled = hexToColor(hex) != null) { Text("OK") } },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } },
    )
}
