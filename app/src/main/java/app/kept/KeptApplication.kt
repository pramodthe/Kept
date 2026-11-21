package app.kept

import android.app.Application
import android.util.Log
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.appcheck.appCheck
import com.google.firebase.appcheck.debug.DebugAppCheckProviderFactory

class KeptApplication : Application() {

    /** True when a real Firebase project is configured (google-services.json present) — cloud calls possible. */
    var cloudConfigured: Boolean = false
        private set

    override fun onCreate() {
        super.onCreate()
        val app = FirebaseApp.initializeApp(this)
        if (app != null) {
            cloudConfigured = true
            // Debug provider for development only (accepted by the hackathon). Logcat prints the debug
            // secret to register in Firebase console > App Check > Manage debug tokens.
            Firebase.appCheck.installAppCheckProviderFactory(DebugAppCheckProviderFactory.getInstance())
            Log.i(TAG, "Firebase initialized from google-services.json")
        } else {
            // No Firebase project yet: initialize with local placeholder options so ONLY_ON_DEVICE
            // calls (which never touch the network) can be tested. Cloud calls will fail.
            FirebaseApp.initializeApp(
                this,
                FirebaseOptions.Builder()
                    .setApplicationId("1:000000000000:android:0000000000000000")
                    .setProjectId("kept-local-only")
                    .setApiKey("local-only-no-cloud")
                    .build(),
            )
            Log.w(TAG, "No google-services.json — on-device only mode")
        }
        // Starts the durable pipeline: job recovery, foreground drainer, embedding worker.
        AppGraph.get(this)
    }

    companion object {
        const val TAG = "Kept"
    }
}
