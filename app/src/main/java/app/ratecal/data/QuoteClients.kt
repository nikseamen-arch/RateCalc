package app.ratecal.data

import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

data class QuoteBook(
    val rubPerUnit: Map<String, Double>,
    val previous: Map<String, Double>,
    val published: String? = null,
    /** Daily closes in roubles per unit; empty when the source has no history of its own. */
    val series: Map<String, List<Pair<LocalDate, Double>>> = emptyMap(),
)

const val USER_AGENT = "RateCal/3.3.2 (Android)"

object QuoteClient {
    fun fetch(route: Route, source: RateSource, codes: Set<String>, cbrPrevious: CbrPrevious? = null): QuoteBook = when (source) {
        RateSource.CBR -> {
            val (current, previous) = CbrClient.fetchWithPrevious(route, cbrPrevious)
            QuoteBook(current.rubPerUnit, previous, current.date?.toString())
        }
        RateSource.YAHOO -> YahooClient.fetch(route, codes)
        RateSource.MOEX -> MoexClient.fetch(route)
    }
}

/** The old v7 quote endpoint needs a login now; the chart endpoint is open and also has daily history. */
internal object YahooClient {
    data class Quote(val price: Double, val previous: Double?, val closes: List<Pair<LocalDate, Double>>)

    fun fetch(route: Route, codes: Set<String>): QuoteBook {
        val current = LinkedHashMap<String, Double>()
        val previous = LinkedHashMap<String, Double>()
        val series = LinkedHashMap<String, List<Pair<LocalDate, Double>>>()
        var failure: Exception? = null
        for (code in codes) {
            if (code == "RUB") continue
            try {
                val url = "https://query1.finance.yahoo.com/v8/finance/chart/${code}RUB=X?range=1mo&interval=1d"
                val quote = parse(http(route, url)) ?: continue
                current[code] = quote.price
                quote.previous?.let { previous[code] = it }
                series[code] = quote.closes
            } catch (lost: WifiLostException) {
                throw lost
            } catch (error: Exception) {
                failure = error
            }
        }
        if (current.isEmpty()) throw failure ?: IllegalStateException("yahoo empty")
        return QuoteBook(current, previous, series = series)
    }

    fun parse(raw: String): Quote? {
        val result = JSONObject(raw).optJSONObject("chart")?.optJSONArray("result")?.optJSONObject(0) ?: return null
        val price = result.optJSONObject("meta")?.optDouble("regularMarketPrice", Double.NaN) ?: return null
        if (!price.isFinite() || price <= 0.0) return null
        val stamps = result.optJSONArray("timestamp") ?: JSONArray()
        val values = result.optJSONObject("indicators")?.optJSONArray("quote")?.optJSONObject(0)?.optJSONArray("close") ?: JSONArray()
        val byDay = LinkedHashMap<LocalDate, Double>()
        for (index in 0 until minOf(stamps.length(), values.length())) {
            val value = values.optDouble(index, Double.NaN)
            if (!value.isFinite() || value <= 0.0) continue
            byDay[Instant.ofEpochSecond(stamps.getLong(index)).atZone(ZoneOffset.UTC).toLocalDate()] = value
        }
        val closes = byDay.toList()
        // The last bar is the current trading day, so the change is counted from the one before it.
        return Quote(price, closes.getOrNull(closes.size - 2)?.second, closes.dropLast(1) + listOfNotNull(closes.lastOrNull()?.first?.to(price)))
    }
}

/** The exchange answered, but nothing has been traded yet today. */
class NoTradesException : IllegalStateException("no trades")

internal object MoexClient {
    // CNYRUB_TOM, USDRUB_TOM, EUR_RUB__TOM, USD000UTSTOM
    private val rubPair = Regex("^[A-Z]{3}_?(RUB|RUR)_{0,2}(TOD|TOM)$|^USD000(000TOD|UTSTOM)$")

    fun baseCode(id: String, base: String, quote: String, nominal: Double): String? {
        if (!rubPair.matches(id) || !nominal.isFinite() || nominal <= 0) return null
        val code = id.take(3)
        if (base !in listOf("", "null", code)) return null
        if (quote !in listOf("", "null", "RUB", "RUR")) return null
        return code.takeIf { it in Currencies.codes && it != "RUB" }
    }

    /** "Tomorrow" settlement is where most of the trading happens, so it wins over "today". */
    fun rank(id: String): Int = if (id.endsWith("TOM")) 2 else 1

    fun fetch(route: Route): QuoteBook = parse(
        http(route, "https://iss.moex.com/iss/engines/currency/markets/selt/boards/CETS/securities.json?iss.meta=off"),
    )

    fun parse(raw: String): QuoteBook {
        val json = JSONObject(raw)
        val instruments = json.optJSONObject("securities")
        val headers = instruments?.optJSONArray("columns").strings()
        val info = instruments?.optJSONArray("data") ?: JSONArray()
        val byId = (0 until info.length()).associate {
            val instrument = info.getJSONArray(it)
            instrument.optString(headers.indexOf("SECID")) to instrument
        }
        val table = json.getJSONObject("marketdata")
        val names = table.getJSONArray("columns").strings()
        val data = table.getJSONArray("data")
        val idIndex = names.indexOf("SECID")
        val lastIndex = names.indexOf("LAST")
        if (idIndex < 0 || lastIndex < 0) error("moex shape")
        val current = LinkedHashMap<String, Double>()
        val previous = LinkedHashMap<String, Double>()
        val ranks = HashMap<String, Int>()
        for (rowIndex in 0 until data.length()) {
            val row = data.getJSONArray(rowIndex)
            val id = row.optString(idIndex)
            val instrument = byId[id] ?: continue
            val base = instrument.optString(headers.indexOf("FACEUNIT"))
            val quote = instrument.optString(headers.indexOf("CURRENCYID"))
            val unit = number(instrument, headers.indexOf("FACEVALUE")).takeIf { it.isFinite() } ?: 1.0
            val code = baseCode(id, base, quote, unit) ?: continue
            if (rank(id) < (ranks[code] ?: 0)) continue
            val last = number(row, lastIndex)
            if (!last.isFinite() || last <= 0.0) continue
            val before = number(instrument, headers.indexOf("PREVPRICE"))
            ranks[code] = rank(id)
            current[code] = last / unit
            previous.remove(code)
            if (before.isFinite() && before > 0.0) previous[code] = before / unit
        }
        if (current.isEmpty()) throw NoTradesException()
        return QuoteBook(current, previous)
    }

    private fun JSONArray?.strings(): List<String> = List(this?.length() ?: 0) { this!!.getString(it) }

    private fun number(row: JSONArray, index: Int): Double {
        if (index < 0 || row.isNull(index)) return Double.NaN
        return when (val value = row.opt(index)) {
            is Number -> value.toDouble()
            is String -> value.toDoubleOrNull() ?: Double.NaN
            else -> Double.NaN
        }
    }
}

private fun http(route: Route, url: String): String {
    val connection = route.open(url).apply {
        connectTimeout = 10_000
        readTimeout = 10_000
        setRequestProperty("User-Agent", USER_AGENT)
        setRequestProperty("Accept", "application/json")
    }
    try {
        if (connection.responseCode !in 200..299) throw java.io.IOException("HTTP " + connection.responseCode)
        return connection.inputStream.bufferedReader().use { it.readText() }
    } finally {
        connection.disconnect()
    }
}
