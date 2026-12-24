package app.ratecal.data

import java.time.LocalDate

object CbrParser {
    private val blockRegex = Regex("(?s)<Valute\\b[^>]*>.*?</Valute>")
    private val codeRegex = Regex("<CharCode>\\s*([A-Z]{3})\\s*</CharCode>")
    private val nominalRegex = Regex("<Nominal>\\s*(\\d+)\\s*</Nominal>")
    private val valueRegex = Regex("<Value>\\s*([0-9]+(?:[.,][0-9]+)?)\\s*</Value>")
    private val headerDateRegex = Regex("""<ValCurs\b[^>]*\bDate="(\d{2})\.(\d{2})\.(\d{4})"""")

    fun publishedOn(xml: String): LocalDate? {
        val match = headerDateRegex.find(xml) ?: return null
        val day = match.groupValues[1].toIntOrNull() ?: return null
        val month = match.groupValues[2].toIntOrNull() ?: return null
        val year = match.groupValues[3].toIntOrNull() ?: return null
        return runCatching { LocalDate.of(year, month, day) }.getOrNull()
    }

    fun parse(xml: String): Map<String, Double> {
        val result = LinkedHashMap<String, Double>()
        for (match in blockRegex.findAll(xml)) {
            val block = match.value
            val code = codeRegex.find(block)?.groupValues?.get(1) ?: continue
            val nominal = nominalRegex.find(block)?.groupValues?.get(1)?.toIntOrNull() ?: continue
            val raw = valueRegex.find(block)?.groupValues?.get(1) ?: continue
            val value = raw.replace(',', '.').toDoubleOrNull() ?: continue
            if (nominal <= 0) continue
            result[code] = value / nominal.toDouble()
        }
        return result
    }

    fun parseDynamic(xml: String): List<Pair<LocalDate, Double>> {
        val record = Regex("(?s)<Record\\b([^>]*)>(.*?)</Record>")
        val dateAttr = Regex("""Date="(\d{2})\.(\d{2})\.(\d{4})"""")
        val points = ArrayList<Pair<LocalDate, Double>>()
        for (match in record.findAll(xml)) {
            val date = dateAttr.find(match.groupValues[1]) ?: continue
            val day = LocalDate.of(date.groupValues[3].toInt(), date.groupValues[2].toInt(), date.groupValues[1].toInt())
            val block = match.groupValues[2]
            val nominal = nominalRegex.find(block)?.groupValues?.get(1)?.toIntOrNull() ?: 1
            val raw = valueRegex.find(block)?.groupValues?.get(1) ?: continue
            val value = raw.replace(',', '.').toDoubleOrNull() ?: continue
            if (nominal <= 0) continue
            points += day to value / nominal.toDouble()
        }
        return points.sortedBy { it.first }
    }
}
