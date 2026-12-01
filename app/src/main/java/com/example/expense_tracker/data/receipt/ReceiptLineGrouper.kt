package com.example.expense_tracker.data.receipt

/** Fragment tekstu z OCR wraz z położeniem na zdjęciu (piksele). */
data class TextFragment(
    val text: String,
    val left: Int,
    val top: Int,
    val bottom: Int
) {
    val centerY: Float get() = (top + bottom) / 2f
    val height: Int get() = bottom - top
}

/**
 * Składa fragmenty z OCR w wiersze paragonu.
 *
 * ML Kit dzieli tekst na bloki – nazwa produktu (lewa kolumna) i cena (prawa kolumna)
 * zwykle trafiają do różnych bloków. Fragmenty leżące na tej samej wysokości łączymy
 * w jeden wiersz, od lewej do prawej, rozdzielone podwójną spacją.
 */
object ReceiptLineGrouper {

    fun group(fragments: List<TextFragment>): List<String> {
        if (fragments.isEmpty()) return emptyList()

        val sorted = fragments.sortedBy { it.centerY }

        // Fragmenty, których środki różnią się o mniej niż ~60% typowej wysokości wiersza,
        // należą do tego samego wiersza
        val heights = sorted.map { it.height }.sorted()
        val medianHeight = heights[heights.size / 2].coerceAtLeast(1)
        val tolerance = medianHeight * 0.6f

        val rows = mutableListOf<MutableList<TextFragment>>()
        for (fragment in sorted) {
            val currentRow = rows.lastOrNull()
            if (currentRow != null) {
                val rowCenter = currentRow.map { it.centerY }.average().toFloat()
                if (kotlin.math.abs(fragment.centerY - rowCenter) <= tolerance) {
                    currentRow.add(fragment)
                    continue
                }
            }
            rows.add(mutableListOf(fragment))
        }

        return rows.map { row -> row.sortedBy { it.left }.joinToString("  ") { it.text } }
    }
}