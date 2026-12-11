# SPDX-License-Identifier: AGPL-3.0-or-later
"""Unit tests for aerorush_demod.py — run on the recorded I/Q in demod/data (no hardware)."""
import os
import sys

import numpy as np
import pytest

# aerorush_demod lives alongside this test or in demod/; make it importable when tests run from the repo root (tests/).
_HERE = os.path.dirname(os.path.abspath(__file__))
for _cand in (os.path.join(_HERE, "..", "demod"), os.path.join(_HERE, "demod"), _HERE):
    if os.path.exists(os.path.join(_cand, "aerorush_demod.py")):
        sys.path.insert(0, os.path.abspath(_cand))
        break

import aerorush_demod as fm_ntsc


def _find_iq(name="s8_1.iq"):
    here = os.path.dirname(os.path.abspath(__file__))
    for base in (here, os.path.dirname(here), os.path.dirname(os.path.dirname(here))):
        p = os.path.join(base, "demod", "data", name)
        if os.path.exists(p):
            return p
        p = os.path.join(base, "data", name)
        if os.path.exists(p):
            return p
    pytest.skip("recorded I/Q not found")


def test_fm_demodulate_shape_and_range():
    iq = fm_ntsc.read_iq_single(_find_iq())
    cfg = fm_ntsc.DemodConfig(sample_rate=15_360_000.0)
    cvbs = fm_ntsc.fm_demodulate(iq, cfg)
    assert cvbs.size == iq.size - 1
    assert np.isfinite(cvbs).all()


def test_recover_sync_line_count():
    iq = fm_ntsc.read_iq_single(_find_iq())
    cfg = fm_ntsc.DemodConfig(sample_rate=15_360_000.0)
    cvbs = fm_ntsc.fm_demodulate(iq, cfg)
    sync = fm_ntsc.recover_sync(cvbs, cfg)
    # one snapshot of s8_1.iq is ~172 lines at 976 samples/line
    assert 150 <= len(sync["line_starts"]) <= 185
    assert 970 <= sync["spl"] <= 982


def test_decode_fields_produces_a_readable_field():
    iq = fm_ntsc.read_iq_single(_find_iq())
    cfg = fm_ntsc.DemodConfig(sample_rate=15_360_000.0)
    field = next(fm_ntsc.demodulate(iter([iq]), cfg))
    assert field.luma.ndim == 2
    rows, cols = field.luma.shape
    assert cols == cfg.out_width
    assert 140 <= rows <= 185
    assert 0.0 <= field.luma.min() and field.luma.max() <= 1.0
    # a real picture has structure: meaningful spread and row-to-row variation
    assert field.luma.std() > 0.08
    assert field.meta["color"] is False


def test_read_iq_pair_two_lanes():
    p = _find_iq("t_a0c.iq")
    a, b = fm_ntsc.read_iq_pair(p)
    assert a.size == b.size and a.size > 10000
    assert np.iscomplexobj(a) and np.iscomplexobj(b)


def test_diversity_selection_recovers_content():
    a, b = fm_ntsc.read_iq_pair(_find_iq("t_a0c.iq"))
    cfg = fm_ntsc.DemodConfig(sample_rate=15_360_000.0)
    f = fm_ntsc.demodulate_diversity(a, b, cfg)
    assert f is not None
    assert f.meta["diversity"]["picked"] in (0, 1)
    # the picked lane must have at least as many good lines as the other
    d = f.meta["diversity"]
    assert max(d["lane0_coh"], d["lane1_coh"]) == (d["lane0_coh"] if d["picked"] == 0 else d["lane1_coh"])
    assert f.luma.std() > 0.05


def test_detect_sample_rate():
    r, lag = fm_ntsc.detect_sample_rate(fm_ntsc.read_iq_single(_find_iq("s8_1.iq")))
    assert abs(r - 15_360_000.0) < 1.0
    a, b = fm_ntsc.read_iq_pair(_find_iq("b5_0c.iq"))
    r2, _ = fm_ntsc.detect_sample_rate(b)
    assert abs(r2 - 30_720_000.0) < 1.0


def test_auto_rate_demodulate():
    iq = fm_ntsc.read_iq_single(_find_iq("s8_1.iq"))
    f = next(fm_ntsc.demodulate(iter([iq]), fm_ntsc.DemodConfig(sample_rate=0)))
    assert abs(f.meta["sample_rate"] - 15_360_000.0) < 1.0
    assert f.meta["good"] > 140


def test_synth_roundtrip_recovers_image():
    H, W = 240, 320
    img = np.linspace(0, 1, W, dtype=np.float32)[None, :].repeat(H, 0).copy()
    img[40:90, 220:300] = 0.9
    img[150:200, 30:120] = 0.2
    cfg = fm_ntsc.DemodConfig(sample_rate=15_360_000.0)
    iq = fm_ntsc.synth_ntsc_fm(img, cfg, deviation_hz=3e6)
    f = next(fm_ntsc.demodulate(iter([iq]), fm_ntsc.DemodConfig(sample_rate=0)))
    assert f.meta["good"] > 200 and abs(f.meta["sample_rate"] - 15_360_000.0) < 1.0
    dec = f.luma
    tr = img[np.linspace(0, H - 1, dec.shape[0]).astype(int)]
    ci = np.arange(W)
    tr = np.stack([np.interp(np.linspace(0, W - 1, dec.shape[1]), ci, r) for r in tr])
    a = dec - dec.mean(); b = tr - tr.mean()
    corr = float((a * b).sum() / (np.sqrt((a * a).sum() * (b * b).sum()) + 1e-9))
    assert corr > 0.85
