package app.kept.demo

import android.content.Context
import app.kept.AppGraph
import app.kept.data.Note
import app.kept.spike.SpikeNotes
import java.time.LocalDate

/**
 * Loads Maya's synthetic diary (testdata/maya) as real notes so judges can try Kept without typing
 * (R24). The notes go through the normal pipeline — extraction still happens on-device.
 */
object DemoMemoryLoader {
    suspend fun load(context: Context, graph: AppGraph): Int {
        if (graph.db.notes().count() > 0 && graph.db.notes().search("Okafor").isNotEmpty()) return 0  // already loaded
        val notes = SpikeNotes.load(context)
        notes.forEach { n ->
            val kind = if (n.kind == "voice") Note.Kind.VOICE else Note.Kind.TEXT
            graph.notes.addText(n.text, LocalDate.parse(n.date), kind = kind)
        }
        return notes.size
    }
}
