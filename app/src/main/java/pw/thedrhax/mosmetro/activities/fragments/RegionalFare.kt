package pw.thedrhax.mosmetro.activities.fragments

import java.net.URL
import java.time.LocalDate
import java.time.ZoneId
import javax.net.ssl.HttpsURLConnection
import org.jsoup.Jsoup

internal object RegionalFare {
    fun manual(text: String): String? {
        val value = text.trim().replace(',', '.')
        if (!Regex("""[0-9]{1,4}(?:\.[0-9]{1,2})?""").matches(value)) return null
        return value.toBigDecimal().stripTrailingZeros().toPlainString().replace('.', ',')
    }

    data class Prices(val token:Int, val ticket:Int, val year:Int)
    // https://metro.spb.ru/tariffs2026.html
    val bundled = Prices(95,65,2026)
    fun reference(id:String,date:LocalDate):Int? {
        val next=date.year>=2027
        return when(id) {
            "nsk" -> 55
            "nn" -> 50
            "ekb" -> if(next) 50 else 42
            "kzn" -> if(next) 50 else 46
            "sam" -> 37 // bank card
            else -> null
        }
    }
    fun today(): LocalDate = LocalDate.now(ZoneId.of("Europe/Moscow"))

    fun parse(html:String, date:LocalDate): Prices {
        val page=Jsoup.parse(html)
        val header=Regex("""Стоимость проезда с (\d\d\.\d\d\.\d{4})""",RegexOption.IGNORE_CASE)
        val start=header.find(page.text())?.groupValues?.get(1) ?: error("date")
        val since=LocalDate.parse(start,java.time.format.DateTimeFormatter.ofPattern("dd.MM.uuuu")
            .withResolverStyle(java.time.format.ResolverStyle.STRICT))
        require(since.year==date.year && !since.isAfter(date))
        val rows=page.select("tr").map { row -> row.children().map { it.text() } }.filter { it.size==2 }
        fun read(label:String):Int {
            val cell=rows.single { it.first().startsWith(label,true) }.last()
            val match=Regex("""(\d{1,3})\s*(?:руб\.?|₽)""").matchEntire(cell) ?: error("price")
            return match.groupValues[1].toInt().also { require(it in 1..999) }
        }
        val token=read("Жетон на одну поездку")
        val ticket=read("Единый билет (ЕБ)")
        require(ticket<=token)
        return Prices(token,ticket,since.year)
    }

    fun load(date:LocalDate):Prices {
        val conn=URL("https://metro.spb.ru/tariffs"+date.year+".html").openConnection() as HttpsURLConnection
        return try {
            conn.connectTimeout=8000
            conn.readTimeout=10000
            conn.instanceFollowRedirects=false
            conn.useCaches=false
            require(conn.responseCode==200)
            val bytes=conn.inputStream.use { MapDownload.read(it,900000) }
            parse(bytes.toString(Charsets.UTF_8),date)
        } finally { conn.disconnect() }
    }
}
