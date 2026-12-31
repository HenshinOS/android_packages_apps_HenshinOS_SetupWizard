/*
 * SPDX-FileCopyrightText: 2026 Gustyx-Power
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.setupwizard.henshin

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.AttributeSet
import android.util.Log
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.TextView
import androidx.core.view.doOnLayout
import java.util.concurrent.Executors
import org.lineageos.setupwizard.R

/** The clock of the lock screen and the look of the icons, both shown on small screens. */
class HenshinLookActivity : HenshinPageActivity() {
    private val screens by lazy { requireViewById<HenshinLookView>(R.id.henshin_look_screens) }
    private val clockGroup by lazy { requireViewById<RadioGroup>(R.id.henshin_look_clocks) }
    private val iconGroup by lazy { requireViewById<RadioGroup>(R.id.henshin_look_icons) }
    private val clocks by lazy { HenshinClocks(this) }
    private val painter = Executors.newSingleThreadExecutor()
    private val handler = Handler(Looper.getMainLooper())

    override val titleResId = R.string.henshin_look_title
    override val summaryResId = R.string.henshin_look_summary
    override val contentResId = R.layout.henshin_look
    override val step = .87f

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ink(requireViewById(R.id.henshin_look_clock_label), 16f)
        ink(requireViewById(R.id.henshin_look_icon_label), 16f)
        addClocks()
        addIcons()
        screens.look = look
        screens.doOnLayout {
            val width = screens.screenWidth
            val height = screens.screenHeight
            work({ HenshinStyleActivity.chosenPicture(this, width, height) }) {
                screens.wallpaper = it
                // The one of glass shows what is behind it.
                for (i in 0 until iconGroup.childCount) iconGroup.getChildAt(i).invalidate()
            }
            showClock()
        }
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        painter.shutdownNow()
        super.onDestroy()
    }

    private fun addClocks() {
        val all = clocks.all()
        val shown = if (all.isEmpty()) View.GONE else View.VISIBLE
        clockGroup.visibility = shown
        requireViewById<View>(R.id.henshin_look_clock_label).visibility = shown
        if (all.none { it.id == clock }) clock = all.firstOrNull()?.id
        val density = resources.displayMetrics.density
        for (one in all) {
            val tile = tile(one.name)
            tile.tag = one.id
            clockGroup.add(tile)
            work({ clocks.picture(one.id, (56 * density).toInt()) }) { digits ->
                tile.picture = { canvas, box, colors ->
                    val paint = Paint(Paint.FILTER_BITMAP_FLAG)
                    paint.colorFilter =
                        android.graphics.PorterDuffColorFilter(
                            colors.ink,
                            android.graphics.PorterDuff.Mode.SRC_IN,
                        )
                    canvas.drawBitmap(
                        digits,
                        box.centerX() - digits.width / 2f,
                        box.centerY() - digits.height / 2f,
                        paint,
                    )
                }
            }
        }
        clockGroup.choose({ it == clock }) {
            clock = it as String
            showClock()
        }
    }

    private fun addIcons() {
        val icons = HenshinIconPainter(this)
        for (one in HenshinIconLook.entries) {
            val tile = tile(getString(one.title))
            tile.tag = one
            iconGroup.add(tile)
            tile.picture = { canvas, box, _ ->
                val size = 40 * resources.displayMetrics.density
                icons.icons.firstOrNull()?.let {
                    if (one == HenshinIconLook.GLASS) screens.drawGround(canvas, box)
                    canvas.save()
                    canvas.translate(box.centerX() - size / 2, box.centerY() - size / 2)
                    icons.draw(canvas, it, one, size)
                    canvas.restore()
                }
            }
        }
        iconGroup.choose({ it == look }) {
            look = it as HenshinIconLook
            screens.look = look
        }
    }

    private fun tile(name: String) =
        HenshinTileButton(this).apply {
            id = View.generateViewId()
            text = name
        }

    private fun RadioGroup.add(tile: View) =
        addView(tile, RadioGroup.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))

    private fun RadioGroup.choose(isChosen: (Any) -> Boolean, use: (Any) -> Unit) {
        for (i in 0 until childCount) {
            if (isChosen(getChildAt(i).tag)) check(getChildAt(i).id)
        }
        setOnCheckedChangeListener { group, id ->
            val tag = group.findViewById<View>(id)?.tag ?: return@setOnCheckedChangeListener
            if (isChosen(tag)) return@setOnCheckedChangeListener
            group.performHapticFeedback(HapticFeedbackConstants.SEGMENT_TICK)
            use(tag)
        }
    }

    private fun showClock() {
        val id = clock ?: return
        work({ clocks.picture(id, (screens.screenWidth * .72f).toInt()) }) {
            if (id == clock) screens.digits = it
        }
    }

    private fun <T : Any> work(make: () -> T?, use: (T) -> Unit) {
        painter.execute {
            val made =
                runCatching(make)
                    .onFailure { Log.e(TAG, "Could not draw a picture", it) }
                    .getOrNull() ?: return@execute
            handler.post { use(made) }
        }
    }

    override fun onPaint(colors: HenshinPalette) {
        screens.paint(colors)
        for (group in listOf(clockGroup, iconGroup)) {
            for (i in 0 until group.childCount) {
                (group.getChildAt(i) as? HenshinTileButton)?.paint(colors)
            }
        }
    }

    override fun onNextPressed() {
        if (!HenshinPreview.isActive(this)) save(applicationContext)
        super.onNextPressed()
    }

    internal companion object {
        private const val TAG = "HenshinLook"

        /** Both outlive the page, for somebody who comes back to it. */
        private var clock: String? = null
        private var look = HenshinIconLook.COLOR

        private fun save(context: Context) {
            val id = clock
            val icons = look
            // After the wallpaper of the page before.
            HenshinStyleActivity.later {
                if (id != null) HenshinClocks.setUp(context, null, id)
                icons.save(context)
            }
        }
    }
}

/** One choice of a [RadioGroup]: a picture on a card, with its name below. */
class HenshinTileButton(context: Context, attrs: AttributeSet? = null) :
    RadioButton(context, attrs) {
    private val density = resources.displayMetrics.density
    private val card = RectF()
    private val ground = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private var palette = HenshinPalette(1f)

    internal var picture: ((Canvas, RectF, HenshinPalette) -> Unit)? = null
        set(value) {
            field = value
            invalidate()
        }

    init {
        buttonDrawable = null
        background = null
        gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
        maxLines = 1
        textSize = 13f
        setPadding(0, 0, 0, 0)
    }

    internal fun paint(colors: HenshinPalette) {
        palette = colors
        setTextColor(colors.ink)
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val space = 4 * density
        card.set(space, space, width - space, height - 24 * density)
        val corner = 18 * density
        ground.color = palette.card
        canvas.drawRoundRect(card, corner, corner, ground)
        val saved = canvas.save()
        canvas.clipRect(card)
        picture?.invoke(canvas, card, palette)
        canvas.restoreToCount(saved)
        line.color = if (isChecked) palette.accent else palette.line
        line.strokeWidth = (if (isChecked) 2.2f else 1f) * density
        canvas.drawRoundRect(card, corner, corner, line)
        super.onDraw(canvas)
    }

    override fun setChecked(checked: Boolean) {
        super.setChecked(checked)
        invalidate()
    }
}

/** The lock screen and the home screen side by side. */
class HenshinLookView(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {
    private val density = resources.displayMetrics.density
    private val icons = HenshinIconPainter(context)
    private val gap = 18 * density
    private val screen = RectF()
    private val clip = Path()
    private val picturePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val line =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.5f * density
        }
    private val dock = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x3DFFFFFF }

    val screenHeight
        get() = height

    val screenWidth
        get() = (height * .462f).toInt()

    var wallpaper: Bitmap? = null
        set(value) {
            field = value
            invalidate()
        }

    /** How far the last change is seen. */
    private var shown = 1f
    private var animator: ValueAnimator? = null

    var digits: Bitmap? = null
        set(value) {
            field = value
            change()
        }

    internal var look = HenshinIconLook.COLOR
        set(value) {
            field = value
            change()
        }

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    private fun change() {
        animator?.cancel()
        if (!isLaidOut || !ValueAnimator.areAnimatorsEnabled()) {
            shown = 1f
            invalidate()
            return
        }
        animator =
            ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 420
                interpolator = android.view.animation.PathInterpolator(.16f, 1f, .3f, 1f)
                addUpdateListener {
                    shown = it.animatedValue as Float
                    invalidate()
                }
                start()
            }
    }

    internal fun paint(colors: HenshinPalette) {
        line.color = colors.line
        invalidate()
    }

    /** The middle of the wallpaper, for glass elsewhere on the page. */
    fun drawGround(canvas: Canvas, box: RectF) {
        val picture = wallpaper ?: return
        val scale = maxOf(box.width() / picture.width, box.height() / picture.height)
        canvas.save()
        val corner = 18 * density
        clip.rewind()
        clip.addRoundRect(box, corner, corner, Path.Direction.CW)
        canvas.clipPath(clip)
        canvas.translate(box.centerX(), box.centerY())
        canvas.scale(scale, scale)
        canvas.drawBitmap(picture, -picture.width / 2f, -picture.height / 2f, picturePaint)
        canvas.restore()
    }

    override fun onDraw(canvas: Canvas) {
        val left = (width - 2 * screenWidth - gap) / 2
        drawScreen(canvas, left) {
            digits?.let {
                val scale = .9f + .1f * shown
                picturePaint.alpha = (255 * shown).toInt()
                canvas.save()
                canvas.translate(screen.centerX(), screen.top + screen.height() * .27f)
                canvas.scale(scale, scale)
                canvas.drawBitmap(it, -it.width / 2f, -it.height / 2f, picturePaint)
                canvas.restore()
                picturePaint.alpha = 255
            }
        }
        drawScreen(canvas, left + screenWidth + gap) { drawHome(canvas) }
    }

    private fun drawScreen(canvas: Canvas, left: Float, content: () -> Unit) {
        val corner = 24 * density
        screen.set(left, 0f, left + screenWidth, height.toFloat())
        clip.rewind()
        clip.addRoundRect(screen, corner, corner, Path.Direction.CW)
        val saved = canvas.save()
        canvas.clipPath(clip)
        canvas.drawColor(Color.BLACK)
        wallpaper?.let { canvas.drawBitmap(it, null, screen, picturePaint) }
        content()
        canvas.restoreToCount(saved)
        screen.inset(line.strokeWidth / 2, line.strokeWidth / 2)
        canvas.drawRoundRect(screen, corner, corner, line)
    }

    private fun drawHome(canvas: Canvas) {
        val all = icons.icons
        if (all.isEmpty()) return
        val size = screenWidth * .17f
        val cell = (screenWidth - 2 * size * .45f) / COLUMNS
        val lower = screen.bottom - size * 1.75f
        val low = RectF(screen).apply {
            inset(size * .35f, 0f)
            top = lower - size * .32f
            bottom = lower + size * 1.32f
        }
        canvas.drawRoundRect(low, size * .5f, size * .5f, dock)
        all.forEachIndexed { i, icon ->
            val isDock = i < COLUMNS
            val y = if (isDock) lower else lower - size * 2.1f
            val x = screen.left + size * .45f + cell * (i % COLUMNS) + (cell - size) / 2
            // One after the other
            val part = ((shown * 1.5f) - (i % COLUMNS) * .12f).coerceIn(0f, 1f)
            val scale = .8f + .2f * part
            canvas.save()
            canvas.translate(x + size / 2, y + size / 2)
            canvas.scale(scale, scale)
            canvas.translate(-size / 2, -size / 2)
            icons.draw(canvas, icon, look, size)
            canvas.restore()
        }
    }

    private companion object {
        const val COLUMNS = 4
    }
}
