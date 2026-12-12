package ai.aerorush.fpv

/**
 * JNI bridge to fpvDROID's radio engine (open-by-fd -> wifi-sdr capture -> antenna combine ->
 * streaming analog decode -> frames). Push model: the native side decodes on its own thread and we
 * poll the latest completed frame with [getFrame]. Only present in the SDR build (libaerorush with
 * AERORUSH_SDR=1); the stub build has no RadioNative symbols, so callers guard with [available].
 */
object RadioNative {
    @Volatile var available = false
        private set

    init {
        // Load the lib, then probe a RadioNative symbol: the stub build has none (aerorush_radio_jni.cpp is
        // only compiled with AERORUSH_SDR=ON), so frameH() throws UnsatisfiedLinkError and we stay unavailable.
        available = runCatching {
            System.loadLibrary("aerorush")
            frameH()      // harmless before open() (returns 0); present only in the SDR build
            true
        }.getOrDefault(false)
    }

    /**
     * Switch the dongle to USB 3 (SuperSpeed) by fd. The 8812BU enumerates as USB 2; video needs SuperSpeed.
     * Returns the result name (+detail): "Requested…" means it is re-enumerating — close the fd and reopen the
     * new device. "NotNeeded"/"Unsupported"/"AlreadyTried"/"Failed" mean carry on and open on the current link.
     */
    external fun usb3Switch(fd: Int): String

    /** Open the dongle by usbfs fd (libusb_wrap_sys_device). Returns "" on success, else the error message. */
    external fun open(fd: Int): String

    /** True if the open adapter is on a SuperSpeed (USB 3) link — needed for full-rate video. */
    external fun superspeed(): Boolean

    /** Sweep the band and lock the strongest analog channel near [preferHz] (0 = auto). */
    external fun scan(preferHz: Double)

    /** Lock and decode a specific channel centre [hz]. This is what the fork does when you tap a channel. */
    external fun watch(hz: Double)

    external fun idle()
    external fun setGain(db: Double): Boolean
    external fun setDiversity(mode: Int)   // 0=off, 1=combine, 2=best
    external fun frameW(): Int
    external fun frameH(): Int

    /** Copy the latest ARGB_8888 frame into [out] (length >= frameW*frameH). Returns true if a new frame. */
    external fun getFrame(out: IntArray): Boolean

    external fun close()
}
