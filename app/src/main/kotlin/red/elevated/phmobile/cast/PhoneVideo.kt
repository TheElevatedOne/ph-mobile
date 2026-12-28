package red.elevated.phmobile.cast

import android.content.ContentResolver
import android.content.Context
import android.content.res.AssetFileDescriptor
import android.net.Uri
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream

/** A video that lies on the phone: a download, wherever it was saved, or the demo's own file (`asset:///…`). */
internal class PhoneVideo(private val context: Context, private val uri: Uri) : LocalVideo {
    override val length: Long get() = opened().use { it.length }.takeIf { it > 0 } ?: throw IOException("the size of the file is unknown")

    override fun open(from: Long): InputStream {
        val file = opened()
        return try {
            // Closing the stream closes the file with it.
            file.createInputStream().also { it.jump(from) }
        } catch (e: IOException) {
            file.close()
            throw e
        }
    }

    private fun opened(): AssetFileDescriptor = try {
        if (uri.scheme == "asset") context.assets.openFd(uri.path.orEmpty().trimStart('/')) else context.contentResolver.openAssetFileDescriptor(uri, "r")
    } catch (e: SecurityException) { // the user took the folder's permission back
        throw IOException("no access to the file", e)
    } ?: throw FileNotFoundException("the file is gone")

    private fun InputStream.jump(bytes: Long) {
        var left = bytes
        while (left > 0) {
            val gone = skip(left)
            // Some streams skip nothing although there is more; reading a byte tells whether that is the end.
            if (gone > 0) left -= gone else if (read() >= 0) left-- else throw IOException("the file ends before $bytes")
        }
    }

    companion object {
        /** Whether [uri] is something this class can read. */
        fun reads(uri: Uri): Boolean = uri.scheme in setOf(ContentResolver.SCHEME_CONTENT, ContentResolver.SCHEME_FILE, "asset")
    }
}
