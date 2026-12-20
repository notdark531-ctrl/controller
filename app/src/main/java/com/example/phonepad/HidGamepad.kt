package com.example.phonepad

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHidDevice
import android.bluetooth.BluetoothHidDeviceAppQosSettings
import android.bluetooth.BluetoothHidDeviceAppSdpSettings
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.os.Handler
import android.os.Looper
import java.util.concurrent.Executors

/**
 * Makes the phone present itself to the laptop as a standard Bluetooth HID gamepad.
 *
 * Report layout (Report ID 1, 7 bytes after the ID):
 *   bytes 0-1 : 16 buttons (bit 0 = button 1 ...)
 *   byte  2   : hat switch (0 = released, 1 = N, 2 = NE, 3 = E ... 8 = NW)
 *   byte  3   : left stick X  (-127..127)
 *   byte  4   : left stick Y
 *   byte  5   : right stick X
 *   byte  6   : right stick Y
 */
@SuppressLint("MissingPermission")
class HidGamepad(
    private val context: Context,
    private val onStatus: (String) -> Unit,
) {
    private val main = Handler(Looper.getMainLooper())
    private val executor = Executors.newSingleThreadExecutor()
    private val adapter: BluetoothAdapter? =
        (context.getSystemService(Context.BLUETOOTH_SERVICE) as android.bluetooth.BluetoothManager).adapter

    private var hid: BluetoothHidDevice? = null
    private var host: BluetoothDevice? = null
    private var registered = false

    val isConnected: Boolean get() = host != null

    private fun status(msg: String) = main.post { onStatus(msg) }

    private val callback = object : BluetoothHidDevice.Callback() {
        override fun onAppStatusChanged(pluggedDevice: BluetoothDevice?, registered: Boolean) {
            this@HidGamepad.registered = registered
            status(if (registered) "Ready - pick your laptop" else "Gamepad not registered")
        }

        override fun onConnectionStateChanged(device: BluetoothDevice, state: Int) {
            when (state) {
                BluetoothProfile.STATE_CONNECTED -> {
                    host = device
                    status("Connected to ${device.name ?: device.address}")
                }
                BluetoothProfile.STATE_CONNECTING -> status("Connecting...")
                BluetoothProfile.STATE_DISCONNECTED -> {
                    if (host == device) host = null
                    status("Disconnected")
                }
            }
        }
    }

    private val serviceListener = object : BluetoothProfile.ServiceListener {
        override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
            if (profile != BluetoothProfile.HID_DEVICE) return
            val h = proxy as BluetoothHidDevice
            hid = h
            val sdp = BluetoothHidDeviceAppSdpSettings(
                "PhonePad",
                "Phone gamepad",
                "PhonePad",
                BluetoothHidDevice.SUBCLASS1_COMBO.toByte(),
                DESCRIPTOR,
            )
            val qos = BluetoothHidDeviceAppQosSettings(
                BluetoothHidDeviceAppQosSettings.SERVICE_BEST_EFFORT,
                800, 9, 0, 11250, BluetoothHidDeviceAppQosSettings.MAX,
            )
            h.registerApp(sdp, null, qos, executor, callback)
        }

        override fun onServiceDisconnected(profile: Int) {
            if (profile == BluetoothProfile.HID_DEVICE) {
                hid = null
                host = null
                registered = false
                status("Bluetooth service lost")
            }
        }
    }

    fun start() {
        val a = adapter
        if (a == null || !a.isEnabled) {
            status("Turn Bluetooth on")
            return
        }
        a.getProfileProxy(context, serviceListener, BluetoothProfile.HID_DEVICE)
    }

    fun stop() {
        try {
            hid?.unregisterApp()
        } catch (_: Exception) {
        }
        adapter?.closeProfileProxy(BluetoothProfile.HID_DEVICE, hid)
        hid = null
        host = null
        registered = false
    }

    /** Devices already paired with this phone (the laptop must be paired first). */
    fun pairedDevices(): List<BluetoothDevice> =
        adapter?.bondedDevices?.toList()?.sortedBy { it.name ?: it.address } ?: emptyList()

    fun connect(device: BluetoothDevice) {
        val h = hid
        if (h == null || !registered) {
            status("Gamepad not ready yet")
            return
        }
        status("Connecting to ${device.name ?: device.address}...")
        h.connect(device)
    }

    fun disconnect() {
        host?.let { hid?.disconnect(it) }
    }

    private val report = ByteArray(7)
    private var lastReport = ByteArray(7)

    fun send(buttons: Int, hat: Int, lx: Int, ly: Int, rx: Int, ry: Int) {
        val h = hid ?: return
        val d = host ?: return
        report[0] = (buttons and 0xFF).toByte()
        report[1] = ((buttons shr 8) and 0xFF).toByte()
        report[2] = hat.toByte()
        report[3] = lx.coerceIn(-127, 127).toByte()
        report[4] = ly.coerceIn(-127, 127).toByte()
        report[5] = rx.coerceIn(-127, 127).toByte()
        report[6] = ry.coerceIn(-127, 127).toByte()
        if (report.contentEquals(lastReport)) return
        lastReport = report.copyOf()
        h.sendReport(d, REPORT_ID, report)
    }

    companion object {
        const val REPORT_ID = 1

        private val DESCRIPTOR = byteArrayOf(
            0x05, 0x01,             // Usage Page (Generic Desktop)
            0x09, 0x05,             // Usage (Game Pad)
            0xA1.toByte(), 0x01,    // Collection (Application)
            0x85.toByte(), REPORT_ID.toByte(), //   Report ID 1

            // 16 buttons
            0x05, 0x09,             //   Usage Page (Button)
            0x19, 0x01,             //   Usage Minimum (1)
            0x29, 0x10,             //   Usage Maximum (16)
            0x15, 0x00,             //   Logical Minimum (0)
            0x25, 0x01,             //   Logical Maximum (1)
            0x75, 0x01,             //   Report Size (1)
            0x95.toByte(), 0x10,    //   Report Count (16)
            0x81.toByte(), 0x02,    //   Input (Data,Var,Abs)

            // Hat switch (D-pad), 4 bits + 4 bits padding
            0x05, 0x01,             //   Usage Page (Generic Desktop)
            0x09, 0x39,             //   Usage (Hat switch)
            0x15, 0x01,             //   Logical Minimum (1)
            0x25, 0x08,             //   Logical Maximum (8)
            0x35, 0x00,             //   Physical Minimum (0)
            0x46, 0x3B, 0x01,       //   Physical Maximum (315)
            0x65, 0x14,             //   Unit (degrees)
            0x75, 0x04,             //   Report Size (4)
            0x95.toByte(), 0x01,    //   Report Count (1)
            0x81.toByte(), 0x42,    //   Input (Data,Var,Abs,Null state)
            0x65, 0x00,             //   Unit (none)
            0x75, 0x04,             //   Report Size (4)
            0x95.toByte(), 0x01,    //   Report Count (1)
            0x81.toByte(), 0x03,    //   Input (Const) padding

            // Two sticks: X, Y, Z, Rz
            0x05, 0x01,             //   Usage Page (Generic Desktop)
            0x09, 0x30,             //   Usage (X)
            0x09, 0x31,             //   Usage (Y)
            0x09, 0x32,             //   Usage (Z)
            0x09, 0x35,             //   Usage (Rz)
            0x15, 0x81.toByte(),    //   Logical Minimum (-127)
            0x25, 0x7F,             //   Logical Maximum (127)
            0x75, 0x08,             //   Report Size (8)
            0x95.toByte(), 0x04,    //   Report Count (4)
            0x81.toByte(), 0x02,    //   Input (Data,Var,Abs)

            0xC0.toByte(),          // End Collection
        )
    }
}
