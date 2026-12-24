package com.shadow.channelsurfer

import android.util.Xml
import org.json.JSONArray
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import java.io.BufferedInputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.zip.GZIPInputStream

internal data class TvProgram(
    val channelId: String,
    val title: String,
    val description: String,
    val startMillis: Long,
    val endMillis: Long
)

internal fun extractEpgUrls(playlist: String): List<String> {
    val header = playlist.lineSequence().firstOrNull { it.trim().startsWith("#EXTM3U", true) }.orEmpty()
    val pattern = Regex("""(?:url-tvg|x-tvg-url)\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
    return pattern.findAll(header)
        .flatMap { it.groupValues[1].split(',', ';').asSequence() }
        .map { it.trim() }
        .filter { it.startsWith("https://", true) || it.startsWith("http://", true) }
        .distinct()
        .take(4)
        .toList()
}

internal fun parseXmlTv(input: InputStream, channelIds: Set<String>, nowMillis: Long = System.currentTimeMillis()): List<TvProgram> {
    if (channelIds.isEmpty()) return emptyList()
    val parser = Xml.newPullParser()
    parser.setInput(input, null)
    val results = ArrayList<TvProgram>()
    val timestamp = SimpleDateFormat("yyyyMMddHHmmss Z", Locale.US)
    timestamp.isLenient = false
    var event = parser.eventType
    var id = ""
    var start = 0L
    var end = 0L
    var title = ""
    var description = ""
    var inProgramme = false
    while (event != XmlPullParser.END_DOCUMENT && results.size < 20000) {
        when (event) {
            XmlPullParser.START_TAG -> when (parser.name) {
                "programme" -> {
                    inProgramme = true
                    id = parser.getAttributeValue(null, "channel").orEmpty()
                    start = parseXmlTvTime(parser.getAttributeValue(null, "start"), timestamp)
                    end = parseXmlTvTime(parser.getAttributeValue(null, "stop"), timestamp)
                    title = ""
                    description = ""
                }
                "title" -> if (inProgramme && title.isBlank()) title = parser.nextText().trim()
                "desc" -> if (inProgramme && description.isBlank()) description = parser.nextText().trim()
            }
            XmlPullParser.END_TAG -> if (parser.name == "programme" && inProgramme) {
                if (id in channelIds && title.isNotBlank() && end > nowMillis - 12 * 60 * 60 * 1000L &&
                    start < nowMillis + 72 * 60 * 60 * 1000L && end > start
                ) {
                    results.add(TvProgram(id, title, description, start, end))
                }
                inProgramme = false
            }
        }
        event = parser.next()
    }
    return results.sortedBy { it.startMillis }
}

private fun parseXmlTvTime(raw: String?, formatter: SimpleDateFormat): Long {
    if (raw.isNullOrBlank()) return 0L
    return try {
        formatter.parse(raw.trim())?.time ?: 0L
    } catch (_: Exception) {
        0L
    }
}

internal fun downloadXmlTv(urls: List<String>, channelIds: Set<String>): List<TvProgram> {
    val combined = LinkedHashMap<String, TvProgram>()
    urls.take(4).forEach { address ->
        var connection: HttpURLConnection? = null
        try {
            connection = URL(address).openConnection() as HttpURLConnection
            connection.connectTimeout = 12000
            connection.readTimeout = 25000
            connection.setRequestProperty("Accept-Encoding", "gzip")
            connection.connect()
            val raw = BufferedInputStream(connection.inputStream)
            val stream = if (connection.contentEncoding.equals("gzip", true) || address.endsWith(".gz", true)) {
                GZIPInputStream(raw)
            } else raw
            stream.use { input ->
                parseXmlTv(input, channelIds).forEach { program ->
                    val key = "${program.channelId}|${program.startMillis}|${program.title}"
                    combined[key] = program
                }
            }
        } catch (_: Exception) {
            // One unavailable guide source must not prevent other sources or playback.
        } finally {
            connection?.disconnect()
        }
    }
    return combined.values.sortedBy { it.startMillis }.take(20000)
}

internal fun encodeGuideCache(programs: List<TvProgram>): String {
    val array = JSONArray()
    programs.forEach { program ->
        array.put(JSONObject().apply {
            put("id", program.channelId)
            put("title", program.title)
            put("description", program.description)
            put("start", program.startMillis)
            put("end", program.endMillis)
        })
    }
    return array.toString()
}

internal fun decodeGuideCache(raw: String): List<TvProgram> {
    return try {
        val array = JSONArray(raw)
        (0 until array.length()).mapNotNull { index ->
            val item = array.optJSONObject(index) ?: return@mapNotNull null
            val start = item.optLong("start")
            val end = item.optLong("end")
            val id = item.optString("id")
            val title = item.optString("title")
            if (id.isBlank() || title.isBlank() || end <= start) null
            else TvProgram(id, title, item.optString("description"), start, end)
        }
    } catch (_: Exception) {
        emptyList()
    }
}

internal fun formatGuideTime(millis: Long): String =
    SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date(millis))
