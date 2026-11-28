// SPDX-License-Identifier: GPL-3.0-only

package helium314.keyboard.latin

import android.annotation.SuppressLint
import android.content.ClipDescription
import android.content.Context
import android.graphics.BitmapFactory
import android.os.Build
import android.util.Patterns
import android.widget.ImageView
import android.widget.TextView
import androidx.core.content.FileProvider
import helium314.keyboard.latin.common.ColorType
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.Log
import androidx.core.view.inputmethod.InputContentInfoCompat
import helium314.keyboard.latin.database.ClipboardDao
import java.io.File

class ClipboardHistoryEntry(
    val id: Long,
    var timeStamp: Long,
    var isPinned: Boolean,
    var text: String?,
    val filename: String?,
    val mimeTypes: List<String>?,
    /** optional user-defined name, searchable and shown instead of the content */
    var title: String? = null,
    /** text found in an image (OCR and QR codes), searchable */
    var ocrText: String? = null,
) : Comparable<ClipboardHistoryEntry> {
    /** computed from the content when needed, so no schema change / backfill is necessary */
    val type: ClipType get() = ClipType.of(this)

    /** true if all [tokens] (lowercase) are contained in the title or the text */
    fun matches(tokens: List<String>): Boolean = tokens.all {
        title?.lowercase()?.contains(it) == true || text?.lowercase()?.contains(it) == true
            || ocrText?.lowercase()?.contains(it) == true
    }

    // for display order
    override fun compareTo(other: ClipboardHistoryEntry): Int {
        val result = other.isPinned.compareTo(isPinned)
        if (result == 0) return other.timeStamp.compareTo(timeStamp)
        if (Settings.getValues()?.mClipboardHistoryPinnedFirst == false) return -result
        return result
    }

    fun getContentInfo(context: Context): InputContentInfoCompat =
        InputContentInfoCompat(getContentUri(context)!!, ClipDescription(text, mimeTypes?.toTypedArray()), null)

    fun getContentUri(context: Context) = filename?.let { FileProvider.getUriForFile(
        context,
        context.getString(R.string.clipboard_provider_authority),
        File(ClipboardDao.clipFilesDir, it)
    ) }

    // todo: if slow we could decode images it in a coroutine, or use cached preview images
    @SuppressLint("SetTextI18n")
    fun setImageAndDescription(imageView: ImageView, textView: TextView) {
        if (mimeTypes == null || filename == null) return // should never happen
        try {
            val path = File(ClipboardDao.clipFilesDir, filename).absolutePath
            val opt = BitmapFactory.Options()
            opt.inJustDecodeBounds = true
            BitmapFactory.decodeFile(path, opt)
            // reduce size of images larger than the screen, only needs to fit half screen width
            val scale = opt.outWidth / (imageView.resources.displayMetrics.widthPixels * 2)
            opt.inSampleSize = scale
            opt.inJustDecodeBounds = false
            val bitmap = BitmapFactory.decodeFile(path, opt)
            if (bitmap != null) {
                imageView.setImageBitmap(bitmap)
                textView.text = null
                return
            }
        } catch (e: Exception) {
            Log.w("ClipboardHistoryEntry", "could not load image for clip $id", e)
        }
        val description = if (text.isNullOrBlank()) ""
            else "\n" + textView.context.getString(R.string.item_description, text)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val info = imageView.context.contentResolver.getTypeInfo(mimeTypes[0])
            info.icon.setTint(Settings.getValues().mColors.get(ColorType.EMOJI_CATEGORY))
            imageView.setImageIcon(info.icon)
            textView.text = textView.context.getString(R.string.item_type, info.label.toString()) + description
            return
        }
        imageView.setImageResource(R.drawable.ic_dictionary)
        Settings.getValues().mColors.setColor(imageView, ColorType.EMOJI_CATEGORY)
        textView.text = textView.context.getString(R.string.item_type, mimeTypes.first()) + description
    }
}

enum class ClipType {
    TEXT, URL, EMAIL, COLOR, IMAGE, FILE;

    companion object {
        private val colorRegex = Regex("^(#([0-9a-fA-F]{3,4}|[0-9a-fA-F]{6}|[0-9a-fA-F]{8})|(rgb|hsl)a?\\([^)]*\\))$")

        fun of(entry: ClipboardHistoryEntry): ClipType {
            if (entry.filename != null)
                return if (entry.mimeTypes?.firstOrNull()?.startsWith("image/") == true) IMAGE else FILE
            val text = entry.text?.trim()
            if (text.isNullOrEmpty() || text.length > 2000) return TEXT
            if (text.any { it.isWhitespace() }) return TEXT
            if (Patterns.EMAIL_ADDRESS.matcher(text).matches()) return EMAIL
            if (colorRegex.matches(text)) return COLOR
            if (Patterns.WEB_URL.matcher(text).matches()) return URL
            return TEXT
        }
    }
}
