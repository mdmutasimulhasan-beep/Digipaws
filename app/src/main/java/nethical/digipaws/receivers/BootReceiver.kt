package nethical.digipaws.receivers

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import nethical.digipaws.services.AppBlockerService

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) {
            // This restarts your main service after a phone reboot
            val serviceIntent = Intent(context, AppBlockerService::class.java)
            context.startService(serviceIntent)
        }
    }
}