package tv.onnow.kit

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.ByteArrayInputStream
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/** Each player's chosen avatar and photo, shared by the room and every game, looked up by name. */
object Faces {
    class Who(@Volatile var av: Int) { @Volatile var photo: Bitmap? = null; @Volatile var jpg: ByteArray? = null }
    private val map = ConcurrentHashMap<String, Who>()
    /** Where photos are kept on the box so they survive a restart. */
    @Volatile var dir: File? = null
    private fun key(name: String) = name.trim().lowercase()
    private fun file(k: String) = dir?.let { File(it, k.toByteArray().joinToString("") { b -> "%02x".format(b) } + ".jpg") }
    private fun decode(jpg: ByteArray) = runCatching { BitmapFactory.decodeStream(ByteArrayInputStream(jpg)) }.getOrNull()

    fun get(name: String?): Who? {
        val k = key(name ?: return null); if (k.isEmpty()) return null
        map[k]?.let { return it }
        val f = file(k)?.takeIf { it.isFile } ?: return null
        val jpg = runCatching { f.readBytes() }.getOrNull() ?: return null; val b = decode(jpg) ?: return null
        return map.getOrPut(k) { Who(0).also { it.photo = b; it.jpg = jpg } }
    }
    fun avatar(name: String, av: Int) { val k = key(name); if (k.isNotEmpty()) (get(name) ?: map.getOrPut(k) { Who(av) }).av = av and 7 }
    /** Keeps a photo for a name; null removes it. Returns false if the picture cannot be read. */
    fun photo(name: String, jpg: ByteArray?): Boolean {
        val k = key(name); if (k.isEmpty()) return false
        val w = get(name) ?: map.getOrPut(k) { Who(0) }
        if (jpg == null) { w.photo = null; w.jpg = null; runCatching { file(k)?.delete() }; return true }
        val b = decode(jpg) ?: return false; w.photo = b; w.jpg = jpg
        runCatching { file(k)?.let { it.parentFile?.mkdirs(); it.writeBytes(jpg) } }; return true
    }
    fun base64(s: String): ByteArray? {
        val t = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"; val out = java.io.ByteArrayOutputStream(); var acc = 0; var bits = 0
        for (ch in s) { if (ch == '=') break; val v = t.indexOf(ch); if (v < 0) return null; acc = (acc shl 6) or v; bits += 6; if (bits >= 8) { bits -= 8; out.write((acc shr bits) and 255) } }
        return out.toByteArray()
    }
}
