/*
 * SPDX-FileCopyrightText: 2026 Gustyx-Power
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.setupwizard.henshin

import android.animation.ValueAnimator
import android.app.admin.DevicePolicyManager
import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import android.view.View
import android.view.animation.LinearInterpolator
import android.view.animation.PathInterpolator
import android.widget.Button
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.ActivityResult
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import com.android.internal.R as InternalR
import com.android.internal.app.LocaleHelper
import com.android.internal.app.LocalePicker
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.PI
import kotlin.math.sin
import org.lineageos.setupwizard.ACTION_EMERGENCY_DIAL
import org.lineageos.setupwizard.R
import org.lineageos.setupwizard.SetupWizardApp
import org.lineageos.setupwizard.base.SubBaseActivity
import org.lineageos.setupwizard.system.DeviceInfoActivity
import org.lineageos.setupwizard.util.SetupWizardUtils

/**
 * The opening screen in Luminous Prism (Light Liquid Glass) style. Opens immediately on clean boot
 * ahead of GMS pre-setup checks, offers quick language selection, accessibility, emergency call,
 * device info, and 6-tap QR provisioning on the Orbital Aperture Mark.
 */
class HenshinWelcomeActivity : SubBaseActivity() {
    private val app by lazy { application as SetupWizardApp }
    private val locales by lazy { HenshinLocales(this) }
    private val worker = Executors.newSingleThreadExecutor()
    private val handler = Handler(Looper.getMainLooper())
    private val sky by lazy { requireViewById<HenshinSkyView>(R.id.henshin_sky) }
    private val emblem by lazy { requireViewById<ImageView>(R.id.henshin_mark_emblem) }
    private val brand by lazy { requireViewById<TextView>(R.id.henshin_brand) }
    private val tagline by lazy { requireViewById<TextView>(R.id.henshin_tagline) }
    private val languagePill by lazy { requireViewById<View>(R.id.henshin_language_pill) }
    private val languageText by lazy { requireViewById<TextView>(R.id.henshin_language_text) }
    private val accessibilityBtn by lazy { requireViewById<Button>(R.id.henshin_accessibility) }
    private val continueBtn by lazy { requireViewById<HenshinButton>(R.id.henshin_continue) }
    private val emergencyBtn by lazy { requireViewById<Button>(R.id.henshin_emergency) }
    private val chips by lazy { requireViewById<View>(R.id.henshin_chips) }

    private var languages: List<HenshinLocales.Language>? = null
    private var sheet: HenshinSheet? = null
    private var swaying: ValueAnimator? = null
    private var taps = 0
    private var toast: Toast? = null
    private val forgetTaps = Runnable { taps = 0 }

    override val layoutResId = R.layout.henshin_welcome
    override val titleResId = -1

    override fun onStartSubactivity() = Unit

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (isManagedSetup()) {
            finishAction(RESULT_MANAGED_SETUP)
            return
        }
        onSetupStart()
        title = getString(R.string.henshin_welcome_title)
        HenshinPageActivity.reached = 0f

        window.isNavigationBarContrastEnforced = false
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = true
            isAppearanceLightNavigationBars = true
        }
        ViewCompat.setOnApplyWindowInsetsListener(requireViewById(R.id.henshin_frame)) { view, all
            ->
            val bars =
                all.getInsets(
                    WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
                )
            view.updatePadding(bars.left, bars.top, bars.right, bars.bottom)
            WindowInsetsCompat.CONSUMED
        }

        sky.day = 1f
        sky.stars = 0f
        sky.glow = 1f
        sky.horizon = 1.25f

        brand.useWideFont(weight = 700, width = 108)
        tagline.useWideFont(weight = 420, width = 102)
        languageText.useWideFont(weight = 500, width = 102)
        accessibilityBtn.useWideFont(weight = 560, width = 104)

        emergencyBtn.apply {
            visibility =
                if (SetupWizardUtils.hasTelephony(this@HenshinWelcomeActivity)) View.VISIBLE
                else View.INVISIBLE
            setOnClickListener { startSubactivity(Intent(ACTION_EMERGENCY_DIAL)) }
        }
        requireViewById<View>(R.id.henshin_info).setOnClickListener {
            startActivity(Intent(this, DeviceInfoActivity::class.java))
        }
        accessibilityBtn.setOnClickListener {
            startSubactivity(Intent(ACTION_ACCESSIBILITY_SETTINGS))
        }
        emblem.setOnClickListener { countTap() }
        languagePill.setOnClickListener { openLanguagePicker() }
        continueBtn.setOnClickListener {
            val current = resources.configuration.locales[0]
            HenshinLocaleActivity.heard = current.toLanguageTag()
            onNextPressed()
        }

        updateLabels()
        preloadLanguages()
        if (savedInstanceState == null && ValueAnimator.areAnimatorsEnabled()) appear()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        updateLabels()
    }

    override fun onResume() {
        super.onResume()
        if (isFinishing) return
        updateLabels()
        startSway()
    }

    override fun onPause() {
        super.onPause()
        stopSway()
    }

    override fun onDestroy() {
        sheet?.dismiss()
        handler.removeCallbacksAndMessages(null)
        stopSway()
        worker.shutdownNow()
        super.onDestroy()
    }

    override fun onSubactivityResult(activityResult: ActivityResult) = Unit

    private fun updateLabels() {
        val current = resources.configuration.locales[0]
        languageText.text = currentDisplayLabel(current)
        title = getString(R.string.henshin_welcome_title)
        tagline.setText(R.string.henshin_welcome_tagline)
        accessibilityBtn.setText(R.string.henshin_accessibility)
        continueBtn.setText(R.string.henshin_continue)
        emergencyBtn.setText(R.string.emergency_call)
    }

    private fun currentDisplayLabel(locale: Locale): String {
        val langName = HenshinLocales.Language(HenshinLocales.plain(locale)).name
        val country = locale.country
        if (country.isNullOrEmpty()) return langName
        val regionName = LocaleHelper.getDisplayCountry(locale, locale)
        return if (regionName.isNullOrEmpty() || regionName.equals(langName, ignoreCase = true)) {
            langName
        } else {
            "$langName ($regionName)"
        }
    }

    private fun preloadLanguages() {
        worker.execute {
            val found = locales.languages()
            handler.post { languages = found }
        }
    }

    private fun openLanguagePicker() {
        if (sheet?.isShowing == true) return
        val currentLocale = resources.configuration.locales[0]
        val current = HenshinLocales.Language(HenshinLocales.plain(currentLocale))
        val found = languages
        if (found == null) {
            worker.execute {
                val loaded = locales.languages()
                handler.post {
                    languages = loaded
                    if (!isFinishing) showLanguageSheet(current, loaded)
                }
            }
            return
        }
        showLanguageSheet(current, found)
    }

    private fun showLanguageSheet(
        current: HenshinLocales.Language,
        found: List<HenshinLocales.Language>,
    ) {
        val suggested = locales.suggested(current, HenshinLocaleActivity.heard, SUGGESTED_COUNT)
        val suggestedIds = suggested.map { it.id }.toSet()
        val near = getString(InternalR.string.language_picker_section_suggested)
        val rest = getString(InternalR.string.language_picker_section_all)

        fun entry(lang: HenshinLocales.Language, section: String) =
            HenshinSheet.Entry(
                id = lang.id,
                name = lang.name,
                note = lang.translated().takeIf { lang.id != current.id && it != lang.name },
                section = section,
                terms = lang.locale.getDisplayName(Locale.ENGLISH) + " " + lang.id,
            )

        val entries =
            suggested.map { entry(it, near) } +
                found.filter { it.id !in suggestedIds }.map { entry(it, rest) }

        sheet =
            HenshinSheet(
                    context = this,
                    palette = HenshinPalette(1f),
                    title = getString(R.string.henshin_choose_language),
                    entries = entries,
                    chosen = current.id,
                ) { picked ->
                    found.find { it.id == picked.id }?.let(::applyLanguage)
                }
                .also { it.show() }
    }

    private fun applyLanguage(language: HenshinLocales.Language) {
        app.ignoreSimLocale = true
        HenshinLocaleActivity.heard = language.id
        worker.execute {
            val nextLocale = locales.regionFor(language, null)
            runCatching { LocalePicker.updateLocale(nextLocale) }
                .onFailure { Log.e(TAG, "Could not change the language", it) }
        }
    }

    private fun appear() {
        val items = listOf(emblem, brand, tagline, languagePill, accessibilityBtn, continueBtn)
        val rise = 18 * resources.displayMetrics.density
        chips.alpha = 0f
        chips.animate().alpha(1f).setStartDelay(180).setDuration(420).start()
        items.forEachIndexed { index, view ->
            view.alpha = 0f
            view.translationY = rise
            if (view === emblem) {
                view.scaleX = 0.88f
                view.scaleY = 0.88f
            }
            view
                .animate()
                .alpha(1f)
                .translationY(0f)
                .scaleX(1f)
                .scaleY(1f)
                .setStartDelay(60L + index * 55L)
                .setDuration(520)
                .setInterpolator(EASE)
                .start()
        }
    }

    private fun startSway() {
        if (swaying != null || !ValueAnimator.areAnimatorsEnabled()) return
        swaying =
            ValueAnimator.ofFloat(0f, 1f).apply {
                duration = SWAY_MS
                repeatCount = ValueAnimator.INFINITE
                interpolator = LinearInterpolator()
                addUpdateListener {
                    val turn = (it.animatedValue as Float) * 2 * PI
                    sky.focus = .5f + .16f * sin(turn).toFloat()
                }
                start()
            }
    }

    private fun stopSway() {
        swaying?.cancel()
        swaying = null
    }

    override fun onNextPressed() {
        if (!HenshinPreview.next(this)) nextAction(RESULT_OK)
    }

    /** Six taps on the mark launch QR work-device provisioning. */
    private fun countTap() {
        taps++
        handler.removeCallbacks(forgetTaps)
        handler.postDelayed(forgetTaps, TAP_MS)
        val missing = TAPS - taps
        toast?.cancel()
        when {
            missing <= 0 -> {
                taps = 0
                if (!HenshinPreview.next(this)) nextAction(RESULT_START_QR)
            }
            taps >= TAPS / 2 ->
                toast =
                    Toast.makeText(
                            this,
                            resources.getQuantityString(
                                R.plurals.henshin_qr_taps,
                                missing,
                                missing,
                            ),
                            Toast.LENGTH_SHORT,
                        )
                        .also { it.show() }
        }
    }

    private fun isManagedSetup(): Boolean {
        if (Settings.Secure.getInt(contentResolver, DPC_DOWNLOADED, 0) == 1) return true
        return runCatching {
                getSystemService(DevicePolicyManager::class.java).userProvisioningState !=
                    DevicePolicyManager.STATE_USER_UNMANAGED
            }
            .onFailure { Log.w(TAG, "Could not read the provisioning state", it) }
            .getOrDefault(false)
    }

    override fun applyForwardTransition() = fade(OVERRIDE_TRANSITION_OPEN)

    private companion object {
        const val TAG = "HenshinWelcome"
        const val ACTION_ACCESSIBILITY_SETTINGS = "android.settings.ACCESSIBILITY_SETTINGS_FOR_SUW"

        /** Results of the welcome action in wizard_script.xml. */
        const val RESULT_START_QR = 101
        const val RESULT_MANAGED_SETUP = 130
        const val DPC_DOWNLOADED = "managed_provisioning_dpc_downloaded"

        const val SUGGESTED_COUNT = 5
        const val SWAY_MS = 14000L
        const val TAPS = 6
        const val TAP_MS = 1500L
        val EASE = PathInterpolator(.16f, 1f, .3f, 1f)
    }
}
