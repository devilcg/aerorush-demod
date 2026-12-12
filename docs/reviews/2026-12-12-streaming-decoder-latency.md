# On-hardware review — streaming decoder + latency (2026-12-12)

Hardware: RTL8812BU USB Wi-Fi SDR + 5.8 GHz analog VTX (real PAL signal), decoded on a Galaxy Z Fold3.
Tested from the fpvDROID fork with the **AERORUSH** decoder toggle. Several on-hardware clips were
reviewed through the day (KakaoTalk videos, 2026-12-12 10:16–11:10 KST).

## What changed

The AERORUSH decoder was reworked from a **batch** decoder (buffer a field, decode, repeat) into one that
**drives fpvDROID's streaming video pipeline** (`FrontEnd`/`Decoder` + `line_separator`, `burst_lock`,
`field_rhythm`, `sync_levels`, `picture_filters`, …; GPL-2.0, attributed). AERORUSH owns the integration:
it is handed the discriminator output (`DemodBlock.d`), configures the engine, and relays frames through the
same sink. Strips (low-latency, line-by-line output) are on.

The batch version was fixed one symptom at a time and kept hitting the next (colour bands → PAL switch,
wrong polarity → lock-rate detect, vertical roll → buffer size, then flicker / mono pop-outs, then a
sliding-buffer attempt that **garbled** on the live signal, then right-edge tearing). Adopting the proven
streaming engine wholesale removed all of those at once.

## Result (on hardware)

- **Rich, correct PAL colour**, matching fpvDROID's own decoder (green mat + logo, magenta frog, salmon
  tube, skin tones). See `aerorush-streaming-color.png`.
- **No** colour bands, red/green scanlines, mono pop-outs, vertical roll, or right-edge tearing.
- **Low latency** — the user reported it "feels no different from receiving straight off an FPV RX."
  See `hardware-streaming-latency-test.png`.

## Estimated latency (glass-to-glass)

Roughly **20–35 ms**, dominated by USB capture and the phone display — **not** the decoder.

| Stage | ~ latency |
|---|---|
| Analog RX | ~0 ms |
| USB3 capture / transfer | ~5–10 ms (largest) |
| Demod + decode (streaming) | ~2–5 ms |
| Strip buffer (`kStripRows` = 32 lines ≈ 2 ms of picture) | ~2 ms |
| Display composite / panel (Z Fold3 up to 120 Hz) | ~8–16 ms |

Strips mean a field is emitted in ~32-line pieces as they are drawn, not buffered whole, so the decoder adds
only a couple of ms. This is in the same range as analog FPV goggles' display path (~15–30 ms), which is why
it feels like a direct RX feed.

**To measure exactly:** film a millisecond stopwatch with the FPV camera and capture the real stopwatch and
the on-screen one in one high-speed (240 fps) frame; the difference is glass-to-glass latency.

## Next

- Our standalone app (`ai.aerorush.fpv`) still has **SDR stubs** — the real blocker. Build the SDR backend
  (wifi-sdr / devourer, open-by-fd) so the app captures from the RTL8812BU standalone.
- Bring over the features we need: channel scan, goggle-fit (DJI Goggles2 output), diversity.
- Per ROADMAP: ship on the (GPL) streaming decoder near-term; grow the clean-room decoder to parity and swap
  it in later.
