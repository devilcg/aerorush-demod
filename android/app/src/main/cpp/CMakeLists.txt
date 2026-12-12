cmake_minimum_required(VERSION 3.22)
project(aerorush C CXX)

# AERORUSH_SDR=ON builds the app on fpvDROID's full engine, exactly as the fork does: its JNI (jni/fpvdroid_jni.cpp
# -> libfpvdroid.so) over the radio engine (open-by-fd -> wifi-sdr capture -> antenna combine -> streaming decode)
# and the GLES Screen that draws frames straight to the Surface. GPL-2.0, reused with attribution. Our Kotlin
# (com.fpvdroid.app.Native/UsbLink) and our AERORUSH UI drive it; setAerorushDecoder(true) selects our decoder.
# OFF (default) builds a tiny stub so the app still builds without the SDR toolchain + submodule.
option(AERORUSH_SDR "Build on fpvDROID's full engine (libfpvdroid.so: radio + GLES screen)" OFF)

if(AERORUSH_SDR)
  # Repo root (this file is app/src/main/cpp): ../../../../.. -> aerorush-demod
  get_filename_component(AERO_ROOT "${CMAKE_CURRENT_SOURCE_DIR}/../../../../.." ABSOLUTE)
  # The fork's native build defines fpvdroid_dsp, fpvdroid_render (GLES), fpvdroid_radio, and the `fpvdroid`
  # SHARED target (its JNI). Gradle builds the `fpvdroid` target; only it and its deps compile.
  add_subdirectory(${AERO_ROOT}/third_party/fpvdroid/native fpvdroid)
else()
  add_library(aerorush SHARED aerorush_lib.c aerorush_jni.c aerorush_sdr_stub.c)
  target_compile_options(aerorush PRIVATE -O3 -ffast-math)
  find_library(log-lib log)
  target_link_libraries(aerorush ${log-lib} m)
endif()
