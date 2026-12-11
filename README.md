# AERORUSH demod

AERORUSH's own clean-room **analog-FPV FM/NTSC software demodulator** — raw SDR I/Q to a video
picture, written from DSP first principles (not derived from or translated out of any other project's
code).

- `aerorush_demod.py` — the decoder (FM discriminator → chroma-notch luma → sync lock → TBC clamp → `Field`)
- `test_aerorush_demod.py` — unit tests on recorded I/Q (no hardware)
- `ROADMAP.md` — v0.1 status and the stages to production


## Use

```bash
# single-antenna capture (sample rate auto-detected)
python aerorush_demod.py capture.iq out.pgm

# two-antenna pair capture (diversity picks the live antenna)
python aerorush_demod.py capture.iq out.pgm --pair

# force a sample rate
python aerorush_demod.py capture.iq out.pgm --rate 30720000
```

Run the tests (needs the recorded I/Q under `data/` or `demod/data/`):

```bash
python -m pytest -q
```

By **AERORUSH FPV** (Cheonan · Asan FPV drone team). GPL-2.0-or-later.
