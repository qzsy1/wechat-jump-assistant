"""跳一跳 Windows 多算法辅助。

保留原 EXE 的框选区域、PyAutoGUI 精确按压、随机落点、停顿及休息逻辑，
将视觉识别与按压公式改为运行时可切换 profile。
"""

from __future__ import annotations

import json
import os
import random
import sys
import threading
import time
import traceback
from pathlib import Path

import tkinter as tk
from tkinter import messagebox, ttk

import keyboard
import pyautogui
from PIL import ImageDraw, ImageTk

from jump_algorithms import (
    ALGORITHM_IDS,
    ALGORITHM_LABELS,
    ALGORITHM_DESCRIPTIONS,
    DEFAULT_ALGORITHM,
    average_detections,
    default_coefficient,
    detect,
    detections_consistent,
    press_duration_ms,
)

from activation_embedded import ensure_activated


def application_dir() -> Path:
    if getattr(sys, "frozen", False):
        return Path(sys.executable).resolve().parent
    return Path(__file__).resolve().parent


APP_DIR = application_dir()
CONFIG_PATH = APP_DIR / "config_jump_multi.json"
LEGACY_CONFIG_PATH = APP_DIR / "config_jump.json"
DEBUG_DIR = APP_DIR / "jump_debug"


class AreaSelector:
    def __init__(self, root: tk.Tk, screenshot) -> None:
        self.result: tuple[int, int, int, int] | None = None
        self.start_x = 0
        self.start_y = 0
        self.rect = None

        self.window = tk.Toplevel(root)
        self.window.title("选择游戏区域")
        self.window.attributes("-fullscreen", True)
        self.window.attributes("-topmost", True)
        self.window.configure(cursor="cross", bg="black")

        self.tk_image = ImageTk.PhotoImage(screenshot)
        self.canvas = tk.Canvas(
            self.window,
            width=screenshot.width,
            height=screenshot.height,
            highlightthickness=0,
            cursor="cross",
        )
        self.canvas.pack(fill="both", expand=True)
        self.canvas.create_image(0, 0, image=self.tk_image, anchor="nw")
        self.canvas.create_text(
            24,
            24,
            text="拖动框选微信跳一跳游戏区域，Esc 取消",
            anchor="nw",
            fill="#00ff66",
            font=("Microsoft YaHei UI", 16, "bold"),
        )
        self.canvas.bind("<ButtonPress-1>", self.on_down)
        self.canvas.bind("<B1-Motion>", self.on_drag)
        self.canvas.bind("<ButtonRelease-1>", self.on_up)
        self.window.bind("<Escape>", lambda _event: self.window.destroy())

    def on_down(self, event) -> None:
        self.start_x = event.x
        self.start_y = event.y

    def on_drag(self, event) -> None:
        if self.rect is not None:
            self.canvas.delete(self.rect)
        self.rect = self.canvas.create_rectangle(
            self.start_x,
            self.start_y,
            event.x,
            event.y,
            outline="#00ff00",
            width=3,
        )

    def on_up(self, event) -> None:
        x1 = min(self.start_x, event.x)
        y1 = min(self.start_y, event.y)
        x2 = max(self.start_x, event.x)
        y2 = max(self.start_y, event.y)
        if x2 - x1 >= 20 and y2 - y1 >= 20:
            self.result = (x1, y1, x2 - x1, y2 - y1)
        self.window.destroy()


class WeChatJumpApp:
    def __init__(self) -> None:
        self.root = tk.Tk()
        self.root.title("跳一跳 PC 多算法辅助 v1.1.0-r4 (内置激活版)")
        self.root.geometry("620x760")
        self.root.minsize(580, 700)

        self.game_area: tuple[int, int, int, int] | None = None
        self.running = False
        self.stop_event = threading.Event()
        self.worker: threading.Thread | None = None
        self.jump_count = 0
        self.next_rest = random.randint(15, 30)
        self.hotkey_handles: list = []
        self.active_algorithm = DEFAULT_ALGORITHM
        self.active_coefficient = 1.35
        self.active_intercept = 0
        self.active_delay_ms = 2000
        self.active_save_debug = False

        self.setup_ui()
        self.load_config()
        self.install_hotkeys()
        self.root.protocol("WM_DELETE_WINDOW", self.close)

    def setup_ui(self) -> None:
        outer = ttk.Frame(self.root, padding=14)
        outer.pack(fill="both", expand=True)

        title = ttk.Label(
            outer,
            text="跳一跳 PC 多算法辅助",
            font=("Microsoft YaHei UI", 18, "bold"),
        )
        title.pack(anchor="w")
        ttk.Label(
            outer,
            text="一个程序内切换识别、距离和按压算法；默认保留原 Windows 核心。",
            foreground="#555555",
        ).pack(anchor="w", pady=(2, 12))

        area_box = ttk.LabelFrame(outer, text="步骤 1：选择游戏区域", padding=10)
        area_box.pack(fill="x")
        ttk.Button(area_box, text="框选小程序窗口", command=self.select_game_area).pack(
            side="left"
        )
        self.label_area = ttk.Label(area_box, text="未设置", foreground="gray")
        self.label_area.pack(side="left", padx=12)

        algorithm_box = ttk.LabelFrame(outer, text="步骤 2：选择核心算法", padding=10)
        algorithm_box.pack(fill="x", pady=(10, 0))
        self.algorithm_var = tk.StringVar(value=DEFAULT_ALGORITHM)
        self.algorithm_combo = ttk.Combobox(
            algorithm_box,
            state="readonly",
            values=[ALGORITHM_LABELS[item] for item in ALGORITHM_IDS],
            width=38,
        )
        self.algorithm_combo.current(ALGORITHM_IDS.index(DEFAULT_ALGORITHM))
        self.algorithm_combo.pack(anchor="w", fill="x")
        self.algorithm_combo.bind("<<ComboboxSelected>>", self.on_algorithm_changed)
        self.algorithm_description = ttk.Label(
            algorithm_box,
            text=ALGORITHM_DESCRIPTIONS[DEFAULT_ALGORITHM],
            foreground="#555555",
            wraplength=540,
            justify="left",
        )
        self.algorithm_description.pack(anchor="w", pady=(7, 0))

        params = ttk.LabelFrame(outer, text="步骤 3：设置参数", padding=10)
        params.pack(fill="x", pady=(10, 0))
        params.columnconfigure(1, weight=1)

        ttk.Label(params, text="系数 k / press_coefficient：").grid(
            row=0, column=0, sticky="w", pady=4
        )
        self.entry_coeff = ttk.Entry(params)
        self.entry_coeff.grid(row=0, column=1, sticky="ew", pady=4)
        self.entry_coeff.insert(0, "1.35")

        ttk.Label(params, text="微调 b（毫秒）：").grid(
            row=1, column=0, sticky="w", pady=4
        )
        self.entry_intercept = ttk.Entry(params)
        self.entry_intercept.grid(row=1, column=1, sticky="ew", pady=4)
        self.entry_intercept.insert(0, "0")

        ttk.Label(params, text="每跳停顿（毫秒）：").grid(
            row=2, column=0, sticky="w", pady=4
        )
        self.entry_delay = ttk.Entry(params)
        self.entry_delay.grid(row=2, column=1, sticky="ew", pady=4)
        self.entry_delay.insert(0, "2000")

        self.save_debug_var = tk.BooleanVar(value=False)
        ttk.Checkbutton(
            params,
            text="保存识别标注图到 jump_debug",
            variable=self.save_debug_var,
        ).grid(row=3, column=0, columnspan=2, sticky="w", pady=(7, 0))

        run_box = ttk.LabelFrame(
            outer, text="步骤 4：运行（Enter 开始，Esc 停止）", padding=10
        )
        run_box.pack(fill="x", pady=(10, 0))
        self.btn_run = ttk.Button(
            run_box, text="▶ 开始自动跳", command=self.toggle_run
        )
        self.btn_run.pack(fill="x")

        ttk.Label(outer, text="运行日志：").pack(anchor="w", pady=(10, 4))
        self.log_text = tk.Text(
            outer,
            height=12,
            bg="#1a1a1a",
            fg="#00ff66",
            insertbackground="white",
            font=("Consolas", 9),
        )
        self.log_text.pack(fill="both", expand=True)

        self.status_var = tk.StringVar(value="状态：等待框选游戏区域")
        ttk.Label(
            self.root,
            textvariable=self.status_var,
            relief="sunken",
            anchor="w",
            padding=(8, 3),
        ).pack(side="bottom", fill="x")

    def current_algorithm(self) -> str:
        index = self.algorithm_combo.current()
        if index < 0 or index >= len(ALGORITHM_IDS):
            return DEFAULT_ALGORITHM
        return ALGORITHM_IDS[index]

    def set_algorithm(self, algorithm: str) -> None:
        if algorithm not in ALGORITHM_IDS:
            algorithm = DEFAULT_ALGORITHM
        self.algorithm_combo.current(ALGORITHM_IDS.index(algorithm))
        self.algorithm_var.set(algorithm)
        self.algorithm_description.configure(
            text=ALGORITHM_DESCRIPTIONS[algorithm]
        )

    def on_algorithm_changed(self, _event=None) -> None:
        algorithm = self.current_algorithm()
        self.algorithm_var.set(algorithm)
        self.algorithm_description.configure(
            text=ALGORITHM_DESCRIPTIONS[algorithm]
        )
        width = self.game_area[2] if self.game_area else 1500
        self.replace_entry(
            self.entry_coeff,
            f"{default_coefficient(algorithm, width):.4f}",
        )
        self.replace_entry(self.entry_intercept, "0")
        self.save_config()
        self.log(f"已切换算法：{ALGORITHM_LABELS[algorithm]}")

    def select_game_area(self) -> None:
        self.stop_running("重新框选区域，已停止运行。")
        self.root.withdraw()
        time.sleep(0.3)
        screenshot = pyautogui.screenshot()
        selector = AreaSelector(self.root, screenshot)
        self.root.wait_window(selector.window)
        self.root.deiconify()
        self.root.lift()

        if selector.result is None:
            return
        self.game_area = selector.result
        self.label_area.configure(text=f"已选区域：{self.game_area}", foreground="black")
        algorithm = self.current_algorithm()
        self.replace_entry(
            self.entry_coeff,
            f"{default_coefficient(algorithm, self.game_area[2]):.4f}",
        )
        self.save_config()
        self.status_var.set("状态：区域已设置，可以开始")
        self.log(
            f"框选完毕，当前算法推荐系数 k="
            f"{default_coefficient(algorithm, self.game_area[2]):.4f}"
        )

    def toggle_run(self) -> None:
        if self.running:
            self.stop_running("已主动停止。")
            return
        if not self.game_area:
            messagebox.showwarning("提示", "请先框选小程序窗口")
            return
        try:
            coefficient, intercept, delay_ms = self.read_parameters()
        except ValueError as error:
            messagebox.showerror("参数错误", str(error))
            return

        self.save_config()
        self.active_algorithm = self.current_algorithm()
        self.active_coefficient = coefficient
        self.active_intercept = intercept
        self.active_delay_ms = delay_ms
        self.active_save_debug = self.save_debug_var.get()
        self.running = True
        self.stop_event.clear()
        self.jump_count = 0
        self.next_rest = random.randint(15, 30)
        self.btn_run.configure(text="■ 停止运行")
        self.status_var.set(
            f"状态：运行中 | {ALGORITHM_LABELS[self.active_algorithm]}"
        )
        self.log(f"开始运行：{ALGORITHM_LABELS[self.active_algorithm]}")
        self.worker = threading.Thread(target=self.worker_loop, daemon=True)
        self.worker.start()

    def stop_running(self, message: str | None = None) -> None:
        was_running = self.running
        self.running = False
        self.stop_event.set()
        self.btn_run.configure(text="▶ 开始自动跳")
        self.status_var.set("状态：已停止")
        if was_running and message:
            self.log(message)

    def worker_loop(self) -> None:
        while self.running and not self.stop_event.is_set():
            try:
                self.perform_one_jump()
            except ValueError as error:
                self.post_error(f"参数错误：{error}")
                return
            except Exception as error:
                traceback.print_exc()
                self.post_error(f"出现错误：{error}")
                return

    def perform_one_jump(self) -> None:
        area = self.game_area
        if area is None:
            raise RuntimeError("游戏区域未设置")

        image = pyautogui.screenshot(region=area).convert("RGB")
        algorithm = self.active_algorithm
        first_result = detect(image, algorithm)
        if not first_result.valid:
            self.post_log("未识别到棋子或目标，等待中…")
            self.stop_event.wait(1.5)
            return

        # A transient score/ring animation or a half-rendered platform must
        # not result in a press.  Confirm the same coordinates in a second
        # settled screenshot and average away one-pixel edge noise.
        if self.stop_event.wait(0.14):
            return
        second_image = pyautogui.screenshot(region=area).convert("RGB")
        second_result = detect(second_image, algorithm)
        if not detections_consistent(
            first_result,
            second_result,
            image.width,
        ):
            self.post_log("两帧识别坐标不一致，已取消本次跳跃并重试")
            self.stop_event.wait(0.8)
            return
        image = second_image
        result = average_detections(first_result, second_result)

        press_ms = press_duration_ms(
            result,
            algorithm,
            image.width,
            self.active_coefficient,
            self.active_intercept,
        )
        if algorithm == "windows_exe":
            press_ms = max(100, press_ms + random.randint(-1, 1))

        if self.active_save_debug:
            self.save_debug_image(image, result, algorithm, press_ms)

        if self.stop_event.wait(random.uniform(0.3, 0.7)):
            return

        x, y, width, height = area
        press_x = random.randint(int(x + width * 0.30), int(x + width * 0.70))
        press_y = random.randint(int(y + height * 0.75), int(y + height * 0.82))
        pyautogui.moveTo(
            press_x,
            press_y,
            duration=random.uniform(0.15, 0.35),
            tween=pyautogui.easeOutQuad,
        )

        pyautogui.mouseDown()
        started = time.perf_counter()
        target = press_ms / 1000.0
        try:
            while time.perf_counter() - started < target:
                pass
        finally:
            pyautogui.mouseUp()

        elapsed_ms = int(round((time.perf_counter() - started) * 1000))
        self.jump_count += 1
        self.post_log(
            f"第 {self.jump_count} 跳 | 算法：{ALGORITHM_LABELS[algorithm]} "
            f"| 距：{result.euclidean_distance:.1f} | 请求：{press_ms}ms "
            f"| 实际：{elapsed_ms}ms"
        )

        if self.jump_count >= self.next_rest:
            self.jump_count = 0
            self.next_rest = random.randint(15, 30)
            rest = random.uniform(3.0, 4.0)
            self.post_log(f"触发休息机制：停顿 {rest:.1f} 秒…")
            self.stop_event.wait(rest)
        else:
            varied_delay = max(
                300, self.active_delay_ms + random.randint(-200, 300)
            )
            self.stop_event.wait(varied_delay / 1000.0)

    def read_parameters(self) -> tuple[float, int, int]:
        coefficient = float(self.entry_coeff.get().strip())
        intercept = int(self.entry_intercept.get().strip())
        delay_ms = int(self.entry_delay.get().strip())
        if not 0 < coefficient <= 20:
            raise ValueError("系数 k 必须在 0～20 之间")
        if not -5000 <= intercept <= 5000:
            raise ValueError("微调 b 必须在 -5000～5000 之间")
        if not 300 <= delay_ms <= 30000:
            raise ValueError("停顿必须在 300～30000ms 之间")
        return coefficient, intercept, delay_ms

    def save_debug_image(self, image, result, algorithm: str, press_ms: int) -> None:
        DEBUG_DIR.mkdir(parents=True, exist_ok=True)
        annotated = image.copy()
        draw = ImageDraw.Draw(annotated)
        radius = max(8, image.width // 80)
        draw.ellipse(
            (
                result.piece_x - radius,
                result.piece_y - radius,
                result.piece_x + radius,
                result.piece_y + radius,
            ),
            outline="#ff3030",
            width=4,
        )
        draw.ellipse(
            (
                result.board_x - radius,
                result.board_y - radius,
                result.board_x + radius,
                result.board_y + radius,
            ),
            outline="#00ff66",
            width=4,
        )
        draw.line(
            (
                result.piece_x,
                result.piece_y,
                result.board_x,
                result.board_y,
            ),
            fill="#ffd740",
            width=3,
        )
        draw.rectangle((4, 4, min(image.width - 4, 660), 34), fill="#202020")
        draw.text(
            (10, 10),
            f"{algorithm}  distance={result.euclidean_distance:.1f}  press={press_ms}ms",
            fill="white",
        )
        stamp = time.strftime("%Y%m%d_%H%M%S")
        millis = int((time.time() % 1) * 1000)
        annotated.save(DEBUG_DIR / f"jump_{stamp}_{millis:03d}_{algorithm}_{press_ms}ms.png")

    def save_config(self) -> None:
        data = {
            "area": self.game_area,
            "algorithm": self.current_algorithm(),
            "coeff": self.entry_coeff.get(),
            "intercept": self.entry_intercept.get(),
            "delay": self.entry_delay.get(),
            "save_debug": self.save_debug_var.get(),
        }
        try:
            CONFIG_PATH.write_text(
                json.dumps(data, ensure_ascii=False, indent=2),
                encoding="utf-8",
            )
        except OSError as error:
            self.log(f"配置保存失败：{error}")

    def load_config(self) -> None:
        path = CONFIG_PATH if CONFIG_PATH.exists() else LEGACY_CONFIG_PATH
        if not path.exists():
            self.set_algorithm(DEFAULT_ALGORITHM)
            return
        try:
            data = json.loads(path.read_text(encoding="utf-8"))
            if data.get("area"):
                self.game_area = tuple(int(value) for value in data["area"])
                self.label_area.configure(
                    text=f"已选区域：{self.game_area}",
                    foreground="black",
                )
            algorithm = data.get("algorithm", DEFAULT_ALGORITHM)
            self.set_algorithm(algorithm)
            width = self.game_area[2] if self.game_area else 1500
            self.replace_entry(
                self.entry_coeff,
                str(data.get("coeff", default_coefficient(algorithm, width))),
            )
            self.replace_entry(
                self.entry_intercept,
                str(data.get("intercept", "0")),
            )
            self.replace_entry(self.entry_delay, str(data.get("delay", "2000")))
            self.save_debug_var.set(bool(data.get("save_debug", False)))
        except (OSError, ValueError, TypeError, json.JSONDecodeError) as error:
            self.log(f"旧配置读取失败，已使用默认值：{error}")

    def install_hotkeys(self) -> None:
        try:
            self.hotkey_handles.append(
                keyboard.add_hotkey(
                    "enter",
                    lambda: self.root.after(0, self.start_from_hotkey),
                )
            )
            self.hotkey_handles.append(
                keyboard.add_hotkey(
                    "esc",
                    lambda: self.root.after(0, self.stop_from_hotkey),
                )
            )
        except Exception as error:
            self.log(f"全局快捷键不可用：{error}")

    def start_from_hotkey(self) -> None:
        if not self.running and self.game_area:
            self.toggle_run()

    def stop_from_hotkey(self) -> None:
        if self.running:
            self.toggle_run()

    def post_log(self, message: str) -> None:
        self.root.after(0, self.log, message)

    def post_error(self, message: str) -> None:
        def show() -> None:
            self.stop_running(message)
            messagebox.showerror("运行错误", message)

        self.root.after(0, show)

    def log(self, message: str) -> None:
        self.log_text.insert("end", f"[{time.strftime('%H:%M:%S')}] {message}\n")
        self.log_text.see("end")

    @staticmethod
    def replace_entry(entry: ttk.Entry, value: str) -> None:
        entry.delete(0, tk.END)
        entry.insert(0, value)

    def close(self) -> None:
        self.stop_running()
        for handle in self.hotkey_handles:
            try:
                keyboard.remove_hotkey(handle)
            except Exception:
                pass
        self.root.destroy()

    def run(self) -> None:
        self.root.mainloop()


def main() -> None:
    if not ensure_activated():
        return
    pyautogui.PAUSE = 0
    pyautogui.FAILSAFE = True
    WeChatJumpApp().run()


if __name__ == "__main__":
    main()
