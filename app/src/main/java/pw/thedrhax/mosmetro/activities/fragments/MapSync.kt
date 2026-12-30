package pw.thedrhax.mosmetro.activities.fragments

import android.app.*
import android.content.Context
import android.net.*
import androidx.work.*
import java.net.URI
import java.util.concurrent.TimeUnit
import javax.net.ssl.HttpsURLConnection
import pw.thedrhax.mosmetro.R

class MapSync(c: Context, params: WorkerParameters): Worker(c,params) {
    companion object {
        private const val JOB = "metro.map.daily"
        const val BUNDLED_REVISION = 7
        const val DEFAULT = "https://raw.githubusercontent.com/FoxDoCX/WifiMetro/main/updates/manifest.json"
        private val running = java.util.concurrent.atomic.AtomicBoolean()
        fun source(c: Context) = c.getSharedPreferences(JOB,0)
        @Synchronized fun schedule(c: Context,url: String) {
            require(url.isEmpty() || MapDownload.valid(url))
            val prefs = source(c)
            val manager = WorkManager.getInstance(c)
            prefs.edit().putString("url",url).remove("status").remove("checked").putLong("generation",prefs.getLong("generation",0)+1).apply()
            if (url.isEmpty()) manager.cancelUniqueWork(JOB)
            else manager.enqueueUniquePeriodicWork(JOB,ExistingPeriodicWorkPolicy.CANCEL_AND_REENQUEUE,
                PeriodicWorkRequest.Builder(MapSync::class.java,6,TimeUnit.HOURS)
                    .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                    .build())
        }

        private fun notifyUpdate(c: Context) {
            val nm = c.getSystemService(NotificationManager::class.java) ?: return
            if (!source(c).getBoolean("notify",false) || !nm.areNotificationsEnabled()) return
            nm.createNotificationChannel(NotificationChannel("data32","Обновление данных",NotificationManager.IMPORTANCE_LOW))
            try {
                nm.notify(3222,Notification.Builder(c,"data32").setSmallIcon(R.drawable.ic_notification_success)
                    .setContentTitle("WifiMetro · данные обновлены")
                    .setContentText("Новые данные доступны при открытии карты").setAutoCancel(true).build())
            } catch (_: SecurityException) { }
        }

        internal fun prepare(c: Context,old: MapPack,fetch: (String,Int)->ByteArray): ByteArray? {
            val manifest = fetch("manifest.json",32768)
            val feed = DataFeed.verify(manifest,c.assets.open("map.pub").use { it.readBytes() })
            feed.compare(old.feed)
            if (old.feed?.revision==feed.revision) return null
            return feed.assemble(old,fetch)
        }

        internal fun local(c: Context): String {
            val active = MapPack.current(c)
            if ((active.feed?.revision ?: 0) >= BUNDLED_REVISION) return "Установлен пакет №"+active.feed?.revision
            return try {
                val bytes = c.assets.open("offline.wdata").use { it.readBytes() }
                if (MapPack.install(c,bytes,true)) "Установлен пакет №$BUNDLED_REVISION из приложения"
                else "Пакет уже установлен"
            } catch (_: Exception) { "Пакет не применён. Текущие данные сохранены" }
        }

        internal fun check(c: Context,url: String,stop: ()->Boolean): String {
            val prefs = source(c)
            if (!MapDownload.valid(url)) return "Нужна прямая HTTPS-ссылка"
            if (!running.compareAndSet(false,true)) return "Проверка уже идёт"
            val generation = prefs.getLong("generation",0)
            fun result(text: String): String {
                if (prefs.getLong("generation",0)==generation)
                    prefs.edit().putString("status",text).putLong("checked",System.currentTimeMillis()).apply()
                return text
            }
            try {
                val cm = c.getSystemService(ConnectivityManager::class.java) ?: return result("Нет сети")
                val network = cm.activeNetwork ?: return result("Нет сети. Данные сохранены")
                fun fetch(uri: URI,limit: Int): ByteArray {
                    val capabilities = cm.getNetworkCapabilities(network) ?: throw java.io.IOException()
                    if (prefs.getBoolean("wifi",true) && !capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI))
                        throw WifiRequired()
                    if (stop() || network!=cm.activeNetwork) throw java.io.IOException()
                    val conn = network.openConnection(uri.toURL()) as HttpsURLConnection
                    return try {
                        conn.instanceFollowRedirects = false
                        conn.useCaches = false
                        conn.connectTimeout = 10000
                        conn.readTimeout = 15000
                        if (conn.responseCode!=200) throw HttpStatus(conn.responseCode)
                        require(conn.contentLengthLong<=limit)
                        conn.inputStream.use { MapDownload.read(it,limit) }
                    } finally { conn.disconnect() }
                }
                val old = MapPack.current(c)
                val uri = URI(url)
                val bytes = if (url.endsWith(".wmap")) fetch(uri,4000000)
                    else prepare(c,old) { name,limit -> fetch(uri.resolve(name),limit) }
                if (url==DEFAULT && !stop()) {
                    // Missing status metadata must not prevent a verified map update.
                    try { SourceDates.refresh(c,::fetch) } catch (_: Exception) { }
                }
                synchronized(Companion) {
                    if (stop() || prefs.getLong("generation",0)!=generation || old!==MapPack.current(c))
                        return "Проверка отменена"
                    if (bytes!=null && MapPack.install(c,bytes,true)) {
                        notifyUpdate(c)
                        return result("Данные обновлены. Откройте карту заново")
                    }
                    return result("Данные актуальны")
                }
            } catch (_: WifiRequired) { return result("Ожидание Wi-Fi") }
              catch (e: HttpStatus) {
                  if (e.code==404 && url==DEFAULT) synchronized(Companion) {
                      if (stop() || prefs.getLong("generation",0)!=generation) return "Проверка отменена"
                      return result("GitHub · файл не найден (404). "+local(c)+". Онлайн-версия не проверена")
                  }
                  return result("Недоступен источник · HTTP "+e.code)
              }
              catch (_: java.io.IOException) { return result("Ошибка загрузки. Данные сохранены") }
              catch (_: Exception) { return result("Неверная подпись, версия или содержимое") }
            finally { running.set(false) }
        }
    }
    private class HttpStatus(val code: Int): Exception()
    private class WifiRequired: Exception()
    override fun doWork(): Result {
        val c = applicationContext
        val url = source(c).getString("url","").orEmpty()
        Updates.alert(c)
        if (url.isNotEmpty()) check(c,url) { isStopped }
        return Result.success()
    }
}
