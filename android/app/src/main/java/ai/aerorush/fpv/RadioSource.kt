package ai.aerorush.fpv

/**
 * Source of baseband IQ for the decoder. The app talks only to this interface, so the real SDR
 * backend (RTL8812BU USB capture + 5.8 GHz tuning — a clean-room module, still to be written) can
 * drop in later without touching the UI or the decoder. Today the only implementation is synthetic.
 */
interface RadioSource {
    val name: String
    val sampleRate: Double

    fun open() {}
    fun close() {}

    /** Tune the front end to [freqMhz] (an FPV channel centre). No-op for sources that can't tune. */
    fun tune(freqMhz: Int) {}

    /** Fill [out] (complex int16 interleaved) with the next block. Returns complex samples written. */
    fun readIq(out: ShortArray): Int

    /** Measure signal strength (0..100) at each of [freqsMhz]. Used by the channel-scan screen. */
    fun scan(freqsMhz: IntArray): IntArray

    /** True once the front end reports a locked analog signal (always true for synthetic). */
    val locked: Boolean get() = true
}
