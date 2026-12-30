package pw.thedrhax.mosmetro.activities.fragments

import android.content.Context
import android.util.AtomicFile
import org.json.JSONObject
import pw.thedrhax.mosmetro.authenticator.providers.MetroPortal
import java.security.KeyFactory
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import javax.net.ssl.HttpsURLConnection

/** A signed file may add landing paths only. Hosts and code stay in the APK. */
object WifiProfiles {
    const val LIMIT = 32768
    @Volatile var revision = 0
        private set
    private fun file(c: Context) = PortalStore(AtomicFile(c.noBackupFilesDir.resolve("portals.wifi")),key(c))
    private fun key(c: Context) = c.assets.open("map.pub").use { it.readBytes() }

    fun verify(bytes: ByteArray, key: ByteArray): Pair<Int,MetroPortal> {
        require(bytes.size in 1..LIMIT)
        val envelope = JSONObject(bytes.toString(Charsets.UTF_8))
        val body = Base64.getDecoder().decode(envelope.getString("signed"))
        val verifier = Signature.getInstance("SHA256withRSA")
        verifier.initVerify(KeyFactory.getInstance("RSA").generatePublic(X509EncodedKeySpec(key)))
        verifier.update(body)
        require(verifier.verify(Base64.getDecoder().decode(envelope.getString("signature"))))
        val spec = JSONObject(body.toString(Charsets.UTF_8))
        require(spec.getString("format") == "WifiMetroPortals1" && spec.length()==3)
        val version = spec.get("revision") as Int
        require(version>0)
        val paths = spec.getJSONArray("paths")
        require(paths.length()<=32)
        val aliases = mutableMapOf<String,String>()
        for (i in 0 until paths.length()) {
            val row = paths.getJSONObject(i)
            val path = row.getString("path")
            val city = row.getString("city")
            require(row.length()==2 && city in setOf("msk","spb"))
            require(path.matches(Regex("/(?:[a-z0-9_-]{1,32}/)?[a-z0-9_-]{1,32}")))
            require(path.substringBeforeLast('/').let { it.isEmpty() || it=="/spb" && city=="spb" || it=="/metro" && city=="msk" })
            require(path !in setOf("/auth","/new","/metro","/spb","/spb/new"))
            require(path.substringAfterLast('/') !in setOf("identification","gapi","login","logout","init","check"))
            require(aliases.put(path,city)==null)
        }
        return version to MetroPortal(aliases)
    }

    @Synchronized @JvmStatic fun load(c: Context) {
        val store = file(c)
        runCatching {
            val (version,table) = store.read()
            MetroPortal.activate(table)
            revision = version
        }
    }

    @Synchronized fun install(c: Context, bytes: ByteArray): Boolean {
        val (version,table) = file(c).replace(bytes,revision) ?: return false
        MetroPortal.activate(table)
        revision = version
        return true
    }

    @Throws(java.io.IOException::class)
    fun update(c: Context): String = updateOn(c,null) { true }

    fun updateOn(c: Context, network: android.net.Network?, allowed: () -> Boolean): String {
        val url = java.net.URL(MapSync.DEFAULT.substringBeforeLast("/") + "/portals.wifi")
        val conn = (network?.openConnection(url) ?: url.openConnection()) as HttpsURLConnection
        try {
            conn.instanceFollowRedirects = false
            conn.connectTimeout = 8000
            conn.readTimeout = 10000
            if (conn.responseCode==404) return "Пакет ещё не опубликован"
            check(conn.responseCode==200)
            val bytes = conn.inputStream.use { MapDownload.read(it,LIMIT) }
            check(allowed())
            return if (install(c,bytes)) "Профили обновлены" else "Установлена последняя версия"
        } finally { conn.disconnect() }
    }
}

/** One writer under WifiProfiles' lock. A failed verification never opens the file for writing. */
class PortalStore(private val store: AtomicFile, private val publicKey: ByteArray) {
    fun read() = WifiProfiles.verify(store.openRead().use {
        MapDownload.read(it,WifiProfiles.LIMIT)
    },publicKey)

    fun replace(bytes: ByteArray, current: Int): Pair<Int,MetroPortal>? {
        val verified = WifiProfiles.verify(bytes,publicKey)
        if (verified.first==current) {
            require(store.readFully().contentEquals(bytes))
            return null
        }
        require(verified.first>current)
        val out = store.startWrite()
        try {
            out.write(bytes)
            store.finishWrite(out)
        } catch (ex: Exception) {
            store.failWrite(out)
            throw ex
        }
        check(store.readFully().contentEquals(bytes))
        return verified
    }
}
