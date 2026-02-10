package nethical.digipaws.ui.activity

import android.content.Intent
import android.os.Bundle
import android.os.CountDownTimer
import android.view.View
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import nethical.digipaws.Constants
import nethical.digipaws.R
import nethical.digipaws.databinding.DialogWarningOverlayBinding
import nethical.digipaws.services.AppBlockerService
import nethical.digipaws.services.ViewBlockerService
import nethical.digipaws.utils.SavedPreferencesLoader

class WarningActivity : AppCompatActivity() {

    private var proceedTimer: CountDownTimer? = null
    private var alertDialog: AlertDialog? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val savedPreferencesLoader = SavedPreferencesLoader(this)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                // Keep empty to lock the back button
            }
        })

        val mode = intent.getIntExtra("mode", 0)
        val warningScreenConfig = if (mode == Constants.WARNING_SCREEN_MODE_VIEW_BLOCKER) {
            savedPreferencesLoader.loadViewBlockerWarningInfo()
        } else {
            savedPreferencesLoader.loadAppBlockerWarningInfo()
        }

        val binding = DialogWarningOverlayBinding.inflate(layoutInflater)
        val isHomePressRequested = intent.getBooleanExtra("is_press_home", false)

        binding.minsPicker.minValue = 2
        binding.minsPicker.setValue(3)

        val isDialogCancelable = mode != Constants.WARNING_SCREEN_MODE_APP_BLOCKER || isHomePressRequested

        if (warningScreenConfig.isProceedDisabled) {
            binding.btnProceed.visibility = View.GONE
            binding.proceedSeconds.visibility = View.GONE
        } else {
            proceedTimer = object : CountDownTimer(warningScreenConfig.proceedDelayInSecs * 1000L, 1000) {
                override fun onTick(millisUntilFinished: Long) {
                    binding.proceedSeconds.text = getString(R.string.proceed_in, millisUntilFinished / 1000)
                }
                override fun onFinish() {
                    binding.btnProceed.isEnabled = true
                    if (warningScreenConfig.isDynamicIntervalSettingAllowed) binding.minsPicker.visibility = View.VISIBLE
                    binding.btnProceed.setText(R.string.proceed)
                    binding.proceedSeconds.visibility = View.GONE
                }
            }.start()
        }

        alertDialog = MaterialAlertDialogBuilder(this)
            .setView(binding.root)
            .setCancelable(isDialogCancelable)
            .setOnCancelListener { goHome() }
            .create()

        alertDialog?.show()

        binding.warningMsg.text = warningScreenConfig.message

        val initialMins = (warningScreenConfig.timeInterval / 60000).toInt().coerceAtLeast(2)
        binding.minsPicker.setValue(initialMins)

        binding.btnCancel.setOnClickListener { goHome() }

        binding.btnProceed.setOnClickListener {
            val selectedMins = binding.minsPicker.getValue()
            val resultId = intent.getStringExtra("result_id") ?: ""

            if (mode == Constants.WARNING_SCREEN_MODE_VIEW_BLOCKER) {
                sendRefreshRequest(resultId, ViewBlockerService.INTENT_ACTION_REFRESH_VIEW_BLOCKER_COOLDOWN, selectedMins)
            } else if (mode == Constants.WARNING_SCREEN_MODE_APP_BLOCKER) {

                // NEW: Logic for Website Blocking
                if (resultId.startsWith("Website: ")) {
                    // Refresh cooldown for the browser (assuming Chrome, can be expanded)
                    sendRefreshRequest("com.android.chrome", AppBlockerService.INTENT_ACTION_REFRESH_APP_BLOCKER_COOLDOWN, selectedMins)
                    // Relaunch Chrome instead of trying to launch the URL string
                    packageManager.getLaunchIntentForPackage("com.android.chrome")?.let { startActivity(it) }
                } else {
                    // Standard App Block logic
                    sendRefreshRequest(resultId, AppBlockerService.INTENT_ACTION_REFRESH_APP_BLOCKER_COOLDOWN, selectedMins)
                    packageManager.getLaunchIntentForPackage(resultId)?.let { startActivity(it) }
                }
            }
            alertDialog?.dismiss()
            finishAffinity()
        }
    }

    private fun goHome() {
        startActivity(Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_HOME)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        })
        alertDialog?.dismiss()
        finishAffinity()
    }

    override fun onDestroy() {
        super.onDestroy()
        proceedTimer?.cancel()
        alertDialog?.dismiss()
    }

    private fun sendRefreshRequest(id: String, action: String, time: Int) {
        sendBroadcast(Intent(action).apply {
            putExtra("result_id", id)
            putExtra("selected_time", time * 60_000)
        })
    }
}