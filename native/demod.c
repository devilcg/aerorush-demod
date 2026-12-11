// SPDX-License-Identifier: GPL-2.0-or-later
// Copyright (c) 2026 AERORUSH FPV. Clean-room C port of the AERORUSH analog-FPV demodulator (mono luma
// path), for the real-time / Android (NDK) target. Mirrors aerorush_demod.py; validated to produce the
// same picture on the recorded captures and on synthetic ground truth.
//
// Build:  cc -O3 -march=native -ffast-math -o demod native/demod.c -lm
// Use:    ./demod <in.iq> <out.pgm> [sample_rate_hz]   (default 15360000; 0 = not supported in C yet)
#include <math.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#define LINE_FREQ 15734.264
#define OUT_W 640

// O(n) histogram percentile (4096 bins). Bin width is tiny for these bounded signals, so the result
// matches an exact sort to well within the picture's precision (validated: correlation 1.0 vs Python).
static float percentile(const float *x, int n, double p) {
    float lo = x[0], hi = x[0];
    for (int i = 1; i < n; i++) { if (x[i] < lo) lo = x[i]; if (x[i] > hi) hi = x[i]; }
    if (hi <= lo) return lo;
    enum { B = 4096 };
    int h[B]; memset(h, 0, sizeof(h));
    float scale = (B - 1) / (hi - lo);
    for (int i = 0; i < n; i++) { int b = (int)((x[i] - lo) * scale); if (b < 0) b = 0; if (b >= B) b = B - 1; h[b]++; }
    long target = (long)(p / 100.0 * (n - 1)), cum = 0; int bin = 0;
    for (bin = 0; bin < B; bin++) { cum += h[bin]; if (cum > target) break; }
    if (bin >= B) bin = B - 1;
    return lo + bin / scale;
}
static float medianf(const float *x, int n) { return percentile(x, n, 50.0); }

// same-mode FIR convolution (zero-padded edges), kernel length taps (odd).
// Interior samples use a tight branch-free loop (auto-vectorizes); only the edges do bounds checks.
static void fir(const float *x, int n, const float *h, int taps, float *out) {
    int half = taps / 2;
    int i0 = half, i1 = n - half;
    for (int i = 0; i < i0 && i < n; i++) {                 // left edge
        double acc = 0;
        for (int k = 0; k < taps; k++) { int j = i + k - half; if (j >= 0 && j < n) acc += (double)x[j] * h[k]; }
        out[i] = (float)acc;
    }
    for (int i = i0; i < i1; i++) {                          // interior: all taps in range
        const float *xp = x + i - half;
        float acc = 0;
        for (int k = 0; k < taps; k++) acc += xp[k] * h[k];
        out[i] = acc;
    }
    for (int i = (i1 > i0 ? i1 : i0); i < n; i++) {          // right edge
        double acc = 0;
        for (int k = 0; k < taps; k++) { int j = i + k - half; if (j >= 0 && j < n) acc += (double)x[j] * h[k]; }
        out[i] = (float)acc;
    }
}
static void make_lowpass(float *h, int taps, double fs, double fc) {
    int half = taps / 2; double sum = 0;
    for (int k = 0; k < taps; k++) {
        double t = k - (taps - 1) / 2.0;
        double s = (t == 0) ? 1.0 : sin(2 * M_PI * fc / fs * t) / (M_PI * (2 * fc / fs) * t); // sinc
        double win = 0.5 - 0.5 * cos(2 * M_PI * k / (taps - 1));                                // hann
        h[k] = (float)(2 * fc / fs * s * win);
        sum += h[k];
    }
    for (int k = 0; k < taps; k++) h[k] /= (float)sum;
    (void)half;
}
static void make_notch(float *h, int taps, double fs, double f0, double bw) {
    // band-reject = delta - bandpass(around f0)
    for (int k = 0; k < taps; k++) {
        double t = k - (taps - 1) / 2.0;
        double bp = 2 * (bw / fs) * ((t == 0) ? 1.0 : sin(2 * M_PI * (bw / fs) * t) / (M_PI * (2 * bw / fs) * t));
        bp *= cos(2 * M_PI * f0 / fs * t);
        double win = 0.5 - 0.5 * cos(2 * M_PI * k / (taps - 1));
        bp *= win;
        h[k] = (float)((k == (taps - 1) / 2 ? 1.0 : 0.0) - bp);
    }
}

int main(int argc, char **argv) {
    if (argc < 3) { fprintf(stderr, "usage: %s <in.iq> <out.pgm> [fs_hz]\n", argv[0]); return 2; }
    double fs = (argc > 3) ? atof(argv[3]) : 15360000.0;

    // read int16 LE interleaved I/Q
    FILE *f = fopen(argv[1], "rb");
    if (!f) { perror("open"); return 1; }
    fseek(f, 0, SEEK_END); long bytes = ftell(f); fseek(f, 0, SEEK_SET);
    int ns = bytes / 4;                       // complex samples
    short *raw = malloc(bytes);
    if (fread(raw, 1, bytes, f) != (size_t)bytes) { fprintf(stderr, "read\n"); return 1; }
    fclose(f);

    // FM discriminator  d[n] = angle(x[n] * conj(x[n-1]))
    int nd = ns - 1;
    float *d = malloc(nd * sizeof(float));
    for (int n = 1; n < ns; n++) {
        float In = raw[2*n], Qn = raw[2*n+1], Ip = raw[2*(n-1)], Qp = raw[2*(n-1)+1];
        d[n-1] = atan2f(Qn*Ip - In*Qp, In*Ip + Qn*Qp);
    }
    // FM-click clip: median +/- 6*MAD
    float md = medianf(d, nd);
    float *absdev = malloc(nd * sizeof(float));
    for (int i = 0; i < nd; i++) absdev[i] = fabsf(d[i] - md);
    float mad = 1.4826f * medianf(absdev, nd) + 1e-9f;
    for (int i = 0; i < nd; i++) { if (d[i] > md+6*mad) d[i]=md+6*mad; else if (d[i] < md-6*mad) d[i]=md-6*mad; }
    free(absdev);

    // de-emphasis (one-pole, 0.15us) then LPF to video bandwidth
    double a = exp(-1.0 / (fs * 0.15e-6)); double acc = 0;
    for (int i = 0; i < nd; i++) { acc = (1-a)*d[i] + a*acc; d[i] = (float)acc; }
    float hlp[31]; make_lowpass(hlp, 31, fs, 4.2e6);
    float *cvbs = malloc(nd * sizeof(float)); fir(d, nd, hlp, 31, cvbs);

    // geometry
    double spl = fs / LINE_FREQ;
    int sw = (int)lround(4.7e-6*fs);
    int bp0 = sw + (int)lround(1.5e-6*fs), bp1 = bp0 + (int)lround(2.5e-6*fs);
    int a0 = (int)lround(9.4e-6*fs), a1 = a0 + (int)lround(52.0e-6*fs), W = a1 - a0;

    // recover_sync: LPF 0.3MHz, adaptive threshold, period lock
    float hs[31]; make_lowpass(hs, 31, fs, 0.3e6);
    float *s = malloc(nd * sizeof(float)); fir(cvbs, nd, hs, 31, s);
    float lo = percentile(s, nd, 2.0), med = medianf(s, nd);
    float thr = lo + 0.35f*(med - lo);
    int cap = (int)(nd/spl) + 8, *starts = malloc(cap*sizeof(int)), nstart = 0;
    // detect sync tips (falling edges below thr), then period-lock
    int first = -1;
    for (int i = 1; i < nd; i++) if (!(s[i-1]<thr) && (s[i]<thr)) { first = i; break; }
    if (first < 0) { fprintf(stderr, "no sync\n"); return 1; }
    starts[nstart++] = first;
    double pos = first, win = 0.12*spl;
    while (pos + spl < nd) {
        double pred = pos + spl; int best = (int)lround(pred); double bd = 1e18;
        for (int i = (int)(pred-win); i <= (int)(pred+win); i++)
            if (i>0 && i<nd && !(s[i-1]<thr) && (s[i]<thr) && fabs(i-pred)<bd) { bd=fabs(i-pred); best=i; }
        starts[nstart++] = best; pos = best;
    }

    // luma: notch 3.58MHz then LPF 3.2MHz
    float hn[63]; make_notch(hn, 63, fs, 3579545.0, 1.1e6);
    float *tmp = malloc(nd*sizeof(float)); fir(cvbs, nd, hn, 63, tmp);
    float hl2[31]; make_lowpass(hl2, 31, fs, 3.2e6);
    float *luma = malloc(nd*sizeof(float)); fir(tmp, nd, hl2, 31, luma);
    float hsm[31]; make_lowpass(hsm, 31, fs, 0.5e6);
    float *sm = malloc(nd*sizeof(float)); fir(cvbs, nd, hsm, 31, sm);

    // per-line sync height
    float *sh = malloc(nstart*sizeof(float)); int nsh=0;
    for (int li=0; li<nstart; li++) { int s0=starts[li]; if (s0+a1>nd) continue;
        float tip=1e9f; for (int i=s0;i<s0+sw;i++) if (sm[i]<tip) tip=sm[i];
        float porch; { int m=bp1-bp0; float *b=malloc(m*sizeof(float)); for(int i=0;i<m;i++)b[i]=sm[s0+bp0+i]; porch=medianf(b,m); free(b);}
        sh[nsh++] = porch - tip;
    }
    float msh = medianf(sh, nsh); free(sh);

    // gate on sync height + flywheel coast, resample active to OUT_W
    float *field = malloc((size_t)nstart*OUT_W*sizeof(float)); int rows=0;
    float *lastgood = NULL, *lg = malloc(OUT_W*sizeof(float));
    for (int li=0; li<nstart; li++) { int s0=starts[li]; if (s0+a1>nd) continue;
        float tip=1e9f; for (int i=s0;i<s0+sw;i++) if (sm[i]<tip) tip=sm[i];
        int m=bp1-bp0; float *bb=malloc(m*sizeof(float)); for(int i=0;i<m;i++)bb[i]=sm[s0+bp0+i]; float porch=medianf(bb,m); free(bb);
        float hgt = porch - tip; int ok = (hgt>=0.6f*msh && hgt<=1.6f*msh);
        if (ok) {
            float *bl=malloc(m*sizeof(float)); for(int i=0;i<m;i++)bl[i]=luma[s0+bp0+i]; float black=medianf(bl,m); free(bl);
            for (int x=0;x<OUT_W;x++) { double fx=(double)x*(W-1)/(OUT_W-1); int xi=(int)fx; double fr=fx-xi;
                float v = luma[s0+a0+xi]*(1-fr) + luma[s0+a0+(xi<W-1?xi+1:xi)]*fr; lg[x]=v-black; }
            memcpy(&field[(size_t)rows*OUT_W], lg, OUT_W*sizeof(float)); lastgood=&field[(size_t)rows*OUT_W]; rows++;
        } else if (lastgood) { memcpy(&field[(size_t)rows*OUT_W], lastgood, OUT_W*sizeof(float)); rows++; }
    }
    // normalise
    float *flat = malloc((size_t)rows*OUT_W*sizeof(float)); memcpy(flat, field, (size_t)rows*OUT_W*sizeof(float));
    float blk = percentile(flat, rows*OUT_W, 4.0), wht = percentile(flat, rows*OUT_W, 99.0); free(flat);
    // write PGM (2x tall)
    FILE *o = fopen(argv[2], "wb"); fprintf(o, "P5\n%d %d\n255\n", OUT_W, rows*2);
    for (int r=0; r<rows; r++) for (int rep=0; rep<2; rep++) for (int x=0; x<OUT_W; x++) {
        float v = (field[(size_t)r*OUT_W+x]-blk)/(wht-blk+1e-6f); if(v<0)v=0; if(v>1)v=1;
        unsigned char p = (unsigned char)(v*255); fwrite(&p,1,1,o);
    }
    fclose(o);
    fprintf(stderr, "rows=%d spl=%.1f msh=%.3f -> %s\n", rows, spl, msh, argv[2]);
    return 0;
}
