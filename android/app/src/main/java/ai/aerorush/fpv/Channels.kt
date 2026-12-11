package ai.aerorush.fpv

/** Standard 5.8 GHz analog FPV band/channel plan (public frequency table). MHz. */
object Channels {
    val BANDS = listOf("A", "B", "E", "F", "R")
    val FREQS: Map<String, IntArray> = mapOf(
        "A" to intArrayOf(5865, 5845, 5825, 5805, 5785, 5765, 5745, 5725),
        "B" to intArrayOf(5733, 5752, 5771, 5790, 5809, 5828, 5847, 5866),
        "E" to intArrayOf(5705, 5685, 5665, 5645, 5885, 5905, 5925, 5945),
        "F" to intArrayOf(5740, 5760, 5780, 5800, 5820, 5840, 5860, 5880), // Fatshark / IRC
        "R" to intArrayOf(5658, 5695, 5732, 5769, 5806, 5843, 5880, 5917), // Raceband
    )

    fun freq(band: String, ch: Int): Int = FREQS[band]!![ch.coerceIn(0, 7)]

    /** All (band, channel, freq) entries, for a full-band scan. */
    fun all(): List<Triple<String, Int, Int>> =
        BANDS.flatMap { b -> (0..7).map { ch -> Triple(b, ch, FREQS[b]!![ch]) } }
}
