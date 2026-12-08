package com.avafli.avaflisdk.ui.v2

import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context

/**
 * The two clipboard questions the code screen asks (3.4.0).
 *
 * [hasText] looks only at the clip DESCRIPTION, which Android 12+ does not
 * count as a clipboard read — so showing the "Paste code" shortcut never pops
 * the "<app> pasted from your clipboard" toast. [readText] does read, and is
 * only called on the person's own tap, where the toast is expected.
 */
internal object AvafliV2Clipboard {

    private fun manager(context: Context): ClipboardManager? =
        context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager

    fun hasText(context: Context): Boolean {
        val clipboard = manager(context) ?: return false
        return try {
            clipboard.hasPrimaryClip() &&
                clipboard.primaryClipDescription?.let {
                    it.hasMimeType(ClipDescription.MIMETYPE_TEXT_PLAIN) ||
                        it.hasMimeType(ClipDescription.MIMETYPE_TEXT_HTML)
                } == true
        } catch (_: Exception) {
            false
        }
    }

    /** The primary clip's text, or null when there is none / it cannot be read. */
    fun readText(context: Context): String? {
        val clipboard = manager(context) ?: return null
        return try {
            val clip = clipboard.primaryClip ?: return null
            if (clip.itemCount == 0) return null
            clip.getItemAt(0).coerceToText(context)?.toString()
        } catch (_: Exception) {
            null
        }
    }
}
