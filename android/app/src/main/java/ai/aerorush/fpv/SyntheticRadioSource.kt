package ai.aerorush.fpv

import kotlin.math.abs

/**
 * No-hardware source: our own NTSC/FM synthesiser (aerorush_lib.c). Produces a moving colour-bar
 * field so the whole app runs and every screen is live without an SDR dongle. Also an on-device
 * self-test of the decoder (synth -> decode should recover a clean picture). Scan returns a fake
 * RSSI profile peaked at [activeFreq] so the channel-scan UI behaves realistically.
 */
class SyntheticRadioSource(@Volatile var color: Boolean = true) : RadioSource {
    override val name = "Synthetic (self-test)"
    override val sampleRate = 15_360_000.0

    /** Where the fake transmitter "is", so tuning/scanning feels real. */
    @Volatile var activeFreq = 5917

    private var phase = 0.0

    override fun readIq(out: ShortArray): Int {
        val ns = out.size / 2
        phase = (phase + 0.013) % 1.0
        return NativeCore.synth(out, ns, sampleRate, phase, color)
    }

    override fun scan(freqsMhz: IntArray): IntArray = IntArray(freqsMhz.size) { i ->
        val d = abs(freqsMhz[i] - activeFreq)
        (92 - d / 2).coerceIn(6, 99) + (Math.random() * 6).toInt()
    }
}
