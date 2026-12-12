// SPDX-License-Identifier: GPL-2.0-or-later
// AERORUSH radio JNI — drives fpvDROID's proven radio engine (radio/radio.cpp: open-by-fd → wifi-sdr capture →
// antenna combine → streaming FM/analog decode → frames), GPL-2.0, reused with attribution. Our UI calls
// open/scan/watch/tune/close and pulls the latest frame (getFrame) to draw. This is the same engine that works
// under the AERORUSH toggle in the fork; here it is the app's own backend.
#include <jni.h>
#include <android/log.h>

#include <cstdint>
#include <cstring>
#include <memory>
#include <mutex>
#include <string>
#include <vector>

#define ARLOG(...) __android_log_print(ANDROID_LOG_INFO, "aerorush-radio", __VA_ARGS__)

#include "radio.h"    // Radio, Kind, Diversity (fpvDROID)
#include "video.h"    // Frame
#include "usbmode.h"  // request_usb3_fd — the 8812BU enumerates USB2; video needs the SuperSpeed switch

using namespace kp;

namespace {

struct RadioHolder {
  std::unique_ptr<Radio> radio;
  std::mutex mu;
  std::vector<uint8_t> frame;   // RGBA, full picture (strips composited in)
  int w = 0, h = 0;
  bool dirty = false;

  void on_frame(const Frame &f) {
    std::lock_guard<std::mutex> lk(mu);
    if (w != f.width || h != f.height || (int)frame.size() != f.width * f.height * 4) {
      w = f.width; h = f.height; frame.assign((size_t)w * h * 4, 0);
    }
    const int y0 = f.y0 < 0 ? 0 : f.y0, y1 = f.y1 > h ? h : f.y1;   // a strip updates [y0,y1); whole frame = [0,h)
    const size_t row = (size_t)w * 4;
    for (int y = y0; y < y1; y++) std::memcpy(&frame[(size_t)y * row], &f.data[(size_t)y * row], row);
    dirty = true;
  }
};

std::mutex g_mu;
std::unique_ptr<RadioHolder> g_rh;

}  // namespace

extern "C" {

// Switch the dongle to USB 3 (SuperSpeed) by fd. Returns the result name (+detail), e.g. "Requested: ...".
// On "Requested" the device re-enumerates: the caller must close the fd and reopen the new SuperSpeed device.
JNIEXPORT jstring JNICALL
Java_ai_aerorush_fpv_RadioNative_usb3Switch(JNIEnv *e, jclass, jint fd) {
  std::string detail;
  const auto r = wsdr::request_usb3_fd(static_cast<int>(fd), &detail);
  std::string out = wsdr::usb3_switch_name(r);
  if (!detail.empty()) out += ": " + detail;
  ARLOG("usb3 switch: %s", out.c_str());
  return e->NewStringUTF(out.c_str());
}

JNIEXPORT jboolean JNICALL
Java_ai_aerorush_fpv_RadioNative_superspeed(JNIEnv *, jclass) {
  std::lock_guard<std::mutex> lk(g_mu);
  return (g_rh && g_rh->radio && g_rh->radio->superspeed()) ? JNI_TRUE : JNI_FALSE;
}

// Returns "" on success, else the error message (same contract as the fork's Native_open).
JNIEXPORT jstring JNICALL
Java_ai_aerorush_fpv_RadioNative_open(JNIEnv *e, jclass, jint fd) {
  std::lock_guard<std::mutex> lk(g_mu);
  ARLOG("open: fd=%d", (int)fd);
  try {
    auto rh = std::make_unique<RadioHolder>();
    RadioHolder *p = rh.get();
    rh->radio = std::make_unique<Radio>([p](const Frame &f) { p->on_frame(f); });
    rh->radio->open(static_cast<int>(fd));
    g_rh = std::move(rh);
    ARLOG("open: ok");
    return e->NewStringUTF("");
  } catch (const std::exception &ex) {
    g_rh.reset();
    const char *w = ex.what();
    ARLOG("open failed: %s", w && w[0] ? w : "(no message)");
    return e->NewStringUTF(w && w[0] ? w : "open failed");
  } catch (...) {
    g_rh.reset();
    ARLOG("open failed: unknown exception");
    return e->NewStringUTF("open failed (unknown)");
  }
}

JNIEXPORT void JNICALL
Java_ai_aerorush_fpv_RadioNative_scan(JNIEnv *, jclass, jdouble preferHz) {
  std::lock_guard<std::mutex> lk(g_mu);
  if (g_rh && g_rh->radio) g_rh->radio->scan(static_cast<double>(preferHz), Kind::Analog);
}

JNIEXPORT void JNICALL
Java_ai_aerorush_fpv_RadioNative_watch(JNIEnv *, jclass, jdouble hz) {
  std::lock_guard<std::mutex> lk(g_mu);
  if (g_rh && g_rh->radio) g_rh->radio->watch(static_cast<double>(hz), Kind::Analog);
}

JNIEXPORT void JNICALL
Java_ai_aerorush_fpv_RadioNative_idle(JNIEnv *, jclass) {
  std::lock_guard<std::mutex> lk(g_mu);
  if (g_rh && g_rh->radio) g_rh->radio->idle();
}

JNIEXPORT jboolean JNICALL
Java_ai_aerorush_fpv_RadioNative_setGain(JNIEnv *, jclass, jdouble db) {
  std::lock_guard<std::mutex> lk(g_mu);
  return (g_rh && g_rh->radio && g_rh->radio->set_gain(static_cast<double>(db))) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_ai_aerorush_fpv_RadioNative_setDiversity(JNIEnv *, jclass, jint mode) {
  std::lock_guard<std::mutex> lk(g_mu);
  if (g_rh && g_rh->radio)
    g_rh->radio->set_diversity(mode == 1 ? Diversity::Combine : mode == 2 ? Diversity::Best : Diversity::Off);
}

JNIEXPORT jint JNICALL
Java_ai_aerorush_fpv_RadioNative_frameW(JNIEnv *, jclass) {
  std::lock_guard<std::mutex> lk(g_mu);
  return g_rh ? g_rh->w : 0;
}

JNIEXPORT jint JNICALL
Java_ai_aerorush_fpv_RadioNative_frameH(JNIEnv *, jclass) {
  std::lock_guard<std::mutex> lk(g_mu);
  return g_rh ? g_rh->h : 0;
}

// Copy the latest frame as ARGB_8888 ints into out (length >= w*h). Returns 1 if a new frame was ready, else 0.
JNIEXPORT jint JNICALL
Java_ai_aerorush_fpv_RadioNative_getFrame(JNIEnv *e, jclass, jintArray out) {
  std::lock_guard<std::mutex> lk(g_mu);
  if (!g_rh || g_rh->w == 0 || !g_rh->dirty) return 0;
  const int n = g_rh->w * g_rh->h;
  if (e->GetArrayLength(out) < n) return 0;
  jint *px = e->GetIntArrayElements(out, nullptr);
  const uint8_t *s = g_rh->frame.data();
  for (int i = 0; i < n; i++) {
    const uint8_t R = s[i * 4 + 0], G = s[i * 4 + 1], B = s[i * 4 + 2];
    px[i] = (jint)((0xFFu << 24) | (R << 16) | (G << 8) | B);
  }
  e->ReleaseIntArrayElements(out, px, 0);
  g_rh->dirty = false;
  return 1;
}

JNIEXPORT void JNICALL
Java_ai_aerorush_fpv_RadioNative_close(JNIEnv *, jclass) {
  std::lock_guard<std::mutex> lk(g_mu);
  if (g_rh && g_rh->radio) g_rh->radio->close();
  g_rh.reset();
}

}  // extern "C"
