# Integrating the AERORUSH demod into the app (fpvDROID fork)

Goal: get our own decoder running on the phone so the app is genuinely AERORUSH's, and test it on
Goggles 2 hardware. This is the plan; the actual wiring is done with the SDR hardware present so each
step is verified on a live signal.

## The seam (found in the fpvDROID fork's native tree)

fpvDROID splits the chain the same way we do:

```
RTL8812BU IQ ──(native/radio: gain control, 2-antenna combine, FM discriminator)──► DemodBlock.d
            DemodBlock.d (std::vector<float>, the discriminator output)
                     │
            (native/dsp: FrontEnd::decode(d) — NTSC sync + lines) ──► Frame (720x484 uint8)
                     │
            FrameSink ──► native/render (screen.h) ──► phone display + our Goggles 2 output
```

Two clean boundaries:
- **`DemodBlock.d`** (`native/radio/decode_queue.h`) — the FM **discriminator output**. This is exactly
  what our decoder takes: our `recover_sync` / `decode_fields` (and the C `demod.c`) start from the
  discriminator output too. So our `fm_demodulate` is *not* needed on-phone — fpvDROID's radio already
  produces `d`.
- **`Frame`** (`native/dsp/video.h`: `data` uint8 lines, `width`×`height`, `y0..y1`) — the decoded
  picture, delivered through `FrameSink`.

## Option A — swap only the NTSC decode (recommended first)

Replace `native/dsp`'s `FrontEnd::decode(const std::vector<float>& d)` with an AERORUSH decoder that:
takes the same `d`, runs our sync lock + per-line gate + flywheel coast (+ colour), and emits `Frame`s
through the same `FrameSink`.

- **Keeps** fpvDROID's mature radio front-end: gain control, **two-antenna combine (MRC)**, blind-spot
  handling. We do not have equivalents of these yet, so keeping them is the honest, higher-quality choice.
- **Brings** our value: the coherence/quality gate, flywheel coast, and our colour path.
- `demod.c` already does this decode from `d`; wrap it behind the `FrontEnd::decode` signature and emit
  `Frame` instead of a PGM.

## Option B — replace radio + dsp (fully ours)

Take raw IQ from the wifi-sdr driver and run our `fm_demodulate` + decode. Maximally "ours", but it
drops fpvDROID's gain/combine/MRC, which would **reduce quality** until we rebuild those. Not the first
step.

## Honest note (do not repeat the "better code already exists" mistake)

fpvDROID's decoder is mature: comb filter, PAL as well as NTSC, HDZero, blind-spot repair, two-antenna
combine. Our C decoder is simpler and, today, NTSC-mono only. A straight default-swap could lower
quality. So:

1. Add the AERORUSH decoder as a **selectable** decoder (a View-tab option: "Decoder: fpvDROID / AERORUSH
   (beta)"), not a replacement.
2. On hardware, decode the **same** live signal both ways and compare (picture, dropouts, latency).
3. Make AERORUSH the default only once it matches or beats fpvDROID on our signals. Until then it is a
   real, shippable "our own decoder" the app can use, without regressing anyone.

This is also the cleanest licensing story: our decoder is our copyright (GPL-2.0-or-later), so it drops
into the GPL-2.0 app with no third-party code copied or translated.

## Concrete steps (with hardware)

1. Build `demod.c`'s decode as a C++ class matching `FrontEnd::decode(const std::vector<float>& d,
   double t_end)` → `FrameSink`, output sized to fpvDROID's Frame (720×484 NTSC). Reuse our histogram
   stats and vectorized FIR.
2. Measure it on the phone (ARM) on a captured `d` block; confirm real-time per field (≤ 16.68 ms) and
   add NEON if needed.
3. Wire it as an alternative `FrontEnd` behind a menu toggle; keep fpvDROID's radio.
4. Live A/B on Goggles 2: same antenna, switch decoders, compare picture + latency.
5. Port colour into the Frame path once mono is solid on hardware.
