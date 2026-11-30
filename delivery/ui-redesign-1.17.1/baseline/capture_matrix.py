"""Capture the isolated preview's full Android frames and verify the actual resource configuration."""
import argparse
import json
import math
import re
import shutil
import subprocess
import time
from pathlib import Path

from PIL import Image


SIZES = [(360, 640), (393, 851), (673, 841), (800, 1280), (1280, 800)]
SCREENS = {
    "library": "资料库", "library-tools": "资料库工具", "new-note": "新建笔记",
    "pdf-read": "PDF 阅读", "pdf-annotate": "PDF 批注", "pdf-pages": "PDF 页面导航",
    "pdf-menu": "PDF 更多操作", "note-edit": "分页笔记", "note-pages": "笔记页面导航",
    "pen-box": "笔盒", "infinite-draft": "无限草稿", "appearance": "外观",
    "global-search": "全库搜索", "export-center": "导出中心", "ocr": "OCR",
    "pdf-to-epub": "PDF 转 EPUB",
}
TARGET = "cn.qingyue.pdf.preview"
CAPTURE = "cn.qingyue.review.capture/cn.qingyue.review.capture.BaselineCapture"


def start():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--adb", type=Path, required=True)
    parser.add_argument("--serial", required=True)
    parser.add_argument("--output", type=Path, required=True)
    parser.add_argument("--work", type=Path, required=True)
    parser.add_argument("--delay", default=650, type=int)
    parser.add_argument("--resume", action="store_true", help="Continue a stopped capture of the same preview APK and Android instance.")
    parser.add_argument("--reuse-first", action="store_true", help="Read a completed 360dp light capture at normal font size on this device.")
    args = parser.parse_args()
    adb = [str(args.adb), "-s", args.serial]

    def command(*parts, timeout=60):
        result = subprocess.run(adb + list(parts), stdout=subprocess.PIPE, stderr=subprocess.STDOUT, timeout=timeout)
        message = result.stdout.decode("utf-8", "replace").strip()
        if result.returncode:
            raise RuntimeError(f"{parts} returned {result.returncode}: {message}")
        return message

    def config():
        return command("shell", "cmd", "activity", "get-config").splitlines()[0]

    def resize(width, height):
        ratio = 1.5
        pxw, pxh = math.ceil(width * ratio), math.ceil((height + 24) * ratio)
        for attempt in range(6):
            command("shell", "wm", "size", f"{pxw}x{pxh}")
            time.sleep(0.6)
            state = config()
            result = re.search(r"-w(\d+)dp-h(\d+)dp", state)
            if result is None:
                raise RuntimeError(state)
            w, h = map(int, result.groups())
            if (w, h) == (width, height):
                return
            if (w < h) != (width < height):
                raise RuntimeError(f"Orientation mismatch: {state}")
            pxw += round((width - w) * ratio)
            pxh += round((height - h) * ratio)
        raise RuntimeError(f"Requested {width}x{height} dp, device reports {state}")

    before = args.output / "before"
    before.mkdir(parents=True, exist_ok=True)
    args.work.mkdir(parents=True, exist_ok=True)
    command("shell", "wm", "user-rotation", "lock", "0")
    command("shell", "wm", "fixed-to-user-rotation", "enabled")
    command("shell", "wm", "density", "240")
    rows = []
    index = args.output / "frames.json"
    previous = {row["file"]: row for row in json.loads(index.read_text(encoding="utf-8"))} if args.resume and index.exists() else {}
    for width, height in SIZES:
        size_set = False
        for theme in ("light", "dark"):
            for font in (100, 200):
                group = f"{width}x{height}-{theme}-{font}"
                print(f"{time.strftime('%H:%M:%S')}  {group}", flush=True)
                filenames = [f"before/{screen}-{group}.png" for screen in SCREENS]
                if all(name in previous and (args.output / name).is_file() for name in filenames):
                    rows.extend(previous[name] for name in filenames)
                    continue
                if not size_set:
                    resize(width, height)
                    size_set = True
                command("shell", "cmd", "uimode", "night", "yes" if theme == "dark" else "no")
                command("shell", "settings", "put", "system", "font_scale", str(font / 100))
                time.sleep(0.45)
                if not (args.reuse_first and group == "360x640-light-100"):
                    log = command("shell", "am", "instrument", "-w", "-r", "-e", "group", "g" + group,
                                  "-e", "delay", str(args.delay), CAPTURE, timeout=180)
                    (args.work / (group + ".log")).write_text(log, encoding="utf-8")
                    if f"capture=PASS {len(SCREENS)}" not in log or "INSTRUMENTATION_CODE: -1" not in log:
                        raise RuntimeError(log)
                directory = args.work / ("g" + group)
                command("pull", f"/sdcard/Android/data/{TARGET}/files/ui-baseline/g{group}/.", str(directory))
                frames = json.loads((directory / "frames.json").read_text(encoding="utf-8"))
                if [f["screen"] for f in frames] != list(SCREENS):
                    raise ValueError(f"Incomplete screenshot set for {group}")
                for frame, name in zip(frames, filenames):
                    actual = (frame["widthDp"], frame["heightDp"], frame["night"], frame["fontScale"], frame["densityDpi"])
                    expected = (width, height, theme == "dark", font / 100, 240)
                    if actual != expected:
                        raise ValueError(f"{group}/{frame['screen']}: requested {expected}, observed {actual}")
                    png = directory / (frame["screen"] + ".png")
                    with Image.open(png) as image:
                        image.load()
                        if image.size != (frame["widthPx"], frame["heightPx"]) or image.convert("L").getextrema()[1] - image.convert("L").getextrema()[0] < 24:
                            raise ValueError(f"Incomplete or blank frame: {png}")
                    shutil.copyfile(png, args.output / name)
                    rows.append({**frame, "title": SCREENS[frame["screen"]], "file": name})
                merged = {**previous, **{row["file"]: row for row in rows}}
                index.write_text(json.dumps(list(merged.values()), ensure_ascii=False, indent=2), encoding="utf-8")
                print(f"  {len(frames)} frames verified; {len(rows)} total", flush=True)
    gallery = Path(__file__).with_name("gallery.html").read_text(encoding="utf-8")
    encoded = json.dumps(rows, ensure_ascii=False).replace("</", "<\\/")
    (args.output / "截图索引.html").write_text(gallery.replace("__FRAME_DATA__", encoded), encoding="utf-8")
    print(f"Verified {len(rows)} frames in {len(SIZES) * 4} configurations.", flush=True)


if __name__ == "__main__":
    start()
