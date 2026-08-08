"""Synthetic regression tests for the UI-independent algorithm module."""

from __future__ import annotations

import math
import unittest

from PIL import Image, ImageDraw

from jump_algorithms import (
    ALGORITHM_IDS,
    BURNINGCL_FLOOD,
    CLASSIC_135,
    Detection,
    ENHANCED_CENTER,
    SLIM_1700,
    STABLE_MASTER,
    WINDOWS_EXE,
    average_detections,
    default_coefficient,
    detect,
    detections_consistent,
    press_duration_ms,
)


WIDTH = 360
HEIGHT = 640
BACKGROUND = (190, 200, 220)
PIECE = (55, 57, 102)
BOARD = (120, 90, 70)


def scene(*, white_center: bool = False) -> Image.Image:
    image = Image.new("RGB", (WIDTH, HEIGHT), BACKGROUND)
    draw = ImageDraw.Draw(image)
    # Target top and body, opposite the piece.
    draw.rectangle((250, 230, 250, 235), fill=BOARD)
    draw.rectangle((208, 235, 292, 300), fill=BOARD)
    if white_center:
        # burningcl expects 35..45 x 20..30 at the 1080 baseline, scaled here.
        draw.rectangle((244, 250, 256, 258), fill=(245, 245, 245))
    # The recognizers define piece_y from the lowest purple row.
    draw.rectangle((74, 365, 106, 410), fill=PIECE)
    return image


def large_white_platform_scene() -> Image.Image:
    image = Image.new("RGB", (WIDTH, HEIGHT), (205, 210, 220))
    draw = ImageDraw.Draw(image)
    draw.polygon(
        [(100, 190), (45, 222), (100, 254), (155, 222)],
        fill=(245, 245, 245),
    )
    draw.polygon(
        [(45, 222), (100, 254), (155, 222), (155, 285), (100, 318), (45, 285)],
        fill=(130, 130, 130),
    )
    draw.rectangle((260, 365, 292, 410), fill=PIECE)
    return image


class PublicSurfaceTests(unittest.TestCase):
    def test_all_six_profiles_have_defaults(self) -> None:
        self.assertEqual(len(ALGORITHM_IDS), 6)
        self.assertEqual(len(set(ALGORITHM_IDS)), 6)
        for profile in ALGORITHM_IDS:
            self.assertGreater(default_coefficient(profile, WIDTH), 0)

    def test_windows_default_keeps_recovered_1500_pixel_baseline(self) -> None:
        self.assertAlmostEqual(default_coefficient(WINDOWS_EXE, 1500), 1.35)
        self.assertAlmostEqual(default_coefficient(WINDOWS_EXE, 750), 2.70)

    def test_invalid_detection_has_zero_duration(self) -> None:
        for profile in ALGORITHM_IDS:
            self.assertEqual(
                press_duration_ms(Detection(), profile, WIDTH, 1.35, 0),
                0,
            )


class RecognitionTests(unittest.TestCase):
    def test_all_profiles_share_the_proven_stable_center_detector(self) -> None:
        image = scene()
        expected = detect(image, ENHANCED_CENTER)
        self.assertTrue(expected.valid)
        self.assertAlmostEqual(expected.piece_x, 90, delta=3)
        self.assertAlmostEqual(expected.board_x, 250, delta=4)
        self.assertAlmostEqual(expected.board_y, 255, delta=15)
        for profile in ALGORITHM_IDS:
            self.assertEqual(detect(image, profile), expected)

    def test_unknown_profile_falls_back_to_windows(self) -> None:
        image = scene()
        self.assertEqual(detect(image, "unknown"), detect(image, WINDOWS_EXE))

    def test_white_landing_mark_is_preferred(self) -> None:
        result = detect(scene(white_center=True), WINDOWS_EXE)
        self.assertTrue(result.valid)
        self.assertAlmostEqual(result.board_x, 250, delta=3)
        self.assertAlmostEqual(result.board_y, 254, delta=5)

    def test_large_white_platform_uses_widest_top_row(self) -> None:
        result = detect(large_white_platform_scene(), WINDOWS_EXE)
        self.assertTrue(result.valid)
        self.assertAlmostEqual(result.board_x, 100, delta=3)
        self.assertAlmostEqual(result.board_y, 222, delta=4)

    def test_two_frame_confirmation_rejects_coordinate_jump(self) -> None:
        first = Detection(90, 390, 250, 255)
        close = Detection(93, 394, 254, 260)
        wrong = Detection(90, 390, 290, 255)
        self.assertTrue(detections_consistent(first, close, WIDTH))
        self.assertFalse(detections_consistent(first, wrong, WIDTH))
        self.assertEqual(
            average_detections(first, close),
            Detection(92, 392, 252, 258),
        )


class PressFormulaTests(unittest.TestCase):
    def setUp(self) -> None:
        self.detection = Detection(90, 390, 250, 255, 7)

    def test_windows_formula_is_unclamped_above_100(self) -> None:
        expected = int(self.detection.euclidean_distance * 1.35 + 12)
        self.assertEqual(
            press_duration_ms(
                self.detection, WINDOWS_EXE, WIDTH, 1.35, 12
            ),
            max(100, expected),
        )

    def test_classic_is_euclidean_linear_and_clamped(self) -> None:
        value = press_duration_ms(
            self.detection, CLASSIC_135, WIDTH, 1.35, 10
        )
        self.assertEqual(
            value,
            min(
                1800,
                max(200, int(self.detection.euclidean_distance * 1.35 + 10)),
            ),
        )

    def test_burningcl_fixed_ratio_ignores_editable_values(self) -> None:
        expected = max(
            100,
            round(
                self.detection.euclidean_distance
                * 1.390
                * 1080.0
                / WIDTH
            ),
        )
        self.assertEqual(
            press_duration_ms(
                self.detection, BURNINGCL_FLOOD, WIDTH, 99.0, 999
            ),
            expected,
        )

    def test_slim_uses_only_horizontal_displacement(self) -> None:
        expected = max(
            200, round(1700.0 * self.detection.horizontal_distance / WIDTH)
        )
        self.assertEqual(
            press_duration_ms(
                self.detection, SLIM_1700, WIDTH, 99.0, 999
            ),
            expected,
        )

    def test_enhanced_uses_isometric_horizontal_distance(self) -> None:
        expected_distance = 160 * 2 / math.sqrt(3)
        self.assertEqual(
            press_duration_ms(
                self.detection, ENHANCED_CENTER, WIDTH, 1.35, 10
            ),
            max(200, int(expected_distance * 1.35 + 10)),
        )

    def test_stable_density_scales_with_image_width(self) -> None:
        full = Detection(270, 1170, 750, 765, 7)
        small = self.detection
        full_ms = press_duration_ms(full, STABLE_MASTER, 1080, 1.392, 0)
        small_ms = press_duration_ms(small, STABLE_MASTER, 360, 1.392, 0)
        self.assertLessEqual(abs(full_ms - small_ms), 2)


if __name__ == "__main__":
    unittest.main()
