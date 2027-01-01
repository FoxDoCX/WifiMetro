package pw.thedrhax.mosmetro.activities.fragments

import java.io.InputStream
import java.util.PriorityQueue

class MetroNetwork @JvmOverloads constructor(input: InputStream, private val moscow: Boolean = true) {
    data class Stop(val id: Int, val line: String, val name: String, val x: Int, val y: Int,
                    val color: Int, val title: String) {
        val key = "$line/$name"
        val waitSeconds = when {
            line.startsWith("D") -> 180
            line == "14" -> 120
            else -> 75
        }
    }
    data class Leg(val a: Stop, val b: Stop, val seconds: Int) {
        val transfer = a.line != b.line
    }
    data class Route(val path: List<Stop>, val minutes: Int, val changes: Set<Int>, val times: List<Int>)

    val stops = mutableListOf<Stop>()
    val legs = mutableListOf<Leg>()
    private val links = mutableMapOf<Stop,MutableList<Leg>>()
    private val sorted: List<Stop>
    private val keys: Map<Stop,String>
    private fun norm(s: String) = s.lowercase().replace('ё','е').replace('д','d').filter { it.isLetterOrDigit() }

    init {
        input.bufferedReader().forEachLine { row ->
            val t = row.split('\t')
            if (t.size == 7) {
                require(t[0].toInt() == stops.size)
                stops.add(Stop(stops.size,t[1],t[2],t[3].toInt(),t[4].toInt(),
                    t[5].toInt(16) or 0xff000000.toInt(),t[6]))
            } else {
                val edge = Leg(stops[t[0].toInt()],stops[t[1].toInt()],t[2].toInt())
                legs.add(edge)
                links.getOrPut(edge.a) { mutableListOf() }.add(edge)
                links.getOrPut(edge.b) { mutableListOf() }.add(Leg(edge.b,edge.a,edge.seconds))
            }
        }
        sorted = stops.sortedBy { it.name.replace('ё','е') }
        keys = stops.associateWith { norm(it.name) + " " + norm(it.title) + " " + norm(it.line) }
    }

    private val landmarks = mapOf(
        "Охотный ряд" to "красная площадь кремль гум манежная площадь",
        "Кропоткинская" to "храм христа спасителя пушкинский музей",
        "Третьяковская" to "третьяковская галерея лаврушинский переулок",
        "Баррикадная" to "московский зоопарк",
        "Спортивная" to "лужники новодевичий монастырь",
        "ВДНХ" to "выставка достижений народного хозяйства музей космонавтики",
        "Комсомольская" to "ленинградский вокзал казанский вокзал ярославский вокзал",
        "Курская" to "курский вокзал", "Киевская" to "киевский вокзал",
        "Павелецкая" to "павелецкий вокзал аэроэкспресс домодедово",
        "Белорусская" to "белорусский вокзал аэроэкспресс шереметьево",
        "Савёловская" to "савёловский вокзал", "Аэропорт Внуково" to "аэропорт внуково vko",
        "Парк Победы" to "поклонная гора музей победы")
    fun landmark(s: Stop) = if(moscow) landmarks[s.name].orEmpty() else ""
    fun search(query: String): List<Stop> {
        val q = norm(query)
        return sorted.filter { keys.getValue(it).contains(q) || (q.length >= 3 && norm(landmark(it)).contains(q)) }.sortedBy { !keys.getValue(it).startsWith(q) }
    }

    // Entering Kievskaya from one western branch requires changing trains for the other.
    private data class State(val stop: Stop, val branch: String = "", val boarding: Boolean = true, val visited: Boolean = false)
    enum class Mode { FAST, FEW_CHANGES, LESS_WALK }
    fun adjacent(stop: Stop) = links.getValue(stop).toList()
    private data class Visit(val state: State, val time: Int, val score: Long)
    @JvmOverloads
    fun route(from: Stop, to: Stop, mode: Mode = Mode.FAST): Route =
        requireNotNull(available(from,to,mode,emptySet()))
    @JvmOverloads fun available(from: Stop,to: Stop,mode: Mode,blocked: Set<String>,via: Stop? = null,avoidLine:String? = null): Route? {
        if (from.key in blocked || to.key in blocked) return null
        val start = State(from,visited = via == null || from == via)
        val elapsed = mutableMapOf(start to 0)
        val queue = PriorityQueue<Visit>(compareBy { it.score })
        val best = mutableMapOf(start to 0L)
        val previous = mutableMapOf<State,State>()
        queue.add(Visit(start,0,0L))
        while (queue.isNotEmpty()) {
            val (here,time,score) = queue.remove()
            if (score != best[here]) continue
            if (here.stop == to && here.visited) {
                val states = generateSequence(here) { previous[it] }.toList().asReversed()
                val path = states.map { it.stop }
                val changes = (1 until path.size).filter {
                    path[it].line != path[it-1].line || switch(states[it-1],path[it])
                }.toSet()
                return Route(path,(time+59)/60,changes,states.map { elapsed.getValue(it) })
            }
            for (leg in links.getValue(here.stop)) {
                if (leg.b.key in blocked) continue
                if (avoidLine!=null && !leg.transfer && leg.a.line==avoidLine) continue
                val branch = when {
                    leg.b.key == "4/Киевская" && western(leg.a) -> leg.a.name
                    leg.b.key == "D4/Солнечная" -> leg.a.name
                    else -> ""
                }
                val next = State(leg.b,branch,leg.transfer,here.visited || leg.b == via)
                val wait = when {
                    leg.transfer -> 0
                    leg.b.key == "D4/Новопеределкино" -> 2400
                    switch(here,leg.b) -> 180
                    here.boarding -> if (here.stop.key == "D4/Новопеределкино") 2400 else here.stop.waitSeconds
                    else -> 0
                }
                val total = time + leg.seconds + wait
                val priority = when (mode) {
                    Mode.FAST -> 0
                    Mode.FEW_CHANGES -> if (leg.transfer || switch(here,leg.b)) 1 else 0
                    Mode.LESS_WALK -> if (leg.transfer) leg.seconds else 0
                }
                val cost = score + leg.seconds + wait + 1_000_000_000L * priority
                if (cost < (best[next] ?: Long.MAX_VALUE)) {
                    elapsed[next] = total
                    previous[next] = here
                    best[next] = cost
                    queue.add(Visit(next,total,cost))
                }
            }
        }
        return null
    }

    // Cumulative timestamps already include platform waits. Keep transfers separate.
    data class Segment(val line:String?,val seconds:Int,val stops:Int)
    fun segments(route:Route):List<Segment> {
        val parts=mutableListOf<Segment>()
        for(i in 1 until route.path.size) {
            val line=route.path[i].line.takeIf { it==route.path[i-1].line }
            val seconds=route.times[i]-route.times[i-1]
            val previous=parts.lastOrNull()
            if(previous!=null && previous.line==line)
                parts[parts.lastIndex]=Segment(line,previous.seconds+seconds,previous.stops+1)
            else parts.add(Segment(line,seconds,1))
        }
        return parts
    }

    private fun western(s: Stop) = s.key == "4/Студенческая" || s.key == "4/Деловой центр"
    private fun switch(here: State,next: Stop): Boolean {
        if (here.branch.isEmpty() || here.branch == next.name) return false
        if (here.stop.key == "D4/Солнечная")
            return here.branch == "Новопеределкино" || next.name == "Новопеределкино"
        return western(next)
    }
}
