package com.mxstudio.player.service

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.net.Uri
import com.mxstudio.player.R
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Resolves and caches rich 512px album artwork bitmaps for MediaSession metadata
 * and system notification cards so tracks never render blank grey boxes.
 */
object NotificationArtworkHelper {
    private val bitmapCache = ConcurrentHashMap<String, Bitmap>()
    private val jpegCache = ConcurrentHashMap<String, ByteArray>()

    fun resolveDrawableResId(resName: String?): Int = when (resName) {
        "img_alpine_frame" -> R.drawable.img_alpine_frame
        "img_tokyo_rain" -> R.drawable.img_tokyo_rain
        "img_dune_horizon" -> R.drawable.img_dune_horizon
        "img_audio_console" -> R.drawable.img_audio_console
        else -> 0
    }

    fun getOrCreateArtworkBitmap(
        context: Context,
        cacheKey: String,
        artworkUri: Uri?,
        drawableResName: String?,
        isAudio: Boolean
    ): Bitmap {
        bitmapCache[cacheKey]?.let { if (!it.isRecycled) return it }

        val decoded = decodeFromUriOrDrawable(context, artworkUri, drawableResName)
        val result = decoded ?: generateStudioFallbackArt(isAudio)
        if (bitmapCache.size > 16) bitmapCache.clear()
        bitmapCache[cacheKey] = result
        return result
    }

    fun getOrCreateArtworkJpeg(
        context: Context,
        cacheKey: String,
        artworkUri: Uri?,
        drawableResName: String?,
        isAudio: Boolean
    ): ByteArray {
        jpegCache[cacheKey]?.let { return it }
        val bmp = getOrCreateArtworkBitmap(context, cacheKey, artworkUri, drawableResName, isAudio)
        val out = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.JPEG, 86, out)
        val bytes = out.toByteArray()
        if (jpegCache.size > 12) jpegCache.clear()
        jpegCache[cacheKey] = bytes
        return bytes
    }

    private fun decodeFromUriOrDrawable(
        context: Context,
        artworkUri: Uri?,
        drawableResName: String?
    ): Bitmap? {
        if (artworkUri != null) {
            val scheme = artworkUri.scheme?.lowercase()
            if (scheme == "file") {
                val path = artworkUri.path
                if (!path.isNullOrBlank() && File(path).exists()) {
                    val bmp = runCatching { decodeSampledFile(path, 512) }.getOrNull()
                    if (bmp != null) return bmp
                }
            } else if (scheme == "content") {
                val bmp = runCatching {
                    context.contentResolver.openInputStream(artworkUri)?.use { input ->
                        BitmapFactory.decodeStream(input)
                    }
                }.getOrNull()
                if (bmp != null) return scaleDownIfNeeded(bmp, 512)
            }
        }
        val resId = resolveDrawableResId(drawableResName)
        if (resId != 0) {
            val bmp = runCatching { BitmapFactory.decodeResource(context.resources, resId) }.getOrNull()
            if (bmp != null) return scaleDownIfNeeded(bmp, 512)
        }
        return null
    }

    private fun decodeSampledFile(path: String, maxSize: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while ((bounds.outWidth / sample) > maxSize * 2 || (bounds.outHeight / sample) > maxSize * 2) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        val bmp = BitmapFactory.decodeFile(path, opts) ?: return null
        return scaleDownIfNeeded(bmp, maxSize)
    }

    private fun scaleDownIfNeeded(source: Bitmap, maxSize: Int): Bitmap {
        val w = source.width
        val h = source.height
        if (w <= maxSize && h <= maxSize) return source
        val ratio = maxSize.toFloat() / maxOf(w, h).toFloat()
        val nw = (w * ratio).toInt().coerceAtLeast(1)
        val nh = (h * ratio).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(source, nw, nh, true)
    }

    private fun generateStudioFallbackArt(isAudio: Boolean): Bitmap {
        val size = 512
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)

        val bgStart = if (isAudio) Color.parseColor("#041C16") else Color.parseColor("#1D1404")
        val bgEnd = Color.parseColor("#05070B")
        val accentBright = if (isAudio) Color.parseColor("#6EE7B7") else Color.parseColor("#FFE082")
        val accentMid = if (isAudio) Color.parseColor("#10E594") else Color.parseColor("#F59E0B")
        val accentDeep = if (isAudio) Color.parseColor("#065F46") else Color.parseColor("#92400E")

        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.shader = LinearGradient(0f, 0f, size.toFloat(), size.toFloat(), bgStart, bgEnd, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, size.toFloat(), size.toFloat(), paint)

        val cx = size / 2f
        val cy = size / 2f
        paint.shader = RadialGradient(
            cx, cy, size * 0.45f,
            intArrayOf(Color.argb(110, Color.red(accentMid), Color.green(accentMid), Color.blue(accentMid)), Color.TRANSPARENT),
            null,
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, size * 0.45f, paint)

        paint.shader = null
        paint.style = Paint.Style.STROKE
        paint.strokeCap = Paint.Cap.ROUND
        paint.color = accentBright
        paint.alpha = 210
        paint.strokeWidth = 14f

        val outerRect = RectF(cx - 170f, cy - 170f, cx + 170f, cy + 170f)
        canvas.drawArc(outerRect, 146f, 68f, false, paint)
        canvas.drawArc(outerRect, -34f, 68f, false, paint)

        paint.color = accentMid
        paint.alpha = 180
        paint.strokeWidth = 10f
        val innerRect = RectF(cx - 128f, cy - 128f, cx + 128f, cy + 128f)
        canvas.drawArc(innerRect, 152f, 56f, false, paint)
        canvas.drawArc(innerRect, -28f, 56f, false, paint)

        // Play triangle center emblem
        paint.style = Paint.Style.FILL
        paint.alpha = 255
        paint.shader = LinearGradient(
            cx - 48f, cy - 64f, cx + 64f, cy + 64f,
            intArrayOf(accentBright, accentMid, accentDeep),
            null,
            Shader.TileMode.CLAMP
        )
        val tri = Path().apply {
            moveTo(cx - 38f, cy - 58f)
            lineTo(cx + 62f, cy)
            lineTo(cx - 38f, cy + 58f)
            close()
        }
        canvas.drawPath(tri, paint)

        return bmp
    }
}
