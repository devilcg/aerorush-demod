package ai.aerorush.fpv

/**
 * JNI entry points to the native USB-SDR bridge (wifi-sdr / devourer, GPL-2.0, reused with
 * attribution). Open-by-fd is the Android path: we hand the native side the usbfs fd from
 * UsbDeviceConnection.getFileDescriptor(), which wifi-sdr wraps with libusb_wrap_sys_device.
 *
 * Today the native bodies are stubs ([open] returns a negative handle) — the wifi-sdr/devourer build
 * and the Receiver bridge are the remaining work (see docs/SDR-INTEGRATION.md). The Kotlin side is
 * already wired so only the native stubs change when the backend lands.
 */
object SdrNative {
    init { System.loadLibrary("aerorush") }

    /**
     * Switch the dongle to USB 3 (SuperSpeed) by fd so 20 MS/s can stream. Returns the result name (+detail):
     * "Requested…" => re-enumerating, close the fd and reopen the new device. Uses kepyur's own helper.
     */
    external fun usb3Switch(fd: Int): String

    /** Returns a handle >= 0 on success, or < 0 if the backend isn't available/built. */
    external fun open(fd: Int, vid: Int, pid: Int, freqHz: Double, rateSel: Int, gainDb: Double): Int

    /** Pop IQ into [out] (complex int16 interleaved). Returns complex samples, 0 if none ready. */
    external fun read(handle: Int, out: ShortArray): Int

    external fun tune(handle: Int, freqHz: Double)

    external fun close(handle: Int)

    /** Sample rate for a wifi-sdr rate_sel (fs = 80 MHz >> rate_sel). */
    fun sampleRate(rateSel: Int): Double = 80_000_000.0 / (1 shl rateSel)
}
