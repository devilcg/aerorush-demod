cmake_minimum_required(VERSION 3.22)
project(aerorush C CXX)

# AERORUSH_SDR=ON builds the real backend: fpvDROID's radio engine (open-by-fd -> wifi-sdr capture -> combine ->
# streaming decode -> frames) + our thin radio JNI. GPL-2.0, reused with attribution. OFF (default) builds the
# stub, so the app always builds without the SDR toolchain (mipsel binutils + the fpvDROID submodule).
option(AERORUSH_SDR "Build the RTL8812BU SDR backend (fpvDROID radio engine)" OFF)

set(AERORUSH_SRC aerorush_lib.c aerorush_jni.c)

if(AERORUSH_SDR)
  # Repo root (this file is app/src/main/cpp): ../../../../.. -> aerorush-demod
  get_filename_component(AERO_ROOT "${CMAKE_CURRENT_SOURCE_DIR}/../../../../.." ABSOLUTE)
  # fpvDROID's native build: fpvdroid_dsp + fpvdroid_radio (+ its own wifi-sdr / devourer / libusb submodules).
  add_subdirectory(${AERO_ROOT}/third_party/fpvdroid/native fpvdroid EXCLUDE_FROM_ALL)
  list(APPEND AERORUSH_SRC aerorush_radio_jni.cpp)
else()
  list(APPEND AERORUSH_SRC aerorush_sdr_stub.c)
endif()

add_library(aerorush SHARED ${AERORUSH_SRC})
target_compile_options(aerorush PRIVATE -O3 -ffast-math)

find_library(log-lib log)
target_link_libraries(aerorush ${log-lib} m)

if(AERORUSH_SDR)
  get_filename_component(AERO_ROOT "${CMAKE_CURRENT_SOURCE_DIR}/../../../../.." ABSOLUTE)
  target_include_directories(aerorush PRIVATE
    ${AERO_ROOT}/third_party/fpvdroid/native/radio
    ${AERO_ROOT}/third_party/fpvdroid/native/dsp
    ${AERO_ROOT}/third_party/fpvdroid/third_party/wifi-sdr/src)
  target_link_libraries(aerorush fpvdroid_radio)
  target_compile_definitions(aerorush PRIVATE AERORUSH_SDR=1)
endif()
