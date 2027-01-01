package com.deathknell.vellumnovel.redesign

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Style A, "Night Shelf": dark, covers first, one library for every kind, a floating bar. */
object A {
    val bg = Color(0xFF0E0F13)
    val card = Color(0xFF1A1C23)
    val line = Color(0xFF2A2D37)
    val text = Color(0xFFF2EEE6)
    val dim = Color(0xFF9A9AA6)
    val accent = Color(0xFFE9B872)
}

@Composable
fun T(s: String, size: TextUnit, color: Color, weight: FontWeight = FontWeight.Normal, serif: Boolean = false, modifier: Modifier = Modifier, lines: Int = 1) =
    Text(s, modifier = modifier, maxLines = lines, overflow = TextOverflow.Ellipsis,
        style = TextStyle(fontSize = size, color = color, fontWeight = weight, fontFamily = if (serif) FontFamily.Serif else FontFamily.SansSerif))

@Composable
fun Cover(d: Demo, width: Dp, ratio: Float = 2f / 3f, radius: Dp = 10.dp, title: Boolean = false) =
    DemoArt(d, Modifier.width(width).aspectRatio(ratio).clip(RoundedCornerShape(radius)), showTitle = title)

@Composable
private fun Chip(s: String, on: Boolean) {
    Box(
        Modifier.clip(CircleShape).background(if (on) A.accent else A.card).padding(horizontal = 16.dp, vertical = 9.dp)
    ) { T(s, 14.sp, if (on) Color(0xFF1B1408) else A.text, FontWeight.Medium) }
}

@Composable
private fun PillBar(selected: Int) {
    val items = listOf(Icons.Rounded.Home to "Home", Icons.Rounded.CollectionsBookmark to "Library", Icons.Rounded.Explore to "Browse", Icons.Rounded.MoreHoriz to "More")
    Row(
        Modifier.padding(horizontal = 28.dp, vertical = 14.dp).fillMaxWidth().clip(CircleShape).background(Color(0xFF22252E)).padding(6.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        items.forEachIndexed { i, (icon, label) ->
            Row(
                Modifier.clip(CircleShape).background(if (i == selected) A.accent else Color.Transparent).padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(icon, null, tint = if (i == selected) Color(0xFF1B1408) else A.dim, modifier = Modifier.size(22.dp))
                if (i == selected) { Spacer(Modifier.width(6.dp)); T(label, 14.sp, Color(0xFF1B1408), FontWeight.SemiBold) }
            }
        }
    }
}

@Composable
private fun Section(s: String, action: String = "See all") {
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 22.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        T(s, 19.sp, A.text, FontWeight.SemiBold, modifier = Modifier.weight(1f)); T(action, 14.sp, A.accent)
    }
}

@Composable
private fun Bar(p: Float, modifier: Modifier = Modifier, color: Color = A.accent) {
    Box(modifier.height(4.dp).clip(CircleShape).background(A.line)) { Box(Modifier.fillMaxHeight().fillMaxWidth(p).background(color)) }
}

@Composable
fun AHome() {
    Box(Modifier.fillMaxSize().background(A.bg)) {
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 30.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                T("Good evening", 24.sp, A.text, FontWeight.Bold, serif = true, modifier = Modifier.weight(1f))
                Icon(Icons.Rounded.Search, null, tint = A.text, modifier = Modifier.padding(10.dp).size(24.dp))
            }
            // The last thing you had open, big.
            val d = DEMOS[3]
            Box(Modifier.padding(horizontal = 20.dp).fillMaxWidth().height(206.dp).clip(RoundedCornerShape(22.dp))) {
                DemoArt(d, Modifier.fillMaxSize(), showTitle = false)
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xE6000000)))))
                Column(Modifier.align(Alignment.BottomStart).padding(18.dp)) {
                    T("KEEP WATCHING", 11.sp, A.accent, FontWeight.Bold)
                    T(d.title, 26.sp, Color.White, FontWeight.Bold, serif = true)
                    T(d.line, 14.sp, Color(0xFFD8D4CC))
                    Spacer(Modifier.height(10.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Row(Modifier.clip(CircleShape).background(A.accent).padding(horizontal = 18.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.PlayArrow, null, tint = Color(0xFF1B1408), modifier = Modifier.size(20.dp)); Spacer(Modifier.width(6.dp)); T("Go on", 15.sp, Color(0xFF1B1408), FontWeight.SemiBold)
                        }
                        Spacer(Modifier.width(14.dp)); Bar(d.progress, Modifier.width(120.dp), Color.White)
                    }
                }
            }
            Row(Modifier.padding(start = 20.dp, top = 18.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Chip("All", true); Chip("Novels", false); Chip("Comics", false); Chip("Watch", false)
            }
            Section("Continue")
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(start = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                listOf(DEMOS[0], DEMOS[1], DEMOS[2], DEMOS[4]).forEach { c ->
                    Column(Modifier.width(104.dp)) {
                        Cover(c, 104.dp)
                        Spacer(Modifier.height(6.dp)); Bar(c.progress)
                        Spacer(Modifier.height(6.dp)); T(c.title, 13.sp, A.text, FontWeight.Medium)
                        T("${c.kind} · ${c.line}", 12.sp, A.dim)
                    }
                }
            }
            Section("New chapters for you")
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(start = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                listOf(DEMOS[5], DEMOS[6], DEMOS[10], DEMOS[11]).forEach { c -> Cover(c, 104.dp, title = true) }
            }
        }
        Box(Modifier.align(Alignment.BottomCenter)) { PillBar(0) }
    }
}

@Composable
fun ABrowse() {
    Box(Modifier.fillMaxSize().background(A.bg)) {
        Column(Modifier.fillMaxSize()) {
            T("Browse", 28.sp, A.text, FontWeight.Bold, serif = true, modifier = Modifier.padding(start = 20.dp, top = 30.dp))
            Row(Modifier.padding(20.dp).fillMaxWidth().height(52.dp).clip(CircleShape).background(A.card).padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Search, null, tint = A.dim); Spacer(Modifier.width(10.dp)); T("Search novels, comics and shows", 15.sp, A.dim)
            }
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(start = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Chip("Comics", true); Chip("Watch", false); Chip("Novels", false)
                // 18+ stays off until you switch it on and say you are 18 or older.
                Row(Modifier.clip(CircleShape).border(1.dp, A.line, CircleShape).padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Lock, null, tint = A.dim, modifier = Modifier.size(16.dp)); Spacer(Modifier.width(4.dp)); T("18+ off", 13.sp, A.dim)
                }
            }
            Section("Comics: manga and manhwa", "Sources")
            Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                listOf(listOf(2, 5, 10), listOf(6, 11, 0)).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        row.forEach { i ->
                            Column(Modifier.weight(1f)) { Cover(DEMOS[i], 104.dp); Spacer(Modifier.height(6.dp)); T(DEMOS[i].title, 13.sp, A.text, FontWeight.Medium); T(DEMOS[i].kind, 12.sp, A.dim) }
                        }
                    }
                }
            }
            Section("Official sites", "All 26")
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(start = 20.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                listOf("Comics Site" to Color(0xFF2F6E4F), "Toon Hub" to Color(0xFF3A5BA0), "Manga Daily" to Color(0xFF9C3D54)).forEach { (n, c) ->
                    Column(Modifier.width(140.dp).clip(RoundedCornerShape(16.dp)).background(A.card).padding(12.dp)) {
                        Box(Modifier.size(36.dp).clip(RoundedCornerShape(10.dp)).background(c), contentAlignment = Alignment.Center) { T(n.take(1), 16.sp, Color.White, FontWeight.Bold) }
                        Spacer(Modifier.height(8.dp)); T(n, 14.sp, A.text, FontWeight.Medium); T("Opens in the app", 12.sp, A.dim)
                    }
                }
            }
        }
        Box(Modifier.align(Alignment.BottomCenter)) { PillBar(2) }
    }
}

@Composable
fun ATitle() {
    val d = DEMOS[2]
    Column(Modifier.fillMaxSize().background(A.bg)) {
        Box(Modifier.fillMaxWidth().height(330.dp)) {
            DemoArt(d, Modifier.fillMaxSize(), showTitle = false)
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0x66000000), A.bg))))
            Icon(Icons.AutoMirrored.Rounded.ArrowBack, null, tint = Color.White, modifier = Modifier.padding(start = 16.dp, top = 34.dp).size(26.dp))
            Row(Modifier.align(Alignment.BottomStart).padding(20.dp), verticalAlignment = Alignment.Bottom) {
                Cover(d, 112.dp, radius = 12.dp)
                Spacer(Modifier.width(16.dp))
                Column {
                    T("COMIC · MANGA · 40 CHAPTERS", 11.sp, A.accent, FontWeight.Bold)
                    T(d.title, 28.sp, Color.White, FontWeight.Bold, serif = true, lines = 2)
                    T("Open source · Made-up title", 13.sp, A.dim)
                }
            }
        }
        Row(Modifier.padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.weight(1f).height(52.dp).clip(CircleShape).background(A.accent), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.AutoStories, null, tint = Color(0xFF1B1408)); Spacer(Modifier.width(8.dp)); T("Go on · Chapter 12", 16.sp, Color(0xFF1B1408), FontWeight.SemiBold)
            }
            Box(Modifier.size(52.dp).clip(CircleShape).background(A.card), contentAlignment = Alignment.Center) { Icon(Icons.Rounded.BookmarkAdded, null, tint = A.accent) }
            Box(Modifier.size(52.dp).clip(CircleShape).background(A.card), contentAlignment = Alignment.Center) { Icon(Icons.Rounded.Download, null, tint = A.text) }
        }
        T("A crown made of tin, a girl who won't wear it, and a kingdom that keeps asking her to. A made-up story for this picture.", 14.sp, A.dim, lines = 3,
            modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp))
        Row(Modifier.padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            T("Chapters", 18.sp, A.text, FontWeight.SemiBold, modifier = Modifier.weight(1f)); Icon(Icons.Rounded.SwapVert, null, tint = A.dim)
        }
        (14 downTo 9).forEach { n ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    T("Chapter $n", 15.sp, if (n == 12) A.accent else if (n < 12) A.dim else A.text, FontWeight.Medium)
                    T(if (n > 12) "New · Dec ${20 + n - 12}" else "Read", 12.sp, A.dim)
                }
                if (n > 12) Box(Modifier.size(8.dp).clip(CircleShape).background(A.accent))
            }
        }
    }
}

@Composable
fun AReader() {
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        DemoArt(DEMOS[5], Modifier.fillMaxWidth().height(520.dp).align(Alignment.Center), showTitle = false)
        // Top: a thin floating bar.
        Row(Modifier.padding(start = 14.dp, end = 14.dp, top = 30.dp).fillMaxWidth().clip(CircleShape).background(Color(0xCC1A1C23)).padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.AutoMirrored.Rounded.ArrowBack, null, tint = Color.White, modifier = Modifier.padding(6.dp))
            Column(Modifier.weight(1f)) { T("Ember Garden", 15.sp, Color.White, FontWeight.SemiBold); T("Chapter 7", 12.sp, A.dim) }
            Icon(Icons.Rounded.Tune, null, tint = Color.White, modifier = Modifier.padding(6.dp))
        }
        // Bottom: page slider in a pill, with the reading way next to it.
        Column(Modifier.align(Alignment.BottomCenter).padding(horizontal = 14.dp, vertical = 28.dp)) {
            Row(Modifier.fillMaxWidth().clip(CircleShape).background(Color(0xCC1A1C23)).padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.SkipPrevious, null, tint = Color.White); Spacer(Modifier.width(10.dp))
                T("14", 13.sp, Color.White); Spacer(Modifier.width(8.dp))
                Box(Modifier.weight(1f).height(4.dp).clip(CircleShape).background(A.line)) { Box(Modifier.fillMaxHeight().fillMaxWidth(0.44f).background(A.accent)) }
                Spacer(Modifier.width(8.dp)); T("32", 13.sp, A.dim); Spacer(Modifier.width(10.dp)); Icon(Icons.Rounded.SkipNext, null, tint = Color.White)
            }
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
                listOf(Icons.Rounded.ViewDay to "Strip", Icons.Rounded.MenuBook to "Pages", Icons.Rounded.FormatTextdirectionRToL to "Right to left").forEachIndexed { i, (ic, s) ->
                    Row(Modifier.clip(CircleShape).background(if (i == 1) A.accent else Color(0xCC1A1C23)).padding(horizontal = 14.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(ic, null, tint = if (i == 1) Color(0xFF1B1408) else Color.White, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); T(s, 13.sp, if (i == 1) Color(0xFF1B1408) else Color.White)
                    }
                }
            }
        }
    }
}

/** Icon A: a book whose open pages make a play mark, on a night blue tile. */
@Composable
fun IconA(modifier: Modifier) {
    Canvas(modifier) {
        val w = size.width
        drawRoundRect(Brush.linearGradient(listOf(Color(0xFF1C2040), Color(0xFF0E0F13)), Offset.Zero, Offset(w, w)), cornerRadius = androidx.compose.ui.geometry.CornerRadius(w * 0.22f))
        val left = Path().apply { moveTo(w * 0.2f, w * 0.3f); quadraticTo(w * 0.35f, w * 0.25f, w * 0.5f, w * 0.33f); lineTo(w * 0.5f, w * 0.74f); quadraticTo(w * 0.35f, w * 0.66f, w * 0.2f, w * 0.71f); close() }
        val right = Path().apply { moveTo(w * 0.8f, w * 0.3f); quadraticTo(w * 0.65f, w * 0.25f, w * 0.5f, w * 0.33f); lineTo(w * 0.5f, w * 0.74f); quadraticTo(w * 0.65f, w * 0.66f, w * 0.8f, w * 0.71f); close() }
        drawPath(left, Color(0xFFF2EEE6)); drawPath(right, Color(0xFFE9B872))
        val play = Path().apply { moveTo(w * 0.42f, w * 0.43f); lineTo(w * 0.42f, w * 0.62f); lineTo(w * 0.58f, w * 0.525f); close() }
        drawPath(play, Color(0xFF1C2040))
    }
}
