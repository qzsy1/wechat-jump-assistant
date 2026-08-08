"""Embedded, machine-bound activation for the Windows jump helper.

The 100 issued activation codes are stored as SHA-256 hashes in
``activation.ACTIVATION_HASHES``.  Validation is local so the issued codes
remain usable even when the retired online endpoint has no matching list.
After validation, a signed receipt is stored under the current user's
AppData directory and bound to the current Windows device.
"""

from __future__ import annotations

import hashlib
import hmac
import json
import os
import platform
import re
import time
from pathlib import Path

import tkinter as tk
from tkinter import messagebox, ttk

from activation import ACTIVATION_HASHES


APP_VERSION = "1.1.0-r4"
# Keep the r3 secret so a valid r3 local receipt remains valid after upgrade.
RECORD_SECRET = b"jump-pc-v1.1.0-local-receipt-7e6b21d5"
CODE_PATTERN = re.compile(
    r"JUMP-[A-Z0-9]{4}-[A-Z0-9]{4}-[A-Z0-9]{4}"
)


def normalize_activation_code(value: str) -> str:
    """Normalize pasted activation codes without changing their payload."""

    compact = re.sub(r"[^A-Z0-9]", "", str(value).upper())
    if compact.startswith("JUMP"):
        compact = compact[4:]
    if len(compact) == 12:
        return "JUMP-" + "-".join(
            compact[index : index + 4] for index in range(0, 12, 4)
        )
    return str(value).strip().upper()


def activation_code_is_well_formed(code: str) -> bool:
    return CODE_PATTERN.fullmatch(code) is not None


def activation_code_is_valid(code: str) -> bool:
    normalized = normalize_activation_code(code)
    if not activation_code_is_well_formed(normalized):
        return False
    digest = hashlib.sha256(normalized.encode("utf-8")).hexdigest()
    return digest in ACTIVATION_HASHES


def machine_seed() -> str:
    parts: list[str] = []
    try:
        import winreg

        access = winreg.KEY_READ
        if hasattr(winreg, "KEY_WOW64_64KEY"):
            access |= winreg.KEY_WOW64_64KEY
        with winreg.OpenKey(
            winreg.HKEY_LOCAL_MACHINE,
            r"SOFTWARE\Microsoft\Cryptography",
            0,
            access,
        ) as key:
            machine_guid, _ = winreg.QueryValueEx(key, "MachineGuid")
            parts.append(str(machine_guid))
    except Exception:
        pass

    parts.extend(
        [
            platform.node(),
            platform.machine(),
            os.environ.get("COMPUTERNAME", ""),
            os.environ.get("PROCESSOR_IDENTIFIER", ""),
            os.environ.get("PROCESSOR_ARCHITECTURE", ""),
        ]
    )
    return "|".join(part.strip() for part in parts if part and part.strip())


def device_id() -> str:
    seed = machine_seed() or "unknown-windows-device"
    return hashlib.sha256(
        ("jump-pc|" + seed).encode("utf-8")
    ).hexdigest()


def activation_record_path() -> Path:
    base = os.environ.get("APPDATA")
    root = Path(base) if base else Path.home() / ".jump_pc"
    return root / "WeChatJumpPC" / "activation.json"


def activation_log_path() -> Path:
    base = (
        os.environ.get("TEMP")
        or os.environ.get("TMP")
        or os.environ.get("APPDATA")
    )
    root = Path(base) if base else Path.home()
    return root / "跳一跳PC启动日志.txt"


def log_activation(message: str) -> None:
    try:
        line = f"[{time.strftime('%Y-%m-%d %H:%M:%S')}] {message}\n"
        with activation_log_path().open("a", encoding="utf-8") as stream:
            stream.write(line)
    except OSError:
        pass


def record_signature(data: dict) -> str:
    canonical = json.dumps(
        data,
        ensure_ascii=False,
        sort_keys=True,
        separators=(",", ":"),
    )
    return hmac.new(
        RECORD_SECRET,
        canonical.encode("utf-8"),
        hashlib.sha256,
    ).hexdigest()


def local_activation_is_valid(
    current_device_id: str | None = None,
) -> bool:
    current_device_id = current_device_id or device_id()
    try:
        record = json.loads(
            activation_record_path().read_text(encoding="utf-8")
        )
        if not isinstance(record, dict):
            return False
        signature = record.pop("signature")
        if not hmac.compare_digest(signature, record_signature(record)):
            return False
        return (
            record.get("device_id") == current_device_id
            and record.get("activated") is True
        )
    except (
        OSError,
        ValueError,
        TypeError,
        KeyError,
        json.JSONDecodeError,
    ):
        return False


def save_local_activation(current_device_id: str, code: str) -> None:
    normalized = normalize_activation_code(code)
    if not activation_code_is_valid(normalized):
        raise ValueError("不能保存无效激活码")

    record = {
        "activated": True,
        "device_id": current_device_id,
        "code_hash": hashlib.sha256(
            normalized.encode("utf-8")
        ).hexdigest(),
        "activated_at": time.strftime("%Y-%m-%dT%H:%M:%S%z"),
        "app_version": APP_VERSION,
        "license_source": "embedded_100_code_allowlist",
    }
    record["signature"] = record_signature(record)

    path = activation_record_path()
    path.parent.mkdir(parents=True, exist_ok=True)
    temporary_path = path.with_suffix(".tmp")
    temporary_path.write_text(
        json.dumps(record, ensure_ascii=False, indent=2),
        encoding="utf-8",
    )
    temporary_path.replace(path)


def _center_window(window: tk.Tk, width: int, height: int) -> None:
    window.update_idletasks()
    x = max(0, (window.winfo_screenwidth() - width) // 2)
    y = max(0, (window.winfo_screenheight() - height) // 2)
    window.geometry(f"{width}x{height}+{x}+{y}")


class ActivationDialog:
    def __init__(self, current_device_id: str) -> None:
        self.current_device_id = current_device_id
        self.activated = False
        self.root = tk.Tk()
        self.root.title("跳一跳 PC 多算法辅助 - 激活")
        self.root.resizable(False, False)
        self.root.attributes("-topmost", True)
        _center_window(self.root, 500, 330)
        self.root.lift()
        self.root.focus_force()
        self.root.after(
            1500,
            lambda: self.root.winfo_exists()
            and self.root.attributes("-topmost", False),
        )
        self._build()
        log_activation("内置激活窗口已创建")

    def _build(self) -> None:
        frame = ttk.Frame(self.root, padding=24)
        frame.pack(fill="both", expand=True)

        ttk.Label(
            frame,
            text="激活",
            font=("Microsoft YaHei UI", 18, "bold"),
        ).pack(anchor="w")
        ttk.Label(
            frame,
            text=(
                "请输入清单中的激活码。验证成功后将绑定本机，"
                "以后可直接离线启动。"
            ),
            foreground="#555555",
        ).pack(anchor="w", pady=(6, 20))
        ttk.Label(frame, text="激活码").pack(anchor="w")

        self.code_var = tk.StringVar()
        self.code_entry = ttk.Entry(
            frame,
            textvariable=self.code_var,
            font=("Consolas", 13),
        )
        self.code_entry.pack(fill="x", pady=(6, 8), ipady=5)
        self.code_entry.focus_set()

        short_id = (
            self.current_device_id[:8]
            + "-"
            + self.current_device_id[-8:]
        )
        ttk.Label(
            frame,
            text=f"设备编号：{short_id}",
            foreground="#777777",
        ).pack(anchor="w")

        self.status_var = tk.StringVar(
            value=f"已内置校验 {len(ACTIVATION_HASHES)} 个激活码"
        )
        self.status_label = ttk.Label(
            frame,
            textvariable=self.status_var,
            foreground="#666666",
            wraplength=450,
        )
        self.status_label.pack(anchor="w", fill="x", pady=(14, 10))

        button_row = ttk.Frame(frame)
        button_row.pack(fill="x", side="bottom")
        ttk.Button(
            button_row,
            text="退出",
            command=self._cancel,
        ).pack(side="right")
        self.activate_button = ttk.Button(
            button_row,
            text="激活",
            command=self._submit,
        )
        self.activate_button.pack(side="right", padx=(0, 10))

        self.root.bind("<Return>", self._submit)
        self.root.protocol("WM_DELETE_WINDOW", self._cancel)

    def _submit(self, _event=None) -> None:
        code = normalize_activation_code(self.code_var.get())
        self.code_var.set(code)
        if not activation_code_is_well_formed(code):
            self.status_var.set(
                "格式不正确，请输入 JUMP-XXXX-XXXX-XXXX 格式的激活码。"
            )
            self.status_label.configure(foreground="#B00020")
            return
        if not activation_code_is_valid(code):
            self.status_var.set("激活码不在这份 100 条清单中，请检查输入。")
            self.status_label.configure(foreground="#B00020")
            return

        try:
            save_local_activation(self.current_device_id, code)
            if not local_activation_is_valid(self.current_device_id):
                raise OSError("本地激活凭证写入后校验失败")
            self.activated = True
            messagebox.showinfo(
                "激活成功",
                "激活码有效，软件已成功绑定当前设备。",
                parent=self.root,
            )
            self.root.destroy()
        except (OSError, ValueError) as error:
            self.status_var.set(f"激活码有效，但保存本机凭证失败：{error}")
            self.status_label.configure(foreground="#B00020")

    def _cancel(self) -> None:
        self.root.destroy()

    def run(self) -> bool:
        self.root.mainloop()
        return self.activated


# Compatibility alias for code that imported the r3 dialog name.
OnlineActivationDialog = ActivationDialog


def ensure_activated() -> bool:
    log_activation("开始检查本机激活状态")
    current_device_id = device_id()
    if local_activation_is_valid(current_device_id):
        log_activation("本地激活凭证有效，继续启动")
        return True

    log_activation("未找到有效凭证，显示内置激活窗口")
    activated = ActivationDialog(current_device_id).run()
    if activated:
        log_activation("内置激活成功，继续启动")
    else:
        log_activation("激活窗口已关闭，程序退出")
    return activated


__all__ = [
    "ACTIVATION_HASHES",
    "APP_VERSION",
    "ActivationDialog",
    "OnlineActivationDialog",
    "activation_code_is_valid",
    "activation_code_is_well_formed",
    "activation_record_path",
    "device_id",
    "ensure_activated",
    "local_activation_is_valid",
    "normalize_activation_code",
    "record_signature",
    "save_local_activation",
]
