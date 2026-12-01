package ch.rolfwalker.shiftplanner.data

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.content.FileProvider
import ch.rolfwalker.shiftplanner.core.AppLanguage
import ch.rolfwalker.shiftplanner.core.Lang
import java.io.File

/**
 * Texts that exist only in the Android port (no key in core/Strings.kt): German source plus English.
 * Everything that has an iOS key goes through `L(...)`.
 */
internal fun tr(de: String, en: String, vararg args: Any?): String {
    val t = if (Lang.current == AppLanguage.EN) en else de
    return if (args.isEmpty()) t else String.format(Lang.locale, t, *args)
}

/** Share sheet for files (ShareLink on iOS). Files live in cacheDir/files and go through the FileProvider. */
object FileShare {
    /** A fresh directory in the cache for files that are shared (cache-path in file_paths.xml). */
    fun dir(context: Context, name: String = "share"): File = File(context.cacheDir, name).apply { mkdirs() }

    fun uri(context: Context, file: File): Uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)

    fun share(context: Context, file: File, mime: String, title: String? = null) {
        val uri = uri(context, file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, uri)
            if (title != null) putExtra(Intent.EXTRA_SUBJECT, title)
            clipData = ClipData.newRawUri(file.name, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(send, title ?: file.name).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        if (context !is android.app.Activity) chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(chooser)
    }

    /** Reads a document picked or opened from another app (max. 50 MB). */
    fun read(context: Context, uri: Uri): ByteArray? = runCatching {
        context.contentResolver.openInputStream(uri)?.use { input ->
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(64 * 1024)
            var total = 0L
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                total += n
                if (total > 50L * 1024 * 1024) return@runCatching null
                out.write(buf, 0, n)
            }
            out.toByteArray()
        }
    }.getOrNull()

    /** Display name of a content uri (e.g. "Plan von Anna.shiftplan"). */
    fun displayName(context: Context, uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull() ?: uri.lastPathSegment

    /** File name without characters that messengers or file systems reject. */
    fun safeName(name: String): String =
        name.trim().map { if (it.isLetterOrDigit() || it == ' ' || it == '-' || it == '_' || it == '.') it else '_' }.joinToString("")
            .ifBlank { "Shiftplanner" }.take(80)
}
