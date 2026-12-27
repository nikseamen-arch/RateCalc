package app.ratecal.data

import java.time.LocalDate

object RateHistory {
    private val cbrIds = mapOf(
        "USD" to "R01235",
        "EUR" to "R01239",
        "GBP" to "R01035",
        "CNY" to "R01375",
        "CHF" to "R01775",
        "JPY" to "R01820",
        "KZT" to "R01335",
        "INR" to "R01270",
        "TRY" to "R01700J",
        "BYN" to "R01090B",
        "AED" to "R01230",
    )

    fun load(
        route: Route,
        source: RateSource,
        pairs: List<CurrencyPair>,
        latest: Map<String, Double>,
        stored: Map<String, List<Double>>,
        series: Map<String, List<Pair<LocalDate, Double>>> = emptyMap(),
    ): Map<String, List<Double>> {
        val fresh = if (source == RateSource.CBR) cbrSeries(route, pairs) else crossAll(series, pairs)
        return pairs.associate { pair ->
            val series = fresh[pair.label]?.takeIf { it.size >= 2 }
                ?: latest[pair.label]?.let { RateHistory.upsert(stored[pair.label].orEmpty(), it) }
                ?: stored[pair.label].orEmpty()
            pair.label to series
        }
    }

    fun upsert(previous: List<Double>, value: Double): List<Double> {
        val next = previous.toMutableList()
        if (next.isEmpty() || next.last() != value) next += value
        else next[next.lastIndex] = value
        return next.takeLast(8)
    }

    private fun cbrSeries(route: Route, pairs: List<CurrencyPair>): Map<String, List<Double>> {
        val from = LocalDate.now().minusDays(12)
        val to = LocalDate.now()
        val codes = pairs.flatMap { listOf(it.base, it.quote) }.filter { it != "RUB" }.distinct()
        val series = HashMap<String, List<Pair<LocalDate, Double>>>()
        for (code in codes) {
            val id = cbrIds[code] ?: continue
            val points = runCatching { CbrClient.dynamic(route, id, from, to) }.getOrDefault(emptyList())
            if (points.isNotEmpty()) series[code] = points
        }
        return crossAll(series, pairs)
    }

    fun crossAll(series: Map<String, List<Pair<LocalDate, Double>>>, pairs: List<CurrencyPair>): Map<String, List<Double>> {
        val result = HashMap<String, List<Double>>()
        for (pair in pairs) {
            val values = crossSeries(series, pair) ?: continue
            if (values.size >= 2) result[pair.label] = values.takeLast(8)
        }
        return result
    }

    private fun crossSeries(series: Map<String, List<Pair<LocalDate, Double>>>, pair: CurrencyPair): List<Double>? {
        val base = points(series, pair.base, pair.quote) ?: return null
        val quote = points(series, pair.quote, pair.base) ?: return null
        val days = base.keys.intersect(quote.keys).sorted()
        if (days.size < 2) return null
        return days.map { day ->
            val quoteRub = quote.getValue(day)
            if (quoteRub == 0.0) return null
            base.getValue(day) / quoteRub
        }
    }

    /** The rouble is 1 on every day known for the [other] side of the pair. */
    private fun points(series: Map<String, List<Pair<LocalDate, Double>>>, code: String, other: String): Map<LocalDate, Double>? {
        if (code == "RUB") {
            val days = series[other]?.map { it.first } ?: return null
            return days.associateWith { 1.0 }
        }
        val list = series[code] ?: return null
        return list.associate { it.first to it.second }
    }
}
