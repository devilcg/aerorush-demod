# AERORUSH demod — C build (host). For Android, the same sources go through the NDK toolchain.
CFLAGS ?= -O3 -march=native -ffast-math -Wall
demod: demod.c
	cc $(CFLAGS) -o demod demod.c -lm
clean:
	rm -f demod
