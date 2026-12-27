package pw.thedrhax.mosmetro.activities.fragments

import org.json.JSONArray
import org.json.JSONObject
import java.io.*
import java.security.*
import java.security.spec.X509EncodedKeySpec
import java.time.*
import java.util.Base64

internal class TravelData(val files: Map<String,ByteArray>) {
    private fun json(name: String) = JSONArray(files.getValue(name).toString(Charsets.UTF_8))
    private val rates = json("tariffs.json").let { a ->
        require(a.length() in 1..100)
        List(a.length()) {
            val row = a.getJSONObject(it)
            val outer = row.getJSONArray("outer")
            TravelRules.Rate(LocalDate.parse(row.getString("start")),row.getInt("city"),row.getInt("suburb"),
                row.getInt("normal"),row.getInt("extended"),(0 until outer.length()).map { i -> outer.getString(i) }.toSet())
        }.also { items ->
            require(items.zipWithNext().all { it.first.start < it.second.start })
            require(items.all { it.city in 1..10000 && it.suburb in it.city..10000 &&
                it.normal in 1..1440 && it.extended in it.normal..1440 })
        }
    }
    fun rate() = TravelRules.active(rates,Instant.now())
    fun upcoming() = rates.firstOrNull { it.start > rate().start }
    data class Closure(val key: String,val start: Instant,val end: Instant,val note: String)
    private val closures = json("closures.json").let { a ->
        require(a.length()<=2000)
        List(a.length()) {
            val row = a.getJSONObject(it)
            Closure(row.getString("station"),Instant.parse(row.getString("from")),
                Instant.parse(row.getString("until")),row.getString("reason")).also { item ->
                require(item.end>item.start && item.note.length in 1..180)
            }
        }
    }
    fun active(now: Instant = Instant.now()) = closures.filter { now>=it.start && now<it.end }
    fun validate(keys: Set<String>) {
        require(!rates.first().start.isAfter(LocalDate.now(ZoneId.of("Europe/Moscow"))))
        require(closures.all { it.key in keys })
        require(rates.all { keys.containsAll(it.outerKeys.orEmpty()) })
    }
}

internal class DataFeed private constructor(val manifest: ByteArray, val revision: Int,
                                           val parts: Map<String,Part>) {
    data class Part(val version: Int,val hash: String,val length: Int)
    companion object {
        const val MAGIC = 0x574d3332
        const val LIMIT = 8000000
        val names = listOf("metro.wmap","tariffs.json","schedule.json","transfers.json","closures.json")
        fun verify(bytes: ByteArray,key: ByteArray): DataFeed {
            require(bytes.size in 1..32768)
            val obj = JSONObject(bytes.toString(Charsets.UTF_8))
            val body = Base64.getDecoder().decode(obj.getString("signed"))
            val signature = Signature.getInstance("SHA256withRSA")
            signature.initVerify(KeyFactory.getInstance("RSA").generatePublic(X509EncodedKeySpec(key)))
            signature.update(body)
            require(signature.verify(Base64.getDecoder().decode(obj.getString("signature"))))
            val spec = JSONObject(body.toString(Charsets.UTF_8))
            require(spec.getString("format")=="WifiMetroData1")
            val revision = spec.getInt("revision")
            val items = spec.getJSONObject("files")
            require(revision>0 && items.length()==names.size)
            val parts = names.associateWith { name ->
                val row = items.getJSONObject(name)
                Part(row.getInt("version"),row.getString("sha256"),row.getInt("bytes")).also {
                    require(it.version>0 && it.length in 1..4000000 && it.hash.matches(Regex("[0-9a-f]{64}")))
                }
            }
            require(parts.values.sumOf { it.length }+bytes.size+8<=LIMIT)
            return DataFeed(bytes,revision,parts)
        }
        fun unpack(bytes: ByteArray,key: ByteArray): Pair<DataFeed,Map<String,ByteArray>> {
            val stream = DataInputStream(bytes.inputStream())
            require(stream.readInt()==MAGIC)
            val size = stream.readInt()
            require(size in 1..32768)
            val feed = verify(ByteArray(size).also { stream.readFully(it) },key)
            val raw = feed.parts.mapValues { (name,part) ->
                ByteArray(part.length).also { stream.readFully(it); feed.check(name,it) }
            }
            require(stream.available()==0)
            return feed to raw
        }
    }
    fun compare(old: DataFeed?) {
        if (old==null) return
        require(revision>=old.revision)
        for ((key,value) in parts) {
            val previous = old.parts.getValue(key)
            require(value.version>previous.version || value==previous)
            if (revision==old.revision) require(value==previous)
        }
    }
    fun check(name: String,bytes: ByteArray) {
        val part = parts.getValue(name)
        require(bytes.size==part.length)
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        require(digest.joinToString("") { "%02x".format(it) }==part.hash)
    }
    fun assemble(old: MapPack,fetch: (String,Int)->ByteArray): ByteArray {
        compare(old.feed)
        val buffer = ByteArrayOutputStream()
        DataOutputStream(buffer).use { data ->
            data.writeInt(MAGIC)
            data.writeInt(manifest.size)
            data.write(manifest)
            for ((name,part) in parts) {
                val bytes = if (old.feed?.parts?.get(name)?.hash==part.hash) old.raw.getValue(name)
                    else fetch(name,part.length)
                check(name,bytes)
                data.write(bytes)
            }
        }
        return buffer.toByteArray()
    }
    fun decode(raw: Map<String,ByteArray>): Map<String,ByteArray> {
        val stream = DataInputStream(raw.getValue("metro.wmap").inputStream())
        val map = linkedMapOf<String,ByteArray>()
        for (name in listOf("metro.tsv","city.bin","OSM.txt","amenities.tsv")) {
            val size = stream.readInt()
            require(size in 1..stream.available())
            map[name] = ByteArray(size).also { stream.readFully(it) }
        }
        require(stream.available()==0)
        for ((file,name) in listOf("schedule.json" to "times.tsv","transfers.json" to "guide.tsv")) {
            val rows = JSONArray(raw.getValue(file).toString(Charsets.UTF_8))
            require(rows.length() in 1..10000)
            map[name] = (0 until rows.length()).joinToString("\n") {
                rows.getString(it).also { line -> require('\n' !in line && '\r' !in line) }
            }.toByteArray()
        }
        for (name in listOf("tariffs.json","closures.json")) map[name] = raw.getValue(name)
        return map
    }
}
