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
        val isViewBlockerMode = mode == Constants.WARNING_SCREEN_MODE_VIEW_BLOCKER
        val config = if (isViewBlockerMode) {
            savedPreferencesLoader.loadViewBlockerWarningInfo()
        } else {
            savedPreferencesLoader.loadAppBlockerWarningInfo()
        }

        val binding = DialogWarningOverlayBinding.inflate(layoutInflater)
        val isHomePressRequested = intent.getBooleanExtra("is_press_home", false)

        binding.minsPicker.minValue = 2
        binding.minsPicker.setValue((config.timeInterval / 60000).coerceAtLeast(2))
        binding.warningMsg.text = config.message

        // Blocked apps and websites never get a Proceed button
        if (!isViewBlockerMode || config.isProceedDisabled) {
            binding.btnProceed.visibility = View.GONE
            binding.proceedSeconds.visibility = View.GONE
            binding.minsPicker.visibility = View.GONE
        } else {
            proceedTimer = object : CountDownTimer(config.proceedDelayInSecs * 1000L, 1000) {
                override fun onTick(millisUntilFinished: Long) {
                    binding.proceedSeconds.text =
                        getString(R.string.proceed_in, millisUntilFinished / 1000)
                }

                override fun onFinish() {
                    binding.btnProceed.isEnabled = true
                    if (config.isDynamicIntervalSettingAllowed) {
                        binding.minsPicker.visibility = View.VISIBLE
                    }
                    binding.btnProceed.setText(R.string.proceed)
                    binding.proceedSeconds.visibility = View.GONE
                }
            }.start()
        }

        binding.btnCancel.setOnClickListener { goHome() }

        binding.btnProceed.setOnClickListener {
            val selectedMins = binding.minsPicker.getValue()
            val resultId = intent.getStringExtra("result_id") ?: ""
            sendCooldownRequest(resultId, selectedMins)
            alertDialog?.dismiss()
            finishAffinity()
        }

        alertDialog = MaterialAlertDialogBuilder(this)
            .setView(binding.root)
            .setCancelable(isViewBlockerMode || isHomePressRequested)
            .setOnCancelListener { goHome() }
            .create()

        alertDialog?.show()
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

    private fun sendCooldownRequest(id: String, minutes: Int) {
        sendBroadcast(Intent(ViewBlockerService.INTENT_ACTION_REFRESH_VIEW_BLOCKER_COOLDOWN).apply {
            setPackage(packageName)
            putExtra("result_id", id)
            putExtra("selected_time", minutes * 60_000)
        })
    }
}