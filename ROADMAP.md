# AERORUSH demod — roadmap

Our own, clean-room analog-FPV FM/NTSC software demodulator. Written from DSP first principles (not
derived from or translated out of any other project's code), so AERORUSH owns the copyright and
controls the licensing.

**Why our own:** so the app is genuinely AERORUSH, not a rebrand of someone else's decoder. Near term
the product can ship on the existing (fpvDROID) decoder; this grows in parallel and replaces it when
it is good enough.

## v0.1 — done (2026-12-11)
First working decode. On real FPV captures it produces a readable field (OSD, crosshair, scene).
- FM quadrature discriminator + FM-click clip
- LPF to video bandwidth + one-pole de-emphasis
- 3.579545 MHz chroma notch → clean luma (removes the "herringbone")
- Sync-tip adaptive threshold + horizontal line lock
- Back-porch TBC black clamp, per-line resample → `Field`
- numpy, pure software, tested on recorded I/Q (no hardware). 3 unit tests pass.
- Scope: one snapshot → one partial field (~170 of 240 lines), **monochrome**.

## v0.13 — 2026-12-11  (CHARACTERIZATION)
- **Noise-robustness characterization** (`docs/CHARACTERIZATION.md` + chart): picture correlation vs
  SNR on synthetic ground truth. Excellent (corr > 0.95) to ~8 dB SNR, watchable (~0.82) at 6 dB, and
  the `usable` flag flips off around 3 dB — the decoder declares NO SIGNAL right where the picture stops
  being watchable. Confirms graceful degradation and that coherence tracks real accuracy.

## v0.12 — 2026-12-11  (PER-LINE DIVERSITY)
- **Per-line two-antenna diversity** (`demodulate_diversity_perline`): share one line grid across the two
  lanes, then per scan line take the quieter antenna by a **noise-residual metric** (row minus its
  smoothed self) — which separates real video from noise far better than sync height. On a synthetic
  split-fade (each antenna fades on a different half) it beats whole-field selection (0.56 vs 0.45).
- Honest limit: the two lanes are decoded independently, so sub-sample grid offset caps the gain; true
  coherent MRC (combine before the discriminator, as fpvDROID's radio does) is the ceiling. 11 tests pass.

## v0.11 — 2026-12-11  (C COLOUR)
- **Colour in the C port** (`native/demod.c color` -> PPM): burst-locked chroma -> YUV -> RGB, mirroring
  the Python `demodulate_color`. Validated on synthetic colour bars: vs ground truth R/G/B 0.94/0.99/0.90,
  and **vs the Python reference 1.000/1.000/0.999**. The C decoder is now feature-complete (mono + colour),
  real-time, and matches Python — ready to wrap as the on-phone FrontEnd.

## v0.10 — 2026-12-11  (INTEGRATION PLAN)
- **Found the fpvDROID-fork seam** and wrote `docs/INTEGRATION.md`: our decoder takes `DemodBlock.d`
  (the FM discriminator output — exactly our decoder's input) and emits `Frame` (720x484) through the
  same `FrameSink`. So on-phone we reuse fpvDROID's mature radio (gain, 2-antenna combine/MRC) and swap
  only the NTSC decode (Option A) — bringing our coherence gate + colour without regressing quality.
- Plan ships the AERORUSH decoder as a **selectable** decoder first (menu toggle), A/B against fpvDROID
  on live signal, default only once it matches/beats. Clean licensing (our copyright, GPL-2.0-or-later).

## v0.9 — 2026-12-11  (REAL-TIME C)
- **Optimized the C port ~108 ms -> ~10-15 ms pure compute** per 10.93 ms snapshot (desktop x86),
  correctness unchanged (C-vs-Python correlation 0.9999):
  - histogram O(n) percentiles/medians instead of qsort (the clip/sync/normalize stats were ~94 ms);
  - branch-free, auto-vectorizing FIR interior (the FIR stages were the remaining cost).
- Now around the real-time threshold on x86. TODO: measure on the phone (ARM) + NEON, combine FIR passes.

## v0.8 — 2026-12-11  (C PORT)
- **C port of the mono-luma pipeline** (`native/demod.c`): FM discriminator, click clip, de-emphasis,
  video LPF, 3.58 MHz notch, sync detect + period lock, sync-height gate + coast, resample -> PGM.
- **Validated identical to Python:** C-vs-Python correlation **1.0000** (s8_1), and **1.000** vs
  synthetic ground truth. This is the bridge to real-time and Android (NDK).
- Honest status: correctness done; **not yet real-time** (~108 ms/snapshot naive, incl. I/O + per-line
  qsort medians). Next: vectorize FIRs, faster medians, then swap into the fpvDROID-fork native pipeline.

## v0.7 — 2026-12-11  (COLOUR)
- **Colour decode** (`demodulate_color`): burst-locked chroma (3.579545 MHz) -> YUV -> RGB.
- **Colour synth** (`synth_ntsc_fm_color`): RGB -> luma + chroma + colour burst, as ground truth.
- **Validated:** synthetic colour bars decode back at R/G/B correlation 0.94/0.99/0.89, burst_coherence
  1.00. A monochrome synth reads burst_coherence 0.004; the real captures read ~0.14 — so the
  colour decoder is correct, and the real captures are genuinely monochrome (no usable burst),
  quantitatively confirmed. 10 unit tests pass.

## v0.6 — 2026-12-11
- **Synthetic NTSC-over-FM generator** (`synth_ntsc_fm`): build an FM I/Q stream from a known grayscale
  image, with optional noise — ground truth for testing the demod end to end, no hardware.
- **Ground-truth validation:** a gradient + bars + boxes pattern decodes back at **correlation 0.92**
  (240/240 lines), and **0.91 with additive noise** — confirms the pipeline is geometrically and
  tonally correct, not just "looks right". 8 unit tests pass.

## v0.5 — 2026-12-11
- **CLI** (`aerorush_demod.py <in.iq> <out.pgm> [--pair] [--rate HZ]`): sample rate auto-detects by
  default; `--pair` reads a two-antenna capture and runs diversity. Prints good/coherence/usable/rate.
- Removed the legacy code path; 7 unit tests pass.

## v0.4 — 2026-12-11
- **Sample-rate auto-detection** (`detect_sample_rate`): FFT autocorrelation of the FM-demod signal finds
  the NTSC line period (63.556 us, fixed in time), so rate = lag * line_freq, snapped to a candidate.
  Correct on all captures: 15.36 MS/s (s8_*, s4_3, t_a0c) and 30.72 MS/s (b5_0c). `demodulate` with
  `sample_rate=0` auto-detects per block; the chosen rate is reported in `meta["sample_rate"]`.
- 7 unit tests pass.

## v0.3 — 2026-12-11
- **Field coherence metric** (`_field_coherence`): mean correlation between adjacent *good* scan lines
  (coasted duplicates excluded so it is not inflated). Live antenna ~0.5-0.9, dead/overloaded chain ~0.1.
- **Diversity now selects by coherence**, not sync-line count — sync count is fooled by a coherent-looking
  garbage chain. Correctly picks the live antenna: t_a0c lane1 (0.58 vs 0.16), b5_0c lane1 (0.61 vs 0.09).
- **Conservative usability flag** (`meta["usable"]`, coherence >= 0.30): flags obviously dead captures.
  Known gap: a herringbone capture (s4_3, coh ~0.49) is coherent but not real video — separating that
  needs a spectral/texture test (later).

## v0.2 — 2026-12-11
- **Per-line quality gate** (sync-pulse height band) + **flywheel coast** (a rejected line is replaced
  by the last good one, so no flashing garbage row). On clean captures ~all lines pass; on an unusable
  capture most are rejected.
- **Pair-capture support** (`read_iq_pair`) + **two-antenna diversity selection** (`demodulate_diversity`):
  decode both RX chains, keep the field with more good lines. Recovers readable content (OSD legible) on
  the harder `t_a0c` / `b5_0c` captures where one antenna alone is weak.
- 5 unit tests pass (single + pair + diversity), incl. 30.72 MS/s.
- **Known limitation:** the "good" count is sync-height only, so it over-rates video quality on corrupt
  lines (e.g. `s4_3`, which is genuinely unrecoverable). Next: a video-quality gate (texture/coherence),
  then true per-line MRC combining instead of lane selection.

## Stages to production (each gated offline on recorded captures, with its cost in ms)

1. **Robust sync** — weak-signal line lock (flywheel/coast through dropouts ✓ v0.2), broad V-sync detect,
   per-line quality gate (✓ sync-height; TODO: video-quality/texture gate). Goal: full line count under noise.
2. **Field assembly** — build a full 240-line field; field-at-a-time for low latency (no two-field
   deinterlace wait).
3. **Two-antenna diversity / MRC** — diversity *selection* ✓ v0.2; TODO: true per-line MRC combining.
4. **Colour** — burst-locked chroma -> RGB ✓ v0.7 (validated on synthetic colour bars). NOTE: the
   current FPV captures look **monochrome** — burst amp ~0.13, line-to-line burst-phase jitter ~36°,
   so colour decodes to noise. Needs a known-colour capture to validate; may stay B&W for these cams.
5. **Picture quality** — de-emphasis tuning, comb filter, despiker, dropout concealment.
6. **Real-time** — C port ✓ v0.8 (correctness 1.0); TODO: vectorize FIRs + faster stats to hit real time.
7. **Android (NDK)** — plan in docs/INTEGRATION.md ✓ v0.10. Wrap demod.c as a FrontEnd::decode(d)->Frame,
   add as a selectable decoder beside fpvDROID's, A/B on hardware. TODO: the wiring (needs the SDR).
8. **Validation** — synthetic ground-truth round-trip ✓ v0.6 (correlation/PSNR); TODO: score vs. real reference, glass-to-glass latency.

## Licensing
Our code, GPL-2.0-or-later (ships in the GPL-2.0 app). As copyright holder, AERORUSH can also offer it
to other projects (e.g. an AGPL-3.0 sibling) under their terms. We never copy or translate third-party
GPL code into this — clean-room only.

## Test inputs
Recorded FPV I/Q (16-bit LE interleaved, 15.36 MS/s single / 30.72 MS/s pair). See each capture's
sample rate and layout before decoding.
