package pw.thedrhax.mosmetro.activities.fragments

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.location.*
import android.os.SystemClock
import android.widget.Toast

internal class MapLocation(private val map: android.view.View, private val position: (Location?,Boolean) -> String) : LocationListener {
    private val c = map.context
    private val manager = c.getSystemService(LocationManager::class.java)
    private val fine = Manifest.permission.ACCESS_FINE_LOCATION
    private val coarse = Manifest.permission.ACCESS_COARSE_LOCATION
    private var listening = false
    private var focusNext = false
    private var waiting = false
    private var newest = 0L
    private val timeout = Runnable {
        if (focusNext && map.isShown) message("Нет свежих координат. Повторите на поверхности")
        focusNext = false
    }
    private val expire = Runnable { position(null,false) }
    private fun message(s: String) = Toast.makeText(c,s,Toast.LENGTH_LONG).show()
    private fun permitted() = c.checkSelfPermission(coarse)==PERMISSION_GRANTED ||
        c.checkSelfPermission(fine)==PERMISSION_GRANTED

    fun center(a: Activity?) {
        if (!permitted()) {
            waiting = true
            a?.requestPermissions(arrayOf(fine,coarse),3233)
            return
        }
        start(true)
    }
    fun resume() {
        if (!map.isShown) return
        val requested = waiting
        waiting = false
        if (requested && !permitted()) {
            message("Разрешите геолокацию в настройках Android для WifiMetro")
            return
        }
        start(requested)
    }
    fun stop() {
        if (listening) manager?.removeUpdates(this)
        listening = false
        focusNext = false
        map.removeCallbacks(timeout)
        map.removeCallbacks(expire)
        position(null,false)
    }
    @android.annotation.SuppressLint("MissingPermission")
    private fun start(center: Boolean) {
        if (!permitted() || manager==null) return
        if (center) {
            if (!listening) message("Определяем местоположение…")
            focusNext = true
            map.removeCallbacks(timeout)
            map.postDelayed(timeout,20000)
        }
        val providers = listOf("gps","network").filter {
            (it!="gps" || c.checkSelfPermission(fine)==PERMISSION_GRANTED) && manager.isProviderEnabled(it)
        }
        if (providers.isEmpty()) {
            if (center) message("Включите геолокацию телефона или разрешите точное местоположение")
            stop()
            return
        }
        try {
            if (!listening) {
                for (provider in providers) {
                    manager.requestLocationUpdates(provider,5000L,0f,this)
                    listening = true
                }
            }
            providers.mapNotNull { manager.getLastKnownLocation(it) }
                .maxByOrNull { it.elapsedRealtimeNanos }?.let { onLocationChanged(it) }
        } catch (_: SecurityException) { stop() }
          catch (_: IllegalArgumentException) { stop() }
    }
    override fun onLocationChanged(loc: Location) {
        val age = (SystemClock.elapsedRealtimeNanos()-loc.elapsedRealtimeNanos)/1000000
        if (!listening || !map.isShown || age !in 0L..60000L || !loc.hasAccuracy() ||
            loc.elapsedRealtimeNanos<newest) return
        newest = loc.elapsedRealtimeNanos
        val feedback = position(loc,focusNext)
        if (focusNext) message(feedback)
        focusNext = false
        map.removeCallbacks(timeout)
        map.removeCallbacks(expire)
        map.postDelayed(expire,61000-age)
    }
    override fun onProviderDisabled(provider: String) { position(null,false) }
    override fun onProviderEnabled(provider: String) {}
    override fun onStatusChanged(provider: String,status: Int,extras: android.os.Bundle?) {}
}
