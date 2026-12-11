# AERORUSH demod — noise robustness

Decoder output vs additive-noise level on a synthetic NTSC-over-FM signal with known ground truth
(so "correlation" is the real picture accuracy, not a guess).

| noise | SNR (dB) | picture corr | field coherence | good lines | usable flag |
|------:|---------:|-------------:|----------------:|-----------:|:-----------:|
| 0.0   |    ∞     | 0.999 | 1.000 | 239/240 | yes |
| 0.1   |   20.0   | 0.998 | 0.998 | 239/240 | yes |
| 0.2   |   14.0   | 0.995 | 0.990 | 239/240 | yes |
| 0.3   |   10.5   | 0.987 | 0.973 | 239/240 | yes |
| 0.4   |    8.0   | 0.951 | 0.875 | 239/240 | yes |
| 0.5   |    6.0   | 0.818 | 0.668 | 233/241 | yes |
| 0.7   |    3.1   | 0.539 | 0.272 | 216/240 | **no** |
| 1.0   |    0.0   | 0.236 | 0.085 | 191/239 | **no** |
| 1.4   |   -2.9   | 0.036 | 0.062 | 103/119 | **no** |

**Reading it:** excellent picture (corr > 0.95) down to ~8 dB SNR; still watchable (~0.82) at 6 dB;
graceful degradation below. The `usable` flag (field coherence ≥ 0.30) flips off around 3 dB SNR — i.e.
the decoder honestly declares NO SIGNAL right where the picture stops being watchable, instead of
showing confident garbage. Field coherence tracks real correlation, which is why it works as the
diversity/usability metric.

![noise robustness](characterization.png)
