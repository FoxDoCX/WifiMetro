package pw.thedrhax.mosmetro.activities.fragments

import android.app.*
import android.content.*
import android.os.Bundle
import android.widget.Toast
import org.json.*
import pw.thedrhax.mosmetro.activities.SettingsActivity

class TravelFiles : Activity() {
    private val prefs by lazy { getSharedPreferences("metro",0) }
    private val task get() = intent.action
    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        if (saved != null) return
        if (task=="folder") {
            try { startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT_TREE),32) }
            catch (_: ActivityNotFoundException) { finish() }
            return
        }
        val save = task == "backup"
        val picker = Intent(if (save) Intent.ACTION_CREATE_DOCUMENT else Intent.ACTION_OPEN_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE).setType(if (save) "application/json" else "*/*")
        if (save) picker.putExtra(Intent.EXTRA_TITLE,"WifiMetro.json")
        try { startActivityForResult(picker,32) } catch (_: ActivityNotFoundException) { finish() }
    }
    private fun backup() = snapshot(prefs)
    private fun restore(bytes:ByteArray) {
        applySnapshot(prefs,bytes,MetroNetwork(MapPack.current(this).open(this,"metro.tsv")).stops.map { it.key }.toSet())
        Updates.schedule(this)
        TravelWidget.refresh(this)
    }
    companion object {
    fun snapshot(prefs:SharedPreferences): ByteArray {
        val obj = JSONObject().put("format","WifiMetro32")
        for (key in listOf("home","office")) obj.put(key,prefs.getString(key,null))
        val doors = JSONObject()
        for ((key,v) in prefs.all) if(key.startsWith("doors:") && v is Int && v in 1..3) doors.put(key,v)
        obj.put("doors",doors)
        obj.put("stars",JSONArray(prefs.getStringSet("stars",emptySet()).orEmpty().toList()))
        obj.put("font",prefs.getInt("font",100)).put("cityTransparency",prefs.getInt("cityTransparency",35))
        for (key in listOf("oled","dynamic","autoTheme","diagram")) obj.put(key,prefs.getBoolean(key,key=="diagram"))
        for (key in listOf("early","hideD","hideRing","hideText","starAlert")) obj.put(key,prefs.getBoolean(key,false))
        val extras = JSONObject()
        for((k,v) in prefs.all) if(k.startsWith("note:") || k.startsWith("exit:") || k.startsWith("crowd:")) extras.put(k,v)
        obj.put("extras",extras)
        return obj.toString().toByteArray().also { require(it.size<=4194304) }
    }
    fun applySnapshot(prefs:SharedPreferences,bytes:ByteArray,keys:Set<String>) {
        val obj = JSONObject(String(bytes,Charsets.UTF_8))
        require(obj.getString("format")=="WifiMetro32")

        val array = obj.getJSONArray("stars")
        require(array.length() <= keys.size)
        val stars = (0 until array.length()).map { array.getString(it).also { key -> require(key in keys) } }
        val edit = prefs.edit().putStringSet("stars",stars.toSet())
        obj.optJSONObject("doors")?.let { doors ->
            require(doors.length()<=keys.size*6)
            for(key in prefs.all.keys.filter { it.startsWith("doors:") }) edit.remove(key)
            for(key in doors.keys()){
                val ends = key.removePrefix("doors:").split(">")
                require(key.startsWith("doors:") && ends.size==2 && ends.all { it in keys })
                edit.putInt(key,doors.getInt(key).also { require(it in 1..3) })
            }
        }
        for (key in listOf("home","office")) {
            if (obj.has(key)) edit.putString(key,obj.getString(key).also { require(it in keys) }) else edit.remove(key)
        }
        for (key in listOf("oled","dynamic","autoTheme","diagram")) edit.putBoolean(key,obj.getBoolean(key))
        edit.putInt("font",obj.getInt("font").also { require(it in 90..140) })
        edit.putInt("cityTransparency",obj.getInt("cityTransparency").also { require(it in 0..100) })
        for (key in listOf("early","hideD","hideRing","hideText","starAlert")) if(obj.has(key)) edit.putBoolean(key,obj.getBoolean(key))
        if(obj.has("extras")){
            val extras = obj.getJSONObject("extras")
            for(k in prefs.all.keys) if(k.startsWith("note:") || k.startsWith("exit:") || k.startsWith("crowd:")) edit.remove(k)
            for(k in extras.keys()){
                val fields=k.split(':')
                require(fields.size>=2 && fields[1] in keys)
                when(fields[0]){
                    "note","exit" -> {
                        require(fields.size==2 && extras.get(k) is String)
                        edit.putString(k,extras.getString(k))
                    }
                    "crowd" -> {
                        require(fields.size==4 && fields[2].toInt() in 1..7 && fields[3].toInt() in 0..23)
                        edit.putInt(k,extras.getInt(k).also { require(it in 0..2) })
                    }
                    else -> error("Invalid key")
                }
            }
        }
        check(edit.commit())
    }
    }
    override fun onActivityResult(request: Int,result: Int,data: Intent?) {
        super.onActivityResult(request,result,data)
        val uri = data?.data
        if (result != RESULT_OK || uri == null || uri.scheme != "content") { finish(); return }
        fun process() {
            Thread {
                val ok = try {
                    if (task == "folder") {
                        val documents = android.provider.DocumentsContract.getTreeDocumentId(uri)
                        val children = android.provider.DocumentsContract.buildChildDocumentsUriUsingTree(uri,documents)
                        val names = mutableMapOf<String,String>()
                        requireNotNull(contentResolver.query(children,arrayOf("_display_name","document_id"),null,null,null)).use { cursor ->
                            while (cursor.moveToNext()) {
                                val name = cursor.getString(0)
                                if (name=="manifest.json" || name in DataFeed.names)
                                    require(names.put(name,cursor.getString(1))==null)
                            }
                        }
                        val old = MapPack.current(this)
                        val bytes = MapSync.prepare(this,old) { name,max ->
                            val file = android.provider.DocumentsContract.buildDocumentUriUsingTree(uri,names.getValue(name))
                            requireNotNull(contentResolver.openInputStream(file)).use { MapDownload.read(it,max) }
                        }
                        if (bytes!=null) check(MapPack.install(this,bytes))
                    } else if (task == "backup") {
                        val payload=backup()
                        requireNotNull(contentResolver.openOutputStream(uri,"wt")).use { it.write(payload) }
                    } else {
                        val max = if (task=="profiles") WifiProfiles.LIMIT else if (task == "map") DataFeed.LIMIT else 4194304
                        val bytes = requireNotNull(contentResolver.openInputStream(uri)).use { MapDownload.read(it,max) }
                        if (task=="profiles") WifiProfiles.install(this,bytes) else if (task == "map") check(MapPack.install(this,bytes)) else restore(bytes)
                    }
                    true
                } catch (_: Exception) { false }
                runOnUiThread {
                    Toast.makeText(this,if (ok) "Готово" else "Ошибка файла, подписи или версии",Toast.LENGTH_LONG).show()
                    if (ok && task != "backup" && task != "profiles") startActivity(Intent(this,SettingsActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP).putExtra("metroQuick",if (task=="restore") "tools" else "updates"))
                    finish()
                }
            }.start()
        }
        if (task == "restore") AlertDialog.Builder(this).setMessage("Заменить избранное, Дом, Работу, заметки, отметки и настройки карты?")
            .setPositiveButton(android.R.string.ok) { _,_ -> process() }
            .setNegativeButton(android.R.string.cancel) { _,_ -> finish() }.setOnCancelListener { finish() }.show()
        else process()
    }
}
