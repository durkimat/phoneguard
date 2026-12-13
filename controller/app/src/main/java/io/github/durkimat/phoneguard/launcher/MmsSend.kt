package io.github.durkimat.phoneguard.launcher

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.ParcelFileDescriptor
import io.github.durkimat.phoneguard.core.MmsPdu
import java.io.ByteArrayOutputStream
import java.io.File

/** Makes and hands over a picture or group message. */
object MmsSend {
    /** Networks refuse large ones; this is within what UK ones take. */
    private const val PICTURE_MAX = 280 * 1024

    /** A copy of the picture small enough to send, kept so the conversation can show it. [source] is a content address or a file. */
    fun picture(c: Context, source: String, at: Long): File {
        val src = if (source.startsWith("content:")) ImageDecoder.createSource(c.contentResolver, Uri.parse(source)) else ImageDecoder.createSource(File(source))
        var edge = 1280
        var quality = 80
        while (true) {
            val b = ImageDecoder.decodeBitmap(src) { d, info, _ ->
                val scale = minOf(1f, edge.toFloat() / maxOf(info.size.width, info.size.height))
                d.setTargetSize((info.size.width * scale).toInt().coerceAtLeast(1), (info.size.height * scale).toInt().coerceAtLeast(1))
                d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
            val out = ByteArrayOutputStream()
            b.compress(Bitmap.CompressFormat.JPEG, quality, out)
            if (out.size() <= PICTURE_MAX || edge <= 320) return File(File(c.filesDir, "sentpics").apply { mkdirs() }, "s$at.jpg").apply { writeBytes(out.toByteArray()) }
            if (quality > 55) quality -= 15 else edge = edge * 3 / 4
        }
    }

    fun send(c: Context, to: List<String>, words: String, picture: File?, at: Long, sent: android.app.PendingIntent) {
        val parts = ArrayList<MmsPdu.Part>()
        if (words.isNotEmpty()) parts.add(MmsPdu.Part("text/plain", "text.txt", words.toByteArray()))
        if (picture != null) parts.add(MmsPdu.Part("image/jpeg", "photo.jpg", picture.readBytes()))
        val dir = File(c.cacheDir, "mmsout").apply { mkdirs() }
        dir.listFiles()?.filter { it.lastModified() < System.currentTimeMillis() - 24 * 3600_000 }?.forEach { it.delete() }
        File(dir, "$at.pdu").writeBytes(MmsPdu.sendReq("pg$at", to, parts))
        val uri = Uri.parse("content://${c.packageName}.mmsout/$at.pdu")
        // the message is read by the system's messaging service, which needs leave to
        for (p in listOf("com.android.phone", "com.android.mms.service")) c.grantUriPermission(p, uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        c.getSystemService(android.telephony.SmsManager::class.java).sendMultimediaMessage(c, uri, null, null, sent)
    }
}

/** Gives the system the one file it is told to send, and nothing else: not exported, and only reading. */
class MmsOutProvider : ContentProvider() {
    override fun onCreate() = true
    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor? {
        val name = uri.lastPathSegment.orEmpty()
        if (mode != "r" || !name.matches(Regex("\\d+\\.pdu"))) throw java.io.FileNotFoundException()
        return ParcelFileDescriptor.open(File(File(context!!.cacheDir, "mmsout"), name), ParcelFileDescriptor.MODE_READ_ONLY)
    }
    override fun getType(uri: Uri) = "application/vnd.wap.mms-message"
    override fun query(uri: Uri, p: Array<out String>?, s: String?, a: Array<out String>?, o: String?) = null
    override fun insert(uri: Uri, v: ContentValues?) = null
    override fun delete(uri: Uri, s: String?, a: Array<out String>?) = 0
    override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<out String>?) = 0
}
