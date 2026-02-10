package nethical.digipaws.receivers

import android.app.admin.DeviceAdminReceiver
import android.content.Context
import android.content.Intent
import android.widget.Toast

class AdminReceiver : DeviceAdminReceiver() {

    // Triggered when the user clicks "Activate"
    override fun onEnabled(context: Context, intent: Intent) {
        super.onEnabled(context, intent)
        Toast.makeText(context, "Anti-Uninstall Protection Active!", Toast.LENGTH_SHORT).show()
    }

    // PILLAR 2 CORE: Intercepts the deactivation attempt
    override fun onDisableRequested(context: Context, intent: Intent): CharSequence? {
        // --- STRICT MODE INJECTION ---
        // Check for USB Laptop connection using fully qualified names for safety
        val batteryStatus: android.content.Intent? = context.registerReceiver(
            null,
            android.content.IntentFilter(android.content.Intent.ACTION_BATTERY_CHANGED)
        )
        val chargePlug = batteryStatus?.getIntExtra(android.os.BatteryManager.EXTRA_PLUGGED, -1) ?: -1
        val isUsb = chargePlug == android.os.BatteryManager.BATTERY_PLUGGED_USB

        return if (!isUsb) {
            // This text appears in the system warning dialog when NOT connected to laptop
            "STRICT MODE: Laptop connection required to deactivate protection. Connect USB and try again."
        } else {
            // If connected, show the standard warning
            "Warning: If you disable this, Digipaws cannot prevent you from uninstalling the app during focus sessions!"
        }
    }

    // Triggered if they successfully disable it
    override fun onDisabled(context: Context, intent: Intent) {
        super.onDisabled(context, intent)
        Toast.makeText(context, "Protection Disabled", Toast.LENGTH_SHORT).show()
    }
}