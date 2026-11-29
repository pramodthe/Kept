package app.kept

import android.app.Activity
import android.content.Intent

/** Release builds have no test hooks: see the debug version of this object. */
object DebugHooks {
    @Suppress("UNUSED_PARAMETER")
    fun handle(activity: Activity, intent: Intent, graph: AppGraph) = Unit
}
