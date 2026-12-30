package pw.thedrhax.mosmetro.activities.fragments

import android.content.Context
import org.json.JSONObject
import java.net.URI
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Advisory metadata only. No feed or trust decisions use Actions timestamps. */
internal object SourceDates {
    private const val URL = "https://api.github.com/repos/FoxDoCX/WifiMetro/actions/artifacts?per_page=100"
    private val format = DateTimeFormatter.ofPattern("dd.MM.yy HH:mm").withZone(ZoneId.of("Europe/Moscow"))
    private val pattern = Regex("freshness-(stations|fares|schedule|exits|closures|city)-(live|degraded)-([0-9]{1,11})")

    fun refresh(c: Context,fetch: (URI,Int)->ByteArray) {
        val items = JSONObject(String(fetch(URI(URL),800000),Charsets.UTF_8)).getJSONArray("artifacts")
        val prefs = MapSync.source(c)
        val edit = prefs.edit()
        val newest = mutableMapOf<String,Long>()
        for (i in 0 until items.length()) {
            val item = items.getJSONObject(i)
            val run = item.optJSONObject("workflow_run") ?: continue
            if (run.optString("head_branch")!="main" || run.optLong("repository_id")<=0 ||
                run.optLong("repository_id")!=run.optLong("head_repository_id") || item.optBoolean("expired")) continue
            val (topic,state,seconds) = pattern.matchEntire(item.optString("name"))?.destructured ?: continue
            val issued = Instant.parse(item.getString("created_at")).epochSecond
            if (issued <= (newest[topic] ?: prefs.getLong("seen.$topic",0))) continue
            val time=seconds.toLong()
            if (time>issued+600 || (state=="live" && time==0L)) continue
            newest[topic]=issued
            edit.putLong("seen.$topic",issued).putLong("checked.$topic",time)
                .putBoolean("reserve.$topic",state=="degraded")
        }
        edit.apply()
    }

    fun describe(c: Context, topic: String): String {
        val prefs=MapSync.source(c)
        val baseline=JSONObject(c.assets.open("source_dates.json").bufferedReader().use { it.readText() })
        val time=prefs.getLong("checked.$topic",baseline.optLong(topic))
        if (time<=0L) return "Нет успешной проверки"
        val age=Instant.now().epochSecond-time
        val limit=when(topic) { "schedule","exits" -> 10; "city" -> 40; else -> 2 }
        val state=when {
            prefs.getBoolean("reserve.$topic",false) -> "резерв"
            age>limit*86400L -> "давно не проверялось"
            else -> "проверено"
        }
        return "$state · "+format.format(Instant.ofEpochSecond(time))
    }
}
