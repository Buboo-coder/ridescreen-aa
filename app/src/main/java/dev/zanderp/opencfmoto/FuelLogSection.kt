// SPDX-License-Identifier: AGPL-3.0-or-later
// Part of RideScreen AA (fork of OpenCfMoto). Free software under the GNU AGPL v3 or later.
package dev.zanderp.opencfmoto

import android.app.DatePickerDialog
import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.speech.RecognizerIntent
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.abs

/**
 * "Fuel log" block of the fuel page: averages card, "new fill-up" form and history. All data stays
 * on the phone ([FuelLog]). Add [view] to any vertical layout.
 */
class FuelLogSection(private val act: AppCompatActivity) {

    val view = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }

    private val dateFmt = SimpleDateFormat("dd/MM/yyyy", Locale.getDefault())
    private var dateMs = System.currentTimeMillis()

    private lateinit var statAvg: TextView
    private lateinit var statCost: TextView
    private lateinit var statHint: TextView
    private lateinit var dateBtn: MaterialButton
    private lateinit var odoEdit: EditText
    private lateinit var litersEdit: EditText
    private lateinit var priceEdit: EditText
    private lateinit var historyBox: LinearLayout
    private lateinit var chartSection: LinearLayout
    private lateinit var chart: FuelChartView
    private lateinit var tabKml: MaterialButton
    private lateinit var tabPrice: MaterialButton
    private lateinit var tabCost: MaterialButton
    private var series = Series.KML

    private enum class Series { KML, PRICE, COST }

    private lateinit var heardText: TextView
    /** 🎤 Google's speech window: the rider says the numbers, we fill the boxes (never saves by itself). */
    private val speech = act.registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        if (r.resultCode == Activity.RESULT_OK) onSpeech(r.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS).orEmpty())
    }

    private fun tr(th: String, en: String) = if (act.resources.configuration.locales[0].language == "th") th else en

    init {
        build()
        render()
    }

    private fun color(id: Int) = ContextCompat.getColor(act, id)
    private fun dp(v: Int) = (v * act.resources.displayMetrics.density).toInt()

    private fun card(): MaterialCardView = MaterialCardView(act).apply {
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(10) }
        radius = dp(18).toFloat()
        setCardBackgroundColor(color(R.color.surface))
        setContentPadding(dp(16), dp(14), dp(16), dp(14))
    }

    private fun sectionTitle(res: Int) = TextView(act).apply {
        setText(res)
        textSize = 18f
        setTextColor(color(R.color.text_primary))
        typeface = ResourcesCompat.getFont(act, R.font.archivo_black)
        setPadding(0, dp(22), 0, dp(2))
    }

    private fun tab(label: Int, onClick: () -> Unit) =
        MaterialButton(act, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            setText(label)
            isAllCaps = false
            textSize = 13f
            setPadding(dp(4), 0, dp(4), 0)
            setOnClickListener { onClick() }
        }

    private fun smallLabel(res: Int) = TextView(act).apply {
        setText(res)
        textSize = 13f
        setTextColor(color(R.color.text_secondary))
        setPadding(dp(2), 0, 0, dp(4))
    }

    private fun input(hintRes: Int) = EditText(act).apply {
        setHint(hintRes)
        inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
        setSingleLine()
        textSize = 17f
        setTextColor(color(R.color.text_primary))
        setHintTextColor(color(R.color.text_secondary))
        setPadding(dp(12), dp(10), dp(12), dp(10))
        background = GradientDrawable().apply {
            cornerRadius = dp(12).toFloat()
            setColor(color(R.color.bg))
            setStroke(dp(1), (color(R.color.text_secondary) and 0x00FFFFFF) or 0x55000000)
        }
    }

    private fun cell(label: Int, child: View, endGap: Boolean): LinearLayout = LinearLayout(act).apply {
        orientation = LinearLayout.VERTICAL
        addView(smallLabel(label))
        addView(child, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
            if (endGap) marginEnd = dp(10)
        }
    }

    private fun statColumn(label: Int, value: TextView): LinearLayout = LinearLayout(act).apply {
        orientation = LinearLayout.VERTICAL
        addView(TextView(act).apply {
            setText(label)
            textSize = 12f
            setTextColor(color(R.color.text_secondary))
            setPadding(dp(10), dp(3), dp(10), dp(3))
            background = GradientDrawable().apply {
                cornerRadius = dp(14).toFloat()
                setStroke(dp(1), (color(R.color.text_secondary) and 0x00FFFFFF) or 0x66000000)
            }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        addView(value, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })
        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
    }

    private fun statValue() = TextView(act).apply {
        textSize = 22f
        setTextColor(color(R.color.brand_gold))
        typeface = ResourcesCompat.getFont(act, R.font.archivo_black)
        text = "—"
    }

    private fun build() {
        view.addView(sectionTitle(R.string.fuel_log_title))

        // Averages card.
        statAvg = statValue()
        statCost = statValue()
        statHint = TextView(act).apply {
            textSize = 14f
            setTextColor(color(R.color.text_secondary))
            setPadding(0, dp(10), 0, 0)
        }
        val statsCard = card()
        val statsCol = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        statsCol.addView(LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(statColumn(R.string.fuel_log_avg, statAvg))
            addView(statColumn(R.string.fuel_log_cost_km, statCost))
        })
        statsCol.addView(statHint)
        statsCard.addView(statsCol)
        view.addView(statsCard)

        // Chart of the fill-ups (shown from the 3rd fill-up on).
        chartSection = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE }
        chartSection.addView(sectionTitle(R.string.fuel_log_chart))
        val chartCard = card()
        val chartCol = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        val tabs = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL }
        tabKml = tab(R.string.fuel_log_kml) { series = Series.KML; render() }
        tabPrice = tab(R.string.fuel_log_tab_price) { series = Series.PRICE; render() }
        tabCost = tab(R.string.fuel_log_tab_cost) { series = Series.COST; render() }
        tabs.addView(tabKml, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(6) })
        tabs.addView(tabPrice, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(6) })
        tabs.addView(tabCost, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        chartCol.addView(tabs)
        chart = FuelChartView(act).apply {
            lineColor = color(R.color.brand_gold)
            textColor = color(R.color.text_secondary)
            gridColor = (color(R.color.text_secondary) and 0x00FFFFFF) or 0x33000000
        }
        chartCol.addView(chart, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(10) })
        chartCard.addView(chartCol)
        chartSection.addView(chartCard)
        view.addView(chartSection)

        // New fill-up form.
        view.addView(sectionTitle(R.string.fuel_log_new))
        dateBtn = MaterialButton(act, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            isAllCaps = false
            textSize = 15f
            setOnClickListener { pickDate() }
        }
        odoEdit = input(R.string.fuel_log_odo_hint)
        litersEdit = input(R.string.fuel_log_liters_hint)
        priceEdit = input(R.string.fuel_log_price_hint)
        updateDateButton()
        val form = card()
        val formCol = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        formCol.addView(MaterialButton(act).apply {
            text = tr("🎤 พูดเพื่อกรอก", "🎤 Speak to fill in")
            isAllCaps = false
            textSize = 20f
            minHeight = dp(68)
            cornerRadius = dp(18)
            setOnClickListener { startVoice() }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        formCol.addView(TextView(act).apply {
            text = tr("พูดเช่น: ไมล์ 12345 เติม 8 ลิตร ลิตรละ 40 บาท (ไมล์เป็นกิโลเมตร) แล้วตรวจช่องก่อนกดบันทึก",
                "Say e.g.: odometer 12345, 8 litres, 40 baht per litre (km), then check the boxes before saving")
            textSize = 13f
            setTextColor(color(R.color.text_secondary))
            setPadding(0, dp(6), 0, dp(2))
        })
        heardText = TextView(act).apply {
            textSize = 14f
            setTextColor(color(R.color.text_primary))
            setPadding(0, dp(2), 0, dp(10))
            visibility = View.GONE
        }
        formCol.addView(heardText)
        formCol.addView(LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(cell(R.string.fuel_log_date, dateBtn, true))
            addView(cell(R.string.fuel_log_odo, odoEdit, false))
        })
        formCol.addView(LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(cell(R.string.fuel_log_liters, litersEdit, true))
            addView(cell(R.string.fuel_log_price, priceEdit, false))
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(10) })
        formCol.addView(TextView(act).apply {
            setText(R.string.fuel_log_tip)
            textSize = 14f
            setTextColor(color(R.color.text_secondary))
            setPadding(0, dp(12), 0, dp(8))
        })
        formCol.addView(MaterialButton(act).apply {
            setText(R.string.fuel_log_save)
            isAllCaps = false
            textSize = 20f
            minHeight = dp(68)
            cornerRadius = dp(18)
            setOnClickListener { save() }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        form.addView(formCol)
        view.addView(form)

        // History.
        view.addView(sectionTitle(R.string.fuel_log_history))
        historyBox = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        view.addView(historyBox)
    }

    private fun startVoice() {
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "th-TH")
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "th-TH")
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
            putExtra(RecognizerIntent.EXTRA_PROMPT, tr("ไมล์ เติมกี่ลิตร ราคาลิตรละเท่าไร", "Odometer, litres, price per litre"))
        }
        try {
            speech.launch(i)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(act, tr("เครื่องนี้ไม่มีระบบฟังเสียง (ต้องมีแอป Google)", "No speech recognition on this phone (needs the Google app)"), Toast.LENGTH_LONG).show()
        }
    }

    private fun fmtNum(d: Double) = if (d == Math.floor(d)) String.format(Locale.US, "%.0f", d) else java.math.BigDecimal(d.toString()).stripTrailingZeros().toPlainString()

    private fun onSpeech(heard: List<String>) {
        heardText.visibility = View.VISIBLE
        val best = FuelVoiceParser.best(heard)
        if (best == null) {
            heardText.text = tr("ได้ยินว่า: “${heard.firstOrNull().orEmpty()}” แต่จับตัวเลขไม่ได้ ลองพูดใหม่ เช่น ไมล์ 12345 เติม 8 ลิตร ลิตรละ 40 บาท",
                "Heard: “${heard.firstOrNull().orEmpty()}” but found no numbers. Try again, e.g. odometer 12345, 8 litres, 40 baht per litre")
            return
        }
        val (text, r) = best
        r.odoKm?.let { odoEdit.setText(fmtNum(it)) }
        r.liters?.let { litersEdit.setText(fmtNum(it)) }
        r.pricePerL?.let { priceEdit.setText(fmtNum(it)) }
        val missing = listOfNotNull(
            if (r.odoKm == null) tr("ไมล์", "odometer") else null,
            if (r.liters == null) tr("ลิตร", "litres") else null,
            if (r.pricePerL == null) tr("ราคา", "price") else null,
        )
        heardText.text = tr("ได้ยินว่า: “$text”\nเติมให้แล้ว ตรวจแล้วกดบันทึก", "Heard: “$text”\nFilled in. Check, then tap Save.") +
            (if (missing.isNotEmpty()) tr("\nยังขาด: ", "\nStill missing: ") + missing.joinToString(", ") else "")
    }

    private fun updateDateButton() {
        dateBtn.text = dateFmt.format(Date(dateMs))
    }

    private fun pickDate() {
        val c = Calendar.getInstance().apply { timeInMillis = dateMs }
        val dlg = DatePickerDialog(act, { _, y, m, d ->
            val picked = Calendar.getInstance().apply { set(y, m, d, 12, 0, 0) }
            dateMs = picked.timeInMillis
            updateDateButton()
        }, c.get(Calendar.YEAR), c.get(Calendar.MONTH), c.get(Calendar.DAY_OF_MONTH))
        dlg.datePicker.maxDate = System.currentTimeMillis()
        dlg.show()
    }

    private fun num(e: EditText): Double? = e.text.toString().trim().replace(',', '.').toDoubleOrNull()

    private fun save() {
        val odo = num(odoEdit)
        val liters = num(litersEdit)
        val price = num(priceEdit)
        if (odo == null || liters == null || price == null || odo <= 0 || liters <= 0 || price <= 0) {
            Toast.makeText(act, R.string.fuel_log_invalid, Toast.LENGTH_SHORT).show()
            return
        }
        if (FuelLog.all(act).any { abs(it.odoKm - odo) < 0.05 }) {
            Toast.makeText(act, R.string.fuel_log_odo_used, Toast.LENGTH_LONG).show()
            return
        }
        FuelLog.add(act, FuelLog.Entry(System.currentTimeMillis(), dateMs, odo, liters, price))
        odoEdit.text.clear(); litersEdit.text.clear(); priceEdit.text.clear()
        dateMs = System.currentTimeMillis()
        updateDateButton()
        try {
            (act.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(view.windowToken, 0)
        } catch (_: Exception) {}
        odoEdit.clearFocus(); litersEdit.clearFocus(); priceEdit.clearFocus()
        Toast.makeText(act, R.string.fuel_log_saved, Toast.LENGTH_SHORT).show()
        render()
    }

    private fun render() {
        val sorted = FuelLog.all(act)
        val st = FuelLog.stats(sorted)
        val loc = Locale.getDefault()
        if (st == null) {
            statAvg.text = "—"
            statCost.text = "—"
            statHint.setText(R.string.fuel_log_need_more)
            statHint.visibility = View.VISIBLE
        } else {
            statAvg.text = String.format(loc, "%.1f %s", st.kmPerL, act.getString(R.string.fuel_log_kml))
            statCost.text = String.format(loc, "%.2f %s", st.costPerKm, act.getString(R.string.fuel_log_cost_unit))
            if (sorted.size < 3) {
                statHint.setText(R.string.fuel_log_need_chart)
                statHint.visibility = View.VISIBLE
            } else {
                statHint.visibility = View.GONE
            }
        }
        renderChart(sorted)
        // Hint = last odometer so the rider sees where the next number should start.
        odoEdit.hint = sorted.lastOrNull()?.let { String.format(loc, "%,.0f", it.odoKm) } ?: act.getString(R.string.fuel_log_odo_hint)

        historyBox.removeAllViews()
        if (sorted.isEmpty()) {
            historyBox.addView(card().apply {
                addView(TextView(act).apply {
                    setText(R.string.fuel_log_empty)
                    textSize = 15f
                    setTextColor(color(R.color.text_secondary))
                })
            })
            return
        }
        for (i in sorted.indices.reversed()) historyBox.addView(historyRow(sorted, i))
    }

    private fun renderChart(sorted: List<FuelLog.Entry>) {
        if (sorted.size < 3) { chartSection.visibility = View.GONE; return }
        chartSection.visibility = View.VISIBLE
        val short = SimpleDateFormat("dd/MM", Locale.getDefault())
        val pts: List<FuelChartView.Point>
        val unit: String
        val decimals: Int
        when (series) {
            Series.KML -> {
                pts = sorted.indices.mapNotNull { i -> FuelLog.kmPerLAt(sorted, i)?.let { FuelChartView.Point(short.format(Date(sorted[i].dateMs)), it) } }
                unit = act.getString(R.string.fuel_log_kml); decimals = 1
            }
            Series.PRICE -> {
                pts = sorted.map { FuelChartView.Point(short.format(Date(it.dateMs)), it.pricePerL) }
                unit = act.getString(R.string.fuel_log_price_unit); decimals = 2
            }
            Series.COST -> {
                pts = sorted.map { FuelChartView.Point(short.format(Date(it.dateMs)), it.total) }
                unit = act.getString(R.string.fuel_log_cur); decimals = 0
            }
        }
        chart.setData(pts.takeLast(12), unit, decimals)
        tabKml.alpha = if (series == Series.KML) 1f else 0.55f
        tabPrice.alpha = if (series == Series.PRICE) 1f else 0.55f
        tabCost.alpha = if (series == Series.COST) 1f else 0.55f
    }

    private fun historyRow(sorted: List<FuelLog.Entry>, i: Int): View {
        val e = sorted[i]
        val loc = Locale.getDefault()
        val row = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val col = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
        col.addView(TextView(act).apply {
            text = act.getString(R.string.fuel_log_row_date_odo, dateFmt.format(Date(e.dateMs)), String.format(loc, "%,.0f", e.odoKm))
            textSize = 16f
            setTextColor(color(R.color.text_primary))
            typeface = Typeface.DEFAULT_BOLD
        })
        col.addView(TextView(act).apply {
            text = act.getString(R.string.fuel_log_row_detail, e.liters, e.pricePerL, e.total)
            textSize = 13f
            setTextColor(color(R.color.text_secondary))
        })
        row.addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val right = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.END }
        FuelLog.kmPerLAt(sorted, i)?.let { eff ->
            right.addView(TextView(act).apply {
                text = act.getString(R.string.fuel_log_row_eff, eff)
                textSize = 14f
                gravity = Gravity.END
                setTextColor(color(R.color.brand_gold))
            })
        }
        right.addView(TextView(act).apply {
            setText(R.string.fuel_log_delete)
            textSize = 13f
            gravity = Gravity.END
            setTextColor(color(R.color.text_secondary))
            setPadding(dp(8), dp(8), 0, dp(2))
            setOnClickListener { confirmDelete(e) }
        })
        row.addView(right)
        return card().apply { addView(row) }
    }

    private fun confirmDelete(e: FuelLog.Entry) {
        MaterialAlertDialogBuilder(act)
            .setTitle(R.string.fuel_log_delete_q)
            .setMessage(act.getString(R.string.fuel_log_row_date_odo, dateFmt.format(Date(e.dateMs)), String.format(Locale.getDefault(), "%,.0f", e.odoKm)))
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.fuel_log_delete) { _, _ ->
                FuelLog.remove(act, e.id)
                render()
            }
            .show()
    }
}
