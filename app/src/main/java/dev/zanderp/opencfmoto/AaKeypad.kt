// SPDX-License-Identifier: AGPL-3.0-or-later
// Part of RideScreen AA (fork of OpenCfMoto). Free software under the GNU AGPL v3 or later.
package dev.zanderp.opencfmoto

import android.annotation.SuppressLint
import android.app.Activity
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat

/**
 * On-screen Android Auto keypad (back / up / home · left / OK / right · assistant / down / saved
 * place 1), drawn in the app's green + gold theme. Each key injects the same action a handlebar
 * button would ([MediaButtonBridge.injectAction]), so it only does something while Android Auto is
 * projecting. Arrows repeat while held. The card can be collapsed (remembered).
 * Built in code so no string or layout resources are needed.
 */
object AaKeypad {
    private const val PREFS = "aa_keypad"
    private const val KEY_OPEN = "open"
    private val main = Handler(Looper.getMainLooper())

    fun install(act: Activity, host: LinearLayout) {
        host.removeAllViews()
        val d = act.resources.displayMetrics.density
        fun dp(v: Float) = (v * d).toInt()
        fun tr(th: String, en: String) =
            if (act.resources.configuration.locales[0].language == "th") th else en
        fun color(id: Int) = ContextCompat.getColor(act, id)

        val prefs = act.getSharedPreferences(PREFS, Activity.MODE_PRIVATE)
        var open = runCatching { prefs.getBoolean(KEY_OPEN, true) }.getOrDefault(true)

        val semibold = runCatching { ResourcesCompat.getFont(act, R.font.archivo_semibold) }.getOrNull()
        val black = runCatching { ResourcesCompat.getFont(act, R.font.archivo_black) }.getOrNull()

        val card = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14f), dp(12f), dp(14f), dp(12f))
            background = GradientDrawable().apply {
                setColor(color(R.color.surface))
                cornerRadius = dp(20f).toFloat()
            }
        }

        // Header: title + collapse toggle.
        val header = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val title = TextView(act).apply {
            text = tr("ปุ่มควบคุม Android Auto", "Android Auto keypad")
            setTextColor(color(R.color.text_primary))
            textSize = 19f
            typeface = semibold
        }
        val toggle = TextView(act).apply {
            setTextColor(color(R.color.brand_gold))
            textSize = 15f
            typeface = semibold
            setPadding(dp(10f), dp(8f), dp(2f), dp(8f))
        }
        header.addView(title, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        header.addView(toggle)
        card.addView(header)

        val body = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        val note = TextView(act).apply {
            text = tr(
                "ใช้ได้ตอนฉาย Android Auto ขึ้นจอรถ · กดค้างปุ่มลูกศรเพื่อทำซ้ำ",
                "Works while Android Auto is on the dash · hold the arrows to repeat",
            )
            setTextColor(color(R.color.text_secondary))
            textSize = 12f
            setPadding(0, dp(2f), 0, dp(10f))
        }
        body.addView(note)

        fun keyView(label: String, size: Float, style: Int, action: ButtonAction, repeat: Boolean): TextView {
            val tv = TextView(act)
            tv.text = label
            tv.gravity = Gravity.CENTER
            tv.textSize = size
            tv.typeface = if (style == 2) black else semibold
            tv.isClickable = true
            tv.maxLines = 1
            tv.ellipsize = android.text.TextUtils.TruncateAt.END
            tv.setPadding(dp(4f), 0, dp(4f), 0)
            tv.contentDescription = label
            val bg = GradientDrawable().apply {
                cornerRadius = dp(18f).toFloat()
                when (style) {
                    0 -> { setColor(Color.TRANSPARENT); setStroke(dp(1.5f), color(R.color.outline)) }   // outlined
                    1 -> setColor(color(R.color.surface_high))                                           // arrows
                    else -> setColor(color(R.color.brand_gold))                                          // OK
                }
            }
            tv.setTextColor(if (style == 2) color(R.color.bg) else color(R.color.text_primary))
            tv.background = RippleDrawable(ColorStateList.valueOf(0x33D1A955), bg, null)
            tv.setOnTouchListener(holdListener(action, repeat))
            return tv
        }

        // v2.4: bigger keys (was 54dp) — easier to hit by feel while riding, still fits portrait.
        fun row(vararg keys: TextView): LinearLayout {
            val r = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL }
            keys.forEachIndexed { i, k ->
                val lp = LinearLayout.LayoutParams(0, dp(84f), 1f)
                lp.setMargins(if (i == 0) 0 else dp(6f), dp(6f), if (i == keys.lastIndex) 0 else dp(6f), dp(6f))
                r.addView(k, lp)
            }
            return r
        }

        body.addView(row(
            keyView("←", 30f, 0, ButtonAction.BACK, false),
            keyView("▲", 28f, 1, ButtonAction.DPAD_UP, true),
            keyView(tr("หน้าหลัก", "Home"), 18f, 0, ButtonAction.HOME, false),
        ))
        body.addView(row(
            keyView("◀", 28f, 1, ButtonAction.DPAD_LEFT, true),
            keyView("OK", 24f, 2, ButtonAction.SELECT, false),
            keyView("▶", 28f, 1, ButtonAction.DPAD_RIGHT, true),
        ))
        // v2.4: the AA "knob scroll" these two slots used to send isn't a map zoom on Google Maps —
        // it only moved list focus, which looked like extra up/down arrows. Swapped for two things
        // that actually do something new: voice Assistant, and one-tap navigate to saved place 1
        // (set from the home screen's destination chips, or Settings → Buttons).
        val nav1Raw = SavedPlaces.name(act, 0).ifBlank { tr("ที่บันทึก 1", "Saved 1") }
        val nav1Label = if (nav1Raw.length > 8) nav1Raw.take(7) + "…" else nav1Raw
        body.addView(row(
            keyView(tr("🎙 เสียง", "🎙 Assistant"), 16f, 0, ButtonAction.ASSISTANT, false),
            keyView("▼", 28f, 1, ButtonAction.DPAD_DOWN, true),
            keyView("📍 $nav1Label", 15f, 0, ButtonAction.NAV_1, false),
        ))
        card.addView(body)

        fun render() {
            body.visibility = if (open) View.VISIBLE else View.GONE
            toggle.text = if (open) tr("ซ่อน", "Hide") else tr("แสดง", "Show")
        }
        render()
        val flip = View.OnClickListener {
            open = !open
            runCatching { prefs.edit().putBoolean(KEY_OPEN, open).apply() }
            render()
        }
        toggle.setOnClickListener(flip)
        title.setOnClickListener(flip)

        host.addView(card, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
    }

    /** Press = send at once; if [repeat], keep sending while held (after a short delay). */
    @SuppressLint("ClickableViewAccessibility")
    private fun holdListener(action: ButtonAction, repeat: Boolean): View.OnTouchListener {
        var ticker: Runnable? = null
        fun stop() { ticker?.let { main.removeCallbacks(it) }; ticker = null }
        return View.OnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    v.isPressed = true
                    v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    MediaButtonBridge.injectAction(action)
                    if (repeat) {
                        stop()
                        val r = object : Runnable {
                            override fun run() {
                                MediaButtonBridge.injectAction(action)
                                main.postDelayed(this, 170)
                            }
                        }
                        ticker = r
                        main.postDelayed(r, 450)
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    stop()
                    v.isPressed = false
                    if (e.actionMasked == MotionEvent.ACTION_UP) v.performClick()
                    true
                }
                else -> true
            }
        }
    }
}
