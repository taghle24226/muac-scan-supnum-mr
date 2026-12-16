"""Training pipeline smoke tests on synthetic data only (no download, no real image)."""
import ast
import json
import sys
from pathlib import Path

import pytest

TRAINING = Path(__file__).resolve().parents[1] / "training"
sys.path.insert(0, str(TRAINING))

torch = pytest.importorskip("torch")
pytest.importorskip("torchvision")


def test_synthetic_masks_are_not_empty_and_deterministic():
    from seg_data import SyntheticArms
    a, b = SyntheticArms(3, 64, seed=5), SyntheticArms(3, 64, seed=5)
    for i in range(3):
        (ia, ma), (ib, mb) = a.sample(i), b.sample(i)
        assert 0.02 < ma.mean() < 0.5
        assert (ia == ib).all() and (ma == mb).all()


def test_manifest_dataset_refuses_without_signed_checklist(tmp_path):
    from seg_data import ManifestDataset
    (tmp_path / "m.csv").write_text("image_path,mask_path,split\n")
    with pytest.raises(PermissionError):
        ManifestDataset(tmp_path / "m.csv", "train", tmp_path / "missing.json")
    (tmp_path / "c.json").write_text(json.dumps({"licence_allows_research_use": True}))
    with pytest.raises(PermissionError):
        ManifestDataset(tmp_path / "m.csv", "train", tmp_path / "c.json")


def test_train_one_epoch_and_export(tmp_path):
    pytest.importorskip("onnx")
    import train_segmentation
    rc = train_segmentation.main(["--synthetic", "--epochs", "1", "--n-train", "4", "--n-val", "2", "--batch", "2",
                                  "--size", "64", "--device", "cpu", "--out", str(tmp_path)])
    assert rc == 0
    m = json.loads((tmp_path / "metrics.json").read_text())
    assert m["tag"] == "DEMO_SYNTHETIC_DO_NOT_REPORT"
    assert (tmp_path / "model.onnx").stat().st_size > 1_000_000
    try:
        import onnxruntime  # noqa: F401
    except ImportError:
        return
    assert m["onnx_vs_torch"]["max_rel_diff"] < 1e-4
    assert m["onnx_vs_torch"]["mask_agreement"] > 0.999


def test_rtmpose_configs_are_valid_python(tmp_path):
    from make_rtmpose_configs import write_configs
    paths = write_configs("prepared/coco", "weights/rtmpose", tmp_path)
    assert [p.name for p in paths] == ["rtmpose_s_pediatric.py", "rtmpose_m_pediatric.py", "rtmpose_l_pediatric.py"]
    for p in paths:
        text = p.read_text()
        ast.parse(text)
        assert "weights/rtmpose/rtmpose-" in text and "{_base_.val_pipeline}" in text
