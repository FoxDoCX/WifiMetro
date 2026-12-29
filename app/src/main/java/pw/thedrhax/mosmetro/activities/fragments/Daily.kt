package pw.thedrhax.mosmetro.activities.fragments

import android.app.*
import android.content.Context
import android.net.TrafficStats
import pw.thedrhax.mosmetro.R

object RadioStats {
    private fun store(c: Context) = c.getSharedPreferences("radio34",0)
    private fun bytes(c:Context): Long {
        if(android.os.Build.VERSION.SDK_INT>=31){
            val cm=c.getSystemService(android.net.ConnectivityManager::class.java) ?: return -1
            val network=cm.activeNetwork ?: return -1
            val caps=cm.getNetworkCapabilities(network) ?: return -1
            if(!caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) || caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_VPN)) return -1
            val iface=cm.getLinkProperties(network)?.interfaceName ?: return -1
            val rx=TrafficStats.getRxBytes(iface)
            val tx=TrafficStats.getTxBytes(iface)
            return if(rx>=0 && tx>=0) rx+tx else -1
        }
        val v = listOf(TrafficStats.getTotalRxBytes(),TrafficStats.getTotalTxBytes(),
            TrafficStats.getMobileRxBytes(),TrafficStats.getMobileTxBytes())
        return if(v.any { it<0 }) -1 else v[0]+v[1]-v[2]-v[3]
    }
    @JvmStatic fun baseline(c:Context) = bytes(c)
    @JvmStatic fun record(c: Context, duration: Long, base: Long, delay: Long, ok: Boolean) {
        val p = store(c)
        val end = bytes(c)
        val edit = p.edit().putLong("checks",p.getLong("checks",0)+1)
            .putLong("delay",delay).putLong("when",System.currentTimeMillis())
        if(ok){
            edit.putLong("time",p.getLong("time",0)+duration)
            if(base>=0 && end>=base) edit.putLong("bytes",p.getLong("bytes",0)+end-base)
        } else edit.putLong("drops",p.getLong("drops",0)+1)
        edit.apply()
    }
    fun report(c: Context): String {
        val p=store(c)
        fun n(k:String)=p.getLong(k,0)
        if(n("checks")==0L) return "Wi-Fi · пока нет замеров службы"
        val source=if(android.os.Build.VERSION.SDK_INT>=31) "Трафик Wi-Fi" else "Немобильный трафик"
        val traffic = if(p.contains("bytes")) "≈ %.1f МБ".format(n("bytes")/1048576.0) else "нет данных"
        return "Wi-Fi · контроль соединения\n"+n("time")/60000+" мин · проверок "+n("checks")+" · сбоев "+n("drops")+
            "\nПоследняя проверка · "+n("delay")+" мс · "+java.text.DateFormat.getDateTimeInstance().format(java.util.Date(n("when")))+
            "\n$source за успешные интервалы · "+traffic+"\nВозможная экономия мобильного трафика · оценка"
    }
}

object Crowd {
    fun estimate(p:android.content.SharedPreferences,station:String,day:Int,hour:Int):String? {
        val levels=listOf("свободно","средне","тесно")
        val values=(1..7).filter { (it<=5)==(day<=5) }.mapNotNull { d ->
            p.getInt("crowd:$station:$d:$hour",-1).takeIf { it in 0..2 }
        }
        if(values.isEmpty()) return null
        val index=(values.average()+0.5).toInt()
        return levels[index]+" · личных отметок "+values.size
    }
}

internal object Updates {
    fun record(c: Context,old: MapPack,pack: MapPack){
        val prefs=MapSync.source(c)
        val names=listOf("карта","тарифы","расписание","пересадки","закрытия")
        val parts=DataFeed.names.mapIndexedNotNull { i,file ->
            val v=pack.feed?.parts?.get(file)?.version
            if(v!=old.feed?.parts?.get(file)?.version || i==0 && old.version!=pack.version) names[i] else null
        }
        val entry=java.text.SimpleDateFormat("dd.MM.yy HH:mm",java.util.Locale.ROOT).format(java.util.Date())+
            " · №"+(pack.feed?.revision ?: pack.version)+" · "+parts.joinToString()
        prefs.edit().putString("changes34",(listOf(entry)+prefs.getString("changes34","").orEmpty().lines()).take(12).joinToString("\n")).apply()
        alert(c)
        TravelWidget.refresh(c)
    }
    fun schedule(c:Context) {
        val manager=androidx.work.WorkManager.getInstance(c)
        val name="metro.local.closures"
        if(c.getSharedPreferences("metro",0).getBoolean("starAlert",false)){
            manager.enqueueUniquePeriodicWork(name,androidx.work.ExistingPeriodicWorkPolicy.KEEP,
                androidx.work.PeriodicWorkRequest.Builder(ClosureCheck::class.java,15,java.util.concurrent.TimeUnit.MINUTES).build())
        } else manager.cancelUniqueWork(name)
        alert(c)
    }
    @Synchronized fun alert(c: Context,active:List<TravelData.Closure>?=null){
        val p=c.getSharedPreferences("metro",0)
        val nm=c.getSystemService(NotificationManager::class.java) ?: return
        if(!p.getBoolean("starAlert",false)){
            if(p.contains("sent34")){
                nm.cancel(3410)
                p.edit().remove("sent34").apply()
            }
            return
        }
        if(!nm.areNotificationsEnabled()) return
        val keys=p.getStringSet("stars",emptySet()).orEmpty()
        val text=(active ?: MapPack.current(c).travel(c).active()).filter { it.key in keys }.map { it.key }.sorted().joinToString()
        if(text==p.getString("sent34","")) return
        if(text.isEmpty()) nm.cancel(3410) else {
            nm.createNotificationChannel(NotificationChannel("star34","Закрытия станций",NotificationManager.IMPORTANCE_DEFAULT))
            try {
                nm.notify(3410,Notification.Builder(c,"star34").setSmallIcon(R.drawable.ic_notification_success)
                    .setContentTitle("Закрыто · избранные станции").setContentText(text)
                    .setStyle(Notification.BigTextStyle().bigText(text)).setAutoCancel(true).build())
            } catch(_:SecurityException){return}
        }
        p.edit().putString("sent34",text).apply()
    }
}

class ClosureCheck(c:Context,params:androidx.work.WorkerParameters):androidx.work.Worker(c,params){
    override fun doWork():Result{
        Updates.alert(applicationContext)
        TravelWidget.refresh(applicationContext)
        return Result.success()
    }
}
