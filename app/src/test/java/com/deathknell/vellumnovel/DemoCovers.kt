package com.deathknell.vellumnovel

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import coil.Coil
import coil.ImageLoader
import coil.decode.DataSource
import coil.intercept.Interceptor
import coil.request.SuccessResult
import kotlinx.coroutines.Dispatchers
import java.io.File
import java.io.FileOutputStream
import kotlin.random.Random

/** Draws made-up book covers, so pictures of the library look like a library. */
object DemoCovers {
    private val palettes = listOf(
        intArrayOf(0xFF2B1055.toInt(), 0xFFD76D77.toInt(), 0xFFFFD27A.toInt()),
        intArrayOf(0xFF0B3C49.toInt(), 0xFF3FA7A0.toInt(), 0xFFF4F1BB.toInt()),
        intArrayOf(0xFF3A0D12.toInt(), 0xFFC8452F.toInt(), 0xFFFFC46B.toInt()),
        intArrayOf(0xFF101B3F.toInt(), 0xFF4F6DCB.toInt(), 0xFFE8ECFF.toInt()),
        intArrayOf(0xFF17301C.toInt(), 0xFF6E9F4F.toInt(), 0xFFFBE8A6.toInt()),
        intArrayOf(0xFF241A38.toInt(), 0xFF8C5BB5.toInt(), 0xFFFFC2E2.toInt()),
        intArrayOf(0xFF26221E.toInt(), 0xFF9A7B56.toInt(), 0xFFFFE9C7.toInt())
    )

    /** The real loader works on its own threads and the test clock runs ahead of it, so pictures get their covers at once. */
    fun loadAtOnce(context: Context) = Coil.setImageLoader(
        ImageLoader.Builder(context)
            .dispatcher(Dispatchers.Unconfined)
            .interceptorDispatcher(Dispatchers.Unconfined)
            .components {
                add(Interceptor { chain ->
                    val data = chain.request.data
                    val path = when (data) {
                        is File -> data.path
                        is String -> data.takeIf { it.startsWith("/") }
                        else -> null
                    }
                    val bitmap = path?.let { BitmapFactory.decodeFile(it) }
                    if (bitmap == null) chain.proceed(chain.request)
                    else SuccessResult(BitmapDrawable(context.resources, bitmap), chain.request, DataSource.MEMORY_CACHE)
                })
            }
            .build()
    )

    fun file(dir: File, index: Int, title: String): String {
        val file = File(dir.apply { mkdirs() }, "cover_$index.png")
        if (!file.exists()) FileOutputStream(file).use { draw(index, title).compress(Bitmap.CompressFormat.PNG, 100, it) }
        return file.path
    }

    private fun draw(index: Int, title: String): Bitmap {
        val w = 280f
        val h = 420f
        val (dark, mid, light) = palettes[index % palettes.size].let { Triple(it[0], it[1], it[2]) }
        val random = Random(index * 31 + 7)
        val bitmap = Bitmap.createBitmap(w.toInt(), h.toInt(), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.shader = LinearGradient(0f, 0f, 0f, h, intArrayOf(dark, mid, light), floatArrayOf(0f, 0.6f, 1f), Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, w, h, paint)
        val x = 60f + random.nextInt(160)
        val y = 110f + random.nextInt(60)
        paint.shader = RadialGradient(x, y, 110f, intArrayOf(light, light and 0x55FFFFFF, 0), floatArrayOf(0.3f, 0.36f, 1f), Shader.TileMode.CLAMP)
        canvas.drawCircle(x, y, 110f, paint)
        paint.shader = null
        for (layer in 0..2) {
            paint.color = blend(mid, dark, 0.35f + layer * 0.3f)
            val base = 250f + layer * 45f
            val path = Path().apply { moveTo(0f, h); lineTo(0f, base) }
            var px = 0f
            while (px < w) {
                px += 24f + random.nextInt(34)
                path.lineTo(px, base - random.nextInt(if (index % 2 == 0) 80 else 34))
                if (index % 3 == 1) path.lineTo(px + 14f, base - 60f + random.nextInt(50))
            }
            path.lineTo(w, h)
            path.close()
            canvas.drawPath(path, paint)
        }
        // Someone in a long coat, seen from behind.
        paint.color = blend(dark, Color.BLACK, 0.5f)
        val cx = 140f + random.nextInt(-40, 40)
        canvas.drawCircle(cx, 262f, 13f, paint)
        canvas.drawPath(Path().apply { moveTo(cx - 13f, 276f); lineTo(cx + 13f, 276f); lineTo(cx + 30f, 372f); lineTo(cx - 30f, 372f); close() }, paint)
        paint.typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
        paint.textAlign = Paint.Align.CENTER
        paint.color = light
        paint.setShadowLayer(6f, 0f, 2f, Color.BLACK)
        val words = title.uppercase().split(' ').take(3)
        words.forEachIndexed { i, word ->
            paint.textSize = if (word.length <= 3) 24f else (250f / (word.length * 0.72f)).coerceIn(24f, 46f)
            canvas.drawText(word, w / 2, 46f + i * 42f, paint)
        }
        return bitmap
    }

    private fun blend(a: Int, b: Int, t: Float): Int = Color.rgb(
        (Color.red(a) + (Color.red(b) - Color.red(a)) * t).toInt(),
        (Color.green(a) + (Color.green(b) - Color.green(a)) * t).toInt(),
        (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t).toInt()
    )
}
