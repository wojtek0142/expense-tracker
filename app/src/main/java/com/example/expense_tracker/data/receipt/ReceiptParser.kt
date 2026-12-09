package com.example.expense_tracker.data.receipt

import java.util.Calendar
import java.util.Locale

/** Jedna pozycja odczytana z paragonu. Kwoty w złotych. */
data class ParsedReceiptItem(
    val name: String,
    val quantity: Double,
    val unitPrice: Double?,
    val totalPrice: Double,
    val rawName: String? = null,          // oryginalny tekst z paragonu (gdy nazwę poprawiło AI)
    val suggestedCategory: String? = null // kategoria podpowiedziana przez AI
)

data class ParsedReceipt(
    val storeName: String?,
    val date: Long?,            // ms, lokalna północ dnia zakupu; null gdy nie odczytano
    val items: List<ParsedReceiptItem>,
    val total: Double?,         // "SUMA PLN" z paragonu – do porównania z sumą pozycji
    val rawLines: List<String>, // surowy tekst (podgląd / diagnostyka)
    val aiModel: String? = null  // null = odczyt lokalnym parserem, inaczej model AI, który poprawił listę
) {
    val itemsTotal: Double get() = items.sumOf { it.totalPrice }
}

/**
 * Zamienia tekst polskiego paragonu fiskalnego na listę pozycji.
 *
 * Obsługiwane układy pozycji (OCR rzadko jest idealny, więc wzorce są tolerancyjne):
 *   MLEKO UHT 3,2% 1L      C  2 x3,49   6,98C
 *   CHLEB 1 * 4,29 = 4,29 A
 *   BANANY 0,754 kg x 5,99 4,52 C
 *   WODA 1,5L               2,49 A          (bez ilości → 1 szt.)
 *   NAZWA W JEDNEJ LINII
 *     2 x3,49 6,98C                         (ilość i cena w linii poniżej)
 *   Rabat / Opust          -1,00 C          (odejmowane od poprzedniej pozycji)
 *
 * Pozycje są czytane od nagłówka "PARAGON FISKALNY" (jeśli jest) do pierwszej linii
 * podsumowania ("SPRZEDAŻ OPODATKOWANA", "SUMA", "PTU" …).
 */
object ReceiptParser {

    private const val PRICE = """\d{1,5}\s?[.,]\s?\d{2}"""

    // Ilość × cena jednostkowa, np. "2 x3,49", "0,754 kg x 5,99", "1 * 4,29", "1szt.x3,99"
    private val QTY_TIMES_PRICE = Regex(
        """(\d{1,4}(?:[.,]\d{1,3})?)\s*(?:szt\.?|kg|g|l|op\.?|opak\.?)?\s*[xX×*]\s*($PRICE)"""
    )

    // Kwota na końcu linii + opcjonalna litera stawki PTU, np. "6,98C", "6,98 C", "-1,00 A"
    private val PRICE_AT_END = Regex("""(-?\s?$PRICE)\s*[*#]?\s*[A-GŻ]?\s*$""")

    private val ANY_PRICE = Regex(PRICE)

    private val ITEMS_START = Regex("""PARAGON\s*FISKALNY""", RegexOption.IGNORE_CASE)

    // Pierwsza z tych fraz kończy sekcję pozycji
    private val ITEMS_END = Regex(
        """SPRZEDA[ŻZ]|SUMA|RAZEM|DO\s*ZAP[ŁL]ATY|PTU\s*[A-G]|ROZLICZENIE|P[ŁL]ATNO[ŚS][ĆC]|GOT[ÓO]WKA|RESZTA""",
        RegexOption.IGNORE_CASE
    )

    private val TOTAL_LINE = Regex("""(SUMA|DO\s*ZAP[ŁL]ATY|RAZEM)""", RegexOption.IGNORE_CASE)
    private val NOT_TOTAL = Regex("""PTU|VAT|OPODATK""", RegexOption.IGNORE_CASE)

    private val DISCOUNT = Regex("""RABAT|OPUST|UPUST|PROMOCJA|ZNI[ŻZ]KA|OBNI[ŻZ]KA""", RegexOption.IGNORE_CASE)

    // Linie, które nigdy nie są pozycjami
    private val SKIP_LINE = Regex(
        """\bNIP\b|PARAGON|NIEFISKALNY|KASA|KASJER|NR\s*SYS|NR\s*WYDR|\bBON\b|ZAPRASZAMY|DZI[ĘE]KUJEMY""",
        RegexOption.IGNORE_CASE
    )

    private val DATE_YMD = Regex("""(20\d{2})[-./](\d{1,2})[-./](\d{1,2})""")
    private val DATE_DMY = Regex("""(\d{1,2})[-./](\d{1,2})[-./](20\d{2})""")

    // Litery stawek PTU / śmieci OCR na końcu nazwy, np. "MLEKO 1L C" → "MLEKO 1L"
    private val TRAILING_TAX_LETTER = Regex("""\s+[A-G]\s*$""")

    fun parse(lines: List<String>): ParsedReceipt {
        val clean = lines.map { it.replace('\t', ' ').replace(Regex("""\s{2,}"""), "  ").trim() }
            .filter { it.isNotEmpty() }

        val startIndex = clean.indexOfFirst { ITEMS_START.containsMatchIn(it) }
            .let { if (it >= 0) it + 1 else 0 }

        val items = mutableListOf<ParsedReceiptItem>()
        var pendingName: String? = null   // nazwa z linii bez ceny – cena może być w następnej

        for (i in startIndex until clean.size) {
            val line = clean[i]

            if (ITEMS_END.containsMatchIn(line) && !DISCOUNT.containsMatchIn(line)) break

            // Rabat → odejmij od ostatniej pozycji
            if (DISCOUNT.containsMatchIn(line)) {
                val value = PRICE_AT_END.find(line)?.groupValues?.get(1)?.let(::toAmount)
                if (value != null && items.isNotEmpty()) {
                    val last = items.removeAt(items.lastIndex)
                    val newTotal = (last.totalPrice - kotlin.math.abs(value)).coerceAtLeast(0.0)
                    items += last.copy(totalPrice = round2(newTotal))
                }
                pendingName = null
                continue
            }

            if (SKIP_LINE.containsMatchIn(line) || isDateOrTimeLine(line)) {
                pendingName = null
                continue
            }

            val item = parseItemLine(line, pendingName)
            if (item != null) {
                items += item
                pendingName = null
            } else if (!ANY_PRICE.containsMatchIn(line) && letterCount(line) >= 2) {
                // Sama nazwa – zapamiętaj, ilość/cena może być w następnej linii
                pendingName = line
            } else {
                pendingName = null
            }
        }

        return ParsedReceipt(
            storeName = findStoreName(clean),
            date = findDate(clean),
            items = items,
            total = findTotal(clean),
            rawLines = clean
        )
    }

    private fun parseItemLine(line: String, pendingName: String?): ParsedReceiptItem? {
        val qtyMatch = QTY_TIMES_PRICE.find(line)
        val endMatch = PRICE_AT_END.find(line)

        if (qtyMatch != null) {
            val quantity = toAmount(qtyMatch.groupValues[1]) ?: return null
            val unitPrice = toAmount(qtyMatch.groupValues[2]) ?: return null
            if (quantity <= 0.0 || unitPrice <= 0.0) return null

            // Kwota końcowa musi stać ZA wzorcem "ilość x cena", inaczej to cena jednostkowa
            val totalFromLine = endMatch
                ?.takeIf { it.range.first > qtyMatch.range.last }
                ?.groupValues?.get(1)?.let(::toAmount)
            val computed = round2(quantity * unitPrice)
            val total = when {
                totalFromLine == null -> computed
                // OCR pomylił cyfrę w sumie – zaufaj ilość × cena, jeśli różnica jest duża
                kotlin.math.abs(totalFromLine - computed) > maxOf(0.05, computed * 0.2) -> computed
                else -> totalFromLine
            }

            val nameOnLine = cleanName(line.substring(0, qtyMatch.range.first))
            val name = nameOnLine.takeIf { letterCount(it) >= 2 }
                ?: pendingName?.let(::cleanName)
                ?: return null

            return ParsedReceiptItem(name, quantity, unitPrice, total)
        }

        if (endMatch != null) {
            val total = toAmount(endMatch.groupValues[1]) ?: return null
            if (total <= 0.0) return null

            val nameOnLine = cleanName(line.substring(0, endMatch.range.first))
            val name = nameOnLine.takeIf { letterCount(it) >= 2 }
                ?: pendingName?.let(::cleanName)
                ?: return null

            return ParsedReceiptItem(name, 1.0, total, total)
        }
        return null
    }

    private fun findTotal(lines: List<String>): Double? =
        lines.firstNotNullOfOrNull { line ->
            if (TOTAL_LINE.containsMatchIn(line) && !NOT_TOTAL.containsMatchIn(line)) {
                ANY_PRICE.findAll(line).lastOrNull()?.value?.let(::toAmount)
            } else null
        }

    private fun findDate(lines: List<String>): Long? {
        for (line in lines) {
            DATE_YMD.find(line)?.let { m ->
                val (y, mo, d) = m.destructured
                toMillis(y.toInt(), mo.toInt(), d.toInt())?.let { return it }
            }
            DATE_DMY.find(line)?.let { m ->
                val (d, mo, y) = m.destructured
                toMillis(y.toInt(), mo.toInt(), d.toInt())?.let { return it }
            }
        }
        return null
    }

    private val LEGAL_FORM = Regex("""S\.\s?A\.|SP\.\s?Z\s?O\.?\s?O|SP\.\s?K\.|SP\.\s?J\.""", RegexOption.IGNORE_CASE)

    // Nazwa sklepu: "tekstowa" linia z góry paragonu; linie z nazwą spółki
    // ("Jeronimo Martins Polska S.A.") tylko gdy nie ma nic lepszego ("Biedronka nr 1234")
    private fun findStoreName(lines: List<String>): String? {
        val candidates = lines.take(4).filter { line ->
            letterCount(line) >= 3 &&
                    !SKIP_LINE.containsMatchIn(line) &&
                    !ANY_PRICE.containsMatchIn(line) &&
                    !isDateOrTimeLine(line)
        }
        val best = candidates.firstOrNull { !LEGAL_FORM.containsMatchIn(it) } ?: candidates.firstOrNull()
        return best?.let(::prettify)
    }

    private fun isDateOrTimeLine(line: String): Boolean =
        (DATE_YMD.containsMatchIn(line) || DATE_DMY.containsMatchIn(line)) && !PRICE_AT_END.containsMatchIn(line)

    private fun cleanName(raw: String): String {
        var name = raw.trim()
        repeat(2) { name = name.replace(TRAILING_TAX_LETTER, "") }
        name = name.trim(' ', '.', ',', '-', '*', '=', ':', '#')
        return prettify(name.replace(Regex("""\s{2,}"""), " "))
    }

    // "MLEKO UHT 3,2%" → "Mleko uht 3,2%"
    private fun prettify(text: String): String {
        val locale = Locale("pl", "PL")
        val lower = text.trim().lowercase(locale)
        return lower.replaceFirstChar { it.titlecase(locale) }
    }

    private fun letterCount(text: String) = text.count { it.isLetter() }

    private fun toAmount(raw: String): Double? =
        raw.replace(" ", "").replace(',', '.').toDoubleOrNull()

    private fun round2(value: Double) = Math.round(value * 100) / 100.0

    private fun toMillis(year: Int, month: Int, day: Int): Long? {
        if (month !in 1..12 || day !in 1..31) return null
        return Calendar.getInstance().apply {
            clear()
            set(year, month - 1, day, 0, 0, 0)
        }.timeInMillis
    }
}