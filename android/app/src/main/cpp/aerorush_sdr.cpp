// SPDX-License-Identifier: GPL-2.0-or-later
// AERORUSH SDR backend — capture IQ from an RTL8812BU / RTL8812CU Wi-Fi SDR via wifi-sdr + devourer
// (GPL-2.0, reused with attribution). Android open-by-fd: the Kotlin side hands us the usbfs fd from
// UsbDeviceConnection.getFileDescriptor(), which wifi-sdr wraps with libusb_wrap_sys_device.
//
// The app is a PULL consumer (SdrNative.read()), but wifi-sdr PUSHES 64 KiB "LA banks" to a sink on its
// stream thread. So the sink unpacks each 64-bit LA word to a 12-bit I/Q pair (wsdr::la_i / la_q, path A),
// mixes off the ~5 MHz synthesiser residual (BankMeta::shift_hz) with an NCO so read() returns baseband IQ,
// and queues it in a ring; read() pops from the ring.
//
// Built only when AERORUSH_SDR=ON (the wifi-sdr/devourer/libusb stack is present). Otherwise
// aerorush_sdr_stub.c provides the same JNI symbols and open() returns -1 ("backend not built").
#include <jni.h>

#include <atomic>
#include <cmath>
#include <cstdint>
#include <memory>
#include <mutex>
#include <string>
#include <thread>
#include <chrono>
#include <vector>

#include "receiver.h"    // wsdr::Receiver, RxSettings, BankMeta
#include "stream88xx.h"  // wsdr::la_i, wsdr::la_q
#include "logger.h"      // Logger, Logger_t
#include "usbmode.h"     // wsdr::request_usb3_fd — the 8812BU enumerates USB2; 20 MS/s needs the SuperSpeed switch

namespace {

struct Bridge {
  Logger_t log;
  std::unique_ptr<wsdr::Receiver> rx;

  std::mutex mu;                 // guards the ring
  std::vector<int16_t> ring;     // interleaved I, Q
  size_t head = 0, tail = 0, count = 0;  // count = int16 elements queued
  double fs = 0;

  // NCO state (stream thread only), to mix off BankMeta::shift_hz
  double nco_ph = 0;

  static constexpr size_t kRingCap = 1u << 21;  // 2 Mi int16 = 1 Mi complex (~50 ms at 20 MS/s)

  void push_bank(const uint8_t *bank, size_t bytes, const wsdr::BankMeta &m) {
    const uint64_t *w = reinterpret_cast<const uint64_t *>(bank);
    const size_t n = bytes / 8;
    const double dph = (m.fs > 0.0) ? (-2.0 * M_PI * m.shift_hz / m.fs) : 0.0;  // bring requested freq to 0
    std::lock_guard<std::mutex> lk(mu);
    if (ring.size() != kRingCap) { ring.assign(kRingCap, 0); head = tail = count = 0; }
    fs = m.fs;
    for (size_t i = 0; i < n; i++) {
      const float I = static_cast<float>(wsdr::la_i(w[i]));
      const float Q = static_cast<float>(wsdr::la_q(w[i]));
      const float cs = static_cast<float>(std::cos(nco_ph));
      const float sn = static_cast<float>(std::sin(nco_ph));
      const float Io = I * cs - Q * sn;
      const float Qo = I * sn + Q * cs;
      nco_ph += dph;
      if (nco_ph > M_PI) nco_ph -= 2 * M_PI; else if (nco_ph < -M_PI) nco_ph += 2 * M_PI;
      put(static_cast<int16_t>(std::lround(Io)), static_cast<int16_t>(std::lround(Qo)));
    }
  }

  // ring, mu held
  void put(int16_t I, int16_t Q) {
    if (count + 2 > kRingCap) { head = (head + 2) % kRingCap; count -= 2; }  // drop oldest (reader fell behind)
    ring[tail] = I; tail = (tail + 1) % kRingCap;
    ring[tail] = Q; tail = (tail + 1) % kRingCap;
    count += 2;
  }
  // Block until a full maxComplex buffer is available (or ~250 ms timeout), then drain it. The batch decoder
  // needs at least one whole field per call to find vertical sync; returning a partial buffer gives it a
  // fraction of a field and it decodes to noise. At 20 MS/s a 2-field buffer fills in ~42 ms.
  int pop(int16_t *out, int maxComplex) {
    const size_t want = static_cast<size_t>(maxComplex) * 2;
    for (int tries = 0; tries < 125; tries++) {         // up to ~250 ms
      {
        std::lock_guard<std::mutex> lk(mu);
        if (count >= want) break;
      }
      std::this_thread::sleep_for(std::chrono::milliseconds(2));
    }
    std::lock_guard<std::mutex> lk(mu);
    int k = 0;
    while (count >= 2 && k < maxComplex) {
      out[2 * k]     = ring[head]; head = (head + 1) % kRingCap;
      out[2 * k + 1] = ring[head]; head = (head + 1) % kRingCap;
      count -= 2; ++k;
    }
    return k;
  }
};

std::mutex g_mu;
std::unique_ptr<Bridge> g_bridge;

}  // namespace

extern "C" {

// Switch the dongle to USB 3 (SuperSpeed) by fd, so 20 MS/s can stream. Returns the result name (+detail):
// "Requested…" means it is re-enumerating — the caller must close the fd and reopen the new SuperSpeed device.
// Uses kepyur/wifi-sdr's own helper (not fpvDROID).
JNIEXPORT jstring JNICALL
Java_ai_aerorush_fpv_SdrNative_usb3Switch(JNIEnv *e, jclass, jint fd) {
  std::string detail;
  const auto r = wsdr::request_usb3_fd(static_cast<int>(fd), &detail);
  std::string out = wsdr::usb3_switch_name(r);
  if (!detail.empty()) out += ": " + detail;
  return e->NewStringUTF(out.c_str());
}

JNIEXPORT jint JNICALL
Java_ai_aerorush_fpv_SdrNative_open(JNIEnv *e, jclass c, jint fd, jint vid, jint pid,
                                    jdouble freqHz, jint rateSel, jdouble gainDb) {
  (void)e; (void)c; (void)vid;
  std::lock_guard<std::mutex> lk(g_mu);
  try {
    auto b = std::make_unique<Bridge>();
    b->log = std::make_shared<Logger>();
    b->rx = std::make_unique<wsdr::Receiver>(b->log);
    wsdr::RxSettings s;
    s.freq = static_cast<double>(freqHz);
    s.rate_sel = static_cast<int>(rateSel);
    s.gain_db = static_cast<double>(gainDb);
    s.agc = false;
    b->rx->open(static_cast<uint16_t>(pid), s, -1, std::string(), static_cast<int>(fd));
    Bridge *bp = b.get();
    b->rx->start([bp](const uint8_t *bank, size_t bytes, const wsdr::BankMeta &m) {
      bp->push_bank(bank, bytes, m);
    });
    g_bridge = std::move(b);
    return 0;  // single handle
  } catch (...) {
    g_bridge.reset();
    return -1;
  }
}

JNIEXPORT jint JNICALL
Java_ai_aerorush_fpv_SdrNative_read(JNIEnv *e, jclass c, jint handle, jshortArray out) {
  (void)c; (void)handle;
  std::lock_guard<std::mutex> lk(g_mu);
  if (!g_bridge) return 0;
  const jsize len = e->GetArrayLength(out);
  const int maxComplex = static_cast<int>(len / 2);
  if (maxComplex <= 0) return 0;
  jshort *buf = e->GetShortArrayElements(out, nullptr);
  const int n = g_bridge->pop(reinterpret_cast<int16_t *>(buf), maxComplex);
  e->ReleaseShortArrayElements(out, buf, 0);
  return n;
}

JNIEXPORT void JNICALL
Java_ai_aerorush_fpv_SdrNative_tune(JNIEnv *e, jclass c, jint handle, jdouble freqHz) {
  (void)e; (void)c; (void)handle;
  std::lock_guard<std::mutex> lk(g_mu);
  if (!g_bridge || !g_bridge->rx) return;
  wsdr::RxSettings s = g_bridge->rx->settings();
  s.freq = static_cast<double>(freqHz);
  g_bridge->rx->set(s);  // same 5 MHz synth step: recorded without a stream restart
}

JNIEXPORT void JNICALL
Java_ai_aerorush_fpv_SdrNative_close(JNIEnv *e, jclass c, jint handle) {
  (void)e; (void)c; (void)handle;
  std::lock_guard<std::mutex> lk(g_mu);
  if (g_bridge && g_bridge->rx) { g_bridge->rx->stop(); g_bridge->rx->close(); }
  g_bridge.reset();
}

}  // extern "C"
