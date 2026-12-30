package pw.thedrhax.mosmetro.activities.fragments

import java.net.URL
import java.time.LocalDate
import java.time.ZoneId
import javax.net.ssl.HttpsURLConnection

/** A dated suburban board is a partial list, never a first/last guarantee. */
internal object RailBoard {
    fun today(): String = LocalDate.now(ZoneId.of("Europe/Moscow")).toString()
    fun parse(html: String,name: String,date: String): String {
        require(html.contains("data-snapshot=\"$date\""))
        val title=Regex("<h1>([^<]{1,130})</h1>").find(html)?.groupValues?.get(1) ?: error("title")
        fun norm(s:String)=s.substringBefore(" (").lowercase().replace('ё','е').replace('–','-').trim()
        val station=title.substringBefore(", ")
        val expected=when (station) {
            "Москва (Курский вокзал)" -> "Курская"
            "Москва (Белорусский вокзал)" -> "Белорусская"
            "Москва (Савёловский вокзал)" -> "Савёловская"
            "Матвеевская" -> "Матвеевское"
            "Люберцы 1" -> "Люберцы"
            else -> station
        }
        require(norm(expected)==norm(name))
        val table=html.substringAfter("data-station-event=\"departures\"","").substringBefore("</table>")
        val row=Regex("""<tr><td>((?:[01]\d|2[0-3]):[0-5]\d)</td><td>[^<]{1,30}</td><td><a [^>]{1,500}>([^<>]{1,90})</a></td>""")
        val departures=row.findAll(table).map { it.groupValues[1]+" → "+it.groupValues[2] }.distinct().take(150).toList()
        require(departures.isNotEmpty())
        return "$date · МСК · часть рейсов\n"+departures.joinToString("\n")
    }
    fun load(slug:String,name:String,date:String): String {
        require(slug.matches(Regex("[a-z0-9-]{1,90}")))
        val url=URL("https://xn--90aiim0b.xn--80aswg/elektrichki/stantsii/$slug/")
        val conn=url.openConnection() as HttpsURLConnection
        return try {
            conn.connectTimeout=8000
            conn.readTimeout=10000
            conn.instanceFollowRedirects=false
            require(conn.responseCode==200)
            val html=conn.inputStream.use { MapDownload.read(it,800000) }.toString(Charsets.UTF_8)
            parse(html,name,date)
        } finally { conn.disconnect() }
    }
}
