# USB SDR backend (RTL8812BU) — integration plan

Goal: feed real 5.8 GHz analog-FPV IQ into our clean-room decoder on Android, by reusing an existing
GPL SDR stack (attributed), instead of reverse-engineering the Realtek chip ourselves.

## Why reuse, not clean-room

The RTL8812BU (RTL8822B "Jaguar2") is a Wi-Fi chip. Turning it into a raw-IQ receiver needs its
SDR-mode bring-up: firmware load, RF/PLL tuning, and a small MIPS16e2 streamer program loaded into the
chip's embedded CPU that ships 64 KiB ADC banks over USB bulk-IN. None of this is in any Realtek
datasheet — it was reverse-engineered by GPL projects. Re-deriving it from first principles (as we did
for the NTSC decoder) is not feasible; re-deriving it from our own USB captures is possible but needs
the hardware and weeks of work. So we reuse the GPL stack with attribution. Our app is
GPL-2.0-or-later, so linking GPL-2.0-only code is license-compatible (the combined binary is
GPL-2.0-only).

## The stack

```
libusb (LGPL)                     USB transport
  └─ devourer (GPL-2.0)           chip bring-up: power, firmware, MAC/BB/RF, tuning
       └─ wifi-sdr (GPL-2.0)      raw-IQ layer: LA ring + MIPS streamer -> 64 KiB banks
            └─ UsbSdrSource (ours)  unpack LA banks -> int16 IQ
                 └─ our decoder (ours)   FM/NTSC -> picture
                      └─ our UI (ours)
```

Pinned upstream: `sdr/wifi-sdr` submodule = `gilankpam/wifi-sdr@kepyur-base` (which carries
`external/devourer` = `snokvist/devourer` and `external/libusb`).

## The API we target (`wsdr::Receiver`, src/receiver.h)

- Open: `Session::OpenOpts.sys_fd = <fd>` — **Android path**: pass the fd from
  `UsbDeviceConnection.getFileDescriptor()`; wifi-sdr wraps it with `libusb_wrap_sys_device` (no bus
  scan, no root). This is exactly how we open on Android.
- Settings: `RxSettings { freq, rate_sel, gain_db, narrow, agc }`.
  - RTL8812BU continuous IQ: `rate_sel=4` → 5 MS/s, `rate_sel=5` → 2.5 MS/s (USB2). Narrowband mode
    tunes a 5/10 MHz channel = the anti-alias filter.
- Stream: `Receiver` runs a worker thread; a **sink callback** gets each completed 64 KiB LA bank on
  the libusb event thread. The sink must only copy (a stall there faults the chip). Unpacking
  (la_i/la_q, path_b), DC removal and the residual-frequency shift happen on our consumer thread —
  `BankMeta` carries what's needed.
- Tune / sweep: retune between runs; `sweep()` steps a list of centres with a dwell each — this is our
  **channel scan** (dwell per FPV channel, read band power).

## Android flow (what connects to what)

1. Kotlin `UsbSdrSource.open()` — find Realtek dongle (VID 0x0BDA, e.g. PID 0xB812), request USB
   permission, `UsbManager.openDevice()` → `UsbDeviceConnection`.
2. `val fd = conn.fileDescriptor` → pass to native `SdrNative.open(fd, vid, pid, freqHz, rateSel, gainDb)`.
3. Native bridge (to write): construct `wsdr::Receiver` with `OpenOpts.sys_fd=fd`, apply `RxSettings`,
   start; the bank sink copies into a lock-free ring.
4. `SdrNative.read(handle, shortArray)` — consumer side: pop banks, unpack LA → int16 IQ interleaved
   into the caller's buffer, return complex samples. This is exactly what `DecoderView` already feeds
   to our decoder (the synthetic source uses the same signature).
5. `SdrNative.tune(handle, freqHz)` / `scan` via dwell; `SdrNative.close(handle)`.

The Kotlin side (`UsbSdrSource`) is already wired to these `SdrNative` entry points; today the native
bodies are stubs that report "backend not built", so selecting USB SDR opens the device and shows
status but produces no samples. The app stays on the synthetic source until the native build lands.

## Remaining work (needs the dongle to validate)

1. Build `libusb` + `devourer` + `wifi-sdr/src` for Android `arm64-v8a` via CMake (follow the stack's
   own CMakeLists). Needs a **MIPS assembler** at build time (`mipsel-linux-gnu-as`) for the chip
   streamer — CI installs `binutils` for that target.
2. Bundle the devourer firmware + the MIPS streamer blob as app assets; load at bring-up.
3. Write the native bridge `aerorush_sdr` implementing `SdrNative.*` on top of `wsdr::Receiver`
   (open-by-fd, bank sink → ring, LA→IQ unpack).
4. On hardware: confirm bring-up on `0bda:b812`, pick `rate_sel` (start 5 MS/s), verify our decoder
   locks on the real stream; tune the channel scan (dwell + band power).

## Licensing

devourer and wifi-sdr are GPL-2.0-only; libusb is LGPL-2.1. Our code is GPL-2.0-or-later. The APK that
links them is GPL-2.0-only. Attribution is in the repo README and CREDITS.

## Status — 2026-12-12: bridge written and validated against the API

The native bridge (`android/app/src/main/cpp/aerorush_sdr.cpp`) is written and **compiles and links
cleanly against the full wifi-sdr + devourer stack on the host** (Linux x86-64). All the API symbols
resolve: `wsdr::Receiver` (open-by-fd, `start`/`set`/`stop`), `wsdr::la_i` / `la_q` (LA-word → 12-bit
I/Q, path A), and devourer's `Logger`. wifi-sdr itself builds end to end (the MIPS16e2 on-chip streamer
is assembled with `binutils-mipsel-linux-gnu` + `xxd`; `libwsdrcore.a`, `libdevourer.a`, `libiqdsp.a`).

What the bridge does:
- `open(fd, …)` → wraps the usbfs fd (`OpenOpts::sys_fd`), opens the Receiver with `RxSettings{freq,
  rate_sel, gain_db, agc=false}`, and starts the stream.
- The stream sink unpacks each 64-bit LA word to a 12-bit I/Q pair, **mixes off the ~5 MHz synthesiser
  residual** (`BankMeta::shift_hz`) with an NCO so `read()` returns baseband IQ, and queues it in a ring.
- `read()` pops interleaved int16 IQ (pull model for the app); `tune()` retunes; `close()` stops.

### Remaining (Android build + hardware)

1. **Android native build**: `CMakeLists.txt` gains an `AERORUSH_SDR` option. When ON it builds libusb
   from source (usbfs backend, Android), `add_subdirectory` wifi-sdr, and the C++ bridge in place of the
   stub. The host build proves the code and deps; the NDK arm64 cross-compile (as fpvDROID already does)
   is the plumbing.
2. **CI**: install `binutils-mipsel-linux-gnu` + `xxd`, build with `-DAERORUSH_SDR=ON`.
3. **Hardware**: open the dongle from Kotlin (`UsbManager` → fd), feed `read()` IQ to the decoder, display.
