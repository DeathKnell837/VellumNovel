package com.deathknell.vellumnovel.redesign

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Style B, "Paper": light and calm, lists you can scan fast, the look of a good book app. */
object B {
    val bg = Color(0xFFF7F3EC)
    val card = Color(0xFFFFFFFF)
    val line = Color(0xFFE6DFD3)
    val text = Color(0xFF22201C)
    val dim = Color(0xFF7A7368)
    val accent = Color(0xFF2F6B57)
    val soft = Color(0xFFE3EEE8)
}

@Composable
private fun Tabs(items: List<String>, on: Int) {
    Row(Modifier.padding(horizontal = 20.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Color(0xFFEDE7DC)).padding(4.dp)) {
        items.forEachIndexed { i, s ->
            Box(Modifier.weight(1f).clip(RoundedCornerShape(11.dp)).background(if (i == on) B.card else Color.Transparent).padding(vertical = 10.dp), contentAlignment = Alignment.Center) {
                T(s, 14.sp, if (i == on) B.text else B.dim, if (i == on) FontWeight.SemiBold else FontWeight.Normal)
            }
        }
    }
}

@Composable
private fun BottomBar(on: Int) {
    val items = listOf(Icons.Rounded.AutoStories to "Library", Icons.Rounded.Update to "Updates", Icons.Rounded.Search to "Browse", Icons.Rounded.Person to "You")
    Row(Modifier.fillMaxWidth().background(B.card).padding(top = 8.dp, bottom = 14.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
        items.forEachIndexed { i, (ic, s) ->
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.clip(CircleShape).background(if (i == on) B.soft else Color.Transparent).padding(horizontal = 18.dp, vertical = 4.dp)) { Icon(ic, null, tint = if (i == on) B.accent else B.dim) }
                T(s, 12.sp, if (i == on) B.text else B.dim, if (i == on) FontWeight.SemiBold else FontWeight.Normal)
            }
        }
    }
}

@Composable
private fun Row1(d: Demo, new: Int = 0) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
        Cover(d, 58.dp, radius = 8.dp)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            T(d.title, 16.sp, B.text, FontWeight.SemiBold)
            T("${d.kind} · ${d.line}", 13.sp, B.dim)
            if (d.progress > 0) {
                Spacer(Modifier.height(8.dp))
                Box(Modifier.fillMaxWidth(0.8f).height(3.dp).clip(CircleShape).background(B.line)) { Box(Modifier.fillMaxHeight().fillMaxWidth(d.progress).background(B.accent)) }
            }
        }
        if (new > 0) Box(Modifier.clip(CircleShape).background(B.accent).padding(horizontal = 10.dp, vertical = 4.dp)) { T("$new new", 12.sp, Color.White, FontWeight.SemiBold) }
    }
}

@Composable
fun BHome() {
    Column(Modifier.fillMaxSize().background(B.bg)) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 30.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            T("Library", 30.sp, B.text, FontWeight.Bold, serif = true, modifier = Modifier.weight(1f))
            Icon(Icons.Rounded.Search, null, tint = B.text, modifier = Modifier.padding(10.dp)); Icon(Icons.Rounded.FilterList, null, tint = B.text, modifier = Modifier.padding(10.dp))
        }
        Tabs(listOf("All", "Novels", "Comics", "Watch"), 0)
        T("Reading and watching now", 13.sp, B.dim, FontWeight.Medium, modifier = Modifier.padding(start = 20.dp, top = 18.dp, bottom = 4.dp))
        Column(Modifier.weight(1f)) {
            Row1(DEMOS[3], 1); Row1(DEMOS[0], 3); Row1(DEMOS[1]); Row1(DEMOS[2], 2); Row1(DEMOS[4])
            T("Saved for later", 13.sp, B.dim, FontWeight.Medium, modifier = Modifier.padding(start = 20.dp, top = 14.dp, bottom = 4.dp))
            Row1(DEMOS[7]); Row1(DEMOS[8])
        }
        BottomBar(0)
    }
}

@Composable
fun BBrowse() {
    Column(Modifier.fillMaxSize().background(B.bg)) {
        T("Browse", 30.sp, B.text, FontWeight.Bold, serif = true, modifier = Modifier.padding(start = 20.dp, top = 30.dp, bottom = 12.dp))
        Row(Modifier.padding(horizontal = 20.dp).fillMaxWidth().height(50.dp).clip(RoundedCornerShape(14.dp)).background(B.card).border(1.dp, B.line, RoundedCornerShape(14.dp)).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Search, null, tint = B.dim); Spacer(Modifier.width(10.dp)); T("Search everything", 15.sp, B.dim)
        }
        Spacer(Modifier.height(14.dp))
        Tabs(listOf("Novels", "Comics", "Watch"), 1)
        Row(Modifier.padding(start = 20.dp, end = 20.dp, top = 14.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(B.card).padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { T("Show 18+ titles", 15.sp, B.text, FontWeight.Medium); T("Off. Asks your age first", 12.sp, B.dim) }
            Box(Modifier.width(48.dp).height(28.dp).clip(CircleShape).background(B.line).padding(3.dp)) { Box(Modifier.size(22.dp).clip(CircleShape).background(Color.White)) }
        }
        T("In the app", 13.sp, B.dim, FontWeight.Medium, modifier = Modifier.padding(start = 20.dp, top = 14.dp, bottom = 8.dp))
        Row(Modifier.padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            listOf(5, 10, 6, 11).forEach { i -> Column(Modifier.weight(1f)) { Cover(DEMOS[i], 76.dp, radius = 8.dp); Spacer(Modifier.height(6.dp)); T(DEMOS[i].title, 12.sp, B.text, FontWeight.Medium, lines = 2) } }
        }
        T("Official sites", 13.sp, B.dim, FontWeight.Medium, modifier = Modifier.padding(start = 20.dp, top = 20.dp, bottom = 6.dp))
        Column(Modifier.padding(horizontal = 20.dp).clip(RoundedCornerShape(16.dp)).background(B.card).weight(1f)) {
            listOf("Comics Site" to "Free first and newest chapters", "Toon Hub" to "Most episodes free", "Manga Daily" to "Free chapters with daily points", "Panel House" to "Comics posted by their makers").forEachIndexed { i, (n, s) ->
                if (i > 0) Box(Modifier.fillMaxWidth().padding(start = 66.dp).height(1.dp).background(B.line))
                Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(38.dp).clip(RoundedCornerShape(10.dp)).background(listOf(B.accent, Color(0xFF3A5BA0), Color(0xFF9C3D54), Color(0xFFB7791F))[i]), contentAlignment = Alignment.Center) { T(n.take(1), 16.sp, Color.White, FontWeight.Bold) }
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) { T(n, 15.sp, B.text, FontWeight.Medium); T(s, 12.sp, B.dim) }
                    Icon(Icons.Rounded.ChevronRight, null, tint = B.dim)
                }
            }
        }
        BottomBar(2)
    }
}

@Composable
fun BTitle() {
    val d = DEMOS[1]
    Column(Modifier.fillMaxSize().background(B.bg)) {
        Row(Modifier.padding(start = 8.dp, top = 26.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.AutoMirrored.Rounded.ArrowBack, null, tint = B.text, modifier = Modifier.padding(10.dp)); Spacer(Modifier.weight(1f))
            Icon(Icons.Rounded.BookmarkBorder, null, tint = B.text, modifier = Modifier.padding(10.dp)); Icon(Icons.Rounded.Share, null, tint = B.text, modifier = Modifier.padding(10.dp))
        }
        Row(Modifier.padding(horizontal = 20.dp)) {
            Cover(d, 120.dp, radius = 10.dp)
            Spacer(Modifier.width(16.dp))
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                T(d.title, 24.sp, B.text, FontWeight.Bold, serif = true, lines = 2)
                T("Comic · Manhwa · 88 episodes", 13.sp, B.dim)
                T("Ongoing · new on Fridays", 13.sp, B.dim)
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { listOf("Sea", "Romance", "Slice of life").forEach { Box(Modifier.clip(CircleShape).background(B.soft).padding(horizontal = 10.dp, vertical = 4.dp)) { T(it, 12.sp, B.accent) } } }
            }
        }
        Row(Modifier.padding(20.dp).fillMaxWidth().height(52.dp).clip(RoundedCornerShape(14.dp)).background(B.accent), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            T("Go on with episode 62", 16.sp, Color.White, FontWeight.SemiBold)
        }
        T("Two lighthouse keepers on opposite coasts write to each other by the tide. A made-up story for this picture.", 14.sp, B.dim, lines = 3, modifier = Modifier.padding(horizontal = 20.dp))
        Row(Modifier.padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            T("Episodes", 17.sp, B.text, FontWeight.SemiBold, modifier = Modifier.weight(1f)); T("Newest first", 13.sp, B.accent)
        }
        Column(Modifier.padding(horizontal = 20.dp).clip(RoundedCornerShape(16.dp)).background(B.card)) {
            (88 downTo 83).forEach { n ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    T("$n", 15.sp, B.dim, modifier = Modifier.width(36.dp))
                    Column(Modifier.weight(1f)) { T("Episode $n", 15.sp, B.text, FontWeight.Medium); T("Dec ${n - 60}", 12.sp, B.dim) }
                    if (n == 88) Box(Modifier.clip(CircleShape).background(B.accent).padding(horizontal = 8.dp, vertical = 3.dp)) { T("New", 11.sp, Color.White) }
                    else Icon(Icons.Rounded.DownloadForOffline, null, tint = B.line)
                }
            }
        }
    }
}

@Composable
fun BPlayer() {
    val d = DEMOS[8]
    Column(Modifier.fillMaxSize().background(B.bg)) {
        Box(Modifier.padding(top = 24.dp).fillMaxWidth().aspectRatio(16f / 9f).background(Color.Black)) {
            DemoArt(d, Modifier.fillMaxSize(), showTitle = false)
            Box(Modifier.fillMaxSize().background(Color(0x55000000)))
            Row(Modifier.align(Alignment.Center), horizontalArrangement = Arrangement.spacedBy(34.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Replay10, null, tint = Color.White, modifier = Modifier.size(34.dp))
                Box(Modifier.size(64.dp).clip(CircleShape).background(Color(0x66000000)), contentAlignment = Alignment.Center) { Icon(Icons.Rounded.Pause, null, tint = Color.White, modifier = Modifier.size(42.dp)) }
                Icon(Icons.Rounded.Forward10, null, tint = Color.White, modifier = Modifier.size(34.dp))
            }
            Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)) {
                Box(Modifier.fillMaxWidth().height(3.dp).clip(CircleShape).background(Color(0x66FFFFFF))) { Box(Modifier.fillMaxHeight().fillMaxWidth(0.42f).background(Color.White)) }
                Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    T("9:48 / 23:40", 12.sp, Color.White, modifier = Modifier.weight(1f))
                    Icon(Icons.Rounded.ClosedCaption, null, tint = Color.White, modifier = Modifier.padding(horizontal = 6.dp)); Icon(Icons.Rounded.PictureInPictureAlt, null, tint = Color.White, modifier = Modifier.padding(horizontal = 6.dp)); Icon(Icons.Rounded.Fullscreen, null, tint = Color.White, modifier = Modifier.padding(horizontal = 6.dp))
                }
            }
        }
        Column(Modifier.padding(20.dp)) {
            T("Blue Station", 22.sp, B.text, FontWeight.Bold, serif = true)
            T("Watch · Anime · Episode 10 of 12", 13.sp, B.dim)
        }
        T("Next", 13.sp, B.dim, FontWeight.Medium, modifier = Modifier.padding(start = 20.dp, bottom = 6.dp))
        (11..14).forEach { n ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                DemoArt(DEMOS[(n + 2) % 12], Modifier.width(128.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(10.dp)), showTitle = false)
                Spacer(Modifier.width(14.dp))
                Column { T(if (n <= 12) "Episode $n" else "Blue Station: the film", 15.sp, B.text, FontWeight.Medium); T(if (n <= 12) "24 min" else "1 h 40 min", 12.sp, B.dim) }
            }
        }
    }
}

/** Icon B: a green ribbon bookmark on cream, cut at the bottom like a play mark. */
@Composable
fun IconB(modifier: Modifier) {
    Canvas(modifier) {
        val w = size.width
        drawRoundRect(Color(0xFFF7F3EC), cornerRadius = CornerRadius(w * 0.22f))
        val ribbon = Path().apply { moveTo(w * 0.3f, w * 0.18f); lineTo(w * 0.7f, w * 0.18f); lineTo(w * 0.7f, w * 0.82f); lineTo(w * 0.5f, w * 0.66f); lineTo(w * 0.3f, w * 0.82f); close() }
        drawPath(ribbon, Color(0xFF2F6B57))
        val play = Path().apply { moveTo(w * 0.44f, w * 0.32f); lineTo(w * 0.44f, w * 0.5f); lineTo(w * 0.59f, w * 0.41f); close() }
        drawPath(play, Color(0xFFF7F3EC))
    }
}
