// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Mine contributors
// Part of Mine. See LICENSE in the repository root.

package com.anchor.core.voice.woof

import java.text.Normalizer as JNormalizer

/**
 * Turns written text into words Woof can say. Woof reads letters, not symbols: "₹2,500 at
 * 5:30 PM on 14/03" must arrive as "two thousand five hundred rupees at five thirty PM on the
 * fourteenth of March".
 *
 * This is Mine's own rule set, written to the same spoken conventions as Woof's reference
 * normalizer (British-style "and" in numbers, years in pairs with "oh", phone numbers digit by
 * digit with "zero" and comma pauses, "five thirty PM", day-first dates). It adds Indian money and
 * grouping (rupees, paise, lakh, crore), since that is where Mine is used. Passes run in a fixed
 * order, most specific first; whatever is left that Woof's vocabulary can't say is removed.
 */
object WoofNormalizer {

    fun normalize(input: String, respeller: WoofRespeller = WoofRespeller.EMPTY, vocab: String? = null): String {
        var s = chars(input)
        s = webAndEmail(s)
        s = money(s)
        s = percent(s)
        s = codes(s)
        s = phones(s)
        s = dates(s)
        s = times(s)
        s = decades(s)
        s = years(s)
        s = ordinals(s)
        s = units(s)
        s = fractions(s)
        s = ranges(s)
        s = roman(s)
        s = abbreviations(s)
        s = symbols(s)
        s = alnum(s)
        s = numbers(s)
        s = respeller.apply(s)
        s = finish(s, vocab)
        if (input.firstOrNull()?.isUpperCase() == true) s = s.replaceFirstChar { it.uppercase() }
        return s
    }

    /** An abbreviation's dot that also ended the sentence: keep a full stop after the expansion. */
    private fun stop(text: String, m: MatchResult): String {
        if (!m.value.endsWith(".")) return ""
        val rest = text.substring(m.range.last + 1)
        return if (rest.isEmpty() || Regex("""^\s+[A-Z"(]""").containsMatchIn(rest) || Regex("""^["')\]]""").containsMatchIn(rest)) "." else ""
    }

    // ------------------------------------------------------------------------------- characters

    private fun chars(t: String): String = t
        .replace(' ', ' ').replace(' ', ' ').replace(' ', ' ')
        .replace('‘', '\'').replace('’', '\'').replace('‚', '\'').replace('′', '\'')
        .replace('“', '"').replace('”', '"').replace('„', '"').replace('″', '"')
        .replace('−', '-').replace('‐', '-').replace('‑', '-')
        .replace(Regex("""\s+–\s+"""), " — ").replace('–', '-')
        .replace("...", "…")
        .replace(Regex("""\s+"""), " ")

    // ------------------------------------------------------------------------------- web

    private val EMAIL = Regex("""\b([A-Za-z0-9._%+-]+)@([A-Za-z0-9-]+(?:\.[A-Za-z0-9-]+)+)\b""")
    private val URL = Regex("""\b(?:(https?)://)?((?:www\.)?[A-Za-z0-9-]+(?:\.[A-Za-z0-9-]+)*\.(?:com|org|net|io|ai|in|co|dev|app|edu|gov|uk|me|info|xyz|tech)\b(?:/[^\s]*)?)""")

    private fun webAndEmail(t: String): String {
        var s = EMAIL.replace(t) { m -> spellWeb(m.groupValues[1]) + " at " + spellWeb(m.groupValues[2]) }
        s = URL.replace(s) { m ->
            val body = m.groupValues[2].trimEnd('.', ',', ')')
            val tail = m.groupValues[2].substring(body.length)
            spellWeb(body) + tail
        }
        return s
    }

    private fun spellWeb(part: String): String {
        val out = StringBuilder()
        var i = 0
        while (i < part.length) {
            val c = part[i]
            when {
                c == '.' -> out.append(" dot ")
                c == '/' -> out.append(" slash ")
                c == '-' -> out.append(" dash ")
                c == '_' -> out.append(" underscore ")
                c == ':' -> out.append(" colon ")
                c == '?' -> out.append(" question mark ")
                c == '=' -> out.append(" equals ")
                c == '&' -> out.append(" and ")
                c == '+' -> out.append(" plus ")
                c == '%' -> out.append(" percent ")
                c == '#' -> out.append(" hash ")
                c.isDigit() -> {
                    val j = (i until part.length).firstOrNull { !part[it].isDigit() } ?: part.length
                    val digits = part.substring(i, j)
                    out.append(' ').append(if (digits.length <= 2) cardinal(digits.toLong()) else digitByDigit(digits)).append(' ')
                    i = j; continue
                }
                else -> out.append(c)
            }
            i++
        }
        return out.toString().replace(Regex("""\bwww\b""", RegexOption.IGNORE_CASE), "w w w").replace(Regex("""\s+"""), " ").trim()
    }

    // ------------------------------------------------------------------------------- money

    private val SCALE = """(?:\s?(k|K|thousand|m|M|mn|million|b|bn|B|billion|tn|trillion|lakh|lakhs|lac|crore|crores|cr|Cr))?\b"""
    private val NUM = """(\d{1,3}(?:,\d{2,3})+|\d+)(?:\.(\d+))?"""
    private val MONEY_PREFIX = Regex("""(₹|Rs\.?\s?|INR\s?|\$|US\$|USD\s?|€|EUR\s?|£|GBP\s?|¥|JPY\s?)\s?$NUM$SCALE""")
    private val MONEY_SUFFIX = Regex("""\b$NUM\s?(rupees|rs|INR|USD|EUR|GBP|dollars|euros|pounds)\b""", RegexOption.IGNORE_CASE)

    private data class Currency(val one: String, val many: String, val subOne: String?, val subMany: String?)

    private fun currency(sym: String): Currency = when (sym.trim().trimEnd('.').uppercase()) {
        "₹", "RS", "INR", "RUPEES" -> Currency("rupee", "rupees", "paisa", "paise")
        "$", "US$", "USD", "DOLLARS" -> Currency("dollar", "dollars", "cent", "cents")
        "€", "EUR", "EUROS" -> Currency("euro", "euros", "cent", "cents")
        "£", "GBP", "POUNDS" -> Currency("pound", "pounds", "penny", "pence")
        else -> Currency("yen", "yen", null, null)
    }

    private fun scaleWord(s: String?): String? = when (s?.lowercase()) {
        null, "" -> null
        "k", "thousand" -> "thousand"
        "m", "mn", "million" -> "million"
        "b", "bn", "billion" -> "billion"
        "tn", "trillion" -> "trillion"
        "lakh", "lakhs", "lac" -> "lakh"
        "crore", "crores", "cr" -> "crore"
        else -> null
    }

    private fun money(t: String): String {
        var s = MONEY_PREFIX.replace(t) { m ->
            spokenMoney(currency(m.groupValues[1]), m.groupValues[2], m.groupValues[3], scaleWord(m.groupValues[4]), indian = m.groupValues[1].let { it.startsWith("₹") || it.startsWith("Rs") || it.startsWith("INR") })
        }
        s = MONEY_SUFFIX.replace(s) { m ->
            val cur = currency(m.groupValues[3])
            spokenMoney(cur, m.groupValues[1], m.groupValues[2], null, indian = cur.one == "rupee")
        }
        return s
    }

    private fun spokenMoney(c: Currency, whole: String, frac: String, scale: String?, indian: Boolean): String {
        val n = whole.replace(",", "").toLongOrNull() ?: return whole
        val useIndian = indian || isIndianGrouping(whole)
        if (scale != null) {
            val num = if (frac.isNotEmpty()) cardinal(n) + " point " + digitByDigit(frac) else cardinal(n)
            return "$num $scale ${c.many}"
        }
        val words = if (useIndian) indianCardinal(n) else cardinal(n)
        val unit = if (n == 1L && frac.isEmpty()) c.one else c.many
        if (frac.isEmpty() || frac.trimEnd('0').isEmpty()) return "$words $unit"
        if (c.subMany == null || frac.length != 2) return "$words point ${digitByDigit(frac)} ${c.many}"
        val sub = frac.toInt()
        // "seven pounds fifty", "twelve dollars and fifty cents"
        if (c.one == "pound") return "$words ${if (n == 1L) "pound" else "pounds"} ${cardinal(sub.toLong())}"
        return "$words $unit and ${cardinal(sub.toLong())} ${if (sub == 1) c.subOne else c.subMany}"
    }

    private fun isIndianGrouping(s: String) = Regex("""^\d{1,2}(,\d{2})+,\d{3}$""").matches(s)

    // ------------------------------------------------------------------------------- percent

    private fun percent(t: String): String = t
        .replace(Regex("""(-?\d+(?:\.\d+)?)\s?%""")) { m -> number(m.groupValues[1]) + " percent" }
        .replace(Regex("""(\d+(?:\.\d+)?)\s?‰""")) { m -> number(m.groupValues[1]) + " per mille" }

    // ------------------------------------------------------------------------------- codes & phones

    private val CODE_CONTEXT = Regex("""\b(OTP|PIN|pin|code|Code|passcode|ending in|ends in|ending with|reference|ref|Ref|PNR|order|Order|account|a/c|A/C)(\s*(?:no\.?|number|is|:|#)?\s*)([A-Z0-9][A-Z0-9 -]{2,}[A-Z0-9]|\d{3,})\b""")

    private fun codes(t: String): String = CODE_CONTEXT.replace(t) { m ->
        val code = m.groupValues[3]
        m.groupValues[1] + m.groupValues[2] + spellCode(code)
    }

    private fun spellCode(code: String): String = code.split(Regex("""[ -]+""")).filter { it.isNotEmpty() }.joinToString(", ") { part ->
        part.map { ch -> if (ch.isDigit()) DIGITS[ch - '0'] else ch.uppercaseChar().toString() }.joinToString(" ")
    }

    private val PHONE = Regex("""(?<![\w.])(\+\d{1,3}[\s-]?)?(\(?\d{2,5}\)?[\s.-]?\d{2,5}(?:[\s.-]?\d{2,5}){0,3})(?![\w.]*\d)""")
    private val CALL_CONTEXT = Regex("""\b(call|dial|text|ring|phone|whatsapp|WhatsApp|Call|Dial|Text|Ring|Phone)(\s+(?:me\s+|us\s+)?(?:on|at)?\s*)(\d{3,6})\b""")

    private fun phones(t: String): String {
        var s = PHONE.replace(t) { m ->
            val whole = m.value
            val digits = whole.count { it.isDigit() }
            val grouped = Regex("""[\s.()-]""").containsMatchIn(m.groupValues[2]) || m.groupValues[1].isNotEmpty()
            // 7+ digits that look like a phone number (grouped, or 10+ digits, or with +country).
            if (digits < 7 || (!grouped && digits < 10) || looksLikeDate(whole)) return@replace whole
            val lead = if (m.groupValues[1].isNotEmpty()) "plus " + digitByDigit(m.groupValues[1].filter { it.isDigit() }) + ", " else ""
            val groups = m.groupValues[2].split(Regex("""[\s.()-]+""")).filter { it.isNotEmpty() }
            lead + groups.joinToString(", ") { digitByDigit(it) }
        }
        s = CALL_CONTEXT.replace(s) { m -> m.groupValues[1] + m.groupValues[2] + digitByDigit(m.groupValues[3]) }
        return s
    }

    private fun looksLikeDate(s: String) = Regex("""^\d{1,4}[./-]\d{1,2}[./-]\d{1,4}$""").matches(s.trim())

    // ------------------------------------------------------------------------------- dates

    private val MONTHS = listOf("January", "February", "March", "April", "May", "June", "July", "August", "September", "October", "November", "December")
    private val MONTH_ABBR = mapOf(
        "jan" to 1, "feb" to 2, "mar" to 3, "apr" to 4, "may" to 5, "jun" to 6, "jul" to 7, "aug" to 8,
        "sep" to 9, "sept" to 9, "oct" to 10, "nov" to 11, "dec" to 12,
    )
    private val DAYS = mapOf("mon" to "Monday", "tue" to "Tuesday", "tues" to "Tuesday", "wed" to "Wednesday", "thu" to "Thursday",
        "thur" to "Thursday", "thurs" to "Thursday", "fri" to "Friday", "sat" to "Saturday", "sun" to "Sunday")
    private val MONTH_NAME = """(January|February|March|April|May|June|July|August|September|October|November|December|(?:Jan|Feb|Mar|Apr|Jun|Jul|Aug|Sept|Sep|Oct|Nov|Dec)\.?)"""

    private fun monthOf(s: String): Int? = MONTHS.indexOfFirst { it.equals(s, true) }.takeIf { it >= 0 }?.plus(1) ?: MONTH_ABBR[s.lowercase().trimEnd('.')]

    private fun dates(t: String): String {
        var s = t
        // ISO 2026-10-21
        s = Regex("""\b(\d{4})-(\d{1,2})-(\d{1,2})\b""").replace(s) { m ->
            val (y, mo, d) = m.destructured
            val month = mo.toInt(); val day = d.toInt()
            if (month in 1..12 && day in 1..31) "${MONTHS[month - 1]} ${ordinal(day.toLong())}, ${year(y.toInt())}" else m.value
        }
        // 14/03/2027, 14.03.2027, 14-03-2027 (day first unless impossible)
        s = Regex("""\b(\d{1,2})([/.-])(\d{1,2})\2(\d{2}|\d{4})\b""").replace(s) { m ->
            val a = m.groupValues[1].toInt(); val b = m.groupValues[3].toInt()
            val yRaw = m.groupValues[4]
            val y = if (yRaw.length == 2) 2000 + yRaw.toInt() else yRaw.toInt()
            val (day, month) = when {
                b in 1..12 && a in 1..31 -> a to b
                a in 1..12 && b in 1..31 -> b to a
                else -> return@replace m.value
            }
            "the ${ordinal(day.toLong())} of ${MONTHS[month - 1]} ${year(y)}"
        }
        // 3/2027 → March 2027
        s = Regex("""\b(\d{1,2})/(\d{4})\b""").replace(s) { m ->
            val mo = m.groupValues[1].toInt()
            if (mo in 1..12) "${MONTHS[mo - 1]} ${year(m.groupValues[2].toInt())}" else m.value
        }
        // 14/03 (only with a month that's possible; day first)
        s = Regex("""(?<![\d/])(\d{1,2})/(\d{1,2})(?![\d/])""").replace(s) { m ->
            val a = m.groupValues[1].toInt(); val b = m.groupValues[2].toInt()
            // 1/2, 3/4, 5/8 are fractions, not dates.
            if (a < b && b in DENOMS) return@replace m.value
            if (b in 1..12 && a in 1..31 && a > 0) "the ${ordinal(a.toLong())} of ${MONTHS[b - 1]}" else m.value
        }
        // 3-17 November → the third to the seventeenth of November
        s = Regex("""\b(\d{1,2})(?:st|nd|rd|th)?\s?[-—]\s?(\d{1,2})(?:st|nd|rd|th)?\s+$MONTH_NAME""").replace(s) { m ->
            val mo = monthOf(m.groupValues[3]) ?: return@replace m.value
            "the ${ordinal(m.groupValues[1].toLong())} to the ${ordinal(m.groupValues[2].toLong())} of ${MONTHS[mo - 1]}"
        }
        // 14 March (2027) / 14th of March
        s = Regex("""\b(\d{1,2})(?:st|nd|rd|th)?\s+(?:of\s+)?$MONTH_NAME(?:,?\s+(\d{4}))?\b""").replace(s) { m ->
            val mo = monthOf(m.groupValues[2]) ?: return@replace m.value
            val d = m.groupValues[1].toInt()
            if (d !in 1..31) return@replace m.value
            "the ${ordinal(d.toLong())} of ${MONTHS[mo - 1]}" + (m.groupValues[3].takeIf { it.isNotEmpty() }?.let { " " + year(it.toInt()) } ?: "")
        }
        // March 14(th)(, 2027)
        s = Regex("""\b$MONTH_NAME\s+(\d{1,2})(?:st|nd|rd|th)?\b(?:,?\s+(\d{4})\b)?""").replace(s) { m ->
            val mo = monthOf(m.groupValues[1]) ?: return@replace m.value
            val d = m.groupValues[2].toInt()
            if (d !in 1..31) return@replace m.value
            "${MONTHS[mo - 1]} ${ordinal(d.toLong())}" + (m.groupValues[3].takeIf { it.isNotEmpty() }?.let { ", " + year(it.toInt()) } ?: "")
        }
        // Month Year
        s = Regex("""\b$MONTH_NAME\s+(\d{4})\b""").replace(s) { m ->
            val mo = monthOf(m.groupValues[1]) ?: return@replace m.value
            "${MONTHS[mo - 1]} ${year(m.groupValues[2].toInt())}"
        }
        // Abbreviated months and weekdays on their own
        s = Regex("""\b(Jan|Feb|Mar|Apr|Jun|Jul|Aug|Sep|Sept|Oct|Nov|Dec)\.(?=\s)""").replace(s) { m -> MONTHS[monthOf(m.groupValues[1])!! - 1] }
        s = Regex("""\b(Mon|Tue|Tues|Wed|Thu|Thur|Thurs|Fri|Sat|Sun)\b\.?(?=[\s,])""").replace(s) { m -> DAYS[m.groupValues[1].lowercase()] ?: m.value }
        return s
    }

    // ------------------------------------------------------------------------------- times

    private val AMPM = """\s?([AaPp])\.?\s?[Mm]\.?(?![A-Za-z])"""

    private fun times(t: String): String {
        var s = t
        s = Regex("""\b(\d{1,2}):(\d{2})(?::(\d{2}))?(?:$AMPM)?""").replace(s) { m ->
            val h = m.groupValues[1].toInt(); val mi = m.groupValues[2].toInt()
            if (h > 24 || mi > 59) return@replace m.value
            val sec = m.groupValues[3]
            val ap = m.groupValues[4].takeIf { it.isNotEmpty() }?.let { if (it.equals("a", true)) "AM" else "PM" }
            if (sec.isNotEmpty()) return@replace "${cardinal(h.toLong())} hours ${cardinal(mi.toLong())} minutes ${cardinal(sec.toLong())} seconds"
            spokenTime(h, mi, ap) + stop(s, m)
        }
        s = Regex("""\b(\d{1,2})$AMPM""").replace(s) { m ->
            val h = m.groupValues[1].toInt()
            if (h !in 1..12) return@replace m.value
            cardinal(h.toLong()) + " " + (if (m.groupValues[2].equals("a", true)) "AM" else "PM") + stop(s, m)
        }
        s = Regex("""\b12\s?noon\b""", RegexOption.IGNORE_CASE).replace(s, "noon")
        return s
    }

    private fun spokenTime(h: Int, m: Int, ap: String?): String {
        if (ap == null && h == 12 && m == 0) return "twelve o'clock"
        if (ap == null && h == 0 && m == 0) return "midnight"
        val hour = cardinal(h.toLong())
        val tail = when {
            m == 0 && ap == null && h >= 13 -> " hundred"
            m == 0 && ap == null -> " o'clock"
            m == 0 -> ""
            m < 10 -> " oh " + cardinal(m.toLong())
            else -> " " + cardinal(m.toLong())
        }
        return hour + tail + (ap?.let { " $it" } ?: "")
    }

    // ------------------------------------------------------------------------------- years

    private fun decades(t: String): String = t
        .replace(Regex("""\b(1[0-9]|20)([0-9])0'?s\b""")) { m ->
            val y = (m.groupValues[1] + m.groupValues[2] + "0").toInt()
            plural(year(y))
        }
        .replace(Regex("""(?<!\w)'([0-9])0s\b""")) { m -> plural(cardinal(m.groupValues[1].toLong() * 10)) }

    private fun plural(words: String): String {
        val last = words.substringAfterLast(' ')
        val head = words.dropLast(last.length)
        val p = when {
            last.endsWith("y") -> last.dropLast(1) + "ies"
            last == "hundred" -> "hundreds"
            else -> last + "s"
        }
        return head + p
    }

    private val YEAR_CONTEXT = Regex("""\b(in|since|by|from|until|till|of|year|before|after|circa|c\.|around|during|class of|born in)\s+(1[1-9]\d{2}|20\d{2})\b(?![.,]\d|\s?%)""", RegexOption.IGNORE_CASE)

    private fun years(t: String): String {
        var s = YEAR_CONTEXT.replace(t) { m -> m.groupValues[1] + " " + year(m.groupValues[2].toInt()) }
        s = Regex("""(?<![\w'])'(\d{2})\b""").replace(s) { m ->
            val n = m.groupValues[1].toInt()
            if (n < 10) "oh " + cardinal(n.toLong()) else cardinal(n.toLong())
        }
        s = Regex("""\b(1[1-9]\d{2}|20\d{2})\s?(AD|BC|CE|BCE)\b""").replace(s) { m -> year(m.groupValues[1].toInt()) + " " + m.groupValues[2].toCharArray().joinToString(" ") }
        return s
    }

    fun year(y: Int): String = when {
        y in 2000..2009 -> "two thousand" + if (y > 2000) " " + ONES[y - 2000] else ""
        y % 100 == 0 && y in 1100..1999 -> cardinal((y / 100).toLong()) + " hundred"
        y in 1000..2099 -> {
            val hi = y / 100; val lo = y % 100
            cardinal(hi.toLong()) + " " + if (lo < 10) "oh " + cardinal(lo.toLong()) else cardinal(lo.toLong())
        }
        else -> cardinal(y.toLong())
    }

    // ------------------------------------------------------------------------------- ordinals

    private fun ordinals(t: String): String = Regex("""\b(\d+)(st|nd|rd|th)\b""", RegexOption.IGNORE_CASE).replace(t) { m ->
        m.groupValues[1].toLongOrNull()?.let { ordinal(it) } ?: m.value
    }

    // ------------------------------------------------------------------------------- units

    private val UNITS: List<Triple<String, String, String>> = listOf(
        Triple("km/h", "kilometre per hour", "kilometres per hour"), Triple("kmph", "kilometre per hour", "kilometres per hour"),
        Triple("mph", "mile per hour", "miles per hour"), Triple("m/s", "metre per second", "metres per second"),
        Triple("km²", "square kilometre", "square kilometres"), Triple("m²", "square metre", "square metres"), Triple("sq ft", "square foot", "square feet"),
        Triple("m³", "cubic metre", "cubic metres"),
        Triple("°C", "degree Celsius", "degrees Celsius"), Triple("°F", "degree Fahrenheit", "degrees Fahrenheit"), Triple("°", "degree", "degrees"),
        Triple("km", "kilometre", "kilometres"), Triple("cm", "centimetre", "centimetres"), Triple("mm", "millimetre", "millimetres"),
        Triple("kg", "kilogram", "kilograms"), Triple("mg", "milligram", "milligrams"), Triple("g", "gram", "grams"),
        Triple("lbs", "pound", "pounds"), Triple("lb", "pound", "pounds"), Triple("oz", "ounce", "ounces"),
        Triple("ml", "millilitre", "millilitres"), Triple("mL", "millilitre", "millilitres"), Triple("L", "litre", "litres"), Triple("l", "litre", "litres"),
        Triple("ft", "foot", "feet"), Triple("in", "inch", "inches"), Triple("mi", "mile", "miles"), Triple("m", "metre", "metres"),
        Triple("TB", "terabyte", "terabytes"), Triple("GB", "gigabyte", "gigabytes"), Triple("MB", "megabyte", "megabytes"), Triple("KB", "kilobyte", "kilobytes"), Triple("kB", "kilobyte", "kilobytes"),
        Triple("GHz", "gigahertz", "gigahertz"), Triple("MHz", "megahertz", "megahertz"), Triple("Hz", "hertz", "hertz"),
        Triple("kWh", "kilowatt hour", "kilowatt hours"), Triple("kW", "kilowatt", "kilowatts"), Triple("W", "watt", "watts"), Triple("mAh", "milliamp hour", "milliamp hours"), Triple("V", "volt", "volts"),
        Triple("ms", "millisecond", "milliseconds"), Triple("sec", "second", "seconds"), Triple("secs", "second", "seconds"), Triple("s", "second", "seconds"),
        Triple("min", "minute", "minutes"), Triple("mins", "minute", "minutes"), Triple("hr", "hour", "hours"), Triple("hrs", "hour", "hours"), Triple("h", "hour", "hours"),
        Triple("x", "times", "times"),
    )
    private val UNIT_RE = Regex("""(?<![\w.])(-?\d+(?:,\d{3})*(?:\.\d+)?)\s?(""" + UNITS.joinToString("|") { Regex.escape(it.first) } + """)(?![\w²³])""")

    private fun units(t: String): String = UNIT_RE.replace(t) { m ->
        val num = m.groupValues[1]
        val unitKey = m.groupValues[2]
        // "in" and "m" and "s" are words too: only after a number with no space, or clearly a measurement.
        if (unitKey in setOf("in", "s", "l", "h", "x", "m", "g", "W", "V", "L", "mi") && m.value.contains(' ')) return@replace m.value
        val u = UNITS.first { it.first == unitKey }
        val one = num == "1" || num == "-1"
        number(num) + " " + if (one) u.second else u.third
    }

    // ------------------------------------------------------------------------------- fractions, ranges

    private val DENOMS = mapOf(2 to ("half" to "halves"), 3 to ("third" to "thirds"), 4 to ("quarter" to "quarters"), 5 to ("fifth" to "fifths"),
        6 to ("sixth" to "sixths"), 8 to ("eighth" to "eighths"), 10 to ("tenth" to "tenths"), 16 to ("sixteenth" to "sixteenths"),
        32 to ("thirty second" to "thirty seconds"), 64 to ("sixty fourth" to "sixty fourths"), 100 to ("hundredth" to "hundredths"))

    private fun fractions(t: String): String {
        var s = t.replace("½", " and a half").replace("¼", " and a quarter").replace("¾", " and three quarters").replace("⅓", " and a third")
        s = Regex("""(?<![\d/])(\d+)/(\d+)\s+(stars?|rating)""").replace(s) { m -> "${cardinal(m.groupValues[1].toLong())} out of ${cardinal(m.groupValues[2].toLong())} ${m.groupValues[3]}" }
        s = Regex("""(?<![\d/])(\d+)\s+(\d)/(\d{1,3})(?![\d/])""").replace(s) { m ->
            val num = m.groupValues[2].toInt(); val den = m.groupValues[3].toInt()
            val f = (if (num == 1) DENOMS[den]?.first?.let { "a $it" } else fraction(num, den)) ?: return@replace m.value
            cardinal(m.groupValues[1].toLong()) + " and " + f
        }
        s = Regex("""(?<![\d/])(\d{1,2})/(\d{1,3})(?![\d/])""").replace(s) { m ->
            fraction(m.groupValues[1].toInt(), m.groupValues[2].toInt()) ?: m.value
        }
        return s
    }

    private fun fraction(n: Int, d: Int): String? {
        val (one, many) = DENOMS[d] ?: return null
        return when {
            n == 1 && d == 2 -> "one half"
            n == 1 -> "a $one"
            else -> cardinal(n.toLong()) + " " + many
        }
    }

    private fun ranges(t: String): String = Regex("""(?<![\w.:/-])(\d{1,4})\s?[-—]\s?(\d{1,4})(?![\w:/-]|\.\d)""").replace(t) { m ->
        cardinal(m.groupValues[1].toLong()) + " to " + cardinal(m.groupValues[2].toLong())
    }

    // ------------------------------------------------------------------------------- roman numerals

    private val ROMAN_TITLES = setOf("Chapter", "Part", "Volume", "Vol", "Book", "Act", "Scene", "Section", "Phase", "Level", "Stage", "Article", "Episode", "Season", "Round", "Grade", "Class", "Type")
    private val REGNAL = Regex("""\b([A-Z][a-z]+)\s+(I{2,3}|IV|VI{0,3}|IX|XI{0,3}|XIV|XV|XVI{0,3}|XIX|XX)\b""")

    private fun roman(t: String): String {
        var s = t.replace(Regex("""\bWorld War (II|2)\b"""), "World War Two").replace(Regex("""\bWorld War (I|1)\b"""), "World War One")
            .replace(Regex("""\bWW2\b|\bWWII\b"""), "World War Two").replace(Regex("""\bWW1\b|\bWWI\b"""), "World War One")
        s = REGNAL.replace(s) { m ->
            val word = m.groupValues[1]
            val n = romanValue(m.groupValues[2]) ?: return@replace m.value
            if (word in ROMAN_TITLES || word.trimEnd('.') in ROMAN_TITLES) "$word ${cardinal(n.toLong())}"
            else "$word the ${ordinal(n.toLong())}"
        }
        s = Regex("""\b(${ROMAN_TITLES.joinToString("|")})\.?\s+([IVXLC]+)\b""").replace(s) { m ->
            romanValue(m.groupValues[2])?.let { "${m.groupValues[1]} ${cardinal(it.toLong())}" } ?: m.value
        }
        return s
    }

    private fun romanValue(r: String): Int? {
        val v = mapOf('I' to 1, 'V' to 5, 'X' to 10, 'L' to 50, 'C' to 100)
        var total = 0
        for (i in r.indices) {
            val a = v[r[i]] ?: return null
            val b = if (i + 1 < r.length) v[r[i + 1]] ?: return null else 0
            total += if (a < b) -a else a
        }
        return total.takeIf { it in 1..399 }
    }

    // ------------------------------------------------------------------------------- abbreviations

    private val ABBR = listOf(
        "Mr." to "Mister", "Mrs." to "Missus", "Ms." to "Miz", "Prof." to "Professor", "Sr." to "Senior", "Jr." to "Junior",
        "Lt." to "Lieutenant", "Col." to "Colonel", "Gen." to "General", "Capt." to "Captain", "Sgt." to "Sergeant",
        "Rd." to "Road", "Ave." to "Avenue", "Blvd." to "Boulevard", "Apt." to "Apartment", "Inc." to "Incorporated", "Ltd." to "Limited",
        "Co." to "Company", "Corp." to "Corporation", "Dept." to "Department", "Govt." to "Government", "approx." to "approximately",
        "vs." to "versus", "vs" to "versus", "etc." to "et cetera", "e.g." to "for example", "i.e." to "that is", "a.m." to "AM", "p.m." to "PM",
        "No." to "number", "no." to "number", "Fig." to "figure", "est." to "established", "max." to "maximum", "min." to "minimum",
    )

    private fun abbreviations(t: String): String {
        var s = t
        s = Regex("""\bDr\.\s+(?=[A-Z])""").replace(s, "Doctor ")
        s = Regex("""\bDr\.""").let { r -> val src = s; r.replace(src) { m -> "Drive" + stop(src, m) } }
        s = Regex("""\bSt\.\s+(?=[A-Z])""").replace(s, "Saint ")
        s = Regex("""\bSt\.""").let { r -> val src = s; r.replace(src) { m -> "Street" + stop(src, m) } }
        for ((k, v) in ABBR) {
            val pattern = if (k.first().isLetter()) """(?<![\w.])""" + Regex.escape(k) + if (k.endsWith('.')) "" else """\b""" else Regex.escape(k)
            s = Regex(pattern).replace(s) { m ->
                // "No." is "number" only before a digit or #.
                if ((k == "No." || k == "no.") && !Regex("""^\s*[#\d]""").containsMatchIn(s.substring(m.range.last + 1).take(3))) m.value
                else v + if (k.endsWith('.') && k !in setOf("e.g.", "i.e.")) stop(s, m) else ""
            }
        }
        return s
    }

    // ------------------------------------------------------------------------------- symbols

    private fun symbols(t: String): String {
        var s = t
        s = Regex("""(\d)\s?[x×]\s?(\d)""").replace(s) { m -> m.groupValues[1] + " by " + m.groupValues[2] }
        s = Regex("""(?<=\d)\s?\+\s?(?=\d)""").replace(s, " plus ")
        s = Regex("""(?<=\s|^)\+(?=\d)""").replace(s, "plus ")
        s = Regex("""(?<=\d)\s?=\s?(?=-?\d)""").replace(s, " equals ")
        s = Regex("""(?<=\d)\s?÷\s?(?=\d)""").replace(s, " divided by ")
        s = Regex("""(^|\s)#(\d+)""").replace(s) { m -> m.groupValues[1] + "number " + m.groupValues[2] }
        s = Regex("""(^|\s)#([A-Za-z]\w*)""").replace(s) { m -> m.groupValues[1] + "hashtag " + m.groupValues[2] }
        s = Regex("""(^|\s)@([A-Za-z]\w*)""").replace(s) { m -> m.groupValues[1] + "at " + m.groupValues[2] }
        s = Regex("""(?<=\d)\s?:\s?(?=\d)""").replace(s, " to ")
        val words = listOf(
            "&" to " and ", "→" to " to ", "->" to " to ", "←" to " from ", "±" to " plus or minus ", "≥" to " at least ", "≤" to " at most ",
            "≠" to " is not ", "≈" to " about ", "~" to " about ", "√" to " square root of ", "°" to " degrees ", "×" to " times ",
            "=" to " equals ", "@" to " at ", "§" to " section ", "©" to " copyright ", "®" to "", "™" to "", "•" to ", ", "|" to ", ",
        )
        for ((k, v) in words) s = s.replace(k, v)
        return s
    }

    // ------------------------------------------------------------------------------- alphanumerics

    private fun alnum(t: String): String = Regex("""\b(?=[A-Za-z]*\d)(?=\d*[A-Za-z])[A-Za-z0-9]{2,}\b""").replace(t) { m ->
        val w = m.value
        // 4G, 5G, 3D, A4, MP3, COVID19 …: letters spelled (unless a pronounceable lowercase word), digits as words.
        Regex("""[A-Za-z]+|\d+""").findAll(w).joinToString(" ") { p ->
            val part = p.value
            when {
                part.first().isDigit() -> if (part.length <= 2) cardinal(part.toLong()) else digitByDigit(part)
                part.length >= 4 && part.any { it.isLowerCase() } -> part
                else -> part.uppercase().toCharArray().joinToString(" ")
            }
        }
    }

    // ------------------------------------------------------------------------------- numbers

    private fun numbers(t: String): String {
        var s = t
        // Negative numbers
        s = Regex("""(?<![\w.])-(\d+(?:\.\d+)?)\b""").replace(s) { m -> "minus " + number(m.groupValues[1]) }
        // Grouped or plain numbers, with decimals
        s = Regex("""(?<![\w.])(\d{1,3}(?:,\d{2,3})+|\d+)(\.\d+)?(?![\w])""").replace(s) { m -> number(m.value) }
        return s
    }

    /** A written number ("2,500", "3.14", "1,00,000", "9876543") as words. */
    fun number(raw: String): String {
        val neg = raw.startsWith("-")
        val r = raw.removePrefix("-")
        val whole = r.substringBefore('.')
        val frac = r.substringAfter('.', "")
        val digits = whole.replace(",", "")
        val n = digits.toLongOrNull() ?: return raw
        val words = when {
            // Long digit strings without grouping are identifiers: read digit by digit.
            !whole.contains(',') && digits.length >= 7 -> digitByDigit(digits)
            digits.length > 1 && digits.startsWith("0") -> digitByDigit(digits)
            isIndianGrouping(whole) -> indianCardinal(n)
            else -> cardinal(n)
        }
        val f = if (frac.isNotEmpty()) " point " + digitByDigit(frac) else ""
        return (if (neg) "minus " else "") + words + f
    }

    private val ONES = listOf("zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten",
        "eleven", "twelve", "thirteen", "fourteen", "fifteen", "sixteen", "seventeen", "eighteen", "nineteen")
    private val TENS = listOf("", "", "twenty", "thirty", "forty", "fifty", "sixty", "seventy", "eighty", "ninety")
    private val DIGITS = ONES.take(10)

    fun digitByDigit(d: String): String = d.filter { it.isDigit() }.map { DIGITS[it - '0'] }.joinToString(" ")

    private fun under1000(n: Int, andTail: Boolean): String {
        val h = n / 100; val r = n % 100
        val parts = ArrayList<String>()
        if (h > 0) parts += ONES[h] + " hundred"
        if (r > 0) {
            if (h > 0 || andTail) parts += "and"
            parts += if (r < 20) ONES[r] else TENS[r / 10] + if (r % 10 > 0) " " + ONES[r % 10] else ""
        }
        return parts.joinToString(" ")
    }

    /** Cardinal words, British style: 120 → "one hundred and twenty", 1005 → "one thousand and five". */
    fun cardinal(n: Long): String {
        if (n < 0) return "minus " + cardinal(-n)
        if (n < 20) return ONES[n.toInt()]
        val scales = listOf(1_000_000_000_000L to "trillion", 1_000_000_000L to "billion", 1_000_000L to "million", 1_000L to "thousand")
        var rest = n
        val out = ArrayList<String>()
        for ((v, name) in scales) {
            if (rest >= v) { out += cardinal(rest / v) + " " + name; rest %= v }
        }
        if (rest > 0) out += under1000(rest.toInt(), andTail = out.isNotEmpty() && rest < 100)
        return out.joinToString(" ")
    }

    /** Indian system: 1,50,000 → "one lakh fifty thousand"; 2,00,00,000 → "two crore". */
    fun indianCardinal(n: Long): String {
        if (n < 100_000) return cardinal(n)
        val out = ArrayList<String>()
        var rest = n
        if (rest >= 10_000_000) { out += indianCardinal(rest / 10_000_000) + " crore"; rest %= 10_000_000 }
        if (rest >= 100_000) { out += cardinal(rest / 100_000) + " lakh"; rest %= 100_000 }
        if (rest > 0) out += if (rest < 100) "and " + cardinal(rest) else cardinal(rest)
        return out.joinToString(" ")
    }

    fun ordinal(n: Long): String {
        val words = cardinal(n)
        val last = words.substringAfterLast(' ')
        val head = words.dropLast(last.length)
        val o = when (last) {
            "one" -> "first"; "two" -> "second"; "three" -> "third"; "five" -> "fifth"; "eight" -> "eighth"; "nine" -> "ninth"; "twelve" -> "twelfth"
            else -> if (last.endsWith("y")) last.dropLast(1) + "ieth" else last + "th"
        }
        return head + o
    }

    // ------------------------------------------------------------------------------- finish

    private fun finish(t: String, vocab: String?): String {
        // Accents off (Woof's letters are plain ASCII); unknown symbols out; tidy spaces.
        var s = JNormalizer.normalize(t, JNormalizer.Form.NFD).replace(Regex("""\p{M}+"""), "")
        if (vocab != null) s = s.map { c -> if (c in vocab) c else if (c.isWhitespace()) ' ' else '\u0000' }.joinToString("").replace("\u0000", "")
        return s.replace(Regex("""\s+([,.!?;:…])"""), "$1").replace(Regex("""([,;:])(?=[^\s\d])"""), "$1 ")
            .replace(Regex(""",\s*,"""), ",").replace(Regex("""\s+"""), " ").trim()
    }
}
