/*
 * SPDX-FileCopyrightText: 2026 Gustyx-Power
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.setupwizard.henshin

import android.app.WallpaperManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Picture
import android.graphics.Point
import android.graphics.RectF
import android.graphics.RuntimeShader
import android.util.Log
import android.view.WindowManager
import org.lineageos.setupwizard.R

/**
 * The wallpapers of HenshinOS. Those of glass belong to the editor of the lock screen and are two
 * pictures each: the light, and the glass before it. The planet of the setup is a shader. [focus]
 * is the height of what matters most in them.
 */
internal enum class HenshinWallpaper(
    val title: Int,
    val focus: Float,
    private val scene: String? = null,
    private val code: String = "",
) {
    RIBBON(R.string.henshin_wallpaper_ribbon, .56f, "pita"),
    PETALS(R.string.henshin_wallpaper_petals, .60f, "kelopak"),
    ORBIT(R.string.henshin_wallpaper_orbit, .56f, "orbit"),
    WAVES(R.string.henshin_wallpaper_waves, .62f, "ombak"),
    DROPS(R.string.henshin_wallpaper_drops, .56f, "tetes"),
    HORIZON(R.string.henshin_wallpaper_horizon, .66f, code = HORIZON_CODE);

    /** How bright it is around its [focus], from 0 to 1. */
    fun light(context: Context): Float {
        scene ?: return .02f
        return runCatching {
                val back = part(context, "back.png", 1)
                val y = (back.height * focus).toInt()
                (0 until 9)
                    .map { back.getColor(back.width * (it + 1) / 10, y).luminance() }
                    .average()
                    .toFloat()
            }
            .getOrDefault(.2f)
    }

    private fun part(context: Context, name: String, less: Int): Bitmap {
        val assets = context.createPackageContext(HenshinClocks.EDITOR, 0).assets
        val options = BitmapFactory.Options().apply { inSampleSize = less }
        return assets.open("wallpapers/$scene/$name").use {
            requireNotNull(BitmapFactory.decodeStream(it, null, options))
        }
    }

    /** Draws the whole wallpaper for a display of this [size]. [less] takes smaller pictures. */
    private fun draw(context: Context, canvas: Canvas, size: Point, less: Int) {
        if (scene == null) {
            // A new one every time, because a picture only refers to it and may be drawn later.
            val shader = RuntimeShader(TOOLS + code)
            shader.setFloatUniform("size", size.x.toFloat(), size.y.toFloat())
            canvas.drawRect(
                0f,
                0f,
                size.x.toFloat(),
                size.y.toFloat(),
                Paint().also { it.shader = shader },
            )
            return
        }
        // It always fills the display, and what is too much is cut at the sides or below.
        val high = maxOf(size.y.toFloat(), size.x * SCENE_SHAPE)
        val wide = high / SCENE_SHAPE
        val place = RectF((size.x - wide) / 2, 0f, (size.x + wide) / 2, high)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
        canvas.drawBitmap(part(context, "back.png", 1), null, place, paint)
        canvas.drawBitmap(part(context, "front.webp", less), null, place, paint)
    }

    /** The whole wallpaper for a display of this [size]. */
    private fun render(context: Context, size: Point): Bitmap =
        picture(size.x, size.y) { draw(context, it, size, 1) }

    /**
     * [width] x [height] of the wallpaper around its [focus]. [share] is the part of the width of
     * the [display] that is seen.
     */
    fun detail(context: Context, display: Point, width: Int, height: Int, share: Float): Bitmap {
        val scale = width / (display.x * share)
        val top = (display.y * focus - height / scale / 2).coerceIn(0f, display.y - height / scale)
        val less = if (scale < .3f) 4 else if (scale < .6f) 2 else 1
        return picture(width, height) {
            it.scale(scale, scale)
            it.translate(-display.x * (1f - share) / 2, -top)
            draw(context, it, display, less)
        }
    }

    /** The shaders need the GPU, and a picture is the way to it outside of a view. */
    private fun picture(width: Int, height: Int, draw: (Canvas) -> Unit): Bitmap {
        val picture = Picture()
        draw(picture.beginRecording(width, height))
        picture.endRecording()
        return Bitmap.createBitmap(picture, width, height, Bitmap.Config.HARDWARE)
    }

    companion object {
        private const val TAG = "HenshinWallpaper"

        /** The height of the pictures for a width of one. */
        private const val SCENE_SHAPE = 852f / 393f

        fun displaySize(context: Context): Point {
            val bounds = context.getSystemService(WindowManager::class.java).maximumWindowMetrics
            return Point(bounds.bounds.width(), bounds.bounds.height())
        }

        /** Somebody has brought a wallpaper along, with a backup for example. */
        fun isChosen(context: Context): Boolean {
            val manager = WallpaperManager.getInstance(context)
            if (manager.wallpaperInfo != null) return true
            return runCatching {
                    manager.getWallpaperFile(WallpaperManager.FLAG_SYSTEM)?.use { true } ?: false
                }
                .onFailure { Log.w(TAG, "Could not look at the wallpaper", it) }
                .getOrDefault(false)
        }
    }

    /**
     * Sets it for the home and the lock screen. Takes about a second, so not on the main thread.
     */
    fun apply(context: Context) {
        // The editor also lets the glass stand before the clock.
        if (scene != null && HenshinClocks.setUp(context, scene, null)) return
        runCatching {
                val picture = render(context, displaySize(context)).copy(Bitmap.Config.ARGB_8888, false)
                WallpaperManager.getInstance(context)
                    .setBitmap(
                        picture,
                        null,
                        /* allowBackup= */ true,
                        WallpaperManager.FLAG_SYSTEM or WallpaperManager.FLAG_LOCK,
                    )
            }
            .onFailure { Log.e(TAG, "Could not set the wallpaper", it) }
    }
}

/** In all of them u is one for the width of the display, and y runs downwards. */
private const val TOOLS =
    """
uniform float2 size;

float permute(float x) {
    return mod((x * 34.0 + 1.0) * x, 289.0);
}

// For whole numbers. Every step is exact, so two cells agree on the corner they share.
float hash(float2 p) {
    p = mod(p, 289.0);
    return fract(permute(permute(p.x) + p.y) / 41.0);
}

float noise(float2 p) {
    float2 cell = floor(p);
    float2 f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    return mix(
        mix(hash(cell), hash(cell + float2(1.0, 0.0)), f.x),
        mix(hash(cell + float2(0.0, 1.0)), hash(cell + 1.0), f.x),
        f.y);
}

float clouds(float2 p) {
    float sum = 0.0;
    float part = 0.5;
    for (int i = 0; i < 5; i++) {
        sum += part * noise(p);
        p = float2(0.8 * p.x - 0.6 * p.y, 0.6 * p.x + 0.8 * p.y) * 2.03 + 7.1;
        part *= 0.5;
    }
    return sum;
}

// Points of different size. One cell of the grid holds one of them at most.
float stars(float2 u, float grid, float share) {
    float2 p = u * grid;
    float2 cell = floor(p);
    float seed = hash(cell + grid);
    if (seed > share) return 0.0;
    float2 at = (float2(hash(cell + 57.0), hash(cell + 113.0)) - 0.5) * 0.7;
    float r = length(fract(p) - 0.5 - at) / grid * size.x;
    float big = hash(cell + 171.0);
    float wide = size.x / 1080.0 * mix(0.9, 2.6, big * big * big);
    return exp(-r * r / (wide * wide)) * mix(0.25, 1.0, big);
}

half4 done(float3 color, float2 p) {
    // Interleaved gradient noise, against bands in the dark parts.
    color += (fract(52.9829 * fract(dot(p, float2(0.06711, 0.00584)))) - 0.5) / 255.0;
    return half4(half3(clamp(color, 0.0, 1.0)), 1.0);
}
"""

/** The planet of the setup, by night. */
private const val HORIZON_CODE =
    """
half4 main(float2 p) {
    float2 u = p / size.x;
    float tall = size.y / size.x;
    float2 center = float2(0.5, tall * 0.72 + 1.5);
    float d = length(u - center) - 1.5;
    float side = (u.x - 0.64) / 0.46;
    float lit = exp(-side * side);
    float3 blue = float3(0.20, 0.52, 1.0);
    float3 color;
    if (d > 0.0) {
        float h = clamp(u.y / (tall * 0.72), 0.0, 1.0);
        color = mix(float3(0.010, 0.013, 0.024), float3(0.016, 0.032, 0.072), h * h);
        float band = clouds(u * 2.1 + float2(3.0, 1.0));
        float veil = smoothstep(0.42, 0.85, band) * exp(-pow((u.y - u.x * 0.55 - tall * 0.16) * 2.1, 2.0));
        color += mix(float3(0.07, 0.10, 0.24), float3(0.03, 0.13, 0.22), band) * veil * 0.85;
        float shown = 1.0 - exp(-d * 9.0);
        color += float3(0.82, 0.90, 1.0) * stars(u, 13.0, 0.42) * shown;
        color += float3(0.70, 0.82, 1.0) * stars(u + 0.37, 29.0, 0.30) * 0.65 * shown;
        color += blue * (exp(-d * 34.0) * 0.55 + exp(-d * 7.0) * 0.36) * lit;
        color += float3(0.30, 0.42, 1.0) * exp(-d * 2.6) * 0.10;
    } else {
        float ground = clouds(float2(u.x * 5.0, d * 22.0) + 4.0);
        color = float3(0.008, 0.011, 0.020);
        color += blue * exp(d * 42.0) * 0.46 * lit * mix(0.7, 1.3, ground);
        color += blue * exp(d * 9.0) * 0.17 * lit * mix(0.5, 1.5, ground);
    }
    float edge = abs(d) * size.x / 1080.0 * 392.0;
    float rim = exp(-edge * edge * 1.1) * 0.95 + exp(-edge * 0.42) * 0.30;
    color = mix(color, float3(0.84, 0.93, 1.0), clamp(rim * (lit * 1.02 + 0.05), 0.0, 1.0));
    // The glint where the light breaks over the rim.
    float2 spot = u - float2(0.64, center.y - sqrt(2.25 - 0.0196));
    float glint = exp(-abs(spot.y) * 150.0) * exp(-abs(spot.x) * 6.5);
    color += float3(0.62, 0.82, 1.0) * (glint * 0.55 + exp(-dot(spot, spot) * 420.0) * 0.55);
    return done(color, p);
}
"""
