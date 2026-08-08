"""Pure-Python image recognition and jump-time profiles.

The ``stable_master``, ``classic_135`` and ``slim_1700`` portions adapt
wangshub/wechat_jump_game, and ``burningcl_flood`` adapts
burningcl/wechat_jump_hack.  Those projects are distributed under the Apache
License 2.0; see THIRD_PARTY_NOTICES.md beside this module.  The
``windows_exe`` detector is a direct source-level transcription of the Python
bytecode recovered from the supplied Windows executable.

Only Pillow and the Python standard library are used here.  In particular,
this module deliberately has no UI, screenshot, ADB or pyautogui dependency.
"""

from __future__ import annotations

from collections import deque
from dataclasses import dataclass
import colorsys
import math
from typing import Callable

from PIL import Image


STABLE_MASTER = "stable_master"
BURNINGCL_FLOOD = "burningcl_flood"
WINDOWS_EXE = "windows_exe"
ENHANCED_CENTER = "enhanced_center"
CLASSIC_135 = "classic_135"
SLIM_1700 = "slim_1700"

ALGORITHM_IDS = (
    STABLE_MASTER,
    BURNINGCL_FLOOD,
    WINDOWS_EXE,
    ENHANCED_CENTER,
    CLASSIC_135,
    SLIM_1700,
)
DEFAULT_ALGORITHM = WINDOWS_EXE

ALGORITHM_LABELS = {
    STABLE_MASTER: "经典稳定主分支（wangshub）",
    BURNINGCL_FLOOD: "边界洪泛高分版（burningcl）",
    WINDOWS_EXE: "Windows 原程序核心",
    ENHANCED_CENTER: "增强轮廓中心算法",
    CLASSIC_135: "开源经典线性算法",
    SLIM_1700: "开源 Slim 水平算法",
}

ALGORITHM_DESCRIPTIONS = {
    STABLE_MASTER: "共享稳定中心识别 + wangshub 非线性运动公式",
    BURNINGCL_FLOOD: "共享稳定中心识别 + burningcl 1.390 分辨率公式",
    WINDOWS_EXE: "共享稳定中心识别 + 原 EXE 欧氏距离线性按压",
    ENHANCED_CENTER: "共享稳定中心识别 + 水平等距线性公式",
    CLASSIC_135: "共享稳定中心识别 + 经典欧氏距离线性公式",
    SLIM_1700: "共享稳定中心识别 + 只取水平距离的 1700 比例公式",
}


@dataclass(frozen=True)
class Detection:
    """Piece and landing-board coordinates in screenshot pixels."""

    piece_x: int = 0
    piece_y: int = 0
    board_x: int = 0
    board_y: int = 0
    delta_piece_y: int = 0

    @property
    def valid(self) -> bool:
        return self.piece_x != 0 and self.board_x != 0 and self.board_y != 0

    @property
    def horizontal_distance(self) -> int:
        return abs(self.board_x - self.piece_x)

    @property
    def euclidean_distance(self) -> float:
        return math.hypot(
            self.board_x - self.piece_x,
            self.board_y - self.piece_y,
        )

    @property
    def isometric_distance(self) -> float:
        return self.horizontal_distance * 2.0 / math.sqrt(3.0)


EMPTY = Detection()


def normalize_profile(profile: str | None) -> str:
    if profile in ALGORITHM_IDS:
        return profile
    return DEFAULT_ALGORITHM


def default_coefficient(profile: str, image_width: int) -> float:
    """Return the editable coefficient shown by the Windows UI."""

    profile = normalize_profile(profile)
    if profile == STABLE_MASTER:
        return 1.392
    if profile == WINDOWS_EXE:
        # Exact desktop program calibration: selecting a region used
        # 1.35 * 1500 / region_width, with 1.35 at the 1500px baseline.
        return 1.35 * 1500.0 / max(1, image_width)
    return 1.35 * 1080.0 / max(1, image_width)


def detect(image: Image.Image, profile: str) -> Detection:
    """Run the proven stable center detector for every press-time profile.

    The selectable profiles intentionally vary only the distance/press formula.
    This prevents a profile switch from moving the detected piece or platform
    center, which was the source of unstable comparisons in earlier builds.
    """

    if not isinstance(image, Image.Image):
        raise TypeError("image must be a PIL.Image.Image")
    rgb = image if image.mode == "RGB" else image.convert("RGB")
    normalize_profile(profile)
    return _detect_enhanced(rgb)


def press_duration_ms(
    detection: Detection,
    profile: str,
    image_width: int,
    coefficient: float,
    intercept: int,
) -> int:
    """Calculate press duration for the selected profile.

    Random +/-1 ms jitter from the recovered executable remains in the UI
    layer, exactly as it was in the original program.
    """

    if not detection.valid:
        return 0
    width = max(1, int(image_width))
    profile = normalize_profile(profile)

    if profile == STABLE_MASTER:
        # 1080 px / 480 dpi is the upstream baseline.  Windows screenshots do
        # not report Android density, so scale density with screenshot width.
        density_dpi = 480.0 * width / 1080.0
        head_diameter = max(1.0, density_dpi / 8.0)
        pixel_to_actual = 0.945 * 2.0 / head_diameter
        actual_distance = (
            detection.euclidean_distance
            * pixel_to_actual
            * (math.sqrt(6.0) / 2.0)
        )
        discriminant = 945.0**2 + 4.0 * 105.0 * 36.0 * actual_distance
        press = (
            (-945.0 + math.sqrt(discriminant))
            / (2.0 * 105.0)
            * 1000.0
            * float(coefficient)
        )
        return max(1, max(200, int(press)) + detection.delta_piece_y)

    if profile == BURNINGCL_FLOOD:
        return max(
            100,
            int(round(detection.euclidean_distance * 1.390 * 1080.0 / width)),
        )

    if profile == SLIM_1700:
        press = int(round(1700.0 * detection.horizontal_distance / width))
        return 0 if press == 0 else max(200, press)

    if profile == ENHANCED_CENTER:
        distance = detection.isometric_distance
        calculated = int(distance * float(coefficient) + int(intercept))
        return min(1800, max(200, calculated))

    calculated = int(
        detection.euclidean_distance * float(coefficient) + int(intercept)
    )
    if profile == WINDOWS_EXE:
        # Exact recovered expression: max(100, int(distance*k+b)).
        return max(100, calculated)
    return min(1800, max(200, calculated))


def _detect_stable_original(image: Image.Image) -> Detection:
    """Direct port of master/wechat_jump_auto.py recognition."""

    w, h = image.size
    if w < 80 or h < 120:
        return EMPTY
    px = image.load()
    scale = w / 1080.0
    piece_base_half_height = max(1, int(20 * scale))
    piece_body_width = max(1, int(70 * scale))
    vertical_probe = max(1, int(5 * scale))
    scan_x_border = w // 8
    scan_start_y = 0

    for y in range(h // 3, h * 2 // 3, 50):
        last_pixel = px[0, y]
        if any(px[x, y] != last_pixel for x in range(1, w)):
            scan_start_y = y - 50
            break
    scan_start_y = max(0, scan_start_y)

    piece_y_max = 0
    bottom_x_sum = 0
    bottom_x_count = 0
    for y in range(scan_start_y, h * 2 // 3):
        row = [
            x
            for x in range(scan_x_border, w - scan_x_border)
            if _windows_piece_color(px[x, y])
        ]
        if row:
            piece_y_max = y
            bottom_x_sum = sum(row)
            bottom_x_count = len(row)
    if not bottom_x_count:
        return EMPTY
    piece_x = bottom_x_sum // bottom_x_count
    piece_y = piece_y_max - piece_base_half_height

    if piece_x < w // 2:
        board_start, board_end = piece_x, w
    else:
        board_start, board_end = 0, piece_x
    board_x = 0
    for y in range(h // 3, min(h * 2 // 3, h - vertical_probe)):
        background = px[0, y]
        candidates = [
            x
            for x in range(board_start, board_end)
            if abs(x - piece_x) >= piece_body_width
            and _color_distance(px[x, y], background) > 10
            and _color_distance(px[x, y + vertical_probe], background) > 10
        ]
        if candidates:
            board_x = sum(candidates) // len(candidates)
            break
    if not board_x:
        return EMPTY

    center_x = w / 2.0 + (24.0 / 1080.0) * w
    center_y = h / 2.0 + (17.0 / 1920.0) * h
    slope = 25.5 / 43.5
    if piece_x > center_x:
        board_y = round(slope * (board_x - center_x) + center_y)
        expected_piece_y = round(slope * (piece_x - center_x) + center_y)
    else:
        board_y = round(-slope * (board_x - center_x) + center_y)
        expected_piece_y = round(-slope * (piece_x - center_x) + center_y)
    return Detection(
        piece_x,
        piece_y,
        board_x,
        int(board_y),
        piece_y - int(expected_piece_y),
    )


def _detect_windows_original(image: Image.Image) -> Detection:
    """Exact narrow-threshold algorithm recovered from the supplied EXE."""

    w, h = image.size
    if w < 80 or h < 120:
        return EMPTY
    px = image.load()
    scale = w / 1080.0
    piece_base_half_height = int(20 * scale)
    piece_body_width = int(70 * scale)
    scan_x_border = w // 8
    scan_step = max(int(50 * scale), 1)
    scan_start_y = 0

    for y in range(h // 3, h * 2 // 3, scan_step):
        last = px[0, y]
        if any(px[x, y] != last for x in range(1, w)):
            scan_start_y = y - scan_step
            break
    scan_start_y = max(scan_start_y, 0)

    piece_x_sum = 0
    piece_x_count = 0
    piece_y_max = 0
    for y in range(scan_start_y, h * 2 // 3):
        for x in range(scan_x_border, w - scan_x_border):
            if _windows_piece_color(px[x, y]):
                piece_x_sum += x
                piece_x_count += 1
                piece_y_max = max(y, piece_y_max)
    if not piece_x_sum or not piece_x_count:
        return EMPTY

    piece_x = piece_x_sum // piece_x_count
    piece_y = piece_y_max - piece_base_half_height
    board_x = 0
    board_x_count = 0
    left_value = left_count = right_value = right_count = 0
    from_left_board_y = from_right_board_y = 0.0

    for y in range(h // 3, h * 2 // 3):
        last = px[0, y]
        hue, saturation, value = colorsys.rgb_to_hsv(*(v / 255 for v in last))
        shadow = tuple(
            int(v * 255)
            for v in colorsys.hsv_to_rgb(hue, saturation, value * 0.7)
        )
        if from_left_board_y and from_right_board_y:
            break

        if not board_x:
            candidates = [
                x
                for x in range(w)
                if abs(x - piece_x) >= piece_body_width
                and _color_distance(px[x, y], last) > 10
            ]
            board_x_count = len(candidates)
            if candidates:
                board_x = sum(candidates) // board_x_count
            continue

        for x in range(w):
            pixel = px[x, y]
            if (
                abs(x - piece_x) < piece_body_width
                or _color_distance(pixel, last) <= 10
                or _color_distance(pixel, shadow) <= 10
            ):
                continue
            if left_value == x:
                left_count += 1
            else:
                left_value, left_count = x, 1
            if left_count > 3:
                from_left_board_y = y - 3
                break

        for x in range(w - 1, -1, -1):
            pixel = px[x, y]
            if (
                abs(x - piece_x) < piece_body_width
                or _color_distance(pixel, last) <= 10
                or _color_distance(pixel, shadow) <= 10
            ):
                continue
            if right_value == x:
                right_count += 1
            else:
                right_value, right_count = x, 1
            if right_count > 3:
                from_right_board_y = y - 3
                break

    if board_x_count > 5:
        from_left_board_y += board_x_count / 3.0
        from_right_board_y += board_x_count / 3.0

    geometry_y = int(
        piece_y - abs(board_x - piece_x) * math.sqrt(3.0) / 3.0
    )
    if abs(geometry_y - from_left_board_y) > abs(
        geometry_y - from_right_board_y
    ):
        selected_y = from_right_board_y
    else:
        selected_y = from_left_board_y
    if not board_x or not selected_y:
        return EMPTY
    return Detection(piece_x, piece_y, board_x, int(selected_y))


def _detect_enhanced(image: Image.Image) -> Detection:
    """Detect the piece and refine the target to its real landing center."""

    strict = _detect_enhanced_once(image, relaxed=False)
    if _plausible(strict, *image.size):
        return _refine_target_center(image, strict)
    relaxed = _detect_enhanced_once(image, relaxed=True)
    if _plausible(relaxed, *image.size):
        return _refine_target_center(image, relaxed)
    return EMPTY


def _detect_enhanced_once(image: Image.Image, relaxed: bool) -> Detection:
    w, h = image.size
    if w < 120 or h < 200 or w >= h:
        return EMPTY
    px = image.load()
    scale = w / 1080.0
    game_height = min(h, round(w * 16.0 / 9.0))
    game_top = max(0, (h - game_height) // 2)
    scan_top = max(0, game_top + game_height // 4)
    scan_bottom = min(h, game_top + game_height * 3 // 4)
    x_border = w // 10
    window_width = max(40, int(110 * scale))
    histogram = [0] * w
    match_piece: Callable[[tuple[int, int, int]], bool] = (
        _adaptive_piece_color if relaxed else _strict_piece_color
    )

    for y in range(scan_top, scan_bottom):
        for x in range(x_border, w - x_border):
            if match_piece(px[x, y]):
                histogram[x] += 1

    rolling = best_count = 0
    best_end = -1
    for x in range(x_border, w - x_border):
        rolling += histogram[x]
        if x - window_width >= x_border:
            rolling -= histogram[x - window_width]
        if rolling > best_count:
            best_count, best_end = rolling, x
    if best_end < 0 or best_count < max(24, int(36 * scale * scale)):
        return EMPTY

    piece_left = max(x_border, best_end - window_width + 1)
    piece_right = min(w - x_border, piece_left + window_width)
    row_centers: deque[int] = deque(maxlen=max(6, min(20, round(12 * scale))))
    piece_y_max = 0
    for y in range(scan_top, scan_bottom):
        xs = [x for x in range(piece_left, piece_right) if match_piece(px[x, y])]
        if len(xs) >= max(4, int(5 * scale)):
            row_centers.append(sum(xs) // len(xs))
            piece_y_max = y
    if not row_centers or not piece_y_max:
        return EMPTY
    piece_x = sorted(row_centers)[len(row_centers) // 2]
    piece_y = piece_y_max - max(1, int(20 * scale))

    center_x = w // 2
    if piece_x < center_x:
        board_start, board_end = center_x, w - x_border
    else:
        board_start, board_end = x_border, center_x
    vertical_probe = max(3, int(5 * scale))
    threshold = 18 if relaxed else 10
    minimum_board_pixels = max(8, int(14 * scale))
    allowed_gap = max(3, round(10 * scale))
    center_tolerance = max(6, round(w * 0.015))
    required_rows = max(3, round(4 * scale))
    max_board_y = min(piece_y - vertical_probe - 1, scan_bottom)
    tracked: list[int] = []
    tracked_start_y = 0
    board_x = 0

    for y in range(max(0, round(h * 0.24)), max_board_y):
        background = _average_color(px[1, y], px[w - 2, y])
        runs = _different_runs(
            px,
            y,
            board_start,
            board_end,
            vertical_probe,
            background,
            threshold,
            allowed_gap,
        )
        if runs:
            start, end = max(runs, key=lambda run: run[1] - run[0])
            span = end - start + 1
        else:
            start = end = span = 0
        if minimum_board_pixels <= span < w * 0.45:
            candidate = (start + end) // 2
            average = sum(tracked) // len(tracked) if tracked else candidate
            if not tracked or abs(candidate - average) <= center_tolerance:
                if not tracked:
                    tracked_start_y = y
                tracked.append(candidate)
            else:
                tracked = [candidate]
                tracked_start_y = y
            if len(tracked) >= required_rows:
                board_x = round(sum(tracked) / len(tracked))
                break
        else:
            tracked.clear()
            tracked_start_y = 0
    if not board_x:
        return EMPTY

    board_y = _estimate_board_center_y(
        px,
        w,
        board_x,
        tracked_start_y,
        piece_y,
        threshold,
        vertical_probe,
        minimum_board_pixels,
    )
    if not board_y:
        return EMPTY
    return Detection(piece_x, piece_y, board_x, board_y)


def _different_runs(
    px,
    y: int,
    start_x: int,
    end_x: int,
    probe: int,
    background: tuple[int, int, int],
    threshold: int,
    allowed_gap: int,
) -> list[tuple[int, int]]:
    runs: list[tuple[int, int]] = []
    run_start = last_candidate = -1
    for x in range(start_x, end_x):
        candidate = (
            _color_distance(px[x, y], background) > threshold
            and _color_distance(px[x, y + probe], background) > threshold
        )
        if candidate:
            if run_start < 0:
                run_start = x
            last_candidate = x
        elif run_start >= 0 and x - last_candidate > allowed_gap:
            runs.append((run_start, last_candidate))
            run_start = last_candidate = -1
    if run_start >= 0:
        runs.append((run_start, last_candidate))
    return runs


def _estimate_board_center_y(
    px,
    width: int,
    board_x: int,
    top_y: int,
    piece_y: int,
    threshold: int,
    probe: int,
    minimum_pixels: int,
) -> int:
    left_limit = max(1, board_x - max(40, width // 3))
    right_limit = min(width - 2, board_x + max(40, width // 3))
    max_y = min(piece_y - probe - 1, top_y + width // 2)
    surface_gap = max(8, width // 60)
    initial_gap = max(30, width // 18)
    max_half_width = rows_without_growth = 0

    for y in range(top_y, max_y):
        background = _average_color(px[1, y], px[width - 2, y])
        leftmost = _trace_surface(
            px, board_x, y, -1, left_limit, probe, background, threshold,
            initial_gap, surface_gap,
        )
        rightmost = _trace_surface(
            px, board_x, y, 1, right_limit, probe, background, threshold,
            initial_gap, surface_gap,
        )
        half_width = min(board_x - leftmost, rightmost - board_x)
        if half_width > max_half_width:
            max_half_width = half_width
            rows_without_growth = 0
        else:
            rows_without_growth += 1
        if (
            max_half_width >= minimum_pixels
            and rows_without_growth > max(6, width // 150)
            and y - top_y > max_half_width * 0.50
        ):
            break
    if max_half_width < minimum_pixels // 2:
        return 0
    return top_y + round(max_half_width * (25.5 / 43.5))


def _refine_target_center(
    image: Image.Image,
    detection: Detection,
) -> Detection:
    """Refine an early edge hit to the center of the complete top surface.

    The old scan deliberately stopped at the first stable target rows.  That
    found the correct object, but round platforms, cylinders and large white
    blocks were often reported at their upper-left edge.  Reconstructing the
    complete top outline fixes that bias.  The small white landing mark used
    by the game is even more reliable, so it wins when present.
    """

    large_white_top = _estimate_large_white_top(image, detection)
    top_face = (
        large_white_top
        if large_white_top is not None
        else _estimate_target_top_face(image, detection)
    )
    if top_face is None:
        top_x, top_y, half_width = (
            detection.board_x,
            detection.board_y,
            max(12, image.width // 18),
        )
    else:
        top_x, top_y, half_width = top_face

    white_point = None
    if large_white_top is None:
        white_point = _find_white_landing_mark(
            image,
            detection,
            top_x,
            top_y,
            half_width,
        )
    if white_point is not None:
        board_x, board_y = white_point
    else:
        board_x, board_y = top_x, top_y

    refined = Detection(
        detection.piece_x,
        detection.piece_y,
        int(board_x),
        int(board_y),
        detection.delta_piece_y,
    )
    return refined if _plausible(refined, *image.size) else detection


def _estimate_target_top_face(
    image: Image.Image,
    detection: Detection,
) -> tuple[int, int, int] | None:
    """Return ``(center_x, center_y, half_width)`` for the target top face."""

    px = image.load()
    width, height = image.size
    x_border = width // 10
    center_x = width // 2
    if detection.piece_x < center_x:
        scan_left, scan_right = center_x, width - x_border
    else:
        scan_left, scan_right = x_border, center_x

    y1 = max(
        round(height * 0.24),
        detection.board_y - round(width * 0.24),
    )
    y2 = min(
        detection.piece_y - max(3, round(width * 0.025)),
        detection.board_y + round(width * 0.25),
    )
    if y2 <= y1:
        return None

    maximum_center_error = max(24, round(width * 0.23))
    minimum_span = max(3, round(width * 0.006))
    maximum_span = round(width * 0.62)
    allowed_gap = max(1, round(width * 0.003))
    rows: list[tuple[int, int, int, int]] = []

    for y in range(y1, y2 + 1):
        background = _average_color(px[1, y], px[width - 2, y])
        runs = _surface_runs(
            px,
            y,
            scan_left,
            scan_right,
            background,
            18,
            allowed_gap,
        )
        candidates = []
        for start, end in runs:
            span = end - start + 1
            run_center = (start + end) // 2
            if (
                minimum_span <= span <= maximum_span
                and abs(run_center - detection.board_x)
                <= maximum_center_error
            ):
                candidates.append((start, end, span, run_center))
        if not candidates:
            continue

        # Let a complete face beat the tiny apex from the first-stage scan.
        start, end, span, run_center = min(
            candidates,
            key=lambda item: (
                abs(item[3] - detection.board_x) - item[2] * 0.18,
                -item[2],
            ),
        )
        rows.append((y, start, end, span))

    if not rows:
        return None

    widest = max(rows, key=lambda row: row[3])
    _, widest_left, widest_right, widest_span = widest
    surface_x = (widest_left + widest_right) // 2
    center_tolerance = max(
        round(width * 0.035),
        round(widest_span * 0.24),
    )
    vertical_limit = max(round(width * 0.30), widest_span)

    linked_rows = [
        row
        for row in rows
        if abs(((row[1] + row[2]) // 2) - surface_x) <= center_tolerance
        and row[2] >= widest_left - allowed_gap
        and row[1] <= widest_right + allowed_gap
        and widest[0] - vertical_limit <= row[0] <= widest[0]
    ]
    if not linked_rows:
        return None

    apex_y = min(row[0] for row in linked_rows)
    half_width = max(1, round(widest_span / 2.0))
    landing_y = apex_y + round(half_width * (25.5 / 43.5))
    if not (y1 <= landing_y < detection.piece_y):
        return None
    return surface_x, landing_y, half_width


def _estimate_large_white_top(
    image: Image.Image,
    detection: Detection,
) -> tuple[int, int, int] | None:
    """Locate a large white diamond/parallelogram by its widest top row."""

    px = image.load()
    width, height = image.size
    x1 = max(1, detection.board_x - round(width * 0.38))
    x2 = min(width - 2, detection.board_x + round(width * 0.38))
    y1 = max(
        round(height * 0.24),
        detection.board_y - round(width * 0.27),
    )
    y2 = min(
        detection.piece_y - max(3, round(width * 0.025)),
        detection.board_y + round(width * 0.18),
    )
    if x2 <= x1 or y2 <= y1:
        return None

    rows: list[tuple[int, int, int, int]] = []
    allowed_gap = max(2, round(width * 0.006))
    for y in range(y1, y2 + 1):
        runs: list[tuple[int, int]] = []
        run_start = last_white = -1
        for x in range(x1, x2 + 1):
            color = px[x, y]
            candidate = _near_white(color) and not _is_debug_overlay_color(color)
            if candidate:
                if run_start < 0:
                    run_start = x
                last_white = x
            elif run_start >= 0 and x - last_white > allowed_gap:
                runs.append((run_start, last_white))
                run_start = last_white = -1
        if run_start >= 0:
            runs.append((run_start, last_white))

        for start, end in runs:
            span = end - start + 1
            center = (start + end) // 2
            if (
                span >= max(5, round(width * 0.018))
                and abs(center - detection.board_x) <= round(width * 0.16)
            ):
                rows.append((y, start, end, span))

    if not rows:
        return None
    widest = max(rows, key=lambda row: row[3])
    center_x = (widest[1] + widest[2]) // 2
    if (
        widest[3] < round(width * 0.12)
        or abs(center_x - detection.board_x) > round(width * 0.08)
    ):
        return None

    half_width = max(1, round(widest[3] / 2.0))
    # A diamond's widest horizontal row passes through its landing center.
    return center_x, widest[0], half_width


def _surface_runs(
    px,
    y: int,
    start_x: int,
    end_x: int,
    background: tuple[int, int, int],
    threshold: int,
    allowed_gap: int,
) -> list[tuple[int, int]]:
    """Foreground runs on one row without the old below-row probe."""

    runs: list[tuple[int, int]] = []
    run_start = last_candidate = -1
    for x in range(start_x, end_x):
        color = px[x, y]
        candidate = (
            not _is_debug_overlay_color(color)
            and _color_distance(color, background) > threshold
        )
        if candidate:
            if run_start < 0:
                run_start = x
            last_candidate = x
        elif run_start >= 0 and x - last_candidate > allowed_gap:
            runs.append((run_start, last_candidate))
            run_start = last_candidate = -1
    if run_start >= 0:
        runs.append((run_start, last_candidate))
    return runs


def _find_white_landing_mark(
    image: Image.Image,
    detection: Detection,
    top_x: int,
    top_y: int,
    half_width: int,
) -> tuple[int, int] | None:
    """Find the compact white oval/dot drawn at the safe landing point."""

    px = image.load()
    width, height = image.size
    horizontal_radius = max(round(width * 0.08), round(half_width * 0.85))
    vertical_radius = max(round(width * 0.07), round(half_width * 0.70))
    raw_horizontal_radius = round(width * 0.11)
    raw_vertical_radius = round(width * 0.10)
    x1 = max(
        1,
        min(top_x - horizontal_radius, detection.board_x - raw_horizontal_radius),
    )
    x2 = min(
        width - 2,
        max(top_x + horizontal_radius, detection.board_x + raw_horizontal_radius),
    )
    y1 = max(
        round(height * 0.24),
        min(top_y - vertical_radius, detection.board_y - raw_vertical_radius),
    )
    y2 = min(
        detection.piece_y - 2,
        max(top_y + vertical_radius, detection.board_y + raw_vertical_radius),
    )
    if x2 <= x1 or y2 <= y1:
        return None

    minimum_area = max(12, round(width * width * 0.000018))
    maximum_area = max(120, round(width * width * 0.0050))
    minimum_width = max(4, round(width * 0.006))
    maximum_width = max(18, round(width * 0.090))
    minimum_height = max(3, round(width * 0.004))
    maximum_height = max(12, round(width * 0.060))
    visited: set[tuple[int, int]] = set()
    candidates: list[tuple[float, int, int]] = []

    for y in range(y1, y2 + 1):
        for x in range(x1, x2 + 1):
            if (x, y) in visited or not _near_white(px[x, y]):
                continue
            component: list[tuple[int, int]] = []
            queue = deque([(x, y)])
            visited.add((x, y))
            while queue:
                cx, cy = queue.popleft()
                component.append((cx, cy))
                for nx, ny in (
                    (cx - 1, cy),
                    (cx + 1, cy),
                    (cx, cy - 1),
                    (cx, cy + 1),
                ):
                    if (
                        x1 <= nx <= x2
                        and y1 <= ny <= y2
                        and (nx, ny) not in visited
                        and _near_white(px[nx, ny])
                    ):
                        visited.add((nx, ny))
                        queue.append((nx, ny))

            area = len(component)
            if not minimum_area <= area <= maximum_area:
                continue
            min_x = min(point[0] for point in component)
            max_x = max(point[0] for point in component)
            min_y = min(point[1] for point in component)
            max_y = max(point[1] for point in component)
            blob_width = max_x - min_x + 1
            blob_height = max_y - min_y + 1
            fill = area / float(blob_width * blob_height)
            aspect = blob_width / float(blob_height)
            if not (
                minimum_width <= blob_width <= maximum_width
                and minimum_height <= blob_height <= maximum_height
                and fill >= 0.35
                and 0.35 <= aspect <= 3.6
            ):
                continue

            center_blob_x = round(
                sum(point[0] for point in component) / area
            )
            center_blob_y = round(
                sum(point[1] for point in component) / area
            )
            if (
                abs(center_blob_x - detection.board_x)
                > max(round(width * 0.10), round(half_width * 0.75))
                or abs(center_blob_y - detection.board_y)
                > round(width * 0.085)
                or math.hypot(
                    center_blob_x - detection.piece_x,
                    center_blob_y - detection.piece_y,
                )
                < width * 0.155
            ):
                continue
            dx = (center_blob_x - top_x) / max(1.0, horizontal_radius)
            dy = (center_blob_y - top_y) / max(1.0, vertical_radius)
            size_bonus = min(1.0, area / max(1.0, minimum_area * 4.0))
            score = dx * dx + dy * dy - fill * 0.15 - size_bonus * 0.08
            candidates.append((score, center_blob_x, center_blob_y))

    if not candidates:
        return None
    _, best_x, best_y = min(candidates)
    return best_x, best_y


def _near_white(color: tuple[int, int, int]) -> bool:
    return min(color) >= 232 and max(color) - min(color) <= 34


def _is_debug_overlay_color(color: tuple[int, int, int]) -> bool:
    """Ignore red/green/yellow marks in saved diagnostic screenshots."""

    r, g, b = color
    return (
        (r <= 20 and g >= 240 and 80 <= b <= 125)
        or (r >= 245 and 195 <= g <= 230 and b <= 90)
        or (r >= 245 and 30 <= g <= 70 and 30 <= b <= 70)
    )


def _component_touches_debug_overlay(
    px,
    min_x: int,
    min_y: int,
    max_x: int,
    max_y: int,
    width: int,
    height: int,
) -> bool:
    margin = max(3, round(width * 0.008))
    for y in range(max(0, min_y - margin), min(height, max_y + margin + 1)):
        for x in range(
            max(0, min_x - margin),
            min(width, max_x + margin + 1),
        ):
            if _is_debug_overlay_color(px[x, y]):
                return True
    return False


def detections_consistent(
    first: Detection,
    second: Detection,
    image_width: int,
) -> bool:
    """Return whether two settled screenshots agree closely enough to jump."""

    if not first.valid or not second.valid:
        return False
    width = max(1, int(image_width))
    x_tolerance = max(6, round(width * 0.012))
    y_tolerance = max(8, round(width * 0.018))
    return (
        abs(first.piece_x - second.piece_x) <= x_tolerance
        and abs(first.piece_y - second.piece_y) <= y_tolerance
        and abs(first.board_x - second.board_x) <= x_tolerance
        and abs(first.board_y - second.board_y) <= y_tolerance
    )


def average_detections(first: Detection, second: Detection) -> Detection:
    """Average two consistent detections to suppress one-pixel edge noise."""

    return Detection(
        round((first.piece_x + second.piece_x) / 2.0),
        round((first.piece_y + second.piece_y) / 2.0),
        round((first.board_x + second.board_x) / 2.0),
        round((first.board_y + second.board_y) / 2.0),
        round((first.delta_piece_y + second.delta_piece_y) / 2.0),
    )


def _trace_surface(
    px,
    center_x: int,
    y: int,
    direction: int,
    limit: int,
    probe: int,
    background: tuple[int, int, int],
    threshold: int,
    initial_gap: int,
    surface_gap: int,
) -> int:
    found = False
    last_surface = center_x
    extreme = center_x
    stop = limit + direction
    for x in range(center_x, stop, direction):
        is_surface = (
            _color_distance(px[x, y], background) > threshold
            and _color_distance(px[x, y + probe], background) > threshold
        )
        if is_surface:
            found = True
            last_surface = extreme = x
        elif (
            (not found and abs(x - center_x) > initial_gap)
            or (found and abs(x - last_surface) > surface_gap)
        ):
            break
    return extreme


def _detect_burningcl_flood(image: Image.Image) -> Detection:
    """Port of MyPosFinder, NextCenterFinder and WhitePointFinder."""

    w, h = image.size
    if w < 120 or h < 200 or w >= h:
        return EMPTY
    px = image.load()
    scale = w / 1080.0

    piece_points: list[tuple[int, int]] = []
    for y in range(h // 4, h * 3 // 4):
        for x in range(w):
            if _matches_rgb(px[x, y], (40, 43, 86), 16):
                piece_points.append((x, y))
    if not piece_points:
        return EMPTY
    piece_x = (
        min(x for x, _ in piece_points) + max(x for x, _ in piece_points)
    ) // 2 + max(1, round(3 * scale))
    piece_y = max(y for _, y in piece_points)

    upper_bg = px[0, min(h - 1, max(0, round(200 * h / 1920.0)))]
    bottom_counts: dict[tuple[int, int, int], int] = {}
    for x in range(w):
        color = px[x, h - 1]
        bottom_counts[color] = bottom_counts.get(color, 0) + 1
    bottom_bg = max(bottom_counts, key=bottom_counts.get)
    low = tuple(min(a, b) - 16 for a, b in zip(upper_bg, bottom_bg))
    high = tuple(max(a, b) + 16 for a, b in zip(upper_bg, bottom_bg))

    top_x = top_y = 0
    for y in range(h // 4, piece_y):
        for x in range(w):
            if abs(y - piece_y) > abs(x - piece_x):
                continue
            color = px[x, y]
            if any(color[i] < low[i] or color[i] > high[i] for i in range(3)):
                top_x = x
                top_y = min(h - 6, y + max(1, round(2 * scale)))
                break
        if top_x:
            break
    if not top_x or not top_y:
        return EMPTY

    samples = [px[top_x, top_y + offset] for offset in range(5)]
    flood_color = tuple(sum(c[i] for c in samples) // 5 for i in range(3))
    bounds = (
        max(0, top_x - max(60, round(300 * scale))),
        max(0, top_y - max(80, round(400 * scale))),
        min(w - 1, top_x + max(60, round(300 * scale))),
        min(piece_y - 1, top_y + max(80, round(400 * scale))),
    )
    component = _flood_component(px, top_x, top_y, flood_color, 16, bounds)
    white = _find_white_point(
        px,
        w,
        h,
        top_x - round(120 * scale),
        top_y,
        top_x + round(120 * scale),
        top_y + round(180 * scale),
        scale,
    )
    if white is not None:
        board_x, board_y = white
    elif component:
        min_x = min(x for x, _ in component)
        max_x = max(x for x, _ in component)
        left_y = min(y for x, y in component if x == min_x)
        right_y = min(y for x, y in component if x == max_x)
        board_x = (min_x + max_x) // 2
        board_y = (left_y + right_y) // 2
    else:
        board_x = top_x
        board_y = top_y + max(1, round(48 * scale))
    result = Detection(piece_x, piece_y, board_x, board_y)
    return result if _plausible(result, w, h) else EMPTY


def _flood_component(
    px,
    start_x: int,
    start_y: int,
    target: tuple[int, int, int],
    tolerance: int,
    bounds: tuple[int, int, int, int],
) -> list[tuple[int, int]]:
    left, top, right, bottom = bounds
    queue = deque([(start_x, start_y)])
    visited = {(start_x, start_y)}
    found: list[tuple[int, int]] = []
    while queue:
        x, y = queue.popleft()
        if not _matches_rgb(px[x, y], target, tolerance):
            continue
        found.append((x, y))
        for point in ((x - 1, y), (x + 1, y), (x, y - 1), (x, y + 1)):
            nx, ny = point
            if left <= nx <= right and top <= ny <= bottom and point not in visited:
                visited.add(point)
                queue.append(point)
    return found


def _find_white_point(
    px,
    width: int,
    height: int,
    x1: int,
    y1: int,
    x2: int,
    y2: int,
    scale: float,
) -> tuple[int, int] | None:
    x1, x2 = max(0, x1), min(width - 1, x2)
    y1, y2 = max(0, y1), min(height - 1, y2)
    visited: set[tuple[int, int]] = set()
    for y in range(y1, y2 + 1):
        for x in range(x1, x2 + 1):
            if (x, y) in visited or px[x, y] != (245, 245, 245):
                continue
            component = _flood_component(
                px, x, y, (245, 245, 245), 0, (x1, y1, x2, y2)
            )
            visited.update(component)
            if not component:
                continue
            min_x = min(p[0] for p in component)
            max_x = max(p[0] for p in component)
            min_y = min(p[1] for p in component)
            max_y = max(p[1] for p in component)
            point_width = max_x - min_x
            point_height = max_y - min_y
            if (
                35 * scale <= point_width <= 45 * scale
                and 20 * scale <= point_height <= 30 * scale
            ):
                return ((min_x + max_x) // 2, (min_y + max_y) // 2)
            # burningcl's original finder returns after its first white blob.
            return None
    return None


def _windows_piece_color(color: tuple[int, int, int]) -> bool:
    r, g, b = color
    return 50 < r < 60 and 53 < g < 63 and 95 < b < 110


def _strict_piece_color(color: tuple[int, int, int]) -> bool:
    r, g, b = color
    return 40 < r < 65 and 40 < g < 65 and 80 < b < 110


def _adaptive_piece_color(color: tuple[int, int, int]) -> bool:
    r, g, b = color
    return (
        32 <= r <= 105
        and 32 <= g <= 105
        and 68 <= b <= 175
        and b - r >= 20
        and b - g >= 16
        and abs(r - g) <= 32
    )


def _matches_rgb(
    color: tuple[int, int, int],
    target: tuple[int, int, int],
    tolerance: int,
) -> bool:
    return all(abs(a - b) <= tolerance for a, b in zip(color, target))


def _average_color(
    first: tuple[int, int, int], second: tuple[int, int, int]
) -> tuple[int, int, int]:
    return tuple((a + b) // 2 for a, b in zip(first, second))


def _color_distance(
    first: tuple[int, int, int], second: tuple[int, int, int]
) -> int:
    return sum(abs(a - b) for a, b in zip(first, second))


def _plausible(result: Detection, width: int, height: int) -> bool:
    if not result.valid or width >= height:
        return False
    horizontal = result.horizontal_distance
    if horizontal < width * 0.11 or horizontal > width * 0.82:
        return False
    if result.piece_x < width // 2 and result.board_x <= width // 2:
        return False
    if result.piece_x >= width // 2 and result.board_x >= width // 2:
        return False
    return (
        height * 0.30 < result.piece_y < height * 0.86
        and height * 0.15 < result.board_y < result.piece_y
    )


__all__ = [
    "ALGORITHM_IDS",
    "ALGORITHM_LABELS",
    "ALGORITHM_DESCRIPTIONS",
    "DEFAULT_ALGORITHM",
    "Detection",
    "average_detections",
    "default_coefficient",
    "detect",
    "detections_consistent",
    "normalize_profile",
    "press_duration_ms",
]
