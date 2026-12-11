// SPDX-License-Identifier: GPL-2.0-or-later
// Copyright (c) 2026 AERORUSH FPV. JNI bridge for the standalone app: synth + decode.
#include <jni.h>

int aerorush_decode_iq(const short *raw, int ns, double fs, int color, int *argb, int w, int h);
int aerorush_synth(short *iq, int cap, double fs, double phase01, int color);

JNIEXPORT jint JNICALL
Java_ai_aerorush_fpv_NativeCore_synth(JNIEnv *env, jclass c, jshortArray jiq, jint ns, jdouble fs, jdouble phase01, jboolean color) {
  (void)c;
  jshort *iq = (*env)->GetShortArrayElements(env, jiq, 0);
  int n = aerorush_synth((short *)iq, ns, fs, phase01, color ? 1 : 0);
  (*env)->ReleaseShortArrayElements(env, jiq, iq, 0);
  return n;
}

JNIEXPORT jint JNICALL
Java_ai_aerorush_fpv_NativeCore_decode(JNIEnv *env, jclass c, jshortArray jiq, jint ns, jdouble fs, jboolean color, jintArray jargb, jint w, jint h) {
  (void)c;
  jshort *iq = (*env)->GetShortArrayElements(env, jiq, 0);
  jint *argb = (*env)->GetIntArrayElements(env, jargb, 0);
  int good = aerorush_decode_iq((short *)iq, ns, fs, color ? 1 : 0, (int *)argb, w, h);
  (*env)->ReleaseIntArrayElements(env, jargb, argb, 0);
  (*env)->ReleaseShortArrayElements(env, jiq, iq, JNI_ABORT);
  return good;
}
