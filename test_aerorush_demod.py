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
