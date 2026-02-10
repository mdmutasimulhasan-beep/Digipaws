package nethical.digipaws.ui.activity

import android.app.AppOpsManager
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.os.Process
import android.provider.Settings
import android.widget.Button
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import nethical.digipaws.R
import nethical.digipaws.receivers.AdminReceiver
import nethical.digipaws.services.AppBlockerService

class SetupActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_setup)

        val btnAccessibility = findViewById<Button>(R.id.btn_accessibility)
        val btnUsageStats = findViewById<Button>(R.id.btn_usage_stats)
        val btnDeviceAdmin = findViewById<Button>(R.id.btn_device_admin)
        val btnDone = findViewById<Button>(R.id.btn_done)

        btnAccessibility.setOnClickListener {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }

        btnUsageStats.setOnClickListener {
            startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
        }

        btnDeviceAdmin.setOnClickListener {
            val componentName = ComponentName(this, AdminReceiver::class.java)
            val intent = Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).apply {
                putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, componentName)
                putExtra(DevicePolicyManager.EXTRA_ADD_EXPLANATION, getString(R.string.device_admin_description))
            }
            startActivity(intent)
        }

        btnDone.setOnClickListener {
            if (isAccessibilityEnabled() && isUsageStatsEnabled() && isAdminEnabled()) {
                startActivity(Intent(this, MainActivity::class.java))
                finish()
            } else {
                Toast.makeText(this, "Please grant all permissions first!", Toast.LENGTH_SHORT).show()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        updateButtonUI()
    }

    private fun updateButtonUI() {
        if (isAccessibilityEnabled()) findViewById<Button>(R.id.btn_accessibility).setBackgroundColor(Color.GREEN)
        if (isUsageStatsEnabled()) findViewById<Button>(R.id.btn_usage_stats).setBackgroundColor(Color.GREEN)
        if (isAdminEnabled()) findViewById<Button>(R.id.btn_device_admin).setBackgroundColor(Color.GREEN)
    }

    private fun isAccessibilityEnabled(): Boolean {
        val expected = ComponentName(this, AppBlockerService::class.java).flattenToString()
        val setting = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
        return setting?.contains(expected) == true
    }

    private fun isUsageStatsEnabled(): Boolean {
        val appOps = getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val mode = appOps.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), packageName)
        return mode == AppOpsManager.MODE_ALLOWED
    }

    private fun isAdminEnabled(): Boolean {
        val dpm = getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
        return dpm.isAdminActive(ComponentName(this, AdminReceiver::class.java))
    }
}