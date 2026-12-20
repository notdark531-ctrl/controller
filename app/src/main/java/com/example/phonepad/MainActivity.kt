package com.example.phonepad

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat

@SuppressLint("MissingPermission")
class MainActivity : AppCompatActivity() {

    private lateinit var gamepad: HidGamepad
    private lateinit var statusView: TextView
    private lateinit var controller: ControllerView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        controller = ControllerView(this)
        statusView = TextView(this).apply {
            setTextColor(0xFFE8ECF4.toInt())
            textSize = 13f
            text = "Starting..."
        }
        val connectBtn = Button(this).apply {
            text = "Connect"
            setOnClickListener { showDevicePicker() }
        }
        val discoverBtn = Button(this).apply {
            text = "Pair"
            setOnClickListener { makeDiscoverable() }
        }
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(16, 8, 16, 8)
            addView(discoverBtn)
            addView(connectBtn)
            addView(statusView)
        }
        val root = FrameLayout(this).apply {
            addView(controller)
            addView(bar, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER_HORIZONTAL or Gravity.TOP,
            ).apply { topMargin = 0 })
        }
        setContentView(root)

        gamepad = HidGamepad(this) { statusView.text = it }
        controller.listener = ControllerView.Listener { b, h, lx, ly, rx, ry ->
            gamepad.send(b, h, lx, ly, rx, ry)
        }

        hideSystemBars()
        ensurePermissionsThenStart()
    }

    private fun hideSystemBars() {
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = (View.SYSTEM_UI_FLAG_FULLSCREEN
                or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN)
    }

    private fun neededPermissions(): Array<String> =
        if (Build.VERSION.SDK_INT >= 31)
            arrayOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_ADVERTISE)
        else emptyArray()

    private fun ensurePermissionsThenStart() {
        val missing = neededPermissions().filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isEmpty()) gamepad.start()
        else ActivityCompat.requestPermissions(this, missing.toTypedArray(), 1)
    }

    override fun onRequestPermissionsResult(code: Int, perms: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(code, perms, results)
        if (results.isNotEmpty() && results.all { it == PackageManager.PERMISSION_GRANTED }) gamepad.start()
        else statusView.text = "Bluetooth permission needed"
    }

    /** Lets the laptop find the phone so you can pair it once from the laptop's Bluetooth settings. */
    private fun makeDiscoverable() {
        val i = Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE)
            .putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, 300)
        startActivity(i)
    }

    private fun showDevicePicker() {
        val devices = gamepad.pairedDevices()
        if (devices.isEmpty()) {
            AlertDialog.Builder(this)
                .setTitle("No paired devices")
                .setMessage("Tap Pair, then add \"${Build.MODEL}\" from your laptop's Bluetooth settings. Then tap Connect again.")
                .setPositiveButton("OK", null)
                .show()
            return
        }
        val names = devices.map { it.name ?: it.address }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Connect to")
            .setItems(names) { _, which -> gamepad.connect(devices[which]) }
            .setNeutralButton("Disconnect") { _, _ -> gamepad.disconnect() }
            .show()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    override fun onDestroy() {
        gamepad.stop()
        super.onDestroy()
    }
}
