package pw.thedrhax.mosmetro.activities.fragments

import pw.thedrhax.mosmetro.activities.fragments.MetroNetwork.Stop
import pw.thedrhax.mosmetro.activities.fragments.MetroNetwork.Route

object TravelRules {
    // Endpoints inclusive. Never infer a zone from a new database's numeric IDs.
    private val outer = mapOf(
        "D1" to "Лобня|Шереметьевская|Хлебниково|Водники|Долгопрудная|Новодачная|Немчиновка|Сколково|Баковка|Одинцово",
        "D2" to "Нахабино|Аникеевка|Опалиха|Красногорская|Павшино|Пенягино|Силикатная|Подольск",
        "D3" to "Зеленоград-Крюково|Малино|Фирсановская|Сходня|Подрезково|Новоподрезково|Молжаниново|Химки|Левобережная|Люберцы|Панки|Томилино|Красково|Малаховка|Удельная|Быково|Ильинская|Отдых|Кратово|Есенинская|Фабричная|Раменское|Ипподром",
        "D4" to "Железнодорожная|Ольгино|Кучино|Салтыковская|Никольское|Лесной Городок|Толстопальцево|Кокошкино|Санино|Крёкшино|Победа|Апрелевка"
    ).mapValues { it.value.split('|').toSet() }
    fun suburban(stop: Stop) = stop.name in outer[stop.line].orEmpty()

    fun window(start: Stop, exit: Stop): Int {
        if (start.line != exit.line || start.line !in listOf("D3","D4")) return 90
        val allowed = when (start.name) {
            "Ипподром","Раменское" -> "Ховрино|Лихоборы|Петровско-Разумовская"
            "Зеленоград-Крюково","Малино","Фирсановская" -> "Вешняки|Выхино|Косино"
            "Железнодорожная" -> "Аминьевская"
            "Апрелевка","Победа" -> "Чухлинка|Нижегородская|Серп и Молот|Курская"
            "Крёкшино","Санино" -> "Чухлинка|Нижегородская|Серп и Молот"
            "Аэропорт","Кокошкино","Толстопальцево" -> "Чухлинка|Нижегородская"
            "Лесной Городок" -> "Чухлинка"
            else -> ""
        }
        return if (exit.name in allowed.split('|')) 120 else 90
    }

    data class Fare(val total: Int,val payments: Int,val outer: Boolean)
    data class Rate(val start: java.time.LocalDate, val city: Int, val suburb: Int,
                    val normal: Int, val extended: Int, val outerKeys: Set<String>? = null)
    fun active(rates: List<Rate>, at: java.time.Instant): Rate {
        val date = at.atZone(java.time.ZoneId.of("Europe/Moscow")).toLocalDate()
        return rates.lastOrNull { !it.start.isAfter(date) } ?: rates.first()
    }
    fun fare(route: Route, rate: Rate): Fare {
        fun outer(s: Stop) = rate.outerKeys?.contains(s.key) ?: suburban(s)
        fun system(s: Stop) = if (s.line=="14" || s.line.startsWith("D")) s.line else "metro"
        var first = 0
        var limit = rate.normal
        var total = 0
        var count = 1
        var outside = false
        for ((i,s) in route.path.withIndex()) {
            if (i > 0 && system(s)!=system(route.path[i-1])) {
                if (window(route.path[first],route.path[i-1]) == 120) limit = rate.extended
                if (route.times[i]-route.times[first] > limit*60) {
                    total += if (outside) rate.suburb else rate.city
                    first = i
                    count++
                    outside = false
                    limit = rate.normal
                }
            }
            outside = outside || outer(s)
        }
        return Fare(total + (if (outside) rate.suburb else rate.city),count,route.path.any(::outer))
    }

    fun costForDays(trips: Int, unit: Int, days: Int): Long {
        require(trips in 1..100 && unit in 1..10000 && days in 1..31)
        return trips.toLong()*unit*days
    }
    fun trainTimes(fields: List<String>,range: Boolean): String {
        require(fields.size==4)
        if (range) {
            fun span(n: Int) = if (fields[n]==fields[n+1]) fields[n] else fields[n]+"–"+fields[n+1]
            return span(0)+" / "+span(2)
        }
        fun pair(n: Int) = fields[n]+" – "+fields[n+2]
        return if (pair(0)==pair(1)) pair(0) else "чёт. "+pair(0)+" · нечёт. "+pair(1)
    }
}
