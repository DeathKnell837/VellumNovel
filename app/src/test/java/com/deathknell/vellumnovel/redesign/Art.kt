package com.deathknell.vellumnovel.redesign

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.material3.Text
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Made-up titles and drawn covers for the style pictures. Nothing here is a real work. */
data class Demo(val title: String, val kind: String, val line: String, val a: Color, val b: Color, val seed: Int, val progress: Float = 0f)

val DEMOS = listOf(
    Demo("The Lantern Road", "Novel", "Chapter 41 of 120", Color(0xFF2E3A8C), Color(0xFFE7A35B), 1, 0.34f),
    Demo("Salt and Sky", "Comic", "Episode 88", Color(0xFF0F6E78), Color(0xFFBFE8D9), 2, 0.7f),
    Demo("Tin Crown", "Comic", "Chapter 12", Color(0xFF5B1F3A), Color(0xFFF2C14E), 3, 0.15f),
    Demo("Harbor of Ash", "Watch", "Episode 3 · 14 min left", Color(0xFF1B2838), Color(0xFFE4572E), 4, 0.55f),
    Demo("Night Post", "Watch", "1 h 32 min", Color(0xFF231942), Color(0xFF9F86C0), 5, 0.2f),
    Demo("Ember Garden", "Comic", "Chapter 7", Color(0xFF3D2C2E), Color(0xFFF28482), 6),
    Demo("Paper Moons", "Comic", "Episode 21", Color(0xFF14213D), Color(0xFFFCA311), 7),
    Demo("The Quiet Forge", "Novel", "Chapter 3", Color(0xFF283618), Color(0xFFDDA15E), 8),
    Demo("Blue Station", "Watch", "Episode 10", Color(0xFF03045E), Color(0xFF90E0EF), 9),
    Demo("Nine Bells", "Watch", "58 min", Color(0xFF370617), Color(0xFFFFBA08), 10),
    Demo("Cloud Orchard", "Comic", "Chapter 30", Color(0xFF2B2D42), Color(0xFF8D99AE), 11),
    Demo("River of Glass", "Comic", "Episode 5", Color(0xFF004B23), Color(0xFF9EF01A), 12)
)

/** A cover drawn from two colours: sky, a sun and hills, with the title on it. */
@Composable
fun DemoArt(d: Demo, modifier: Modifier = Modifier, showTitle: Boolean = true, big: Boolean = false) {
    Box(modifier.background(Brush.verticalGradient(listOf(d.a, d.b)))) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width; val h = size.height
            val sx = w * (0.25f + (d.seed % 5) * 0.12f)
            drawCircle(Color.White.copy(alpha = 0.55f), radius = w * 0.14f, center = Offset(sx, h * 0.32f))
            val back = Path().apply {
                moveTo(0f, h * 0.72f); lineTo(w * 0.35f, h * (0.52f + (d.seed % 3) * 0.04f)); lineTo(w * 0.7f, h * 0.68f); lineTo(w, h * 0.55f); lineTo(w, h); lineTo(0f, h); close()
            }
            drawPath(back, d.a.copy(alpha = 0.55f))
            val front = Path().apply {
                moveTo(0f, h * 0.84f); lineTo(w * 0.45f, h * 0.7f); lineTo(w, h * 0.86f); lineTo(w, h); lineTo(0f, h); close()
            }
            drawPath(front, Color.Black.copy(alpha = 0.35f))
            drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.55f)), startY = h * 0.55f), size = Size(w, h))
        }
        if (showTitle) Text(
            d.title,
            style = TextStyle(color = Color.White, fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold, fontSize = if (big) 26.sp else 13.sp, lineHeight = if (big) 30.sp else 15.sp),
            modifier = Modifier.align(Alignment.BottomStart).padding(if (big) 18.dp else 8.dp)
        )
    }
}
