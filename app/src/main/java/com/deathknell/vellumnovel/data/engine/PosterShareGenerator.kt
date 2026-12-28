package com.deathknell.vellumnovel.data.engine

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.net.Uri
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.core.content.FileProvider
import com.deathknell.vellumnovel.data.local.NovelEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

object PosterShareGenerator {

    suspend fun generatePosterUri(
        context: Context,
        novel: NovelEntity,
        quoteOverride: String? = null
    ): Uri = withContext(Dispatchers.IO) {
        val width = 1080
        val height = 1440
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        // Base atmospheric obsidian gradient
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, width.toFloat(), height.toFloat(),
                intArrayOf(Color.parseColor("#131622"), Color.parseColor("#1E1826"), Color.parseColor("#0D0F16")),
                floatArrayOf(0f, 0.55f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)

        // Warm golden aura bloom behind cover
        val auraPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                width / 2f, 430f, 460f,
                Color.argb(95, 232, 184, 109),
                Color.TRANSPARENT,
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawCircle(width / 2f, 430f, 460f, auraPaint)

        // Card frame
        val framePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 3f
            color = Color.argb(65, 232, 184, 109)
        }
        canvas.drawRoundRect(RectF(56f, 56f, width - 56f, height - 56f), 42f, 42f, framePaint)

        // Cover art or monogram placeholder
        val coverRect = RectF(320f, 140f, 760f, 740f)
        val localCover = novel.localCoverPath?.let { File(it) }?.takeIf { it.exists() }
            ?.let { BitmapFactory.decodeFile(it.absolutePath) }
        if (localCover != null) {
            val path = android.graphics.Path().apply { addRoundRect(coverRect, 28f, 28f, android.graphics.Path.Direction.CW) }
            canvas.save()
            canvas.clipPath(path)
            canvas.drawBitmap(localCover, null, coverRect, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
            canvas.restore()
            canvas.drawRoundRect(coverRect, 28f, 28f, framePaint)
        } else {
            val placeholderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    coverRect.left, coverRect.top, coverRect.right, coverRect.bottom,
                    Color.parseColor("#2A2438"), Color.parseColor("#181523"), Shader.TileMode.CLAMP
                )
            }
            canvas.drawRoundRect(coverRect, 28f, 28f, placeholderPaint)
            canvas.drawRoundRect(coverRect, 28f, 28f, framePaint)
            val monoPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#E8B86D")
                textSize = 160f
                typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
                textAlign = Paint.Align.CENTER
            }
            val initial = novel.title.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "V"
            canvas.drawText(initial, coverRect.centerX(), coverRect.centerY() + 55f, monoPaint)
        }

        // Title
        val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#F5EFE6")
            textSize = 56f
            typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
        }
        val titleLayout = StaticLayout.Builder.obtain(novel.title, 0, novel.title.length, titlePaint, width - 192)
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .setMaxLines(2)
            .build()
        canvas.save()
        canvas.translate(96f, 800f)
        titleLayout.draw(canvas)
        canvas.restore()

        // Author
        val authorY = 820f + titleLayout.height
        val authorPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#E8B86D")
            textSize = 32f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText(novel.author, width / 2f, authorY + 34f, authorPaint)

        // Quote / Synopsis excerpt
        val excerpt = (quoteOverride?.takeIf { it.isNotBlank() } ?: novel.synopsis)
            .replace(Regex("\\s+"), " ").trim().take(240)
            .ifBlank { "A timeless read curated in VellumNovel." }
        val quoteText = "“$excerpt”"
        val quotePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(215, 245, 239, 230)
            textSize = 30f
            typeface = Typeface.create(Typeface.SERIF, Typeface.ITALIC)
        }
        val quoteLayout = StaticLayout.Builder.obtain(quoteText, 0, quoteText.length, quotePaint, width - 220)
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .setLineSpacing(6f, 1.15f)
            .setMaxLines(5)
            .build()
        canvas.save()
        canvas.translate(110f, authorY + 86f)
        quoteLayout.draw(canvas)
        canvas.restore()

        // Progress badge & watermark
        val pct = (novel.progressFraction * 100).toInt()
        val footerPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(180, 232, 184, 109)
            textSize = 24f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
            letterSpacing = 0.14f
        }
        canvas.drawText("VELLUMNOVEL  ·  ${pct}% READ  ·  ${novel.totalChapters} CH", width / 2f, height - 110f, footerPaint)

        val outDir = File(context.cacheDir, "posters").apply { mkdirs() }
        val outFile = File(outDir, "vellum_poster_${System.currentTimeMillis()}.png")
        FileOutputStream(outFile).use { bitmap.compress(Bitmap.CompressFormat.PNG, 95, it) }
        bitmap.recycle()

        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", outFile)
    }

    fun buildShareIntent(posterUri: Uri, title: String): Intent = Intent(Intent.ACTION_SEND).apply {
        type = "image/png"
        putExtra(Intent.EXTRA_STREAM, posterUri)
        putExtra(Intent.EXTRA_TEXT, "Reading \"$title\" on VellumNovel")
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
}
