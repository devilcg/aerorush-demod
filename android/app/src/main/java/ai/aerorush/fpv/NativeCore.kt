package ai.aerorush.fpv

/** JNI bridge to our clean-room decoder + NTSC/FM synthesiser (aerorush_lib.c). */
object NativeCore {
    init { System.loadLibrary("aerorush") }

    /** Fill [iq] (complex int16 interleaved, length >= ns*2) with a synthetic NTSC/FM field. Returns complex samples. */
    external fun synth(iq: ShortArray, ns: Int, fs: Double, phase01: Double, color: Boolean): Int

    /** Decode [iq] (ns complex samples at [fs]) into [argb] (ARGB8888, w*h). Returns good-line count (lock quality). */
    external fun decode(iq: ShortArray, ns: Int, fs: Double, color: Boolean, argb: IntArray, w: Int, h: Int): Int
}
