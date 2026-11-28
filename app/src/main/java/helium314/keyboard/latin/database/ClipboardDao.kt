// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.database

import android.content.ClipDescription
import android.content.ContentValues
import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import android.os.SystemClock
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import androidx.core.database.getStringOrNull
import helium314.keyboard.latin.ClipboardHistoryEntry
import helium314.keyboard.latin.ClipboardOcr
import helium314.keyboard.latin.common.FileUtils
import helium314.keyboard.latin.settings.Defaults
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.ChecksumCalculator
import helium314.keyboard.latin.utils.Log
import helium314.keyboard.latin.utils.prefs
import java.io.File
import kotlin.collections.joinToString

/** Class providing cached access to the clipboard table */
// currently we should not need to worry about synchronizing access (though maybe we could addClip in a coroutine, then it might be relevant)
class ClipboardDao private constructor(private val db: Database) {
    interface Listener {
        fun onClipInserted(position: Int)
        fun onClipsRemoved(position: Int, count: Int)
        fun onClipMoved(oldPosition: Int, newPosition: Int)
        /** called when entries were removed at arbitrary positions, the whole list needs to be refreshed */
        fun onClipsChanged() {}
    }

    var listener: Listener? = null

    // we clean up old clips when a new clip is added, but not too frequently
    private var lastClearOldClips = 0L

    // cache is loaded at start and never dropped
    private val cache = mutableListOf<ClipboardHistoryEntry>().apply {
        db.readableDatabase.query(
            TABLE,
            arrayOf(COLUMN_ID, COLUMN_TIMESTAMP, COLUMN_PINNED, COLUMN_TEXT, COLUMN_FILE, COLUMN_MIME_TYPE, COLUMN_TITLE, COLUMN_OCR_TEXT),
            null,
            null,
            null,
            null,
            "$COLUMN_PINNED, $COLUMN_TIMESTAMP DESC" // was only relevant in the initial approach of using a cursor instead of a cache
        ).use {
            while (it.moveToNext()) {
                add(ClipboardHistoryEntry(
                    it.getLong(0),
                    it.getLong(1),
                    it.getInt(2) != 0,
                    it.getStringOrNull(3),
                    it.getStringOrNull(4),
                    it.getStringOrNull(5)?.split('§')?.filter { it.isNotEmpty() },
                    it.getStringOrNull(6),
                    it.getStringOrNull(7),
                ))
            }
        }
        sort()
    }

    fun addClip(timestamp: Long, pinned: Boolean, text: String) = synchronized(this) {
        clearOldClips()
        val existingIndex = cache.indexOfFirst { it.text == text }
        if (existingIndex >= 0 && cache[existingIndex].timeStamp == timestamp)
            return@synchronized // nothing to do
        if (existingIndex >= 0) {
            updateTimestampAt(existingIndex, timestamp)
            return@synchronized
        }
        insertNewEntry(timestamp, pinned, text, null, null, null)
    }

    fun addClipUri(timestamp: Long, pinned: Boolean, uri: Uri, description: ClipDescription, context: Context) = synchronized(this) {
        clearOldClips()
        val extension = if (description.mimeTypeCount == 0) ""
            else ".${MimeTypeMap.getSingleton().getExtensionFromMimeType(description.getMimeType(0))}"
        val tempFile = File(context.filesDir, "temp_clip")
        tempFile.delete()
        runCatching { FileUtils.copyContentUriToNewFile(uri, context, tempFile) }.onFailure { return@synchronized }

        // we set the file name to the sha256 of the content to have virtually unique names and an easy way to find duplicates
        val sha256 = ChecksumCalculator.checksum(tempFile)
        val file = File(clipFilesDir, sha256 + extension)

        val existingIndex = cache.indexOfFirst { it.filename == file.name }
        if (existingIndex >= 0) {
            if (cache[existingIndex].timeStamp != timestamp)
                updateTimestampAt(existingIndex, timestamp)
            tempFile.delete()
            return@synchronized
        }
        tempFile.renameTo(file)
        // we could try getting a thumbnail using context.contentResolver.loadThumbnail(uri, Size(a, b), null)
        // but currently we don't cache them anyway, so no use for that
        insertNewEntry(timestamp, pinned, description.label?.toString(), file.name, description.getMimeTypes(), context)
    }

    // keep pinned and the first non-pinned, others can be deleted
    private fun deleteIfSizeExceeded(prefs: SharedPreferences) {
        val sizeLimit = prefs.getInt(Settings.PREF_CLIPBOARD_FILES_SIZE_LIMIT, Defaults.PREF_CLIPBOARD_FILES_SIZE_LIMIT) * 1000000
        var size = 0L
        var keepMin = 1
        val toRemove = mutableListOf<ClipboardHistoryEntry>()
        cache.forEach {
            if (it.filename == null) return@forEach
            val file = File(clipFilesDir, it.filename)
            size += file.length()
            if (it.isPinned)
                return@forEach
            if (size > sizeLimit) {
                if (keepMin > 0) --keepMin
                else toRemove.add(it)
            }
        }
        delete(toRemove)
    }

    /** only public for restoring backups */
    fun insertNewEntry(timestamp: Long, pinned: Boolean, text: String?, filename: String?, mimeTypes: List<String>?, context: Context?, title: String? = null, ocrText: String? = null) {
        val cv = ContentValues(7)
        cv.put(COLUMN_OCR_TEXT, ocrText)
        cv.put(COLUMN_TITLE, title)
        cv.put(COLUMN_TIMESTAMP, timestamp)
        cv.put(COLUMN_PINNED, pinned)
        cv.put(COLUMN_TEXT, text)
        cv.put(COLUMN_FILE, filename)
        // § should be a safe separator, not allowed in mime types: https://datatracker.ietf.org/doc/html/rfc6838#section-4.2
        cv.put(COLUMN_MIME_TYPE, mimeTypes?.joinToString("§"))
        val rowId = db.writableDatabase.insert(TABLE, null, cv)

        val entry = ClipboardHistoryEntry(rowId, timestamp, pinned, text, filename, mimeTypes, title, ocrText)
        if (filename != null && context != null)
            deleteIfSizeExceeded(context.prefs())
        cache.add(entry)
        cache.sort()
        listener?.onClipInserted(cache.indexOf(entry))
        // find text in new images, only when we have a context (not when restoring or importing)
        if (filename != null && ocrText == null && context != null
            && context.prefs().getBoolean(Settings.PREF_CLIPBOARD_OCR, Defaults.PREF_CLIPBOARD_OCR)
            && mimeTypes?.firstOrNull()?.startsWith("image/") == true)
            ClipboardOcr.recognize(File(clipFilesDir, filename)) { setOcrText(rowId, it) }
    }

    private fun setOcrText(id: Long, text: String) = synchronized(this) {
        val entry = cache.firstOrNull { it.id == id } ?: return@synchronized // deleted in the meantime
        entry.ocrText = text // empty string means "nothing found"
        val cv = ContentValues(1)
        cv.put(COLUMN_OCR_TEXT, text)
        db.writableDatabase.update(TABLE, cv, "$COLUMN_ID = $id", null)
    }

    /**
     * Moves a pinned entry one step up or down within the pinned entries by swapping timestamps with its neighbor.
     * Returns false if there is no such neighbor.
     */
    fun movePinned(id: Long, up: Boolean): Boolean = synchronized(this) {
        val neighbor = pinnedNeighbor(id, up) ?: return@synchronized false
        val entry = cache.first { it.id == id }
        val t = entry.timeStamp
        entry.timeStamp = neighbor.timeStamp
        neighbor.timeStamp = t
        cache.sort()
        for (e in listOf(entry, neighbor)) {
            val cv = ContentValues(1)
            cv.put(COLUMN_TIMESTAMP, e.timeStamp)
            db.writableDatabase.update(TABLE, cv, "$COLUMN_ID = ${e.id}", null)
        }
        listener?.onClipsChanged()
        true
    }

    fun pinnedNeighbor(id: Long, up: Boolean): ClipboardHistoryEntry? {
        val pinned = cache.filter { it.isPinned } // in display order
        val i = pinned.indexOfFirst { it.id == id }
        if (i < 0) return null
        return pinned.getOrNull(if (up) i - 1 else i + 1)
    }

    private fun updateTimestampAt(index: Int, timestamp: Long) {
        val entry = cache[index]
        entry.timeStamp = timestamp
        cache.sort()
        listener?.onClipMoved(index, cache.indexOf(entry))
        val cv = ContentValues(1)
        cv.put(COLUMN_TIMESTAMP, timestamp)
        db.writableDatabase.update(TABLE, cv, "$COLUMN_ID = ${entry.id}", null)
    }

    fun isPinned(index: Int) = cache[index].isPinned

    fun getAt(index: Int) = cache[index]

    fun get(id: Long) = cache.first { it.id == id }

    fun getAll(): List<ClipboardHistoryEntry> = cache

    fun count() = cache.size

    fun sort() = cache.sort()

    fun togglePinned(id: Long) = synchronized(this) {
        val entry = cache.first { it.id == id }
        entry.isPinned = !entry.isPinned
        entry.timeStamp = System.currentTimeMillis()
        if (listener != null) {
            val oldPos = cache.indexOf(entry)
            cache.sort()
            val newPos = cache.indexOf(entry)
            listener?.onClipMoved(oldPos, newPos)
        } else {
            cache.sort()
        }
        val cv = ContentValues(2)
        cv.put(COLUMN_PINNED, entry.isPinned)
        cv.put(COLUMN_TIMESTAMP, entry.timeStamp)
        db.writableDatabase.update(TABLE, cv, "$COLUMN_ID = ${entry.id}", null)
    }

    // RecyclerView initiates this, so we don't call listener (or we'll get an IndexOutOfRangeException from RecyclerView)
    fun deleteClipAt(index: Int) {
        delete(listOf(cache[index]))
    }

    fun deleteClipSilently(id: Long) {
        cache.firstOrNull { it.id == id }?.let { delete(listOf(it)) }
    }

    private fun delete(entries: List<ClipboardHistoryEntry>) = synchronized(this) {
        if (entries.isEmpty()) return@synchronized
        cache.removeAll(entries)
        db.writableDatabase.delete(TABLE, "$COLUMN_ID IN (${entries.joinToString(",") { it.id.toString() }})", null)
        entries.forEach { if (it.filename != null) File(clipFilesDir, it.filename).delete() }
    }

    fun clearOldClips(now: Boolean = false) {
        if (listener != null)
            return // never clear when clipboard is visible
        if (!now && lastClearOldClips > SystemClock.elapsedRealtime() - 5 * 1000)
            return

        lastClearOldClips = SystemClock.elapsedRealtime()
        val values = Settings.getValues()
        val retentionMillis = retentionToMillis(values?.mClipboardHistoryRetentionTime ?: 121L)
        if (retentionMillis != null) {
            val minTime = System.currentTimeMillis() - retentionMillis
            delete(cache.filter { it.timeStamp < minTime && !it.isPinned })
        }
        trimToMaxItems(values?.mClipboardMaxItems ?: Defaults.PREF_CLIPBOARD_MAX_ITEMS)
    }

    /** removes the oldest non-pinned entries so there are at most [maxItems] entries in total (pinned ones don't count) */
    fun trimToMaxItems(maxItems: Int) = synchronized(this) {
        if (listener != null || maxItems > MAX_ITEMS_LIMIT) return@synchronized
        val unpinned = cache.filter { !it.isPinned }.sortedByDescending { it.timeStamp }
        if (unpinned.size > maxItems) delete(unpinned.drop(maxItems))
    }

    /** removes a single entry, also telling the listener (use [deleteClipAt] if the RecyclerView initiated the removal) */
    fun deleteClipById(id: Long) = synchronized(this) {
        val index = cache.indexOfFirst { it.id == id }
        if (index < 0) return@synchronized
        delete(listOf(cache[index]))
        listener?.onClipsRemoved(index, 1)
    }

    /** removes non-pinned entries copied within the last [millis] milliseconds */
    fun deleteNewerThan(millis: Long) = synchronized(this) {
        val minTime = System.currentTimeMillis() - millis
        val toRemove = cache.filter { !it.isPinned && it.timeStamp >= minTime }
        if (toRemove.isEmpty()) return@synchronized
        delete(toRemove)
        listener?.onClipsChanged()
    }

    /** moves the entry to the top (of its pinned / non-pinned group) */
    fun bump(id: Long) = synchronized(this) {
        val index = cache.indexOfFirst { it.id == id }
        if (index >= 0) updateTimestampAt(index, System.currentTimeMillis())
    }

    /** replaces the text of a text entry, but keeps position and everything else */
    fun updateText(id: Long, newText: String) = synchronized(this) {
        val entry = cache.firstOrNull { it.id == id && it.filename == null } ?: return@synchronized
        if (newText.isEmpty() || cache.any { it.id != id && it.text == newText }) return@synchronized // keep texts unique, as addClip expects
        entry.text = newText
        val cv = ContentValues(1)
        cv.put(COLUMN_TEXT, newText)
        db.writableDatabase.update(TABLE, cv, "$COLUMN_ID = $id", null)
        listener?.onClipsChanged()
    }

    /** sets or (for null / blank) removes the title of an entry */
    fun rename(id: Long, title: String?) = synchronized(this) {
        val entry = cache.firstOrNull { it.id == id } ?: return@synchronized
        entry.title = title?.trim()?.takeIf { it.isNotEmpty() }
        val cv = ContentValues(1)
        cv.put(COLUMN_TITLE, entry.title)
        db.writableDatabase.update(TABLE, cv, "$COLUMN_ID = $id", null)
        listener?.onClipsChanged()
    }

    fun clearNonPinned() {
        val indicesToRemove = mutableListOf<Int>()
        cache.forEachIndexed { idx, clip ->
            if (!clip.isPinned)
                indicesToRemove.add(idx)
        }
        if (indicesToRemove.isEmpty())
            return // nothing to remove
        delete(cache.filter { !it.isPinned })
        listener?.onClipsRemoved(indicesToRemove[0], indicesToRemove.size)
    }

    fun clear() {
        if (count() == 0) return
        cache.clear()
        listener?.onClipsRemoved(0, count())
        db.writableDatabase.delete(TABLE, null, null)
    }

    fun cleanupFiles(prefs: SharedPreferences) {
        if (!prefs.getBoolean(Settings.PREF_CLIPBOARD_USE_FILES, Defaults.PREF_CLIPBOARD_USE_FILES)) {
            delete(cache.filter { it.filename != null && !it.isPinned })
            return
        }

        val files = clipFilesDir.listFiles()?.toMutableList() ?: return
        val fnames = files.mapTo(HashSet()) { it.name }
        val entries = cache.filter { it.filename != null }
        val enames = entries.mapTo(HashSet()) { it.filename }

        val filesToRemove = files.filter { it.name !in enames }
        val entriesToRemove = entries.filter { it.filename!! !in fnames }
        if (filesToRemove.isEmpty() && entriesToRemove.isEmpty()) {
            deleteIfSizeExceeded(prefs)
            return
        }

        Log.w(TAG, "deleting ${filesToRemove.size} files and ${entriesToRemove.size} clipboard entries")
        filesToRemove.forEach { it.delete() }
        delete(entriesToRemove)

        deleteIfSizeExceeded(prefs)
    }

    companion object {
        private const val TAG = "ClipboardDao"
        private const val MAX_ITEMS_LIMIT = 1000 // values above mean no limit

        /**
         * Retention setting encoding (kept compatible with the old minutes-only setting):
         * 1..120 -> minutes, 121 -> unlimited, 1001..1999 -> days = value - 1000, anything else -> unlimited
         * Returns null for unlimited.
         */
        fun retentionToMillis(value: Long): Long? = when (value) {
            in 1..120 -> value * 60_000L
            in 1001..1999 -> (value - 1000) * 24 * 60 * 60_000L
            else -> null
        }

        private const val TABLE = "CLIPBOARD"
        // it's possible timestamp is not unique, so we use a separate ID
        // ID is generated and returned on insert, see https://sqlite.org/rowidtable.html
        private const val COLUMN_ID = "ID"
        private const val COLUMN_TIMESTAMP = "TIMESTAMP"
        private const val COLUMN_PINNED = "PINNED"
        private const val COLUMN_TEXT = "TEXT" // we could enforce unique text, but that's only necessary if we can drop the cache (later)
        private const val COLUMN_FILE = "FILE" // path relative to files dir
        private const val COLUMN_MIME_TYPE = "MIME_TYPE" // for files, actually a list of mime types according to clipboard description
        private const val COLUMN_TITLE = "TITLE" // optional user-defined name
        private const val COLUMN_OCR_TEXT = "OCR_TEXT" // text recognized in images, empty string if none found
        const val CREATE_TABLE = """
            CREATE TABLE $TABLE (
                $COLUMN_ID INTEGER PRIMARY KEY,
                $COLUMN_TIMESTAMP INTEGER NOT NULL,
                $COLUMN_PINNED TINYINT NOT NULL,
                $COLUMN_TEXT TEXT
            )
        """

        const val ADD_FILE_COLUMN = "ALTER TABLE $TABLE ADD COLUMN $COLUMN_FILE TEXT"
        const val ADD_TITLE_COLUMN = "ALTER TABLE $TABLE ADD COLUMN $COLUMN_TITLE TEXT"
        const val ADD_OCR_TEXT_COLUMN = "ALTER TABLE $TABLE ADD COLUMN $COLUMN_OCR_TEXT TEXT"
        const val ADD_MIME_TYPE_COLUMN = "ALTER TABLE $TABLE ADD COLUMN $COLUMN_MIME_TYPE TEXT"

        private var instance: ClipboardDao? = null
        lateinit var clipFilesDir: File
            private set

        /** Returns the instance or creates a new one. Returns null if instance can't be created (e.g. no access to db due to device being locked) */
        fun getInstance(context: Context): ClipboardDao? {
            if (instance == null)
                try {
                    instance = ClipboardDao(Database.getInstance(context))
                    clipFilesDir = File(context.filesDir, "clipboard")
                    clipFilesDir.mkdirs()
                    instance?.cleanupFiles(context.prefs())
                } catch (e: Throwable) {
                    Log.e(TAG, "can't create ClipboardDao", e)
                }
            return instance
        }

        private fun ClipDescription.getMimeTypes(): List<String> {
            val types = mutableListOf<String>()
            for (i in 0..<mimeTypeCount) {
                types.add(getMimeType(i))
            }
            if (types.isEmpty())
                types.add("*/*")
            return types
        }
    }
}

class ClipboardContentProvider : FileProvider()
