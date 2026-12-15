<!-- Analog FPV Wi-Fi demodulation for DJI Goggles: receive 5.8 GHz analog FPV video on a Wi-Fi SDR
     dongle (RTL8812BU) and decode it to a picture in software, to view analog FPV in DJI Goggles 2 with
     no analog receiver or capture card. Keywords: analog FPV, 5.8 GHz, Wi-Fi SDR, RTL8812BU, FM
     demodulation, NTSC decoder, software defined radio, DJI Goggles, DJI Goggles 2, analog FPV on DJI
     goggles. -->
# Analog FPV on Wi-Fi SDR — software 5.8 GHz demodulator (AERORUSH demod)

> ## 🇰🇷 한국 사용자 → **[한국어 매뉴얼 · 하드웨어 구매 리스트](README.ko.md)**
> 프로젝트 설명 · 필요한 장비(RTL8812BU SDR 동글 · USB 3.2 허브 · 고글 연결) · 연결도 · 사용법.

> ## ⚡ Use v0.1.9 or later — major picture-quality upgrade
> The decoder now **weaves both interlaced video fields into one full-resolution frame**, so the goggles picture is **sharp at 720p** instead of soft. Earlier builds showed a single field — half the vertical resolution; v0.1.9 roughly doubles the vertical detail (measured 3.74× on a real recording).
> **👉 [Download v0.1.9 or later](https://github.com/devilcg/aerorush-demod/releases/latest)** — toggle under *Picture → Full resolution (weave)*.
> _(Secondary: recordings now save straight to your gallery, DCIM/AERORUSH.)_

**Receive analog 5.8 GHz FPV video on a cheap Wi-Fi SDR dongle (RTL8812BU) and decode it to a picture
entirely in software** — FM discriminator → NTSC sync and lines → colour. No analog receiver, no capture
card.

## 📲 Get the app & fly

**Download the latest Android app:** **[Releases → aerorush-fpv.apk](https://github.com/devilcg/aerorush-demod/releases/latest)**

🇰🇷 한국어 설치·장비·연결 안내는 **[한국어 매뉴얼](README.ko.md)** 을 참고하세요.

> ### ⚠️ Motion break-up — improved in v0.1.8
> Some setups showed a blocky, "digital"-looking **break-up of the picture during motion**. v0.1.8 makes the stream more robust to it.
> If you still see it, **lower the goggle size to ~90%** in the app (**DJI** tab → *Goggles size*) — the black border keeps each frame under the goggles' per-frame limit.
> A cleaner VTX/camera power feed (a filtered BEC, not a noisy ESC BEC) fixes it at the source.


**How to connect:**

```
phone ──OTG──> powered USB hub ──> Wi-Fi SDR dongle (RTL8812BU)
                               └──> DJI Goggles 2 / Integra
```

1. Use a **powered** USB hub — the dongle and goggles together draw more than the phone can supply.
2. Plug the **RTL8812BU Wi-Fi SDR dongle** and the **goggles** into the hub.
3. Connect the goggles with a **USB-A cable** — ⚠️ **C-to-C does not work**.
4. Power the goggles on and open **More › DJI Virtual Flight**. The picture appears on its own
   (if not, toggle **DJI Goggles 2 output** off/on in the app's **View** tab).

**What we used (shopping list):**

- **Wi-Fi SDR dongle (the "receiver"):** NEXI 802.11ac dual-band — **RTL8812BU** chipset. Any AC1300-class
  RTL8812BU USB 3.0 adapter works; it is *not* an HDZero receiver, just a cheap Wi-Fi dongle.
- **Powered USB hub:** UGREEN Uno 6-port USB 3.2 — must have its **own power input** (USB-C 3.2 in,
  USB-A 3.2 ports). It powers the dongle so the phone doesn't drain.
- **Android phone** (runs the app) + **DJI Goggles 2 / Integra**.

Tip: **720p** is the goggle's sweet spot (crisp); goggles **size 90–100%** (100% default) and the position
sliders place the picture. Full in-app guide below.

## Demo — on hardware (2026-12-12)

<video src="https://github.com/devilcg/aerorush-demod/raw/main/docs/media/demo-aerorush-colour-v0.1.0.mp4" controls muted playsinline width="420"></video>

*AERORUSH decoder on hardware — analog FPV decoded in colour to DJI Goggles 2 output ([download](docs/media/demo-aerorush-colour-v0.1.0.mp4) if the player doesn't load).*

Real 5.8 GHz **analog PAL** decoded live on a phone from an RTL8812BU Wi-Fi SDR — **rich colour at low
latency**. It feels no different from a direct FPV RX feed; estimated glass-to-glass latency **~20–35 ms**
(dominated by USB capture + display, not the decoder). The decoder runs line-by-line (strips) with a
vertical flywheel, so there's no tearing or roll.

<a href="docs/media/demo-low-latency.mp4"><img src="docs/media/demo-poster.png" width="300" alt="On-hardware demo — analog FPV decoded in colour on a phone"></a>

▶ **[Watch the demo video](docs/media/demo-low-latency.mp4)** · more frames and the latency write-up in
[`docs/reviews/`](docs/reviews/2026-12-12-streaming-decoder-latency.md).

This is the **decoder** stage of the AERORUSH pipeline for watching **analog FPV in DJI Goggles 2**: the
Wi-Fi SDR receives the 5.8 GHz signal, this code turns it into a picture, and the picture is sent to the
goggles (the goggles-output side lives in the AERORUSH fpvDROID fork, not here). AERORUSH's own clean-room
decoder, written from DSP first principles (not derived from or translated out of any other project's
code), so AERORUSH owns the copyright.

- Mono **and colour** (burst-locked chroma), two-antenna **diversity**, sample-rate **auto-detect**.
- **Python** reference (`aerorush_demod.py`) and a **real-time C port** (`native/demod.c`) that produces
  the same picture (correlation 1.0).
- Validated with a **synthetic ground-truth** generator — picture accuracy is measured, not guessed
  (see `docs/CHARACTERIZATION.md`).
- `test_aerorush_demod.py` — unit tests on recorded and synthetic I/Q (no hardware).
- `ROADMAP.md` — version history and the stages to production; `docs/INTEGRATION.md` — putting it on the phone.

## Results

Real analog FPV capture (received by a Wi-Fi SDR), decoded to a picture — OSD, crosshair and scene
legible:

![real capture, mono](docs/images/01_real_capture_mono.png)

Two-antenna diversity on a harder capture (picks the live antenna):

![real capture, diversity](docs/images/02_real_capture_diversity.png)

Decoder correctness is **measured against known ground truth** with a synthetic NTSC-over-FM generator —
monochrome (corr 0.92) and colour (burst-locked chroma, R/G/B 0.94/0.99/0.89):

![synthetic mono](docs/images/03_synthetic_mono.png)
![colour bars](docs/images/04_colour_bars.png)

Noise robustness (picture accuracy vs SNR) — excellent to ~8 dB, and it honestly declares NO SIGNAL
where the picture stops being watchable:

![noise robustness](docs/images/05_noise_robustness.png)

## Hardware — the SDR dongle

You need a **USB 3.0 Wi-Fi adapter with the Realtek RTL8812BU chip** (AC1300 class), plus a USB 3 OTG
adapter/cable to the phone. A cheap generic one works.

- **Where to buy.** On [AliExpress](https://ko.aliexpress.com/), search the listings for
  `RTL8812BU USB WiFi` or **`AC1300 RTL8812BU`** — the same-chipset dongles (with or without an external
  antenna) come straight up.
- **Check before you buy.** Some cheap AliExpress listings look identical but ship the slower
  **RTL8811CU (AC600)** chip instead. Make sure the spec sheet clearly states **`RTL8812BU`** and
  **USB 3.0** — the RTL8811CU / AC600 is not fast enough for the video.

## The app — analog FPV into DJI Goggles 2 / Integra

The Android app receives the 5.8 GHz analog video on the Wi-Fi SDR, decodes it, and sends it to a
**DJI Goggles 2 / Integra** over USB in **More › DJI Virtual Flight** mode.

**How to connect (hardware):**

```
phone ──OTG──> powered USB hub ──> Wi-Fi SDR dongle (RTL8812BU)
                               └──> DJI Goggles 2 / Integra
```

1. Use a **powered** USB hub (the dongle and goggles together need more than the phone can supply).
2. Plug the **Wi-Fi SDR dongle** and the **goggles** into the hub.
3. Connect the goggles with a **USB-A cable** — **C-to-C does not work**.
4. Power the goggles on and open **More › DJI Virtual Flight**.

**Using it:**

- **Connection.** The Goggles 2 / Integra are detected automatically; the app keeps retrying the
  handshake, so the picture appears once Virtual Flight is open. If it doesn't, toggle the
  **DJI Goggles 2 output** off and on in the **View** tab.
- **Goggles size.** Default **90%** is the sweet spot. Adjust to taste — turn it up until the picture
  starts to go soft/noisy, then back off.
- **Centering.** Use the **horizontal / vertical** sliders to move the picture. Note: the Goggles 2
  place our frame toward one side, so a perfectly centered image is not possible — the sliders get it
  close.
- **Stream resolution.** **720p** is the goggle's sweet spot (crisp, no blocks). **540p** and **1080p**
  work too, but upscaling the low-line analog source to them loses sharpness.

## Use (the command-line decoder)

```bash
# single-antenna capture (sample rate auto-detected)
python aerorush_demod.py capture.iq out.pgm

# two-antenna pair capture (diversity picks the live antenna)
python aerorush_demod.py capture.iq out.pgm --pair

# force a sample rate
python aerorush_demod.py capture.iq out.pgm --rate 30720000
```

Run the tests (needs the recorded I/Q under `data/` or `demod/data/`):

```bash
python -m pytest -q
```

## Credits (reused software)

Our decoder, synthesiser, Android app and UI are our own. The USB SDR backend for the standalone app
(`android/`) reuses, with attribution, an existing GPL stack to bring up and stream the RTL8812BU — we
don't re-implement the chip (see `docs/SDR-INTEGRATION.md`):

- **wifi-sdr** — Realtek 88x2 as raw-IQ receiver. © its authors (gilankpam), GPL-2.0-only.
  https://github.com/gilankpam/wifi-sdr (pinned: `sdr/wifi-sdr` submodule)
- **devourer** — userspace Realtek bring-up/tuning driver. GPL-2.0-only.
  https://github.com/snokvist/devourer
- **libusb** — USB access. LGPL-2.1. https://github.com/libusb/libusb

Linking these makes the SDR-enabled APK **GPL-2.0-only**. Our own sources remain GPL-2.0-or-later.

---

By **AERORUSH FPV** (Cheonan · Asan FPV drone team). GPL-2.0-or-later.

> Independent, unofficial project. Not made, endorsed or supported by DJI. "DJI" and "DJI Goggles" are
> trademarks of their owner, used here only to say which goggles the wider AERORUSH pipeline targets.
