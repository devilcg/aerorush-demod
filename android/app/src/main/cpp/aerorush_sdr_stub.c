// SPDX-License-Identifier: GPL-2.0-or-later
// Copyright (c) 2026 AERORUSH FPV.
// Stub for the native USB-SDR bridge. open() returns a negative handle, so the app reports "backend
// not built" and stays on the synthetic source. Replaced by the real bridge over wifi-sdr/devourer
// (wsdr::Receiver, open-by-fd) once that stack is built for Android — see docs/SDR-INTEGRATION.md.
#include <jni.h>

JNIEXPORT jstring JNICALL
Java_ai_aerorush_fpv_SdrNative_usb3Switch(JNIEnv *e, jclass c, jint fd) {
  (void)c; (void)fd;
  return (*e)->NewStringUTF(e, "");  // stub: no switch
}

JNIEXPORT jint JNICALL
Java_ai_aerorush_fpv_SdrNative_open(JNIEnv *e, jclass c, jint fd, jint vid, jint pid,
                                    jdouble freqHz, jint rateSel, jdouble gainDb) {
  (void)e; (void)c; (void)fd; (void)vid; (void)pid; (void)freqHz; (void)rateSel; (void)gainDb;
  return -1; // not built yet
}

JNIEXPORT jint JNICALL
Java_ai_aerorush_fpv_SdrNative_read(JNIEnv *e, jclass c, jint handle, jshortArray out) {
  (void)e; (void)c; (void)handle; (void)out;
  return 0;
}

JNIEXPORT void JNICALL
Java_ai_aerorush_fpv_SdrNative_tune(JNIEnv *e, jclass c, jint handle, jdouble freqHz) {
  (void)e; (void)c; (void)handle; (void)freqHz;
}

JNIEXPORT void JNICALL
Java_ai_aerorush_fpv_SdrNative_close(JNIEnv *e, jclass c, jint handle) {
  (void)e; (void)c; (void)handle;
}
