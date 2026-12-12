cmake_minimum_required(VERSION 3.22)
project(aerorush C CXX)

# AERORUSH_SDR=ON builds the real USB-SDR backend (wifi-sdr + devourer + libusb, GPL-2.0, attributed).
# OFF (default) builds the stub, so the app always builds without the SDR toolchain (mipsel binutils).
option(AERORUSH_SDR "Build the RTL8812BU SDR backend (wifi-sdr/devourer)" OFF)

set(AERORUSH_SRC aerorush_lib.c aerorush_jni.c)

if(AERORUSH_SDR)
  # Repo root (this file is app/src/main/cpp): ../../../../.. -> aerorush-demod
  get_filename_component(AERO_ROOT "${CMAKE_CURRENT_SOURCE_DIR}/../../../../.." ABSOLUTE)
  set(WSDR_DIR "${AERO_ROOT}/sdr/wifi-sdr")
  set(LIBUSB_DIR "${AERO_ROOT}/sdr/libusb")

  # --- libusb from source (Android usbfs backend) + a pkg-config file devourer's pkg_check_modules finds ---
  add_library(usb-1.0-static STATIC
    ${LIBUSB_DIR}/libusb/core.c ${LIBUSB_DIR}/libusb/descriptor.c ${LIBUSB_DIR}/libusb/hotplug.c
    ${LIBUSB_DIR}/libusb/io.c ${LIBUSB_DIR}/libusb/strerror.c ${LIBUSB_DIR}/libusb/sync.c
    ${LIBUSB_DIR}/libusb/os/linux_usbfs.c ${LIBUSB_DIR}/libusb/os/linux_netlink.c
    ${LIBUSB_DIR}/libusb/os/events_posix.c ${LIBUSB_DIR}/libusb/os/threads_posix.c)
  target_include_directories(usb-1.0-static PRIVATE ${LIBUSB_DIR}/android ${LIBUSB_DIR}/libusb/os)
  target_include_directories(usb-1.0-static PUBLIC ${LIBUSB_DIR}/libusb)
  target_compile_options(usb-1.0-static PRIVATE -w)
  target_link_libraries(usb-1.0-static PUBLIC log)

  set(_pcdir ${CMAKE_BINARY_DIR}/pkgconfig)
  file(MAKE_DIRECTORY ${_pcdir})
  file(WRITE ${_pcdir}/libusb-1.0.pc
    "Name: libusb-1.0\nDescription: libusb (AERORUSH, in-tree for Android)\nVersion: 1.0.29\nLibs:\nCflags: -I${LIBUSB_DIR}/libusb\n")
  set(ENV{PKG_CONFIG_LIBDIR} ${_pcdir})
  set(ENV{PKG_CONFIG_PATH} ${_pcdir})
  set(ENV{PKG_CONFIG_SYSROOT_DIR} "")

  # --- wifi-sdr (+ devourer; assembles the MIPS16e2 streamer with mipsel binutils) ---
  add_subdirectory(${WSDR_DIR} wifi-sdr EXCLUDE_FROM_ALL)
  target_link_libraries(devourer PUBLIC usb-1.0-static)

  list(APPEND AERORUSH_SRC aerorush_sdr.cpp)
else()
  list(APPEND AERORUSH_SRC aerorush_sdr_stub.c)
endif()

add_library(aerorush SHARED ${AERORUSH_SRC})
target_compile_options(aerorush PRIVATE -O3 -ffast-math)

find_library(log-lib log)
target_link_libraries(aerorush ${log-lib} m)

if(AERORUSH_SDR)
  target_include_directories(aerorush PRIVATE
    ${WSDR_DIR}/src ${WSDR_DIR}/external/devourer/src
    ${WSDR_DIR}/external/devourer/examples/common ${WSDR_DIR}/external/devourer/hal
    ${CMAKE_BINARY_DIR}/wifi-sdr/fw)
  target_link_libraries(aerorush wsdrcore devourer iqdsp usb-1.0-static)
  target_compile_definitions(aerorush PRIVATE AERORUSH_SDR=1)
endif()
