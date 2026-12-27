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
    private fun backup(): ByteArray {
        val obj = JSONObject().put("format","WifiMetro32")
        for (key in listOf("home","office")) obj.put(key,prefs.getString(key,null))
        obj.put("stars",JSONArray(prefs.getStringSet("stars",emptySet()).orEmpty().toList()))
        obj.put("font",prefs.getInt("font",100)).put("cityTransparency",prefs.getInt("cityTransparency",35))
        for (key in listOf("oled","dynamic","autoTheme","diagram")) obj.put(key,prefs.getBoolean(key,key=="diagram"))
        return obj.toString().toByteArray()
    }
    private fun restore(bytes: ByteArray) {
        val obj = JSONObject(String(bytes,Charsets.UTF_8))
        require(obj.getString("format")=="WifiMetro32")
        val keys = MetroNetwork(MapPack.current(this).open(this,"metro.tsv")).stops.map { it.key }.toSet()
        val array = obj.getJSONArray("stars")
        require(array.length() <= keys.size)
        val stars = (0 until array.length()).map { array.getString(it).also { key -> require(key in keys) } }
        val edit = prefs.edit().putStringSet("stars",stars.toSet())
        for (key in listOf("home","office")) {
            if (obj.has(key)) edit.putString(key,obj.getString(key).also { require(it in keys) }) else edit.remove(key)
        }
        for (key in listOf("oled","dynamic","autoTheme","diagram")) edit.putBoolean(key,obj.getBoolean(key))
        edit.putInt("font",obj.getInt("font").also { require(it in 90..140) })
        edit.putInt("cityTransparency",obj.getInt("cityTransparency").also { require(it in 0..100) })
        check(edit.commit())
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
                        requireNotNull(contentResolver.openOutputStream(uri,"wt")).use { it.write(backup()) }
                    } else {
                        val max = if (task == "map") DataFeed.LIMIT else 131072
                        val bytes = requireNotNull(contentResolver.openInputStream(uri)).use { MapDownload.read(it,max) }
                        if (task == "map") check(MapPack.install(this,bytes)) else restore(bytes)
                    }
                    true
                } catch (_: Exception) { false }
                runOnUiThread {
                    Toast.makeText(this,if (ok) "Готово" else "Ошибка файла, подписи или версии",Toast.LENGTH_LONG).show()
                    if (ok && task != "backup") startActivity(Intent(this,SettingsActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP).putExtra("metroQuick",if (task=="restore") "tools" else "updates"))
                    finish()
                }
            }.start()
        }
        if (task == "restore") AlertDialog.Builder(this).setMessage("Заменить избранное, Дом, Работу и настройки карты?")
            .setPositiveButton(android.R.string.ok) { _,_ -> process() }
            .setNegativeButton(android.R.string.cancel) { _,_ -> finish() }.setOnCancelListener { finish() }.show()
        else process()
    }
}
