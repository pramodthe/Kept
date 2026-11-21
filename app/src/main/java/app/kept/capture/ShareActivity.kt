package app.kept.capture

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import app.kept.AppGraph
import app.kept.data.Note
import kotlinx.coroutines.launch
import java.time.LocalDate

/** Receives ACTION_SEND text/plain from any app and keeps it as a "shared" note with its source app (R1.4). */
class ShareActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val text = intent?.takeIf { it.action == Intent.ACTION_SEND }?.let {
            listOfNotNull(it.getStringExtra(Intent.EXTRA_SUBJECT), it.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString())
                .joinToString("\n\n").trim()
        }
        if (text.isNullOrBlank()) { finish(); return }
        val source = referrer?.host?.let { pkg ->
            runCatching { packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString() }.getOrDefault(pkg)
        }
        val g = AppGraph.get(this)
        g.scope.launch { g.notes.addText(text, LocalDate.now(), kind = Note.Kind.SHARED, sourceApp = source) }
        Toast.makeText(this, "Kept. It'll be organised next time you open Kept.", Toast.LENGTH_SHORT).show()
        finish()
    }
}
