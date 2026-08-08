"""Activation code system for the PC jump helper.

Generates a machine-bound hardware ID, verifies activation codes against
embedded SHA-256 hashes, and persists the activation state locally.
On first launch (or if the stored machine ID changes), a Tkinter dialog
prompts the user to enter a valid activation code.
"""

from __future__ import annotations

import hashlib
import json
import os
import subprocess
import sys
import time
import uuid
from pathlib import Path
from tkinter import messagebox, ttk

import tkinter as tk

# ---------------------------------------------------------------------------
# 100 activation codes — SHA-256 hashes (codes are only in the Word document)
# ---------------------------------------------------------------------------
ACTIVATION_HASHES: frozenset[str] = frozenset({
    "6c4e3ca9f8f4bdf0357ac9e7df409db746ec45b548ab0f65cc8854f8e2021c4b",
    "e9aaa18a5a299dfb5f4e29c92e616f5ddd89343ba415d8778bfa3a787c291abc",
    "f529e5e5465155dc2f39290832e32598bafe531ac663949542b5ffda9f59a49a",
    "172a45cec0169a007a617643f0a4ac0786236335af535c396d1139d305fdcdca",
    "fe63dd90e470b0600a66093e5fe4f1b8a0eff48e21ce490342547ec1aa81490d",
    "08c554f8634d22302b9deb7b17950510f08e2a996a2145d458e3b290d0d85a6e",
    "7286dd6523138584eca8d16005d2f83512938498085f3dd26f8955a2a3da78b8",
    "b2b28bfaa3af1da11efae2baaa5004c70197082e964fa6ab084e6b6a2cfe2b06",
    "36b522c25e8426de7337b85e89ef7a3bfec238dc4e980d149980686bcdbc603c",
    "cbb92b28afc00ac7c61d7d1ea686eff5ee9548a36772425ebaccac93d681491c",
    "65cd1c7ca15c036010f958dc1ae3ac25371604d25ab33c43810187ce5cf43912",
    "46fa55adbb2ef637dd53230d3e65f680608aecce17b16a8d86a0ff33eeb8ba12",
    "00fc138321272550d6bd672d97ff94c1506dd7bb99786a995f528914be21d271",
    "daed255ed51ed3eb319bd415976371281898e41bb5f7a9e2cbd6a44900584ead",
    "42894a2e22af494540762319723484482c4bf4f9991e2c3887237b929271ac28",
    "05fd9f79f65e5cc9d64c8515327a8fd5d483dcc1672bf6946bf97bc9bd2286cb",
    "04dcac97a0a8511932749c24d5e5f6b5648900b40e767b69fbe799b23646a4b9",
    "8ed51b61c5ceddcb3ae85133c132028224936f2ca8c57078e7af051b7b64e652",
    "616ad6f4130fd82692fd76babb5caa3bf4f51e24337b2096467725143e7a6dca",
    "faa9f2d173d3d1694a3e9f50da9c5273d36f2df19194263f5590912a37289e88",
    "42654085491fd54b69d0600ccf513f2f669639187e8ad7ff49463cb9f2899822",
    "edcabe4d168c8c3331791954d2460e98ad9277b29b7e0234ef337ec95be92f9a",
    "4dfe496f10faa52069028afe979b6356b745a087aa5cc50b56e178973e357bc4",
    "3c87242be9e27637668532141466b5538efc1e831c6ff9435e5687b1c5d0367f",
    "9f5c32ebbf897d4891701790e06906c225558ed8dd6fd01645802922527f443b",
    "24f7c13e8815063e24fe3dca7eb1ceb5a9241ec4fa969bd885bb1707a14fb80f",
    "03842ecb8110b7e3f791319533973f5b7b8335705b1e1265a59bbf1d4a2253c5",
    "bf2396fe14a21f502ec773efae4d832a584ea21f8b147d65a0ea999662997557",
    "4020975c723c86afe11b8ae8816fd15588e9ba65866807f799be435bc1eb113d",
    "7003466ed5918cd5edb02ddfeedc981d1204b8ddb3b17e7cad50c912fb5d720b",
    "86334e8d103f605e7a8537d02d196f51f56f15d8dcb69169bf44f6aafe9189bf",
    "7de6d8881a8729ab30232fbc9f4356e7cdeb878823170b03e0d3204a7cc7d069",
    "37416ba5a735c056fbc04e06f48089609cd30fc4dcc6828156bbd3dde1509a47",
    "7f5dad979f05d1a90df4ff38cbb56aff875871586761f844c907360325a860f2",
    "9076d8730c20f0f971ecf3115ca9a1e7812d2592f8128443ad62793c45c16197",
    "9e251bff4257174acd14095b5079972e2b5b936a3e1a429cfe9b792b8386a14e",
    "afe360167300741d0218db9d9db08cfaa8fadb5b73b42c01fda01df9c0b20948",
    "d3193b828adaa2bbad4521dc7eec2f29fc1bca48a927671c4ee1958e0e08d8c8",
    "26e1450a97fe94fcb6e047a1a0ea8710e72af3ffd877542ea932bdd16b54dc28",
    "43c2859479c7b31750f1d0447e4644eef3e476067db136828c31c68071363c62",
    "5a0cbebcf70094d21662e51f05601d87cc92dfecfa810fe532f593b0435b68a0",
    "c883dde08555017c98041feaf4974315b97c2d749f0eb4bdc16606631bc3d72e",
    "d242bc7b12ce82cea0940d5899fb76f148e92d8cdc102d7b161ecb3526a9f9db",
    "36fe6db30832065ade50ccf9eba158e9aef264d67499f7ff53052e20422a2550",
    "6ab2320653424fd8c660e7f26d62edd0717dd7d5acae4c14f5e94841aafa6df1",
    "b73ab6bd77bcaefbf14bda166cd0e2a56db97bf78009039aa44865cfa3fb178a",
    "e91542f72ac18cac4136ab60c5914bc3e5ab46f5cf3ee3182fe398aadc09a0b6",
    "28cd0386cfb635ee8cc8663f264ce22d689b77802d028911c6efefa0ee41ecab",
    "384ad4c45b6e0068934e81325294ca4b3915e1ea6e541c74be1c97850802370f",
    "22bd5f452d2d6d2bb58be0fac3ebed40f24fc050e4b54388599fd59cd6b1dc64",
    "b530903196cf4e778fd1d80fd738d4916efaa42fd251b7195d15099171125168",
    "507bdc0ae9361a1cfd6f583d71ebbcf1d6d9f5499406778415e57459b3a874ff",
    "8e55c1dffab2d7b22a0ad4449d33f0e27b4504b977fb1b4c6d7e16a364a5b198",
    "a451faadce770c1f069bd3c7db59fc9f90f2de2d22936ca6b6ee64925d47d320",
    "5167af8cf967515b864bd7bb70cc8df883c16aa1d6eff34533dd6a88ab7d3bb0",
    "b25b6a5fc50a638424f8cc56aeaa8721144bbe4ec1dec04990549aec1d6b8cee",
    "6981f981f32cfa130710b6dd7150b849060cdf260c3d07375eaa5061f0b10cfa",
    "2c121c9864ceeeaf932034615aa25b462002588fdad05d28cb0f0e748b1fa310",
    "785940c98301443304d28f292f29bb7ebd15baaae783350c7cdde17fed85458a",
    "8fb7330daac5cceee0f2b596b0b5d268f96aa20bdfb2e3aec39d32be284615f3",
    "8582491ab2c15191f01e5c28b3e288de0382b03c22dc365a4a8601e0285030d0",
    "365f02118ca11f47dcb3ad19199b8fc98c0e4297d5d02151275a5d7ddb0111ef",
    "4306e622529c7a87cf6796400f94782769382fe4a7d7a8382c368263e6c1c0d2",
    "9cbe23deb69e8e3225080126c214b789d59ad99e4ae730d8df6ed551831d60ee",
    "cf424a5c47d502ee50a459a2b89759ad6800af6c42ce5538c30a3b8743b0c9ba",
    "7ce489dde71a3f37570fdd7714d71c25296a0cf9c7327a9cbe5a8098cbadc229",
    "c4bc7000fda073d93eef36ac6229e482adeef2aef980530f86371f9203a33b2c",
    "6e0b9e255a3dd89fa41e1ae7014a76da81f3b8109d2f426a804337bf4866d941",
    "ced2f910c88685e7e534095777dd818f769419e7264d92cafca4c27d01ab94bb",
    "09d8a7578e7051ae4ca16004cb81b19c06087ea56bfa8596884dbcf2f37b2045",
    "b4209e5a0a3df4e9422be921f31cb891297721cbd0f7302228504824bdd5c71f",
    "5374fc28993a2f7cdcaca373c1ef823b324e86893a26562f8fc7ecbd1db1d5db",
    "d39d7b7efa8a1d509708dd830bf55fdc94eaa50099436c4d03a5692b306fa6fc",
    "8ad874373c7be962db64b346282a15e3a52d821fc252777cd8b0e93d539bc0d8",
    "e2d41a9bb374b578ce0213ef7f1f3c58b447ce3d9659ee2546a1787396e7a761",
    "09dc501f2342b326e6f88922f5e580d853893d726519bfad81f32b05eccd4899",
    "b409a7227ff4e840bae676fc05c860b61e22316b6d896047e72584662061af29",
    "bf1e5b06bd1c0fb6ca8b403ffe6862f36933938399a348ed88e9f2ae74a4da22",
    "98c7a996fd6ed15d6250a8997140decf5df77da6bd90e2e8fcb5a8bb92185418",
    "3ac7594544a7bc1088248ed28976f04bf7ef904a591832efb80d53a88ddfb01a",
    "41593a7e96a20a1fa52aa71b31e886049e74bf4117e78aa3ffacfab585c5d2aa",
    "f502f96cb6e1acc15bbde2f74b1ad4fdbcc673c59bea4401aab43034b7f39709",
    "599f551f33bc85d3751b0da1acde32f39f322fdd2811c78986cd2d998bd04353",
    "817efa18a5aa32944f232e7ad327ef937367d93ddbb58eba2ecda0ea7e206074",
    "6eb77793442868f285e99884564eba2bff0ab98d7fe925a39b15a409bedf3895",
    "657fa3c66cb4c4700deb5a4e57397aea197d836a7ba8c95206396eee87924332",
    "69e4b6a72ffbeeec38783795f73618ed4cc81112dd0c685534057f4b5c7e7563",
    "f4e9b34ebda40967437e7eea6019b04fb4a5e33aa7307c14651d2225a8814369",
    "86e6bc8108b0229c31d00dbee04c26cc4b6c04ed79237f19b947d2b70a1e954b",
    "f23ab65031b5ac7d9cb60dd9e47e29e95de64e5f7941ecb66bf096b098792e9e",
    "1da483a35740f57c5bc5569cc14447449ac9dfc24a071fd451136ddaf31b784f",
    "00fbd004f2facb28b5b1d00ae12eed1ca6eb260000718a18d1acf5daaa9d6b1e",
    "64c591ad9b75493951ed55be04f3548219e2451f9c291b72d5eb8f56d2561650",
    "6cf42e212273f9d360f3bafcd94b036346d109d9c5017d8d0a03e2ba1b04be3e",
    "9481c93811dcf8b36fc60add6dedcd3e81d26e2222e2eac3640a68bb0b6eb480",
    "65c28b81c5eb747a2e27aa2a8c7cbcdaf85db5fb7d426636663b4dbd67785c31",
    "d1531856153609caacdf741296d64337d9b4f007387f71cacea3bf2224665c01",
    "5b712547aef24e67d344cd2cc23003fff7c882ca45ff93e6c8b1f26cc8009a71",
    "941960d45b98fde88ac9f2ad6d9941e7c63666657a30b44c7b5712b072ca1c36",
    "0b6b1b9c26a0480ef0e4366d7872dd6d1b5eb058bbc638fbdcb3b2b2aaab138e",
})


def _application_dir() -> Path:
    if getattr(sys, "frozen", False):
        return Path(sys.executable).resolve().parent
    return Path(__file__).resolve().parent


ACTIVATION_FILE = _application_dir() / "activation_key.json"


# ---------------------------------------------------------------------------
# Machine ID generation
# ---------------------------------------------------------------------------
def _get_machine_id() -> str:
    """Generate a stable hardware fingerprint for this machine."""

    raw_parts: list[str] = []

    # 1. Windows MachineGuid from registry (very stable)
    try:
        result = subprocess.run(
            [
                "reg", "query",
                r"HKLM\SOFTWARE\Microsoft\Cryptography",
                "/v", "MachineGuid",
            ],
            capture_output=True, text=True, timeout=5,
        )
        for line in result.stdout.splitlines():
            if "MachineGuid" in line:
                guid = line.split()[-1].strip()
                if guid:
                    raw_parts.append(guid)
                break
    except Exception:
        pass

    # 2. MAC address of the first physical NIC
    try:
        mac = uuid.getnode()
        raw_parts.append(f"{mac:012x}")
    except Exception:
        pass

    # 3. Volume serial number of the system drive
    try:
        result = subprocess.run(
            ["vol", os.environ.get("SystemDrive", "C:")],
            capture_output=True, text=True, timeout=5,
        )
        for line in result.stdout.splitlines():
            if "Serial Number" in line:
                serial = line.split()[-1].strip()
                if serial:
                    raw_parts.append(serial)
                break
    except Exception:
        pass

    if not raw_parts:
        # Fallback: use uuid alone
        raw_parts.append(str(uuid.getnode()))

    combined = "|".join(raw_parts)
    return hashlib.sha256(combined.encode("utf-8")).hexdigest()[:32]


# ---------------------------------------------------------------------------
# Activation state persistence
# ---------------------------------------------------------------------------
def _load_activation() -> dict | None:
    try:
        if ACTIVATION_FILE.exists():
            data = json.loads(ACTIVATION_FILE.read_text(encoding="utf-8"))
            if isinstance(data, dict):
                return data
    except Exception:
        pass
    return None


def _save_activation(code: str, machine_id: str) -> None:
    data = {
        "code": code,
        "machine_id": machine_id,
        "activated_at": int(time.time()),
    }
    try:
        ACTIVATION_FILE.write_text(
            json.dumps(data, ensure_ascii=False, indent=2),
            encoding="utf-8",
        )
    except OSError:
        pass


# ---------------------------------------------------------------------------
# Code verification
# ---------------------------------------------------------------------------
def _verify_code(code: str) -> bool:
    code = code.strip().upper()
    sha = hashlib.sha256(code.encode("utf-8")).hexdigest()
    return sha in ACTIVATION_HASHES


def is_activated() -> bool:
    """Check whether this machine has a valid, machine-bound activation."""

    data = _load_activation()
    if not data:
        return False
    stored_code = data.get("code", "")
    stored_machine = data.get("machine_id", "")
    if not stored_code or not stored_machine:
        return False
    current_machine = _get_machine_id()
    if stored_machine != current_machine:
        return False
    return _verify_code(stored_code)


# ---------------------------------------------------------------------------
# Tkinter activation dialog
# ---------------------------------------------------------------------------
class ActivationDialog:
    """Modal dialog that collects and validates an activation code."""

    def __init__(self) -> None:
        self.success = False
        self.root = tk.Tk()
        self.root.title("激活 - 跳一跳 PC 多算法辅助")
        self.root.geometry("460x320")
        self.root.resizable(False, False)
        self.root.configure(bg="#f0f0f0")
        self.root.protocol("WM_DELETE_WINDOW", self._on_close)

        self._build_ui()
        self.root.lift()
        self.root.attributes("-topmost", True)
        self.root.after(100, lambda: self.root.attributes("-topmost", False))
        self.root.focus_force()

    def _build_ui(self) -> None:
        outer = ttk.Frame(self.root, padding=24)
        outer.pack(fill="both", expand=True)

        ttk.Label(
            outer,
            text="激活码验证",
            font=("Microsoft YaHei UI", 18, "bold"),
        ).pack(anchor="w")

        machine_id = _get_machine_id()
        ttk.Label(
            outer,
            text=f"机器码：{machine_id[:8]}…{machine_id[-8:]}",
            foreground="#666666",
            font=("Consolas", 9),
        ).pack(anchor="w", pady=(6, 14))

        ttk.Label(
            outer,
            text="请输入激活码（格式：JUMP-XXXX-XXXX-XXXX）：",
        ).pack(anchor="w")

        self.code_var = tk.StringVar()
        entry = ttk.Entry(outer, textvariable=self.code_var, width=36)
        entry.pack(anchor="w", pady=(4, 4))
        entry.focus_set()

        self.code_var.trace_add("write", self._on_code_change)

        self.hint_label = ttk.Label(outer, text="", foreground="#999999")
        self.hint_label.pack(anchor="w", pady=(2, 12))

        btn_frame = ttk.Frame(outer)
        btn_frame.pack(fill="x")

        self.btn_activate = ttk.Button(
            btn_frame, text="激活", command=self._on_activate,
        )
        self.btn_activate.pack(side="left")
        ttk.Button(
            btn_frame, text="退出", command=self._on_close,
        ).pack(side="right")

    def _on_code_change(self, *_args) -> None:
        raw = self.code_var.get().strip().upper()
        if not raw:
            self.hint_label.configure(text="", foreground="#999999")
        elif _verify_code(raw):
            self.hint_label.configure(text="格式正确，可以激活", foreground="#008800")
        else:
            self.hint_label.configure(text="激活码无效", foreground="#cc0000")

    def _on_activate(self) -> None:
        code = self.code_var.get().strip().upper()
        if not code:
            messagebox.showwarning("提示", "请输入激活码", parent=self.root)
            return
        if not _verify_code(code):
            messagebox.showerror("激活失败", "激活码无效，请检查后重试", parent=self.root)
            return

        machine_id = _get_machine_id()
        _save_activation(code, machine_id)
        self.success = True
        messagebox.showinfo(
            "激活成功",
            f"激活成功！\n本激活码已绑定到当前设备。\n机器码：{machine_id[:8]}…{machine_id[-8:]}",
            parent=self.root,
        )
        self.root.destroy()

    def _on_close(self) -> None:
        self.success = False
        self.root.destroy()

    def run(self) -> bool:
        self.root.mainloop()
        return self.success


def ensure_activated() -> bool:
    """Show the activation dialog if not yet activated. Return True if OK."""

    if is_activated():
        return True
    dialog = ActivationDialog()
    return dialog.run()


__all__ = [
    "ACTIVATION_HASHES",
    "ActivationDialog",
    "ensure_activated",
    "is_activated",
]
