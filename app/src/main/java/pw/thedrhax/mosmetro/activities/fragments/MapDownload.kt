package pw.thedrhax.mosmetro.activities.fragments

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.URI

object MapDownload {
    fun valid(value: String): Boolean = runCatching {
        val uri = URI(value)
        uri.scheme=="https" && !uri.host.isNullOrEmpty() && uri.userInfo==null &&
            uri.fragment==null && uri.query==null && (uri.path.endsWith(".wmap") || uri.path.endsWith("/manifest.json"))
    }.getOrDefault(false)
    fun read(input: InputStream,max: Int): ByteArray {
        val sink = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        while (true) {
            val n = input.read(buf)
            if (n<0) break
            require(n>0 && sink.size()+n<=max)
            sink.write(buf,0,n)
        }
        return sink.toByteArray()
    }
}
