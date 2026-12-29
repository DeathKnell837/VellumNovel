package com.deathknell.vellumnovel.data.engine

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.net.Uri
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import androidx.core.content.FileProvider
import androidx.core.graphics.drawable.toBitmap
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import com.deathknell.vellumnovel.data.local.NovelEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

/** Draws a picture of a book to share: cover, title, author and the start of the description. */
object PosterShareGenerator {
    private const val WIDTH = 1080
    private const val HEIGHT = 1440
    private const val MARGIN = 96

    /** With [hideCover] the picture has a letter where the cover would be. */
    suspend fun makePicture(context: Context, novel: NovelEntity, chapterCount: Int, hideCover: Boolean = false): Uri =
        withContext(Dispatchers.IO) {
            val cover = if (hideCover) null else loadCover(context, novel)
            val bitmap = draw(novel, chapterCount, cover)
            val folder = File(context.cacheDir, "posters").apply { mkdirs() }
            folder.listFiles()?.forEach { it.delete() }
            val file = File(folder, "book_${System.currentTimeMillis()}.png")
            FileOutputStream(file).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bitmap.recycle()
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        }

    fun shareIntent(picture: Uri, novel: NovelEntity): Intent = Intent(Intent.ACTION_SEND).apply {
        type = "image/png"
        putExtra(Intent.EXTRA_STREAM, picture)
        putExtra(Intent.EXTRA_TEXT, novel.title)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }

    private suspend fun loadCover(context: Context, novel: NovelEntity): Bitmap? {
        val from: Any = novel.localCoverPath?.takeIf { it.isNotBlank() }?.let(::File) ?: novel.coverUrl?.takeIf { it.isNotBlank() } ?: return null
        // A canvas in memory can't draw pictures that live in the graphics chip.
        val request = ImageRequest.Builder(context).data(from).size(560, 840).allowHardware(false).build()
        return (context.imageLoader.execute(request) as? SuccessResult)?.drawable?.toBitmap()
    }

    internal fun draw(novel: NovelEntity, chapterCount: Int, cover: Bitmap?): Bitmap {
        val bitmap = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val gold = Color.parseColor("#E8B86D")
        val cream = Color.parseColor("#F5EFE6")
        canvas.drawRect(0f, 0f, WIDTH.toFloat(), HEIGHT.toFloat(), Paint().apply {
            shader = LinearGradient(0f, 0f, 0f, HEIGHT.toFloat(), Color.parseColor("#1E1A28"), Color.parseColor("#0D0F16"), Shader.TileMode.CLAMP)
        })

        val box = RectF(330f, 110f, 750f, 740f)
        val shape = Path().apply { addRoundRect(box, 28f, 28f, Path.Direction.CW) }
        canvas.save()
        canvas.clipPath(shape)
        if (cover != null) {
            // Fill the box and cut what is over, so no cover gets stretched.
            val scale = maxOf(box.width() / cover.width, box.height() / cover.height)
            val w = cover.width * scale
            val h = cover.height * scale
            val target = RectF(box.centerX() - w / 2, box.centerY() - h / 2, box.centerX() + w / 2, box.centerY() + h / 2)
            canvas.drawBitmap(cover, null, target, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
        } else {
            canvas.drawColor(Color.parseColor("#2A2438"))
            val letter = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = gold
                textSize = 180f
                typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
                textAlign = Paint.Align.CENTER
            }
            val initial = novel.title.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "V"
            canvas.drawText(initial, box.centerX(), box.centerY() + 62f, letter)
        }
        canvas.restore()

        var y = 800f
        y += canvas.words(novel.title, y, 58f, cream, Typeface.create(Typeface.SERIF, Typeface.BOLD), lines = 3) + 18f
        if (novel.author.isNotBlank() && novel.author != "Unknown Author") {
            y += canvas.words(novel.author, y, 34f, gold, Typeface.SANS_SERIF, lines = 1) + 34f
        }
        val room = ((HEIGHT - 150f - y) / 46f).toInt().coerceIn(0, 6)
        val about = novel.synopsis.replace(Regex("\\s+"), " ").trim()
        if (about.isNotEmpty() && room > 1) canvas.words(about, y, 32f, Color.argb(215, 245, 239, 230), Typeface.SERIF, lines = room)

        val foot = listOfNotNull(
            chapterCount.takeIf { it > 0 }?.let { if (it == 1) "1 chapter" else "$it chapters" },
            "VellumNovel"
        ).joinToString("  \u00B7  ")
        canvas.words(foot, HEIGHT - 110f, 28f, gold, Typeface.SANS_SERIF, lines = 1)
        return bitmap
    }

    /** Draws centred text and returns its height. */
    private fun Canvas.words(text: String, y: Float, size: Float, ink: Int, face: Typeface, lines: Int): Float {
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ink
            textSize = size
            typeface = face
        }
        val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, WIDTH - 2 * MARGIN)
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .setLineSpacing(0f, 1.12f)
            .setMaxLines(lines)
            .setEllipsize(TextUtils.TruncateAt.END)
            .build()
        save()
        translate(MARGIN.toFloat(), y)
        layout.draw(this)
        restore()
        return layout.height.toFloat()
    }
}
