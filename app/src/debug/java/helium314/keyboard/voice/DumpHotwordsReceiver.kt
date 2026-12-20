// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.voice

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import helium314.keyboard.latin.utils.prefs
import java.io.File

/**
 * Debug builds only. Writes every hotword candidate (user dictionary and contacts, as [HotwordSource] uses them) to
 * Android/data/<applicationId>/files/hotwords.tsv: word, source, locale, frequency, used (yes if it reaches the recognizer).
 */
class DumpHotwordsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val entries = HotwordSource.candidates(context, VoicePrefs(context.prefs()))
        val used = HotwordSource.finalList(entries.map { it.word }).map { it.lowercase() }.toSet()
        val seen = HashSet<String>()
        val out = File(context.getExternalFilesDir(null), "hotwords.tsv")
        out.bufferedWriter().use { w ->
            w.write("word\tsource\tlocale\tfrequency\tused\n")
            for (e in entries) {
                val key = e.word.trim().lowercase()
                val isUsed = key in used && seen.add(key)
                w.write("${e.word.replace('\t', ' ')}\t${e.source}\t${e.locale}\t${e.frequency}\t${if (isUsed) "yes" else "no"}\n")
            }
        }
        Log.i("VoiceDump", "wrote ${entries.size} rows to ${out.absolutePath}")
        resultData = "${entries.size} rows: ${out.absolutePath}"
    }
}
