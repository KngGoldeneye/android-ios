package com.liquidos.launcher.games

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import java.io.Closeable
import java.io.FileInputStream
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer

/** A file picked with the system file picker (Storage Access Framework, so no storage permission is needed): its name and size, its first 64 KB, a stream, and (if seekable) random access. */
class ImportSource(private val ctx: Context, val uri: Uri) : Closeable {
    var name: String? = null; private set
    var size: Long = -1; private set
    private var pfd: ParcelFileDescriptor? = null
    private var fis: FileInputStream? = null     // kept so it is not collected while the channel is in use

    init {
        try {
            ctx.contentResolver.query(uri, null, null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val n = c.getColumnIndex(OpenableColumns.DISPLAY_NAME); if (n >= 0 && !c.isNull(n)) name = c.getString(n)
                    val s = c.getColumnIndex(OpenableColumns.SIZE); if (s >= 0 && !c.isNull(s)) size = c.getLong(s)
                }
            }
        } catch (_: Exception) {}
    }

    fun open(): InputStream = ctx.contentResolver.openInputStream(uri) ?: throw IOException("Can't open the file")

    /** The first 64 KB (or less), the only part of an .html page that is looked at before importing. */
    fun header(): ByteArray = open().use { s ->
        val buf = ByteArray(LocalGameImporter.HEADER_BYTES); var n = 0
        while (n < buf.size) { val r = s.read(buf, n, buf.size - n); if (r < 0) break; n += r }
        buf.copyOf(n)
    }

    /** Seekable access to the file (needed to read a zip's list of entries without unpacking it); null when the provider gives a pipe. */
    fun randomAccess(): LocalGameImporter.RandomAccess? = try {
        val d = ctx.contentResolver.openFileDescriptor(uri, "r") ?: return null
        pfd = d
        val f = FileInputStream(d.fileDescriptor); fis = f
        val ch = f.channel
        val total = ch.size()
        ch.position(0)
        if (size <= 0) size = total
        object : LocalGameImporter.RandomAccess {
            override val length: Long = total
            override fun read(pos: Long, len: Int): ByteArray {
                ch.position(pos)
                val bb = ByteBuffer.allocate(len)
                while (bb.hasRemaining()) { if (ch.read(bb) < 0) break }
                return bb.array().copyOf(bb.position())
            }
        }
    } catch (_: Exception) { null }

    override fun close() { try { pfd?.close() } catch (_: Exception) {} }
}
