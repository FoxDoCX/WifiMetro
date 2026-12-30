package pw.thedrhax.mosmetro.activities.fragments

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.preference.PreferenceManager
import androidx.work.*
import java.util.concurrent.TimeUnit

class ProfileSync(c: Context, args: WorkerParameters): Worker(c,args) {
    companion object {
        private const val JOB = "wifi.profiles.daily"
        @JvmStatic fun schedule(c: Context, enabled: Boolean) {
            val manager = WorkManager.getInstance(c)
            if (!enabled) manager.cancelUniqueWork(JOB)
            else manager.enqueueUniquePeriodicWork(JOB,ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequest.Builder(ProfileSync::class.java,1,TimeUnit.DAYS)
                    .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                    .build())
        }
    }

    override fun doWork(): Result {
        val c = applicationContext
        val prefs = PreferenceManager.getDefaultSharedPreferences(c)
        if (!prefs.getBoolean("wifi_auto_profiles",false)) return Result.success()
        val cm = c.getSystemService(ConnectivityManager::class.java) ?: return Result.retry()
        val network = cm.activeNetwork ?: return Result.retry()
        val caps = cm.getNetworkCapabilities(network) ?: return Result.retry()
        if (!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) return Result.retry()
        val message = try {
            WifiProfiles.updateOn(c,network) { !isStopped && prefs.getBoolean("wifi_auto_profiles",false) }
        } catch (_: java.io.IOException) {
            if (runAttemptCount<2) return Result.retry()
            "Источник недоступен"
        } catch (_: Exception) { "Пакет не принят" }
        val time = java.text.DateFormat.getDateTimeInstance(3,3).format(java.util.Date())
        prefs.edit().putString("profiles_auto_result","$time · $message").apply()
        return Result.success()
    }
}
