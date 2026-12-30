#!/usr/bin/env python3
"""B03 reference capture driver (Windows, user-authorized host path).

This driver launches the *reference* ZeroDay build from a snapshot copy of the
user's game directory and records an observable startup/recovery trace.

It exists because the user explicitly authorised dynamic debugging through
PCL2 on 2026-12-30.  It is NOT a clean isolated-VM driver and must not be
represented as one.  The only claim it makes is what it actually records:
window title/time, startup log line, OCR text, screenshot SHA-256 and whether
the known "Back to title screen" recovery reaches a usable main menu.

Usage (from the repository root):
  python parity/reference_driver.py probe ^
      --template work\\B03\\launch-template.txt ^
      --game-dir work\\B03\\runs\\driver1\\game ^
      --copy-from work\\B03\\runs\\r9\\game ^
      --out parity\\results\\B03-reference-driver-run.json

The template is a credential-free copy of PCL2's launch arguments with
__USER__/__UUID__/__TOKEN__/__GAMEDIR__ placeholders.  It is not committed
(local evidence: evidence/B03-launch-template.txt).  The driver refuses a
template that still contains a JWT-like token.

Requires: Windows, PowerShell 5.1 (for the capture/OCR helpers), Pillow.
No third-party library beyond Pillow is used in this file.
"""

from __future__ import annotations

import argparse
import ctypes
import hashlib
import json
import os
import re
import shutil
import subprocess
import sys
import time
from ctypes import wintypes
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
TOOLS = Path(__file__).resolve().parent / "tools"
JAVAW = r"C:\Program Files\Java\jre1.8.0_481\bin\javaw.exe"
TITLE = "ZeroDay B22.2"
USER32 = ctypes.WinDLL("user32", use_last_error=True)
USER32.SetProcessDPIAware()


class RECT(ctypes.Structure):
    _fields_ = [("left", wintypes.LONG), ("top", wintypes.LONG),
                ("right", wintypes.LONG), ("bottom", wintypes.LONG)]


class POINT(ctypes.Structure):
    _fields_ = [("x", wintypes.LONG), ("y", wintypes.LONG)]


def sha256(path):
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            h.update(chunk)
    return h.hexdigest()


def pid_windows(pid):
    """Return [(hwnd, title, visible)] for top-level windows of pid."""
    found = []
    cb_type = ctypes.WINFUNCTYPE(wintypes.BOOL, wintypes.HWND, wintypes.LPARAM)

    def _cb(hwnd, _lparam):
        p = wintypes.DWORD()
        USER32.GetWindowThreadProcessId(hwnd, ctypes.byref(p))
        if p.value == pid:
            buf = ctypes.create_unicode_buffer(512)
            USER32.GetWindowTextW(hwnd, buf, 512)
            found.append((int(hwnd), buf.value, bool(USER32.IsWindowVisible(hwnd))))
        return True

    USER32.EnumWindows(cb_type(_cb), 0)
    return found


def window_geometry(hwnd):
    """Return client size and the (frame_x, frame_y) offset inside a window screenshot."""
    cr = RECT()
    USER32.GetClientRect(wintypes.HWND(hwnd), ctypes.byref(cr))
    wr = RECT()
    USER32.GetWindowRect(wintypes.HWND(hwnd), ctypes.byref(wr))
    pt = POINT(0, 0)
    USER32.ClientToScreen(wintypes.HWND(hwnd), ctypes.byref(pt))
    return {
        "client_width": int(cr.right - cr.left),
        "client_height": int(cr.bottom - cr.top),
        "frame_x": int(pt.x - wr.left),
        "frame_y": int(pt.y - wr.top),
    }


def run_ps(script, *args):
    cmd = ["powershell", "-NoProfile", "-ExecutionPolicy", "Bypass", "-File",
           str(TOOLS / script), *[str(a) for a in args]]
    return subprocess.run(cmd, capture_output=True, text=True,
                          encoding="utf-8", errors="replace")


def capture(hwnd, out_png):
    out_png = Path(out_png)
    out_png.parent.mkdir(parents=True, exist_ok=True)
    r = run_ps("capture_window.ps1", "-Hwnd", hwnd, "-OutFile", out_png)
    if r.returncode != 0 or not out_png.exists():
        raise RuntimeError("capture_window failed: " + (r.stderr or r.stdout)[-1000:])
    return {"path": str(out_png), "sha256": sha256(out_png), "bytes": out_png.stat().st_size}


def ocr_words(png):
    """Return OCR words with coordinates normalised back to screenshot pixels."""
    from PIL import Image

    img = Image.open(png)
    big = img.resize((img.width * 3, img.height * 3), Image.Resampling.LANCZOS)
    big_path = str(Path(png).with_name(Path(png).stem + "-3x.png"))
    big.save(big_path)
    tmp = str(Path(png).with_name(Path(png).stem + "-ocr.json"))
    cmd = (
        "$OutputEncoding=[Console]::OutputEncoding=[System.Text.Encoding]::UTF8; "
        f"& '{TOOLS / 'ocr_boxes.ps1'}' -Path '{big_path}' | "
        f"Set-Content -LiteralPath '{tmp}' -Encoding UTF8"
    )
    r = subprocess.run(["powershell", "-NoProfile", "-Command", cmd],
                       capture_output=True, text=True, encoding="utf-8", errors="replace")
    if r.returncode != 0:
        raise RuntimeError("ocr failed: " + (r.stderr or r.stdout)[-1000:])
    words = json.loads(Path(tmp).read_text(encoding="utf-8-sig"))
    out = []
    for w in words:
        out.append({
            "text": w["text"],
            "x": round(w["x"] / 3.0, 1), "y": round(w["y"] / 3.0, 1),
            "w": round(w["w"] / 3.0, 1), "h": round(w["h"] / 3.0, 1),
        })
    return out


def ocr_text(words):
    return " ".join(w["text"] for w in words)


def click(hwnd, x, y):
    r = run_ps("window_input.ps1", "-Hwnd", hwnd, "-Action", "click", "-X", int(x), "-Y", int(y))
    if r.returncode != 0:
        raise RuntimeError("window_input click failed: " + (r.stderr or r.stdout)[-1000:])


def press_key(hwnd, vk):
    r = run_ps("window_input.ps1", "-Hwnd", hwnd, "-Action", "key", "-VK", int(vk))
    if r.returncode != 0:
        raise RuntimeError("window_input key failed: " + (r.stderr or r.stdout)[-1000:])


def _shot_ocr(hwnd, run_dir, name):
    shot = str(Path(run_dir) / name)
    info = capture(hwnd, shot)
    words = ocr_words(shot)
    return info, ocr_text(words)


def run_world_flow(hwnd, run_dir, obs):
    """Drive empty Select World -> Create New World -> RSHIFT ClickGUI screen.

    Snapshot must have no saves/ (the driver's copy filter removes saves).
    Coordinates are the known 854x480 layout observed on 2026-12-30.
    """
    wf = {"started": True, "in_world": False, "clickgui_open": False, "clickgui_closed": False}
    click(hwnd, 156, 240)  # SINGLE PLAYER
    time.sleep(1.0)
    info, text = _shot_ocr(hwnd, run_dir, "world-01-select-empty.png")
    wf["select_empty_screen"] = info
    wf["select_empty_ocr"] = text[:4000]
    wf["select_empty_confirmed"] = ("select" in text.lower() and "create" in text.lower())
    if not wf["select_empty_confirmed"]:
        return wf

    click(hwnd, 557, 395)  # Create New World
    time.sleep(1.0)
    info, text = _shot_ocr(hwnd, run_dir, "world-02-create-dialog.png")
    wf["create_dialog_screen"] = info
    wf["create_dialog_ocr"] = text[:4000]
    if "world name" not in text.lower() and "game mode" not in text.lower():
        return wf

    click(hwnd, 239, 443)  # Create New World
    t0 = time.time()
    last_text = ""
    while time.time() - t0 < 100:
        time.sleep(2.0)
        info, text = _shot_ocr(hwnd, run_dir, "world-03-loading-or-ingame.png")
        last_text = text
        up = text.upper()
        if "OUT OF MEMORY" in up:
            wf["error_screen"] = "out of memory after create click"
            return wf
        if ("BPS" in up or "XYZ" in up) and "BUILDING TERRAIN" not in up:
            wf["in_world"] = True
            wf["in_world_screen"] = info
            wf["in_world_ocr"] = text[:4000]
            break
    if not wf["in_world"]:
        wf["last_ocr"] = last_text[:2000]
        return wf

    press_key(hwnd, 161)  # RSHIFT -> ClickGUI search screen
    time.sleep(1.0)
    info, text = _shot_ocr(hwnd, run_dir, "world-04-rshift-open.png")
    wf["clickgui_open_screen"] = info
    wf["clickgui_open_ocr"] = text[:4000]
    wf["clickgui_open"] = "search zeroday" in text.lower()
    press_key(hwnd, 161)
    time.sleep(1.0)
    info, text = _shot_ocr(hwnd, run_dir, "world-05-rshift-close.png")
    wf["clickgui_closed_screen"] = info
    wf["clickgui_closed_ocr"] = text[:4000]
    wf["clickgui_closed"] = ("search zeroday" not in text.lower())
    press_key(hwnd, 39)  # RIGHT expands the first TabGUI category (Render)
    time.sleep(1.0)
    info, text = _shot_ocr(hwnd, run_dir, "world-06-tabgui-right.png")
    wf["tabgui_expanded_screen"] = info
    wf["tabgui_expanded_ocr"] = text[:4000]
    wf["tabgui_expanded"] = ("hotbar" in text.lower() and "arraylist" in text.lower())
    return wf


def wait_title(pid, timeout):
    t0 = time.time()
    while time.time() - t0 < timeout:
        for hwnd, title, visible in pid_windows(pid):
            if visible and title.strip() == TITLE:
                return hwnd, time.time() - t0
        time.sleep(0.25)
    raise TimeoutError(f"window title {TITLE!r} did not appear within {timeout}s")


def read_startup(stdout_path, timeout):
    t0 = time.time()
    while time.time() - t0 < timeout:
        try:
            raw = Path(stdout_path).read_bytes()
        except OSError:
            raw = b""
        m = re.search(rb"Startup took (\d+)ms", raw)
        if m:
            return int(m.group(1)), time.time() - t0, raw
        time.sleep(0.25)
    return None, time.time() - t0, b""


def main():
    parser = argparse.ArgumentParser(description=__doc__,
                                     formatter_class=argparse.RawDescriptionHelpFormatter)
    sub = parser.add_subparsers(dest="cmd", required=True)
    p = sub.add_parser("probe", help="launch snapshot, measure, recover to main menu and record")
    p.add_argument("--template", required=True)
    p.add_argument("--game-dir", required=True)
    p.add_argument("--copy-from", default=None, help="fresh snapshot source gameDir (copied first)")
    p.add_argument("--out", required=True)
    p.add_argument("--timeout", type=float, default=120.0)
    p.add_argument("--keep-alive", action="store_true")
    p.add_argument("--world-flow", action="store_true",
                   help="after recovery, create a new world and toggle RSHIFT (needs no saves/)")
    args = parser.parse_args()

    template = Path(args.template).read_text(encoding="utf-8-sig")
    if "eyJ" in template or "__TOKEN__" not in template:
        raise SystemExit("refusing template: it must be credential-free and contain __TOKEN__")
    if not Path(JAVAW).exists():
        raise SystemExit("missing javaw.exe: " + JAVAW)
    game_dir = Path(args.game_dir).resolve()
    if args.copy_from:
        if game_dir.exists():
            raise SystemExit("--game-dir already exists; use a fresh directory with --copy-from")
        ignore = shutil.ignore_patterns("saves", "Alts.txt", "Friends.txt", "usercache.json",
                                         "hs_err_pid*.log")
        shutil.copytree(Path(args.copy_from).resolve(), game_dir, ignore=ignore)
    if not game_dir.exists():
        raise SystemExit("game-dir does not exist: " + str(game_dir))

    run_dir = Path(args.out).resolve().parent
    run_dir.mkdir(parents=True, exist_ok=True)
    stdout_path = run_dir / "driver-stdout.log"
    stderr_path = run_dir / "driver-stderr.log"
    args_line = (template.replace("__GAMEDIR__", str(game_dir))
                 .replace("__USER__", "TestRunner")
                 .replace("__UUID__", "00000000000000000000000000000000")
                 .replace("__TOKEN__", "0")
                 .replace("--userType msa", "--userType legacy")
                 .replace("-Xmx12288m", "-Xmx8192m"))
    started_local = time.strftime("%Y-%m-%dT%H:%M:%S%z")
    with open(stdout_path, "wb") as out, open(stderr_path, "wb") as err:
        proc = subprocess.Popen(f'"{JAVAW}" {args_line}', cwd=str(game_dir),
                                stdout=out, stderr=err, stdin=subprocess.DEVNULL)
    obs = {
        "driver": "openzeroday/reference_driver.py v1",
        "probe": "startup_and_recovery",
        "mode": "user-authorized host snapshot (NOT isolated VM)",
        "started_local": started_local,
        "pid": proc.pid,
        "template_xmx": "8192m",
    }
    exit_code = 2
    try:
        hwnd, title_seconds = wait_title(proc.pid, args.timeout)
        obs["window_title"] = TITLE
        obs["hwnd"] = hwnd
        obs["title_appeared_seconds"] = round(title_seconds, 2)
        geom = window_geometry(hwnd)
        obs.update(geom)

        startup_ms, waited, _raw = read_startup(stdout_path, 60.0)
        obs["startup_log_ms"] = startup_ms
        obs["stdout_startup_seen_after_seconds"] = round(waited, 2)
        time.sleep(2.0)
        shot = str(run_dir / "driver-01-after-startup.png")
        obs["startup_screen"] = capture(hwnd, shot)
        words = ocr_words(shot)
        text = ocr_text(words)
        obs["startup_screen_ocr"] = text[:4000]
        memory_error = "out of memory" in text.lower()
        obs["startup_screen_contains_memory_error"] = memory_error

        if memory_error:
            backs = [w for w in words if w["text"].strip().lower() == "back"]
            if not backs:
                raise RuntimeError("memory screen shown but OCR found no Back button")
            btn = max(backs, key=lambda w: w["y"])
            # screenshot coordinates -> client coordinates
            sx = btn["x"] + btn["w"] / 2.0 - geom["frame_x"]
            sy = btn["y"] + btn["h"] / 2.0 - geom["frame_y"]
            obs["recovery_button_screenshot_xy"] = [round(btn["x"], 1), round(btn["y"], 1)]
            obs["recovery_click_client_xy"] = [round(sx, 1), round(sy, 1)]
            click(hwnd, sx, sy)
            obs["recovery_clicked"] = True
            time.sleep(2.0)
            shot2 = str(run_dir / "driver-02-after-recovery.png")
            obs["menu_screen"] = capture(hwnd, shot2)
            words2 = ocr_words(shot2)
            text2 = ocr_text(words2)
            obs["menu_ocr"] = text2[:4000]
        else:
            obs["recovery_clicked"] = False
            obs["menu_screen"] = obs["startup_screen"]
            obs["menu_ocr"] = obs["startup_screen_ocr"]

        up = obs["menu_ocr"].upper()
        # OCR is noisy (Windows OCR read "SINGLE PLAYER" as "SIN( PLA" or
        # "ULTI VLAYER").  The menu state after Back to title screen always
        # exposes PLAYER plus at least one of these menu tokens in our runs.
        reached = ("PLAYER" in up and
                   any(tok in up for tok in ("SINGLE", "MULTI", "ULTI", "SETTINGS", "OINTENT")))
        obs["main_menu_reached"] = bool(reached)
        obs["result"] = "OBSERVED" if reached else "UNEXPECTED"
        exit_code = 0 if reached else 2
        if reached and args.world_flow:
            wf = run_world_flow(hwnd, run_dir, obs)
            obs["world_flow"] = wf
            if not (wf.get("in_world") and wf.get("clickgui_open") and wf.get("clickgui_closed")):
                obs["result"] = "PARTIAL"
                exit_code = 2
    except Exception as exc:  # report, do not hide failures
        obs["error"] = f"{type(exc).__name__}: {exc}"
        obs["result"] = "BLOCKED"
        exit_code = 2
    finally:
        if not args.keep_alive:
            try:
                proc.terminate()
            except Exception:
                pass
            try:
                proc.wait(timeout=10)
            except Exception:
                try:
                    proc.kill()
                except Exception:
                    pass
        obs["stdout_path"] = str(stdout_path)
        obs["stderr_path"] = str(stderr_path)
        out_path = Path(args.out)
        out_path.parent.mkdir(parents=True, exist_ok=True)
        out_path.write_text(json.dumps(obs, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
        print(json.dumps({k: obs.get(k) for k in
                          ("result", "window_title", "title_appeared_seconds",
                           "startup_log_ms", "startup_screen_contains_memory_error",
                           "recovery_clicked", "main_menu_reached", "error")},
                         ensure_ascii=False))
    return exit_code


if __name__ == "__main__":
    sys.exit(main())
