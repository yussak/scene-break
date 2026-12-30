package app.scenebreak

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import app.scenebreak.infrastructure.UpdateInstaller

class UpdateInstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        UpdateInstaller.forApp(context).onResult(intent)
    }
}
