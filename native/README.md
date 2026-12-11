# AERORUSH demod — native (C)

C port of the mono-luma demod pipeline (`aerorush_demod.py`), the path that must run in real time and,
later, on Android through the NDK. Clean-room, GPL-2.0-or-later.

```bash
make            # cc -O3 -march=native -ffast-math -o demod demod.c -lm
./demod capture.iq out.pgm 15360000            # mono -> PGM
./demod capture.iq out.ppm 15360000 color      # colour -> PPM (burst-locked chroma)
```

**Validated:** identical picture to the Python reference — C-vs-Python correlation **1.0000** on the
recorded `s8_1` capture, and **1.000** against synthetic ground truth.

**Speed:** optimized from ~108 ms to **~10-15 ms pure compute** per 10.93 ms snapshot on desktop x86
(histogram O(n) percentiles instead of qsort; branch-free vectorizable FIR interior). Now around the
real-time threshold. Build with `-O3 -march=native -ffast-math -funroll-loops`.

**Next:** measure on the phone (ARM) and add NEON where needed; combine FIR passes; then wire the same
sources into the fpvDROID-fork native pipeline (replacing its decoder) for on-phone, genuinely-ours use.
