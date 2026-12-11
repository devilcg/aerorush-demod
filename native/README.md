# AERORUSH demod — native (C)

C port of the mono-luma demod pipeline (`aerorush_demod.py`), the path that must run in real time and,
later, on Android through the NDK. Clean-room, GPL-2.0-or-later.

```bash
make            # cc -O3 -march=native -ffast-math -o demod demod.c -lm
./demod capture.iq out.pgm 15360000
```

**Validated:** identical picture to the Python reference — C-vs-Python correlation **1.0000** on the
recorded `s8_1` capture, and **1.000** against synthetic ground truth.

**Status:** correctness done; **not yet real-time** (the first port is ~108 ms/snapshot including file
I/O and naive per-line medians). Next: vectorize the FIR stages, replace the per-line qsort medians, then
wire the same sources into the fpvDROID-fork native pipeline (replacing its decoder) for on-phone use.
