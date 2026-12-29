package pw.thedrhax.mosmetro.activities.fragments

import android.content.Context
import android.util.AtomicFile
import java.io.*
import java.security.*
import java.security.spec.X509EncodedKeySpec

internal class MapPack private constructor(val version: Int, private val files: Map<String,ByteArray>,
        val feed: DataFeed? = null,val raw: Map<String,ByteArray> = emptyMap()) {
    fun travel(c: Context) = TravelData(listOf("tariffs.json","closures.json").associateWith { name ->
        open(c,name).use { it.readBytes() }
    })
    val installed get() = this !== bundled
    fun open(c: Context,name: String): InputStream = files[name]?.inputStream() ?: c.assets.open(name)

    companion object {
        private fun storage(c: Context) = AtomicFile(File(c.noBackupFilesDir,"metro.wmap"))
        private val bundled = MapPack(3,emptyMap())
        @Volatile private var cached: MapPack? = null
        @Synchronized fun current(c: Context): MapPack = cached ?: run {
            val pack = try {
                parse(c,storage(c).readFully())
            } catch (_: Exception) { bundled }
            cached = pack
            pack
        }
        private fun parse(c: Context, bytes: ByteArray): MapPack {
            require(bytes.size in 277..DataFeed.LIMIT)
            if (DataInputStream(bytes.inputStream()).readInt()==DataFeed.MAGIC) {
                val (feed,raw) = DataFeed.unpack(bytes,c.assets.open("map.pub").use { it.readBytes() })
                val maps = feed.decode(raw)
                return validate(c,feed.parts.getValue("metro.wmap").version,maps,feed,raw)
            }
            require(bytes.size<=4000000)
            val key = c.assets.open("map.pub").use { it.readBytes() }
            val verifier = Signature.getInstance("SHA256withRSA")
            verifier.initVerify(KeyFactory.getInstance("RSA").generatePublic(X509EncodedKeySpec(key)))
            verifier.update(bytes,0,bytes.size-256)
            require(verifier.verify(bytes,bytes.size-256,256))
            val data = DataInputStream(bytes.inputStream(0,bytes.size-256))
            val version = data.readInt()
            require(version > bundled.version)
            val files = listOf("metro.tsv","city.bin","guide.tsv","OSM.txt","amenities.tsv").associateWith {
                val size = data.readInt()
                require(size in 1..data.available())
                ByteArray(size).also { data.readFully(it) }
            }
            val maps = files.toMutableMap()
            if (data.available()>0) {
                val n = data.readInt()
                require(n in 1..data.available())
                maps["times.tsv"] = ByteArray(n).also { data.readFully(it) }
            }
            require(data.available()==0 && "times.tsv" in maps)
            return validate(c,version,maps)
        }
        private fun validate(c: Context,version: Int,maps: Map<String,ByteArray>,feed: DataFeed? = null,
                             raw: Map<String,ByteArray> = emptyMap()): MapPack {
            val files = maps
            val net = MetroNetwork(files.getValue("metro.tsv").inputStream())
            require(net.stops.isNotEmpty() && net.stops.all { it == net.stops[it.id] && net.adjacent(it).isNotEmpty() })
            MetroBackdrop(false,files.getValue("city.bin").inputStream(),net.stops.size)
            val seen = mutableSetOf(net.stops.first())
            val queue = java.util.ArrayDeque(seen)
            while (queue.isNotEmpty()) {
                net.adjacent(queue.remove()).forEach { if (seen.add(it.b)) queue.add(it.b) }
            }
            require(seen.size==net.stops.size && net.legs.all { it.seconds in 1..86400 })
            val arrivals = mutableSetOf<Pair<Int,Int>>()
            files.getValue("guide.tsv").inputStream().bufferedReader().forEachLine { line ->
                val cells = line.split('\t')
                val stop = net.stops[cells[0].toInt()]
                val prev = net.stops[cells[1].toInt()]
                val links = net.adjacent(stop)
                require(links.any { !it.transfer && it.b==prev } && arrivals.add(stop.id to prev.id))
                for (cell in cells.drop(2)) {
                    require(cell.length>=3 && cell[0] in "FCMBU" && cell[1]==':')
                    for (item in cell.drop(2).split(',')) if (item.startsWith("@")) {
                        val target = item.drop(1).toInt()
                        require(links.any { it.transfer && it.b.id==target })
                    }
                }
            }
            require(arrivals.size==net.legs.count { !it.transfer }*2)
            files.getValue("amenities.tsv").inputStream().bufferedReader().forEachLine {
                require(it.substringBefore('\t').toInt() in net.stops.indices)
            }
            val keys = net.stops.associateBy { it.key }
            val recorded = mutableSetOf<Pair<String,String>>()
            val stamp = Regex("(?:[01][0-9]|2[0-3]):[0-5][0-9]")
            maps.getValue("times.tsv").inputStream().bufferedReader().forEachLine { row ->
                val t = row.split('\t')
                require(t.size==7 && t.subList(2,6).all { stamp.matches(it) })
                require(recorded.add(t[0] to t[1]))
                require(net.adjacent(keys.getValue(t[0])).any { !it.transfer && it.b.key==t[1] })
            }
            val pack = MapPack(version,maps,feed,raw)
            if (feed!=null) pack.travel(c).validate(keys.keys)
            return pack
        }
        @Synchronized fun install(c: Context,bytes: ByteArray,allowSame: Boolean = false): Boolean {
            val pack = parse(c,bytes)
            val old = current(c)
            if (pack.feed!=null) {
                pack.feed.compare(old.feed)
                require(pack.version>=old.version)
                if (pack.feed.revision==old.feed?.revision) return false
            } else {
                require(old.feed==null)
                if (allowSame && pack.version == old.version) return false
                require(pack.version > old.version)
            }
            val store = storage(c)
            val out = store.startWrite()
            try {
                out.write(bytes)
                store.finishWrite(out)
            } catch (e: Exception) {
                store.failWrite(out)
                throw e
            }
            cached = pack
            runCatching { Updates.record(c,old,pack) }
            return true
        }
        @Synchronized fun revert(c: Context) {
            storage(c).delete()
            cached = bundled
        }
    }
}
