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
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Style C, "Poster": black and coral, big posters and wide cards, like a streaming app. */
object C {
    val bg = Color(0xFF000000)
    val card = Color(0xFF17171A)
    val line = Color(0xFF2B2B30)
    val text = Color(0xFFFFFFFF)
    val dim = Color(0xFFA0A0A8)
    val accent = Color(0xFFFF5A4E)
}

@Composable
private fun TopTabs(on: Int) {
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 30.dp), verticalAlignment = Alignment.CenterVertically) {
        listOf("Home", "Novels", "Comics", "Watch").forEachIndexed { i, s ->
            Column(Modifier.padding(end = 18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                T(s, if (i == on) 20.sp else 16.sp, if (i == on) C.text else C.dim, if (i == on) FontWeight.ExtraBold else FontWeight.Medium)
                Spacer(Modifier.height(4.dp)); Box(Modifier.width(22.dp).height(3.dp).clip(CircleShape).background(if (i == on) C.accent else Color.Transparent))
            }
        }
        Spacer(Modifier.weight(1f)); Icon(Icons.Rounded.Search, null, tint = C.text, modifier = Modifier.padding(8.dp))
    }
}

@Composable
private fun Dock(on: Int) {
    val items = listOf(Icons.Rounded.Home, Icons.Rounded.CollectionsBookmark, Icons.Rounded.Download, Icons.Rounded.Person)
    Row(Modifier.fillMaxWidth().background(Color(0xFF0B0B0D)).padding(vertical = 14.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
        items.forEachIndexed { i, ic -> Icon(ic, null, tint = if (i == on) C.accent else C.dim, modifier = Modifier.size(26.dp)) }
    }
}

@Composable
fun CHome() {
    Column(Modifier.fillMaxSize().background(C.bg)) {
        TopTabs(0)
        // A big poster with the next two peeking at the sides.
        Row(Modifier.padding(top = 16.dp).fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            DemoArt(DEMOS[9], Modifier.width(44.dp).height(240.dp).clip(RoundedCornerShape(topEnd = 16.dp, bottomEnd = 16.dp)), showTitle = false)
            Box(Modifier.width(228.dp).height(300.dp).clip(RoundedCornerShape(18.dp))) {
                DemoArt(DEMOS[3], Modifier.fillMaxSize(), showTitle = false)
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xEE000000)), startY = 300f)))
                Column(Modifier.align(Alignment.BottomCenter).padding(14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    T(DEMOS[3].title, 24.sp, C.text, FontWeight.ExtraBold)
                    T("Watch · Anime · New episode", 12.sp, C.dim)
                    Spacer(Modifier.height(10.dp))
                    Row(Modifier.clip(RoundedCornerShape(10.dp)).background(C.accent).padding(horizontal = 18.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.PlayArrow, null, tint = Color.White); T("Episode 3", 15.sp, Color.White, FontWeight.Bold)
                    }
                }
            }
            DemoArt(DEMOS[6], Modifier.width(44.dp).height(240.dp).clip(RoundedCornerShape(topStart = 16.dp, bottomStart = 16.dp)), showTitle = false)
        }
        T("Keep going", 18.sp, C.text, FontWeight.Bold, modifier = Modifier.padding(start = 20.dp, top = 22.dp, bottom = 10.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(start = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            listOf(DEMOS[4], DEMOS[1], DEMOS[0]).forEach { d ->
                Column(Modifier.width(176.dp)) {
                    Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(12.dp))) {
                        DemoArt(d, Modifier.fillMaxSize(), showTitle = false)
                        Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(4.dp).background(Color(0x66FFFFFF))) { Box(Modifier.fillMaxHeight().fillMaxWidth(d.progress.coerceAtLeast(0.1f)).background(C.accent)) }
                    }
                    Spacer(Modifier.height(6.dp)); T(d.title, 14.sp, C.text, FontWeight.SemiBold); T("${d.kind} · ${d.line}", 12.sp, C.dim)
                }
            }
        }
        T("Top comics this week", 18.sp, C.text, FontWeight.Bold, modifier = Modifier.padding(start = 20.dp, top = 20.dp, bottom = 10.dp))
        Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()).padding(start = 20.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(DEMOS[2], DEMOS[5], DEMOS[10], DEMOS[11]).forEachIndexed { i, d ->
                Row(verticalAlignment = Alignment.Bottom) {
                    T("${i + 1}", 56.sp, C.line, FontWeight.Black)
                    Cover(d, 70.dp, radius = 8.dp)
                }
            }
        }
        Dock(0)
    }
}

@Composable
fun CBrowse() {
    Column(Modifier.fillMaxSize().background(C.bg)) {
        TopTabs(3)
        Row(Modifier.padding(20.dp).fillMaxWidth().height(50.dp).clip(RoundedCornerShape(12.dp)).background(C.card).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Search, null, tint = C.dim); Spacer(Modifier.width(10.dp)); T("Search shows and films", 15.sp, C.dim)
            Spacer(Modifier.weight(1f))
            Box(Modifier.clip(RoundedCornerShape(8.dp)).border(1.dp, C.line, RoundedCornerShape(8.dp)).padding(horizontal = 8.dp, vertical = 4.dp)) { T("18+ off", 12.sp, C.dim, FontWeight.SemiBold) }
        }
        Row(Modifier.padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("All" to true, "Anime" to false, "Films" to false, "Shorts" to false).forEach { (s, on) ->
                Box(Modifier.clip(CircleShape).background(if (on) C.text else C.card).padding(horizontal = 16.dp, vertical = 8.dp)) { T(s, 14.sp, if (on) Color.Black else C.text, FontWeight.SemiBold) }
            }
        }
        T("By mood", 18.sp, C.text, FontWeight.Bold, modifier = Modifier.padding(start = 20.dp, top = 20.dp, bottom = 10.dp))
        Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            listOf(listOf("Action" to Color(0xFFB23A48), "Romance" to Color(0xFFD16BA5)), listOf("Fantasy" to Color(0xFF4A5FC1), "Comedy" to Color(0xFFE09F3E)), listOf("Mystery" to Color(0xFF3C6E71), "Old films" to Color(0xFF6B4E71))).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEach { (n, c) ->
                        Box(Modifier.weight(1f).height(74.dp).clip(RoundedCornerShape(14.dp)).background(Brush.linearGradient(listOf(c, c.copy(alpha = 0.5f)))).padding(14.dp)) {
                            T(n, 17.sp, Color.White, FontWeight.ExtraBold, modifier = Modifier.align(Alignment.BottomStart))
                        }
                    }
                }
            }
        }
        T("From official channels", 18.sp, C.text, FontWeight.Bold, modifier = Modifier.padding(start = 20.dp, top = 20.dp, bottom = 10.dp))
        Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()).padding(start = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            listOf(DEMOS[8], DEMOS[9], DEMOS[4]).forEach { d -> Column(Modifier.width(150.dp)) { DemoArt(d, Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(12.dp)), showTitle = false); Spacer(Modifier.height(6.dp)); T(d.title, 14.sp, C.text, FontWeight.SemiBold) } }
        }
        Dock(0)
    }
}

@Composable
fun CTitle() {
    val d = DEMOS[8]
    Column(Modifier.fillMaxSize().background(C.bg)) {
        Box(Modifier.fillMaxWidth().height(380.dp)) {
            DemoArt(d, Modifier.fillMaxSize(), showTitle = false)
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, C.bg), startY = 300f)))
            Icon(Icons.AutoMirrored.Rounded.ArrowBack, null, tint = Color.White, modifier = Modifier.padding(start = 16.dp, top = 34.dp).size(26.dp))
            Column(Modifier.align(Alignment.BottomStart).padding(20.dp)) {
                T(d.title, 34.sp, C.text, FontWeight.Black)
                T("2026 · 12 episodes · Sub and dub", 13.sp, C.dim)
            }
        }
        Row(Modifier.padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.weight(1f).height(50.dp).clip(RoundedCornerShape(12.dp)).background(C.accent), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.PlayArrow, null, tint = Color.White); Spacer(Modifier.width(6.dp)); T("Go on · Episode 10", 16.sp, Color.White, FontWeight.Bold)
            }
            Box(Modifier.size(50.dp).clip(RoundedCornerShape(12.dp)).background(C.card), contentAlignment = Alignment.Center) { Icon(Icons.Rounded.Add, null, tint = C.text) }
        }
        Row(Modifier.padding(start = 20.dp, top = 18.dp, bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("Season 1" to true, "Season 2" to false, "Films" to false).forEach { (s, on) -> Box(Modifier.clip(RoundedCornerShape(8.dp)).background(if (on) C.card else Color.Transparent).border(1.dp, C.line, RoundedCornerShape(8.dp)).padding(horizontal = 12.dp, vertical = 6.dp)) { T(s, 13.sp, if (on) C.text else C.dim, FontWeight.SemiBold) } }
        }
        (9..12).forEach { n ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width(138.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(10.dp))) {
                    DemoArt(DEMOS[(n + 3) % 12], Modifier.fillMaxSize(), showTitle = false)
                    if (n == 9) Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(4.dp).background(C.accent))
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) { T("$n. The ${listOf("Last Train", "Night Shift", "Return", "Terminal")[n - 9]}", 15.sp, C.text, FontWeight.SemiBold); T("24 min", 12.sp, C.dim) }
                Icon(Icons.Rounded.Download, null, tint = C.dim)
            }
        }
    }
}

@Composable
fun CReader() {
    Box(Modifier.fillMaxSize().background(Color(0xFF0B0B0D))) {
        Column(Modifier.fillMaxSize()) {
            DemoArt(DEMOS[11], Modifier.fillMaxWidth().height(560.dp), showTitle = false)
            Box(Modifier.fillMaxWidth().height(10.dp).background(Color(0xFF0B0B0D)))
            DemoArt(DEMOS[1], Modifier.fillMaxWidth().height(400.dp), showTitle = false)
        }
        Row(Modifier.align(Alignment.TopCenter).padding(top = 30.dp).clip(CircleShape).background(Color(0xDD000000)).padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            T("River of Glass · Episode 5", 14.sp, Color.White, FontWeight.SemiBold)
        }
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xF0000000)))).padding(start = 20.dp, end = 20.dp, top = 40.dp, bottom = 24.dp)) {
            Box(Modifier.fillMaxWidth().height(4.dp).clip(CircleShape).background(C.line)) { Box(Modifier.fillMaxHeight().fillMaxWidth(0.62f).background(C.accent)) }
            Row(Modifier.padding(top = 14.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, null, tint = Color.White)
                Spacer(Modifier.weight(1f))
                listOf(Icons.Rounded.ViewDay, Icons.Rounded.AutoStories, Icons.Rounded.BrightnessMedium).forEach { Icon(it, null, tint = Color.White, modifier = Modifier.padding(horizontal = 12.dp)) }
                Spacer(Modifier.weight(1f))
                Row(Modifier.clip(RoundedCornerShape(10.dp)).background(C.accent).padding(horizontal = 14.dp, vertical = 8.dp)) { T("Next", 14.sp, Color.White, FontWeight.Bold) }
            }
        }
    }
}

/** Icon C: a coral tile with a white V whose point is a play mark. */
@Composable
fun IconC(modifier: Modifier) {
    Canvas(modifier) {
        val w = size.width
        drawRoundRect(Brush.linearGradient(listOf(Color(0xFFFF7A59), Color(0xFFE63946)), Offset.Zero, Offset(w, w)), cornerRadius = CornerRadius(w * 0.22f))
        val v = Path().apply { moveTo(w * 0.22f, w * 0.26f); lineTo(w * 0.38f, w * 0.26f); lineTo(w * 0.5f, w * 0.56f); lineTo(w * 0.62f, w * 0.26f); lineTo(w * 0.78f, w * 0.26f); lineTo(w * 0.55f, w * 0.78f); lineTo(w * 0.45f, w * 0.78f); close() }
        drawPath(v, Color.White)
        val play = Path().apply { moveTo(w * 0.455f, w * 0.34f); lineTo(w * 0.455f, w * 0.46f); lineTo(w * 0.55f, w * 0.40f); close() }
        drawPath(play, Color.White)
    }
}
