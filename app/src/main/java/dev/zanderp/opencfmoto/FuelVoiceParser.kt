// SPDX-License-Identifier: AGPL-3.0-or-later
// Part of RideScreen AA (fork of OpenCfMoto). Free software under the GNU AGPL v3 or later.
package dev.zanderp.opencfmoto

/**
 * Turns what the rider said ("ไมล์ 12345 เติม 8 ลิตร ลิตรละ 40 บาท") into the three fuel-log
 * numbers. Pure text → numbers, no Android classes, so it can be checked on its own.
 *
 * Understood: digits or Thai number words ("สี่สิบ", "หนึ่งหมื่นสองพัน"), "จุด" as a decimal point,
 * and these keywords: ลิตร (litres), ลิตรละ / ราคา / บาทต่อลิตร (price per litre), รวม / ทั้งหมด
 * (total paid → divided by litres), ไมล์ / กิโล / กม. (odometer in km). Anything it can't tell
 * is left null so the rider fills that box by hand.
 */
object FuelVoiceParser {

    data class Result(val odoKm: Double?, val liters: Double?, val pricePerL: Double?) {
        val fieldCount: Int get() = listOfNotNull(odoKm, liters, pricePerL).size
    }

    private val DIGIT = mapOf(
        "ศูนย์" to 0, "หนึ่ง" to 1, "เอ็ด" to 1, "สอง" to 2, "ยี่" to 2, "สาม" to 3, "สี่" to 4,
        "ห้า" to 5, "หก" to 6, "เจ็ด" to 7, "แปด" to 8, "เก้า" to 9,
    )
    private val UNIT = mapOf("สิบ" to 10, "ร้อย" to 100, "พัน" to 1000, "หมื่น" to 10000, "แสน" to 100000)

    private const val WORD = "ศูนย์|หนึ่ง|เอ็ด|สอง|ยี่|สาม|สี่|ห้า|หก|เจ็ด|แปด|เก้า|สิบ|ร้อย|พัน|หมื่น|แสน"
    private val wordRun = Regex("(?:$WORD)(?:\\s*(?:$WORD))*")
    private val wordTok = Regex(WORD)

    /** One run of Thai number words → number text ("สี่สิบ" → "40", "หนึ่งสองสาม" → "123"). */
    private fun wordsToNumber(run: String): String {
        val toks = wordTok.findAll(run).map { it.value }.toList()
        if (toks.none { it in UNIT }) return toks.joinToString("") { DIGIT[it].toString() }
        var total = 0L
        var digit = 0
        var hasDigit = false
        for (t in toks) {
            val d = DIGIT[t]
            if (d != null) { digit = d; hasDigit = true; continue }
            val u = UNIT[t] ?: continue
            val mult = if (hasDigit) digit else 1
            total += mult.toLong() * u
            digit = 0; hasDigit = false
        }
        total += digit
        return total.toString()
    }

    private fun normalize(raw: String): String {
        var s = raw.lowercase().trim()
        s = s.map { c -> if (c in '๐'..'๙') ('0' + (c - '๐')) else c }.joinToString("")
        s = s.replace(Regex("(?<=\\d),(?=\\d{3})"), "")                 // 12,345 → 12345
        s = wordRun.replace(s) { " " + wordsToNumber(it.value) + " " }  // สี่สิบ → 40
        s = s.replace(Regex("(\\d)\\s*จุด\\s*(\\d)"), "$1.$2")           // 8 จุด 5 → 8.5
        s = s.replace(Regex("(\\d)\\s+(?=\\d{3}(?!\\d))"), "$1")          // "12 345" said as two chunks → 12345
        return s.replace(Regex("\\s+"), " ").trim()
    }

    private const val NUM = "(\\d+(?:\\.\\d+)?)"

    private fun first(s: String, vararg patterns: String): Double? {
        for (p in patterns) {
            val m = Regex(p).find(s) ?: continue
            m.groupValues[1].toDoubleOrNull()?.let { return it }
        }
        return null
    }

    fun parse(raw: String): Result {
        val s = normalize(raw)

        val liters = first(s, "$NUM\\s*ลิตร(?!ละ)", "ลิตร\\s*(?:ที่)?\\s*$NUM(?!\\s*บาท)", "$NUM\\s*(?:l|ลิตรครับ)\\b")

        var price = first(
            s,
            "ลิตรละ\\s*$NUM",
            "ราคา(?:ต่อลิตร|ลิตรละ)?\\s*$NUM",
            "$NUM\\s*บาท\\s*(?:ต่อ|/|ละ)\\s*ลิตร",
        )
        val total = first(s, "(?:รวม|ทั้งหมด|จ่าย|เป็นเงิน)\\s*(?:เงิน)?\\s*$NUM", "$NUM\\s*บาท\\s*(?:รวม|ทั้งหมด)")
        if (price == null && total != null && liters != null && liters > 0) {
            price = Math.round(total / liters * 100.0) / 100.0
        }
        if (price == null) {
            // A bare "N บาท": up to 100 is a per-litre price, more than that is the total paid.
            val bare = first(s, "$NUM\\s*บาท")
            if (bare != null) {
                price = if (bare <= 100.0) bare
                else if (liters != null && liters > 0) Math.round(bare / liters * 100.0) / 100.0
                else null
            }
        }

        var odo = first(
            s,
            "(?:เลขไมล์|ไมล์|ไมค์|โอโดมิเตอร์|ระยะทาง|ระยะ)\\s*(?:ตอนนี้|อยู่ที่|คือ)?\\s*$NUM",
            "$NUM\\s*(?:กิโลเมตร|กิโล|กม\\.?|km)",
        )
        if (odo == null) {
            // Any big whole number nobody else claimed is the odometer.
            val used = setOf(liters, price, total)
            odo = Regex("(\\d+(?:\\.\\d+)?)").findAll(s).mapNotNull { it.value.toDoubleOrNull() }
                .firstOrNull { it >= 1000.0 && it !in used }
        }
        return Result(odo?.takeIf { it > 0 }, liters?.takeIf { it > 0 }, price?.takeIf { it > 0 })
    }

    /** Best reading among the recognizer's alternatives: the one that fills the most boxes. */
    fun best(candidates: List<String>): Pair<String, Result>? =
        candidates.map { it to parse(it) }.maxByOrNull { it.second.fieldCount }?.takeIf { it.second.fieldCount > 0 }
}
