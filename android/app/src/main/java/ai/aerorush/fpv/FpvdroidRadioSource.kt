package ai.aerorush.fpv

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbManager
import android.os.Build

/**
 * Real SDR source driven by fpvDROID's proven radio engine ([RadioNative]). We do the Android USB-host
 * plumbing (discovery, permission, open) and hand the usbfs fd to the native Radio, which captures,
 * combines antennas, and runs the streaming analog decoder on its own thread. We poll finished frames.
 *
 * Push model: [scan]/[watch] drive the channel lock; [readFrame] pulls the latest decoded ARGB frame.
 * This is the same engine that works under the AERORUSH toggle in the fork — now the app's own backend.
 */
class FpvdroidRadioSource(private val ctx: Context, private val onStatus: (String) -> Unit = {}) : RadioSource {

    override val name = "USB SDR (AERORUSH engine)"
    override val sampleRate = 20_000_000.0        // the radio engine owns the real rate; informational only

    private val VENDOR_REALTEK = 0x0BDA
    private val usb get() = ctx.getSystemService(Context.USB_SERVICE) as UsbManager
    private var conn: UsbDeviceConnection? = null
    @Volatile private var opened = false
    private var tunedFreq = 5917

    private val ACTION_PERM = "ai.aerorush.fpv.USB_PERMISSION"
    private var receiver: BroadcastReceiver? = null

    override val providesFrames get() = true
    override val locked: Boolean get() = opened && RadioNative.frameH() > 0
    override val frameW: Int get() = if (opened) RadioNative.frameW() else 0
    override val frameH: Int get() = if (opened) RadioNative.frameH() else 0

    override fun open() {
        if (!RadioNative.available) { onStatus("SDR backend not in this build"); return }
        val dev = usb.deviceList.values.firstOrNull { it.vendorId == VENDOR_REALTEK }
        if (dev == null) { onStatus("No Realtek dongle found — plug it in via USB-OTG"); return }
        if (usb.hasPermission(dev)) openDevice(dev) else requestPermission(dev)
    }

    private fun requestPermission(dev: UsbDevice) {
        onStatus("Requesting USB permission…")
        val flags = if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_IMMUTABLE else 0
        val pi = PendingIntent.getBroadcast(ctx, 0, Intent(ACTION_PERM).setPackage(ctx.packageName), flags)
        receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                if (i.action != ACTION_PERM) return
                val granted = i.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)
                unregister()
                if (granted) openDevice(dev) else onStatus("USB permission denied")
            }
        }
        val filter = IntentFilter(ACTION_PERM)
        if (Build.VERSION.SDK_INT >= 33) ctx.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        else @Suppress("UnspecifiedRegisterReceiverFlag") ctx.registerReceiver(receiver, filter)
        usb.requestPermission(dev, pi)
    }

    private fun unregister() { receiver?.let { runCatching { ctx.unregisterReceiver(it) } }; receiver = null }

    private fun openDevice(dev: UsbDevice) {
        val c = usb.openDevice(dev) ?: run { onStatus("Could not open device"); return }
        conn = c
        val err = RadioNative.open(c.fileDescriptor)
        if (err.isEmpty()) {
            opened = true
            onStatus("Connected ${hex(dev.vendorId)}:${hex(dev.productId)} — scan to find a channel")
        } else {
            opened = false
            c.close(); conn = null
            onStatus("Radio open failed: $err")
        }
    }

    override fun close() {
        if (opened) { RadioNative.close(); opened = false }
        unregister()
        conn?.close(); conn = null
        onStatus("Disconnected")
    }

    /** Auto-scan: sweep and lock the strongest analog channel (the fork's connect→scan→lock flow). */
    override fun scan(freqsMhz: IntArray): IntArray {
        if (opened) RadioNative.scan(0.0)
        return IntArray(freqsMhz.size)   // the engine reports lock via frameH()>0, not per-channel RSSI
    }

    /** Lock + decode a specific channel (what the fork does when you tap the strongest channel). */
    override fun watch(freqMhz: Int) {
        tunedFreq = freqMhz
        if (opened) RadioNative.watch(freqMhz * 1e6)
    }

    override fun tune(freqMhz: Int) = watch(freqMhz)

    override fun readFrame(out: IntArray): Boolean = opened && RadioNative.getFrame(out)

    // Not used in push mode (the engine owns capture+decode); present to satisfy the interface.
    override fun readIq(out: ShortArray): Int = 0

    private fun hex(v: Int) = "0x%04X".format(v)
}
