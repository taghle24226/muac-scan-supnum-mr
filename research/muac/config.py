"""Mirror of android/core/.../config/MeasurementConfig.kt (spec §0 rule 5).

Keep the values identical to the Kotlin defaults: research/scripts/check_config_sync.py
compares both files and fails if they diverge.
"""
from dataclasses import dataclass, field


@dataclass(frozen=True)
class Landmarks:
    min_visibility: float = 0.5
    min_arm_length_fraction_of_height: float = 0.15
    mid_arm_fraction: float = 0.5
    positive_prompt_fractions: tuple = (0.3, 0.5, 0.7)
    negative_prompt_width_factor: float = 1.5
    box_margin_fraction: float = 0.35
    initial_width_fraction_of_arm_length: float = 0.4


@dataclass(frozen=True)
class Segmentation:
    sam_input_size: int = 1024
    morph_kernel_px: int = 5
    mask_logit_threshold: float = 0.0


@dataclass(frozen=True)
class Geometry:
    scan_line_count: int = 5
    scan_half_spread_mm: float = 10.0
    min_valid_scan_lines: int = 3
    edge_threshold: float = 0.5
    march_step_px: float = 0.25
    edge_tolerance_px: float = 1e-3
    axis_depth_iterations: int = 3


@dataclass(frozen=True)
class Config:
    landmarks: Landmarks = field(default_factory=Landmarks)
    segmentation: Segmentation = field(default_factory=Segmentation)
    geometry: Geometry = field(default_factory=Geometry)


DEFAULT = Config()

# MediaPipe Pose landmark indices (§5.1). "Left" = the child's left.
LEFT_SHOULDER, LEFT_ELBOW, LEFT_WRIST = 11, 13, 15

# MeasurementConfig.ObjectTest (T1.3)
OBJECT_TEST = {
    "depth_across_fraction": 0.25,
    "depth_along_fraction": 1.0,
    "go_no_go_max_mean_error_mm": 10.0,
}


# ---- Measurement pipeline (§5) — mirror of MeasurementConfig.kt, checked by check_config_sync.py ----
@dataclass(frozen=True)
class Depth:
    min_confidence: int = 200
    min_reliable_pixels: int = 30
    sample_half_spread_mm: float = 20.0
    core_width_fraction: float = 0.4
    min_valid_depth_mm: int = 100
    max_valid_depth_mm: int = 3000


@dataclass(frozen=True)
class Fit:
    min_semi_axis_mm: float = 15.0
    max_semi_axis_mm: float = 60.0
    min_frames_for_ellipse: int = 3
    max_iterations: int = 200
    initial_lambda: float = 1e-3
    convergence_tolerance: float = 1e-10


@dataclass(frozen=True)
class CaptureCfg:
    min_coverage_deg: float = 30.0
    target_coverage_deg: float = 60.0
    reduced_keyframes: int = 6


@dataclass(frozen=True)
class Uncertainty:
    max_uncertainty_mm: float = 5.0
    min_width_noise_mm: float = 0.5
    circular_model_penalty_mm: float = 4.0
    coverage_penalty_mm: float = 3.0
    card_mode_penalty_mm: float = 1.5
    dense_depth_penalty_mm: float = 1.5


@dataclass(frozen=True)
class Calibration:
    alpha: float = 1.0
    beta_mm: float = 0.0


@dataclass(frozen=True)
class Classification:
    sam_threshold_mm: float = 115.0
    mam_threshold_mm: float = 125.0
    borderline_band_mm: float = 3.0
    min_age_months: int = 6
    max_age_months: int = 59


MAX_FIT_RESIDUAL_MM = 3.0  # MeasurementConfig.Quality.maxFitResidualMm

PIPELINE = {
    "depth": Depth(), "fit": Fit(), "capture": CaptureCfg(), "uncertainty": Uncertainty(),
    "calibration": Calibration(), "classification": Classification(),
}
