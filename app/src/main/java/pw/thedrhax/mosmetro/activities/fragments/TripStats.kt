package pw.thedrhax.mosmetro.activities.fragments

import android.content.Context
import java.time.LocalDate
import java.time.YearMonth

internal object TripStats {
    private fun data(c: Context) = c.getSharedPreferences("completedTrips",0)
    fun add(c: Context, route: MetroNetwork.Route, seconds: Long, fare: Int) {
        val prefs = data(c)
        val edit = prefs.edit()
        val month = YearMonth.now().toString()
        val day = LocalDate.now().toString()
        val values = mapOf("count" to 1L, "seconds" to seconds,
            "changes" to route.changes.size.toLong(),
            "stops" to route.path.zipWithNext().count { it.first.line==it.second.line }.toLong(),
            "fare" to fare.toLong())
        for (prefix in listOf("all",month,day)) {
            for ((k,v) in values) edit.putLong(prefix+k,prefs.getLong(prefix+k,0)+v)
            for (line in route.path.map { it.line }.distinct()) {
                val key = prefix+"line:"+line
                edit.putLong(key,prefs.getLong(key,0)+1)
            }
        }
        edit.apply()
    }
    fun clear(c: Context) = data(c).edit().clear().apply()
    fun summary(c: Context): String {
        val values = data(c).all
        fun report(prefix: String): String {
            fun n(k: String) = (values[prefix+k] as? Long) ?: 0L
            val lines = values.keys.filter { it.startsWith(prefix+"line:") }
            val maximum = lines.maxOfOrNull { values[it] as Long }
            val favorite = lines.singleOrNull { values[it] == maximum }?.substringAfter(':')
            val seconds = n("seconds")
            val duration = if (seconds<60) "$seconds с" else "${seconds/3600} ч ${seconds/60%60} мин"
            return "Поездок — "+n("count")+"   ·   "+duration+"\n"+
                "Перегонов — "+n("stops")+"   ·   пересадок — "+n("changes")+
                "\nПо «Тройке» ≈ "+n("fare")+" ₽"+(favorite?.let { "   ·   чаще линия "+it } ?: "")
        }
        val week = (0L..6L).sumOf { (values[LocalDate.now().minusDays(it).toString()+"fare"] as? Long) ?: 0L }
        return "За 7 дней ≈ $week ₽\n\nСегодня\n"+report(LocalDate.now().toString())+"\n\nЭтот месяц\n"+report(YearMonth.now().toString())+
            "\n\nЗа всё время\n"+report("all")
    }
}
