package com.snapcomplete.bubble

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.slider.Slider
import com.google.android.material.textfield.TextInputEditText

/**
 * Setup and control screen for granting permissions, signing into SnapComplete,
 * configuring the overlay URL, and starting/stopping the floating bubble.
 */
class MainActivity : AppCompatActivity() {

    private lateinit var txtOverlayPermStatus: TextView
    private lateinit var txtNotifPermStatus: TextView
    private lateinit var btnGrantOverlay: MaterialButton
    private lateinit var btnGrantNotif: MaterialButton
    private lateinit var editOverlayUrl: TextInputEditText
    private lateinit var switchCompactCss: MaterialSwitch
    private lateinit var switchDesktopUa: MaterialSwitch
    private lateinit var txtBubbleSizeValue: TextView
    private lateinit var sliderBubbleSize: Slider
    private lateinit var btnToggleBubble: MaterialButton

    private val notifPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        refreshPermissionUi()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        txtOverlayPermStatus = findViewById(R.id.txtOverlayPermStatus)
        txtNotifPermStatus = findViewById(R.id.txtNotifPermStatus)
        btnGrantOverlay = findViewById(R.id.btnGrantOverlay)
        btnGrantNotif = findViewById(R.id.btnGrantNotif)
        editOverlayUrl = findViewById(R.id.editOverlayUrl)
        switchCompactCss = findViewById(R.id.switchCompactCss)
        switchDesktopUa = findViewById(R.id.switchDesktopUa)
        txtBubbleSizeValue = findViewById(R.id.txtBubbleSizeValue)
        sliderBubbleSize = findViewById(R.id.sliderBubbleSize)
        btnToggleBubble = findViewById(R.id.btnToggleBubble)
        val btnSignIn = findViewById<MaterialButton>(R.id.btnSignIn)

        btnGrantOverlay.setOnClickListener {
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:$packageName")
            )
            startActivity(intent)
        }

        btnGrantNotif.setOnClickListener {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }

        btnSignIn.setOnClickListener {
            saveUrlFromInput()
            startActivity(Intent(this, LoginActivity::class.java))
        }

        switchCompactCss.isChecked = Prefs.isCompactCssEnabled(this)
        switchCompactCss.setOnCheckedChangeListener { _, isChecked ->
            Prefs.setCompactCssEnabled(this, isChecked)
            if (OverlayBubbleService.isRunning) {
                startService(
                    Intent(this, OverlayBubbleService::class.java).apply {
                        action = OverlayBubbleService.ACTION_RELOAD_SETTINGS
                    }
                )
            }
        }

        switchDesktopUa.isChecked = Prefs.isDesktopUaForOverlay(this)
        switchDesktopUa.setOnCheckedChangeListener { _, isChecked ->
            Prefs.setDesktopUaForOverlay(this, isChecked)
            if (OverlayBubbleService.isRunning) {
                startService(
                    Intent(this, OverlayBubbleService::class.java).apply {
                        action = OverlayBubbleService.ACTION_RELOAD_SETTINGS
                    }
                )
            }
        }

        syncBubbleSizeUi()
        sliderBubbleSize.addOnChangeListener { _, value, fromUser ->
            if (!fromUser) return@addOnChangeListener
            val sizeDp = value.toInt()
            Prefs.setBubbleSizeDp(this, sizeDp)
            txtBubbleSizeValue.text = "$sizeDp dp"
            if (OverlayBubbleService.isRunning) {
                startService(
                    Intent(this, OverlayBubbleService::class.java).apply {
                        action = OverlayBubbleService.ACTION_UPDATE_BUBBLE_SIZE
                    }
                )
            }
        }

        btnToggleBubble.setOnClickListener {
            saveUrlFromInput()
            if (!Settings.canDrawOverlays(this)) {
                Toast.makeText(
                    this,
                    "Please grant 'Display over other apps' first",
                    Toast.LENGTH_SHORT
                ).show()
                btnGrantOverlay.performClick()
                return@setOnClickListener
            }

            if (OverlayBubbleService.isRunning) {
                OverlayBubbleService.stop(this)
            } else {
                OverlayBubbleService.start(this)
            }
            refreshServiceButton()
        }

        OverlayBubbleService.setStateListener {
            runOnUiThread { refreshServiceButton() }
        }
    }

    override fun onResume() {
        super.onResume()
        editOverlayUrl.setText(Prefs.getOverlayUrl(this))
        syncBubbleSizeUi()
        refreshPermissionUi()
        refreshServiceButton()
    }

    override fun onPause() {
        saveUrlFromInput()
        super.onPause()
    }

    override fun onDestroy() {
        OverlayBubbleService.setStateListener(null)
        super.onDestroy()
    }

    private fun saveUrlFromInput() {
        val url = editOverlayUrl.text?.toString()?.trim().orEmpty()
        if (url.isNotEmpty()) {
            Prefs.setOverlayUrl(this, url)
        }
    }

    private fun refreshPermissionUi() {
        val canOverlay = Settings.canDrawOverlays(this)
        txtOverlayPermStatus.text = if (canOverlay) "Granted" else "Required"
        txtOverlayPermStatus.setTextColor(
            ContextCompat.getColor(
                this,
                if (canOverlay) R.color.status_green else R.color.status_amber
            )
        )
        btnGrantOverlay.isEnabled = !canOverlay
        btnGrantOverlay.text = if (canOverlay) "Granted" else "Grant"

        val notifGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
        txtNotifPermStatus.text = if (notifGranted) "Granted" else "Recommended"
        txtNotifPermStatus.setTextColor(
            ContextCompat.getColor(
                this,
                if (notifGranted) R.color.status_green else R.color.status_amber
            )
        )
        btnGrantNotif.isEnabled = !notifGranted
        btnGrantNotif.text = if (notifGranted) "Allowed" else "Allow"
    }

    private fun syncBubbleSizeUi() {
        val raw = Prefs.getBubbleSizeDp(this)
        val snapped = (((raw - Prefs.MIN_BUBBLE_SIZE_DP + 2) / 4) * 4 + Prefs.MIN_BUBBLE_SIZE_DP)
            .coerceIn(Prefs.MIN_BUBBLE_SIZE_DP, Prefs.MAX_BUBBLE_SIZE_DP)
        sliderBubbleSize.value = snapped.toFloat()
        txtBubbleSizeValue.text = "$snapped dp"
    }

    private fun refreshServiceButton() {
        btnToggleBubble.text = if (OverlayBubbleService.isRunning) {
            "Stop Bubble"
        } else {
            "Start Bubble"
        }
    }
}
