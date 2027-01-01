package com.deathknell.vellumnovel.redesign

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** The icon large, then on a home screen among other apps at the size the phone shows it. */
@Composable
fun IconSheet(name: String, icon: @Composable (Modifier) -> Unit) {
    Column(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF2B3A55), Color(0xFF6B4E71), Color(0xFFCE8D6B)))), horizontalAlignment = Alignment.CenterHorizontally) {
        Spacer(Modifier.height(70.dp))
        T(name, 22.sp, Color.White, FontWeight.Bold)
        Spacer(Modifier.height(26.dp))
        icon(Modifier.size(230.dp))
        Spacer(Modifier.height(16.dp))
        T("Round and square phones cut it to their own shape", 13.sp, Color(0xCCFFFFFF))
        Spacer(Modifier.height(18.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(22.dp)) {
            icon(Modifier.size(96.dp).clip(CircleShape)); icon(Modifier.size(96.dp).clip(RoundedCornerShape(30.dp)))
        }
        Spacer(Modifier.weight(1f))
        // A home screen row at the size of the reader's phone.
        Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            listOf("Camera", "VellumNovel", "Gallery", "Music").forEach { label ->
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(76.dp)) {
                    if (label == "VellumNovel") icon(Modifier.size(56.dp).clip(CircleShape))
                    else Box(Modifier.size(56.dp).clip(CircleShape).background(Color(0x55FFFFFF)))
                    Spacer(Modifier.height(6.dp)); T(label, 12.sp, Color.White)
                }
            }
        }
        Spacer(Modifier.height(18.dp))
        Row(Modifier.padding(bottom = 40.dp).clip(RoundedCornerShape(28.dp)).background(Color(0x33FFFFFF)).padding(horizontal = 18.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(22.dp)) {
            repeat(2) { Box(Modifier.size(52.dp).clip(CircleShape).background(Color(0x55FFFFFF))) }
            icon(Modifier.size(52.dp).clip(CircleShape))
            Box(Modifier.size(52.dp).clip(CircleShape).background(Color(0x55FFFFFF)))
        }
    }
}
