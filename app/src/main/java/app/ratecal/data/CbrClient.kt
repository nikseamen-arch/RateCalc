package app.ratecal.data

import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.Charset
import java.time.LocalDate
import java.time.format.DateTimeFormatter

data class CbrBoard(
    val date: LocalDate?,
    val rubPerUnit: Map<String, Double>,
)

/** Rates of the publication that came before [published]. */
data class CbrPrevious(val published: LocalDate, val rubPerUnit: Map<String, Double>)

object CbrClient {
    private const val ENDPOINT = "https://www.cbr.ru/scripts/XML_daily.asp"
    private val requestDate = DateTimeFormatter.ofPattern("dd/MM/yyyy")

    fun fetch(on: LocalDate? = null): CbrBoard {
        val target = if (on == null) ENDPOINT else "$ENDPOINT?date_req=${on.format(requestDate)}"
        val connection = (URL(target).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 15_000
            instanceFollowRedirects = true
            setRequestProperty("Accept", "application/xml,text/xml,*/*")
            setRequestProperty("User-Agent", USER_AGENT)
        }
        try {
            val code = connection.responseCode
            if (code !in 200..299) throw java.io.IOException("HTTP $code")
            val charset = charsetFrom(connection.contentType)
            val xml = connection.inputStream.bufferedReader(charset).use { it.readText() }
            val parsed = CbrParser.parse(xml)
            if (parsed.isEmpty()) error("Пустой ответ ЦБ")
            return CbrBoard(CbrParser.publishedOn(xml), parsed)
        } finally {
            connection.disconnect()
        }
    }

    /** Today's board plus the rates of the publication before it; those are empty when they cannot be loaded. */
    fun fetchWithPrevious(stored: CbrPrevious? = null): Pair<CbrBoard, Map<String, Double>> {
        val current = fetch()
        return current to previousRates(current, stored) { day ->
            try {
                fetch(day)
            } catch (error: Exception) {
                android.util.Log.w("RateCal", "CBR previous day", error)
                throw error
            }
        }
    }

    /** Never fails: a missing previous day must not discard today's rates. */
    internal fun previousRates(
        current: CbrBoard,
        stored: CbrPrevious?,
        load: (LocalDate) -> CbrBoard,
    ): Map<String, Double> {
        val date = current.date ?: return emptyMap()
        if (stored != null && stored.published == date && stored.rubPerUnit.isNotEmpty() &&
            stored.rubPerUnit != current.rubPerUnit
        ) return stored.rubPerUnit
        var cursor = date
        repeat(7) {
            cursor = cursor.minusDays(1)
            val board = try {
                load(cursor)
            } catch (_: Exception) {
                return emptyMap()
            }
            // On days off the bank repeats a board under the same date.
            if (board.date != null && board.date < date) return board.rubPerUnit
        }
        return emptyMap()
    }

    fun dynamic(currencyId: String, from: LocalDate, to: LocalDate): List<Pair<LocalDate, Double>> {
        val url = "https://www.cbr.ru/scripts/XML_dynamic.asp?date_req1=${from.format(requestDate)}&date_req2=${to.format(requestDate)}&VAL_NM_RQ=$currencyId"
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 8_000
            readTimeout = 8_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", USER_AGENT)
        }
        try {
            if (connection.responseCode !in 200..299) return emptyList()
            val xml = connection.inputStream.bufferedReader(charsetFrom(connection.contentType)).use { it.readText() }
            return CbrParser.parseDynamic(xml)
        } catch (_: Exception) {
            return emptyList()
        } finally {
            connection.disconnect()
        }
    }

    private fun charsetFrom(contentType: String?): Charset {
        val name = contentType
            ?.substringAfter("charset=", "")
            ?.substringBefore(";")
            ?.trim()
            ?.trim('"')
            ?.takeIf { it.isNotEmpty() }
            ?: "windows-1251"
        return Charset.forName(name)
    }
}
