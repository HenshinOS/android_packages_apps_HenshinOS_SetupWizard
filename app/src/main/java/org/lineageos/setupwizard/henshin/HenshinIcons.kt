/*
 * SPDX-FileCopyrightText: 2026 Gustyx-Power
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.setupwizard.henshin

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader.TileMode.CLAMP
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import android.net.Uri
import android.util.Log
import androidx.core.graphics.PathParser
import org.lineageos.setupwizard.R

/** The looks of the app icons. The launcher knows them by their [key]. */
internal enum class HenshinIconLook(val key: String, val title: Int) {
    COLOR("color", R.string.henshin_icons_color),
    GLASS("glass", R.string.henshin_icons_glass),
    WALLPAPER("wallpaper", R.string.henshin_icons_wallpaper);

    fun save(context: Context) {
        runCatching {
                context.contentResolver.update(
                    Uri.parse("content://com.android.launcher3.grid_control/henshin_icons"),
                    ContentValues().apply { put("look", key) },
                    null,
                    null,
                )
            }
            .onFailure { Log.e("HenshinIcons", "Could not save the icons", it) }
    }
}

/** Draws the icons of the apps on the phone as the launcher will. */
internal class HenshinIconPainter(private val context: Context) {
    private val shape = PathParser.createPathFromPathData(SHAPE)
    private val path = Path()
    private val matrix = Matrix()
    private val shade = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x33101820 }
    private val light = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }

    val icons: List<AdaptiveIconDrawable> by lazy {
        APPS.mapNotNull { names ->
            names.firstNotNullOfOrNull {
                runCatching { context.packageManager.getApplicationIcon(it) }.getOrNull()
            } as? AdaptiveIconDrawable
        }
    }

    fun draw(canvas: Canvas, icon: AdaptiveIconDrawable, look: HenshinIconLook, size: Float) {
        matrix.setScale(size / 100f, size / 100f)
        shape.transform(matrix, path)
        val saved = canvas.save()
        if (look == HenshinIconLook.GLASS) {
            canvas.drawPath(path, shade)
            light.shader =
                LinearGradient(0f, 0f, size / 4, size, white(.30f), white(.13f), CLAMP)
            canvas.drawPath(path, light)
        }
        canvas.clipPath(path)
        when (look) {
            HenshinIconLook.COLOR -> {
                layer(canvas, icon.background, size, null)
                layer(canvas, icon.foreground, size, null)
            }
            HenshinIconLook.GLASS -> {
                layer(canvas, icon.monochrome, size, Color.WHITE)
                rim.shader =
                    LinearGradient(
                        0f,
                        0f,
                        size,
                        size,
                        intArrayOf(white(.78f), white(.16f), white(.10f), white(.46f)),
                        floatArrayOf(0f, .38f, .62f, 1f),
                        CLAMP,
                    )
                rim.strokeWidth = 2 * context.resources.displayMetrics.density
                canvas.drawPath(path, rim)
            }
            HenshinIconLook.WALLPAPER -> {
                canvas.drawColor(context.getColor(android.R.color.system_accent1_100))
                val ink = context.getColor(android.R.color.system_accent1_700)
                layer(canvas, icon.monochrome, size, ink)
            }
        }
        canvas.restoreToCount(saved)
    }

    private fun layer(canvas: Canvas, drawable: Drawable?, size: Float, tint: Int?) {
        drawable ?: return
        val copy = drawable.constantState?.newDrawable()?.mutate() ?: drawable
        val out = (AdaptiveIconDrawable.getExtraInsetFraction() * size).toInt()
        copy.setBounds(-out, -out, size.toInt() + out, size.toInt() + out)
        if (tint != null) {
            copy.setTintBlendMode(BlendMode.SRC_IN)
            copy.setTint(tint)
        }
        copy.draw(canvas)
    }

    private fun white(alpha: Float) = Color.argb(alpha, 1f, 1f, 1f)

    private companion object {
        /** The shape that the launcher starts with. */
        const val SHAPE =
            "M50,0 C78,0 88,1.6 93.2,6.8 98.4,12 100,22 100,50 100,78 98.4,88 93.2,93.2 88,98.4 78,100 50,100 22,100 12,98.4 6.8,93.2 1.6,88 0,78 0,50 0,22 1.6,12 6.8,6.8 12,1.6 22,0 50,0 Z"

        val APPS =
            listOf(
                listOf("com.android.dialer", "com.google.android.dialer"),
                listOf("com.android.messaging", "com.google.android.apps.messaging"),
                listOf("com.android.contacts", "com.google.android.contacts"),
                listOf("org.lineageos.aperture"),
                listOf("org.lineageos.glimpse"),
                listOf("com.android.deskclock"),
                listOf("org.lineageos.twelve"),
                listOf("com.android.settings"),
            )
    }
}

/** The clocks of the lock screen, which belong to its editor. */
internal class HenshinClocks(private val context: Context) {
    class Clock(val id: String, val name: String)

    fun all(): List<Clock> =
        runCatching {
                context.contentResolver
                    .query(Uri.parse("$FACTS/clocks"), null, null, null, null)
                    ?.use { rows ->
                        buildList {
                            while (rows.moveToNext()) add(Clock(rows.getString(0), rows.getString(1)))
                        }
                    }
            }
            .onFailure { Log.e("HenshinClocks", "Could not read the clocks", it) }
            .getOrNull()
            .orEmpty()

    /** White digits on nothing. Not on the main thread. */
    fun picture(id: String, width: Int): Bitmap? =
        runCatching {
                context.contentResolver
                    .openInputStream(Uri.parse("$FACTS/clock/$id/$width"))
                    ?.use(android.graphics.BitmapFactory::decodeStream)
            }
            .getOrNull()

    companion object {
        const val FACTS = "content://com.henshin.lockscreen.facts"
        const val EDITOR = "com.henshin.lockscreen.editor"

        /** Gives the lock screen a wallpaper, for the home screen too, or a clock, or both. */
        fun setUp(context: Context, scene: String?, clock: String?): Boolean =
            runCatching {
                    context.contentResolver
                        .call(
                            Uri.parse(FACTS),
                            "setup",
                            null,
                            android.os.Bundle().apply {
                                putString("scene", scene)
                                putString("clock", clock)
                            },
                        )
                        ?.getBoolean("is_done") ?: false
                }
                .onFailure { Log.e("HenshinClocks", "Could not set the lock screen", it) }
                .getOrDefault(false)
    }
}
