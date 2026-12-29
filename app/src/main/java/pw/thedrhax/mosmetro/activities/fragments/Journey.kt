package pw.thedrhax.mosmetro.activities.fragments

import android.app.*
import android.content.*
import android.os.SystemClock
import pw.thedrhax.mosmetro.R
import pw.thedrhax.mosmetro.activities.SettingsActivity

internal class TripClock(val times: List<Int>, private val now: () -> Long) {
    private val started = now()
    private var base = started
    private var pausedMillis = 0L
    val activeSeconds get() = ((held ?: now())-started-pausedMillis)/1000L
    private var held: Long? = null
    val paused get() = held != null
    val elapsed get() = (((held ?: now())-base)/1000).toInt().coerceIn(0,times.last())
    val index get() = times.indexOfLast { it <= elapsed }.coerceAtLeast(0)
    fun warningSeconds(target: Int, advance: Int): Int =
        (times[(target-advance).coerceAtLeast(0)]-elapsed).coerceAtLeast(1)
    fun jump(index: Int) { base = (held ?: now())-times[index.coerceIn(times.indices)]*1000L }
    fun toggle() {
        val t = now()
        val frozen = held
        if (frozen == null) held = t else {
            pausedMillis += t-frozen
            base += t-frozen
            held = null
        }
    }
}

class Journey : BroadcastReceiver() {
    override fun onReceive(c: Context, intent: Intent) {
        val prefs = c.getSharedPreferences("trip",0)
        if (intent.getLongExtra("token",-1) != prefs.getLong("token",0)) return
        if (intent.hasExtra("step")) {
            if (intent.getIntExtra("index",-1)==position) action?.invoke(intent.getIntExtra("step",0))
            return
        }
        if (SystemClock.elapsedRealtime()-intent.getLongExtra("due",0) > 90000L) return
        show(c,intent.getStringExtra("text") ?: return,0)
    }

    companion object {
        internal var action: ((Int)->Unit)? = null
        private var position = -1
        internal fun progress(c: Context, route: MetroNetwork.Route, clock: TripClock) {
            position = clock.index
            TravelWidget.trip(c,if (clock.paused) "Пауза" else route.path.getOrNull(position+1)?.name)
            val left = route.times.last()-clock.elapsed
            val next = position+1
            if (left<=0 || clock.paused || next !in route.path.indices) return
            val change = route.changes.firstOrNull { it > next }
            show(c,(if (next in route.changes) "Пересадка → " else "Далее · ")+route.path[next].name+
                (change?.let { " · пересадка на "+route.path[it].line } ?: " · до "+route.path.last().name),left)
        }
        private const val ID = 3211
        private fun show(c: Context, text: String, left: Int) {
            val nm = c.getSystemService(NotificationManager::class.java) ?: return
            if (!nm.areNotificationsEnabled()) return
            val channel = if (left > 0) "trip32" else "tripAlert32"
            nm.createNotificationChannel(NotificationChannel(channel,if (left > 0) "В пути" else "Пересадки",
                if (left > 0) NotificationManager.IMPORTANCE_LOW else NotificationManager.IMPORTANCE_HIGH).apply {
                enableVibration(left == 0)
            })
            val b = Notification.Builder(c,channel).setSmallIcon(R.drawable.ic_notification_success)
                .setContentTitle("WifiMetro · В пути").setContentText(text)
                .setVisibility(Notification.VISIBILITY_PRIVATE)
                .setContentIntent(PendingIntent.getActivity(c,ID,Intent(c,SettingsActivity::class.java)
                    .setAction(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER),PendingIntent.FLAG_IMMUTABLE))
                .setTimeoutAfter(if (left > 0) left*1000L else 90000L)
            if (left > 0) b.setWhen(System.currentTimeMillis()+left*1000L).setUsesChronometer(true).setChronometerCountDown(true)
            if (left > 0) {
                b.setOnlyAlertOnce(true).setOngoing(true)
                val token = c.getSharedPreferences("trip",0).getLong("token",0)
                for ((step,name) in listOf(-1 to "Назад",1 to "Далее",0 to "Стоп")) {
                    if (step < 0 && position == 0) continue
                    val cmd = Intent(c,Journey::class.java).setAction("trip.$token.$position.$step")
                        .putExtra("token",token).putExtra("index",position).putExtra("step",step)
                    val tap = PendingIntent.getBroadcast(c,ID,cmd,PendingIntent.FLAG_IMMUTABLE)
                    b.addAction(Notification.Action.Builder(null,name,tap).build())
                }
            }
            try { nm.notify(if (left > 0) ID else ID+1,b.build()) } catch (_: SecurityException) { }
        }

        internal fun reset(c: Context, route: MetroNetwork.Route? = null, clock: TripClock? = null) {
            val prefs = c.getSharedPreferences("trip",0)
            val token = prefs.getLong("token",0)+1
            val am = c.getSystemService(AlarmManager::class.java) ?: return
            for (i in 0 until prefs.getInt("count",0)) {
                PendingIntent.getBroadcast(c,i,Intent(c,Journey::class.java),
                    PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE)?.let { am.cancel(it); it.cancel() }
            }
            prefs.edit().putLong("token",token).putInt("count",0).apply()
            c.getSystemService(NotificationManager::class.java)?.apply { cancel(ID); cancel(ID+1) }
            if (route == null || clock == null || clock.paused || clock.elapsed >= route.times.last()) {
                TravelWidget.trip(c,if (clock?.paused==true) "Пауза" else null)
                return
            }
            progress(c,route,clock)
            val advance = if (c.getSharedPreferences("metro",0).getBoolean("early",false)) 2 else 1
            val targets = (route.changes.map { it-1 } + route.path.lastIndex).distinct().filter { it > clock.index }
            prefs.edit().putInt("count",targets.size).apply()
            targets.forEachIndexed { i,k ->
                val seconds = clock.warningSeconds(k,advance)
                val due = SystemClock.elapsedRealtime()+seconds*1000L
                val title = if (k == route.path.lastIndex) "Скоро выход" else "Скоро пересадка"
                val intent = Intent(c,Journey::class.java).putExtra("token",token).putExtra("due",due)
                    .putExtra("text",title+" · "+route.path[k].name+" (по расчёту)")
                val pending = PendingIntent.getBroadcast(c,i,intent,PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
                am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP,due,pending)
            }
        }
    }
}
