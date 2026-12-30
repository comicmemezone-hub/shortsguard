package com.shortsguard.app

import android.accessibilityservice.AccessibilityServiceInfo
import android.app.TimePickerDialog
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.CountDownTimer
import android.os.PowerManager
import android.provider.Settings
import android.view.View
import android.view.accessibility.AccessibilityManager
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.shortsguard.app.databinding.ActivityMainBinding
import java.util.Calendar

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private var countdownTimer: CountDownTimer? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setupListeners()
    }

    override fun onResume() {
        super.onResume()
        updateServiceStatus()
        updateHealthChecklist()
        updateStats()
        checkLockdownState()
    }

    override fun onDestroy() {
        super.onDestroy()
        countdownTimer?.cancel()
    }

    private fun setupListeners() {
        binding.btnEnableService.setOnClickListener {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }

        binding.btnFixAccessibility.setOnClickListener {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }

        binding.btnFixOverlay.setOnClickListener {
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:$packageName")
            )
            startActivity(intent)
        }

        binding.btnFixBattery.setOnClickListener {
            val intent = Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:$packageName")
            )
            startActivity(intent)
            Toast.makeText(
                this,
                "Tap Battery -> Set to Unrestricted / No restrictions",
                Toast.LENGTH_LONG
            ).show()
        }

        binding.switchHideShortsButton.setOnCheckedChangeListener { _, isChecked ->
            if (BlockPreferences.isLockdownActive(this)) {
                binding.switchHideShortsButton.isChecked = true
                showLockdownToast()
                return@setOnCheckedChangeListener
            }
            BlockPreferences.setHideShortsButtonEnabled(this, isChecked)
            if (isChecked && !Settings.canDrawOverlays(this)) {
                val intent = Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:$packageName")
                )
                startActivity(intent)
            }
        }

        binding.switchYoutube.setOnCheckedChangeListener { _, isChecked ->
            if (BlockPreferences.isLockdownActive(this)) {
                binding.switchYoutube.isChecked = true
                showLockdownToast()
                return@setOnCheckedChangeListener
            }
            BlockPreferences.setYoutubeBlockEnabled(this, isChecked)
        }

        binding.switchInstagram.setOnCheckedChangeListener { _, isChecked ->
            if (BlockPreferences.isLockdownActive(this)) {
                binding.switchInstagram.isChecked = true
                showLockdownToast()
                return@setOnCheckedChangeListener
            }
            BlockPreferences.setInstagramBlockEnabled(this, isChecked)
        }

        binding.switchFacebook.setOnCheckedChangeListener { _, isChecked ->
            if (BlockPreferences.isLockdownActive(this)) {
                binding.switchFacebook.isChecked = true
                showLockdownToast()
                return@setOnCheckedChangeListener
            }
            BlockPreferences.setFacebookBlockEnabled(this, isChecked)
        }

        binding.switchChrome.setOnCheckedChangeListener { _, isChecked ->
            if (BlockPreferences.isLockdownActive(this)) {
                binding.switchChrome.isChecked = true
                showLockdownToast()
                return@setOnCheckedChangeListener
            }
            BlockPreferences.setChromeBlockEnabled(this, isChecked)
        }

        binding.switchWhatsapp.setOnCheckedChangeListener { _, isChecked ->
            if (BlockPreferences.isLockdownActive(this)) {
                binding.switchWhatsapp.isChecked = true
                showLockdownToast()
                return@setOnCheckedChangeListener
            }
            BlockPreferences.setWhatsappBlockEnabled(this, isChecked)
        }

        binding.switchOtherApps.setOnCheckedChangeListener { _, isChecked ->
            if (BlockPreferences.isLockdownActive(this)) {
                binding.switchOtherApps.isChecked = true
                showLockdownToast()
                return@setOnCheckedChangeListener
            }
            BlockPreferences.setOtherAppsBlockEnabled(this, isChecked)
        }

        binding.btnStartLockdown.setOnClickListener {
            handleStartLockdownClick()
        }

        binding.chipCustom.setOnClickListener {
            showCustomTimePicker()
        }
    }

    private fun handleStartLockdownClick() {
        val durationMillis: Long = when {
            binding.chip30m.isChecked -> 30 * 60 * 1000L
            binding.chip1h.isChecked -> 60 * 60 * 1000L
            binding.chip2h.isChecked -> 2 * 60 * 60 * 1000L
            binding.chip4h.isChecked -> 4 * 60 * 60 * 1000L
            binding.chip8h.isChecked -> 8 * 60 * 60 * 1000L
            binding.chipCustom.isChecked -> {
                showCustomTimePicker()
                return
            }
            else -> 60 * 60 * 1000L
        }

        val targetDeadline = System.currentTimeMillis() + durationMillis
        confirmAndStartLockdown(targetDeadline)
    }

    private fun showCustomTimePicker() {
        val cal = Calendar.getInstance()
        val currentHour = cal.get(Calendar.HOUR_OF_DAY)
        val currentMinute = cal.get(Calendar.MINUTE)

        val picker = TimePickerDialog(
            this,
            { _, selectedHour, selectedMinute ->
                val targetCal = Calendar.getInstance().apply {
                    set(Calendar.HOUR_OF_DAY, selectedHour)
                    set(Calendar.MINUTE, selectedMinute)
                    set(Calendar.SECOND, 0)
                }

                if (targetCal.timeInMillis <= System.currentTimeMillis()) {
                    targetCal.add(Calendar.DAY_OF_YEAR, 1)
                }

                confirmAndStartLockdown(targetCal.timeInMillis)
            },
            currentHour,
            currentMinute,
            false
        )
        picker.show()
    }

    private fun confirmAndStartLockdown(targetDeadlineMs: Long) {
        val formattedDeadline = BlockPreferences.formatDeadlineDateTime(targetDeadlineMs)

        MaterialAlertDialogBuilder(this)
            .setTitle("🔒 Start Unbreakable Lockdown?")
            .setMessage(
                "Once activated, ALL Shorts, Reels, and Statuses are STRICTLY BLOCKED until:\n\n" +
                    "👉 $formattedDeadline\n\n" +
                    "⚠️ This lockdown is UNBREAKABLE. You will not be able to turn off blocking or disable ShortsGuard until the deadline completes."
            )
            .setPositiveButton("Lock Down Now") { _, _ ->
                BlockPreferences.setCustomDeadline(this, targetDeadlineMs)
                Toast.makeText(this, "🔒 Strict Focus Lockdown Started!", Toast.LENGTH_LONG).show()
                checkLockdownState()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun checkLockdownState() {
        countdownTimer?.cancel()

        if (BlockPreferences.isLockdownActive(this)) {
            binding.layoutLockdownInactive.visibility = View.GONE
            binding.layoutLockdownActive.visibility = View.VISIBLE

            val deadlineMs = BlockPreferences.getLockdownDeadlineMs(this)
            binding.tvLockdownDeadlineInfo.text = "Deadline: ${BlockPreferences.formatDeadlineDateTime(deadlineMs)}"

            binding.switchHideShortsButton.apply {
                isChecked = true
                isEnabled = false
            }
            binding.switchYoutube.apply {
                isChecked = true
                isEnabled = false
            }
            binding.switchInstagram.apply {
                isChecked = true
                isEnabled = false
            }
            binding.switchFacebook.apply {
                isChecked = true
                isEnabled = false
            }
            binding.switchChrome.apply {
                isChecked = true
                isEnabled = false
            }
            binding.switchWhatsapp.apply {
                isChecked = true
                isEnabled = false
            }
            binding.switchOtherApps.apply {
                isChecked = true
                isEnabled = false
            }

            val remaining = BlockPreferences.getRemainingLockdownMillis(this)
            binding.tvLockdownCountdown.text = BlockPreferences.formatRemainingTime(remaining)

            countdownTimer = object : CountDownTimer(remaining, 1000) {
                override fun onTick(millisUntilFinished: Long) {
                    binding.tvLockdownCountdown.text = BlockPreferences.formatRemainingTime(millisUntilFinished)
                }

                override fun onFinish() {
                    Toast.makeText(
                        applicationContext,
                        "🎉 Congratulations! Focus deadline reached.",
                        Toast.LENGTH_LONG
                    ).show()
                    checkLockdownState()
                }
            }.start()
        } else {
            binding.layoutLockdownInactive.visibility = View.VISIBLE
            binding.layoutLockdownActive.visibility = View.GONE

            binding.switchHideShortsButton.isEnabled = true
            binding.switchYoutube.isEnabled = true
            binding.switchInstagram.isEnabled = true
            binding.switchFacebook.isEnabled = true
            binding.switchChrome.isEnabled = true
            binding.switchWhatsapp.isEnabled = true
            binding.switchOtherApps.isEnabled = true

            loadSwitchStates()
        }
    }

    private fun showLockdownToast() {
        Toast.makeText(this, "🔒 Cannot change settings during an active Lockdown!", Toast.LENGTH_SHORT).show()
    }

    private fun loadSwitchStates() {
        binding.switchHideShortsButton.isChecked = BlockPreferences.isHideShortsButtonEnabled(this)
        binding.switchYoutube.isChecked = BlockPreferences.isYoutubeBlockEnabled(this)
        binding.switchInstagram.isChecked = BlockPreferences.isInstagramBlockEnabled(this)
        binding.switchFacebook.isChecked = BlockPreferences.isFacebookBlockEnabled(this)
        binding.switchChrome.isChecked = BlockPreferences.isChromeBlockEnabled(this)
        binding.switchWhatsapp.isChecked = BlockPreferences.isWhatsappBlockEnabled(this)
        binding.switchOtherApps.isChecked = BlockPreferences.isOtherAppsBlockEnabled(this)
    }

    private fun updateStats() {
        val count = BlockPreferences.getTodayBlockedCount(this)
        binding.tvBlockedCount.text = count.toString()
    }

    private fun updateHealthChecklist() {
        val accOk = isAccessibilityServiceEnabled(this, ShortsBlockerService::class.java) ||
            ShortsBlockerService.isServiceRunning
        val overlayOk = Settings.canDrawOverlays(this)
        val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
        val batteryOk = pm?.isIgnoringBatteryOptimizations(packageName) == true

        binding.tvCheckAccessibility.text = if (accOk) {
            "✅ 1. Accessibility Blocker Active"
        } else {
            "❌ 1. Accessibility Blocker (Required)"
        }
        binding.btnFixAccessibility.visibility = if (accOk) View.GONE else View.VISIBLE

        binding.tvCheckOverlay.text = if (overlayOk) {
            "✅ 2. Shield Overlay Active"
        } else {
            "❌ 2. Shield Overlay (Appear on Top)"
        }
        binding.btnFixOverlay.visibility = if (overlayOk) View.GONE else View.VISIBLE

        binding.tvCheckBattery.text = if (batteryOk) {
            "✅ 3. Battery Unrestricted"
        } else {
            "⚠️ 3. Battery Saver (Set Unrestricted)"
        }
        binding.btnFixBattery.visibility = if (batteryOk) View.GONE else View.VISIBLE
    }

    private fun updateServiceStatus() {
        val isEnabled = isAccessibilityServiceEnabled(this, ShortsBlockerService::class.java)

        if (isEnabled || ShortsBlockerService.isServiceRunning) {
            binding.statusIndicator.setBackgroundColor(
                ContextCompat.getColor(this, R.color.accent_green)
            )
            binding.tvStatusText.text = getString(R.string.service_status_active)
            binding.tvStatusDescription.text = "ShortsGuard is actively blocking YouTube, Instagram, Facebook, Browsers & WhatsApp."
            binding.btnEnableService.text = "Service Settings"
        } else {
            binding.statusIndicator.setBackgroundColor(
                ContextCompat.getColor(this, R.color.accent_red)
            )
            binding.tvStatusText.text = getString(R.string.service_status_inactive)
            binding.tvStatusDescription.text = "Tap below to turn ON ShortsGuard in your phone's Accessibility settings."
            binding.btnEnableService.text = getString(R.string.enable_service_btn)
        }
    }

    private fun isAccessibilityServiceEnabled(
        context: Context,
        serviceClass: Class<*>
    ): Boolean {
        val am = context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager
            ?: return false

        val enabledServices = am.getEnabledAccessibilityServiceList(
            AccessibilityServiceInfo.FEEDBACK_ALL_MASK
        )

        for (enabledService in enabledServices) {
            val serviceInfo = enabledService.resolveInfo.serviceInfo
            if (serviceInfo.packageName == context.packageName &&
                serviceInfo.name == serviceClass.name
            ) {
                return true
            }
        }
        return false
    }
}
