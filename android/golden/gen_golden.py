# -*- coding: utf-8 -*-
"""从桌面版 video_batch_tool.py 的纯逻辑函数生成黄金测试数据(golden.json)。
Kotlin 端 CoreGoldenTest 读取同一份 JSON 逐项比对，确保移植结果与桌面版逐字一致。"""
import sys
import os
import json
from datetime import datetime

ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
sys.path.insert(0, ROOT)
import video_batch_tool as v


class FakeVar:
    def __init__(self, value):
        self._v = value

    def get(self):
        return self._v

    def set(self, val):
        self._v = val


app = v.VideoBatchToolApp.__new__(v.VideoBatchToolApp)
app.log = lambda *a, **k: None
app.schedule_preview_refresh = lambda *a, **k: None
app._update_auto_weekday_text = lambda *a, **k: None


def setup(**kw):
    defaults = dict(
        enable_timestamp_var=FakeVar(True),
        enable_outline_var=FakeVar(True),
        time_format_var=FakeVar(v.TIMESTAMP_FORMATS[0][0]),
        start_time_var=FakeVar("2026-12-16 14:05:09"),
        x_offset_var=FakeVar("50"),
        y_offset_var=FakeVar("56"),
        char_rule_var=FakeVar(""),
        add_text_var=FakeVar(""),
        add_text_pos_var=FakeVar("日期和时间之间"),
        font_size_var=FakeVar("49"),
        position_var=FakeVar("左上"),
        font_color_var=FakeVar("#ffffff"),
        outline_w_var=FakeVar("2"),
        outline_color_var=FakeVar("自动"),
        enable_compress_var=FakeVar(True),
        target_mb_var=FakeVar("15"),
        preset_var=FakeVar("极速模式 (ultrafast - 强烈推荐)"),
    )
    defaults.update(kw)
    for k, val in defaults.items():
        setattr(app, k, val)
    app._prepared_font_path = "/data/user/0/com.dongjianxue.tsbatch/files/fonts/font.ttf"


FONT = "\\:/data/user/0/com.dongjianxue.tsbatch/files/fonts/font.ttf"
# 注: 上面仅用于 CharChain 直接调用时的转义示例, 下面统一用同一个转义串
FONT_ESC = "/data/user/0/com.dongjianxue.tsbatch/files/fonts/font.ttf".replace(":", "\\:")

data = {}

# ---------------- 1) char_slots ----------------
slot_cases = [
    ("%Y-%m-%d %H:%M:%S", "2026-12-16 14:05:09", "", "日期和时间之间"),
    ("%Y-%m-%d %H:%M:%S", "2026-12-16 14:05:09", "星期三", "日期和时间之间"),
    ("%Y-%m-%d %H:%M:%S", "2026-12-16 14:05:09", "星期三", "时间戳开头"),
    ("%Y-%m-%d %H:%M:%S", "2026-12-16 14:05:09", "记录", "时间戳末尾"),
    ("%Y年%m月%d日 %H:%M:%S", "2026年12月16日 00:00:05", "星期三", "日期和时间之间"),
    ("%Y-%m-%d %H:%M", "2026-01-01 23:59", "", "日期和时间之间"),
    ("%H:%M", "14:05", "", "日期和时间之间"),
    ("%Y/%m/%d %H:%M:%S", "2026/02/28 08:07:06", "星期日", "时间戳开头"),
    ("%d-%m-%Y %H:%M:%S", "16-12-2026 14:05:09", "ABC", "时间戳开头"),
    ("%Y年%m月%d日 %H:%M:%S", "2026年12月16日 14:05:09", "星期", "时间戳末尾"),
]
slots_out = []
for fmt, st, add_text, pos in slot_cases:
    setup()
    entry = None
    for e in v.TIMESTAMP_FORMATS:
        if e[2] == fmt:
            entry = e
            break
    assert entry is not None, fmt
    app.time_format_var.set(entry[0])
    app.add_text_pos_var.set(pos)
    dt = datetime.strptime(st, fmt)
    slots = app._char_slots(dt, add_text)
    slots_out.append({
        "time_format": entry[0],
        "start": dt.strftime(entry[2]),
        "add_text": add_text,
        "add_text_pos": pos,
        "expected": [
            {"idx": s["idx"], "kind": s["kind"], "char": s["char"],
             "expr": s["expr"], "group": s["group"]}
            for s in slots
        ],
    })
data["slots"] = slots_out

# ---------------- 2) char rules ----------------
rule_raws = [
    "",
    "1,7,9-11=#000000",
    "1-4=#ffffff",
    "6-7=#ffffff;12-14=#ffffff",
    "1,3=红色",
    "2=#ff0000@60",
    "5-6=jjj",
    "reset",
    "1-2=#ffffff;reset;3=#000000",
    "9-7=白@ 32",
    "1=#abc",
    "1=#ABCDEF",
    " 1 , 2 - 4 = #00ff00 @ 48 ",
]
rules_out = []
for raw in rule_raws:
    r = app._parse_char_rules_str(raw)
    rules_out.append({
        "raw": raw,
        "expected": {str(k): {"color": val.get("color"), "size": val.get("size")}
                     for k, val in r.items()},
    })
data["rules"] = rules_out


def slots_for(fmt_display, start, add_text, pos="日期和时间之间"):
    entry = app._format_entry(fmt_display)
    dt = datetime.strptime(start, entry[2])
    app.time_format_var.set(fmt_display)
    app.add_text_pos_var.set(pos)
    return app._char_slots(dt, add_text)


# ---------------- 3) char chain ----------------
chain_cases = [
    # (fmt_display, start, add_text, add_pos, rules_raw, base_size, base_color, pos, x_off, y_off, outline)
    ("YYYY-MM-DD HH:MM:SS", "2026-12-16 14:05:09", "星期三", "日期和时间之间", "", 49, "#ffffff", "左上", 50, 56, None),
    ("YYYY-MM-DD HH:MM:SS", "2026-12-16 14:05:09", "星期三", "日期和时间之间", "", 49, "#ffffff", "左上", 50, 56, (2, "black")),
    ("YYYY年MM月DD日 HH:MM:SS", "2026年12月16日 14:05:09", "", "日期和时间之间", "1-4=#ffffff;9-10=#000000@60", 49, "yellow", "右下", 12, 34, (3, "white")),
    ("YYYY/MM/DD HH:MM:SS", "2026/01/02 03:04:05", "", "日期和时间之间", "", 60, "#00ff00", "正中", -10, 0, None),
    ("DD-MM-YYYY HH:MM:SS", "16-12-2026 14:05:09", "", "日期和时间之间", "4-6=红色@32", 40, "#ffffff", "中上", 0, 0, (1, "red")),
    ("YYYY-MM-DD HH:MM", "2026-01-01 23:59", "", "日期和时间之间", "", 49, "#ffffff", "左下", 5, 5, None),
    ("HH:MM", "14:05", "", "日期和时间之间", "", 49, "#ffffff", "右上", 5, 5, None),
    ("YYYY-MM-DD HH:MM:SS", "2026-12-16 14:05:09", "OK", "时间戳末尾", "", 49, "#ffffff", "中下", 0, 0, None),
    ("YYYY-MM-DD HH:MM:SS", "2026-12-16 14:05:09", "", "日期和时间之间", "5=#123456@100", 30, "#ffffff", "左上", 0, 0, None),
]
chain_out = []
for (fmt_disp, start, add_text, add_pos, rules_raw, base_size, base_color, pos, x_off, y_off, outline) in chain_cases:
    setup()
    slots = slots_for(fmt_disp, start, add_text, add_pos)
    rules = app._parse_char_rules_str(rules_raw)
    chain = app._build_char_chain(slots, rules, FONT_ESC, base_size, base_color, pos, x_off, y_off, outline=outline)
    chain_out.append({
        "time_format": fmt_disp, "start": start, "add_text": add_text, "add_text_pos": add_pos,
        "rules_raw": rules_raw, "base_size": base_size, "base_color": base_color,
        "position": pos, "x_off": x_off, "y_off": y_off,
        "outline": list(outline) if outline else None,
        "expected": chain,
    })
data["char_chain"] = chain_out

# ---------------- 4) invert filtergraph ----------------
invert_cases = [
    dict(fmt="YYYY-MM-DD HH:MM:SS", start="2026-12-16 14:05:09", add_text="星期三", add_pos="日期和时间之间",
         rules_raw="", prefix=[], fontsize=49, position="左上", x_off=50, y_off=56,
         vid_w=1920, vid_h=1080, outline_w=2, preview_w=446, static=False),
    dict(fmt="YYYY年MM月DD日 HH:MM:SS", start="2026年12月16日 14:05:09", add_text="",
         add_pos="日期和时间之间", rules_raw="1-4=#ffffff;6-7=#ffffff@60",
         prefix=["crop=iw-20:ih-10:10:10", "scale=1920:1080"], fontsize=65, position="右下",
         x_off=120, y_off=112, vid_w=1920, vid_h=1080, outline_w=3, preview_w=None, static=False),
    dict(fmt="YYYY/MM/DD HH:MM:SS", start="2026/12/01 09:00:00", add_text="星期三", add_pos="时间戳开头",
         rules_raw="", prefix=["scale=1920:1080"], fontsize=49, position="正中", x_off=0, y_off=0,
         vid_w=1920, vid_h=1080, outline_w=0, preview_w=500, static=True),
    dict(fmt="YYYY-MM-DD HH:MM", start="2026-01-01 23:59", add_text="", add_pos="日期和时间之间",
         rules_raw="", prefix=[], fontsize=49, position="中下", x_off=10, y_off=20,
         vid_w=1080, vid_h=1920, outline_w=1, preview_w=None, static=True),
    dict(fmt="HH:MM", start="14:05", add_text="", add_pos="日期和时间之间",
         rules_raw="", prefix=[], fontsize=30, position="右上", x_off=0, y_off=0,
         vid_w=640, vid_h=480, outline_w=2, preview_w=320, static=False),
]
invert_out = []
for c in invert_cases:
    setup()
    slots = slots_for(c["fmt"], c["start"], c["add_text"], c["add_pos"])
    rules = app._parse_char_rules_str(c["rules_raw"])
    graph = app.build_invert_filtergraph(c["prefix"], {
        "slots": slots, "rules": rules, "fontsize": c["fontsize"],
        "position": c["position"], "x_off": c["x_off"], "y_off": c["y_off"],
        "font_file_escaped": FONT_ESC, "vid_w": c["vid_w"], "vid_h": c["vid_h"],
        "outline_w": c["outline_w"],
    }, preview_w=c["preview_w"], static=c["static"])
    entry = dict(c)
    entry["expected"] = graph
    invert_out.append(entry)
data["invert"] = invert_out

# ---------------- 5) build_drawtext_filter ----------------
drawtext_cases = []


def add_drawtext_case(name, vars_kw=None, call_kw=None, prepared=True):
    setup(**(vars_kw or {}))
    app._prepared_font_path = "/data/user/0/com.dongjianxue.tsbatch/files/fonts/font.ttf" if prepared else None
    res = app.build_drawtext_filter(**(call_kw or {}))
    drawtext_cases.append({
        "name": name,
        "vars": {k: (val.get()) for k, val in app.__dict__.items()
                 if isinstance(val, FakeVar) and k in (
                     "enable_timestamp_var", "enable_outline_var", "time_format_var",
                     "start_time_var", "x_offset_var", "y_offset_var", "char_rule_var",
                     "add_text_var", "add_text_pos_var", "font_size_var", "position_var",
                     "font_color_var", "outline_w_var", "outline_color_var")},
        "call": call_kw or {},
        "prepared": prepared,
        "expected": res,
    })


add_drawtext_case("default")
add_drawtext_case("timestamp disabled", vars_kw={"enable_timestamp_var": FakeVar(False)})
add_drawtext_case("right bottom red", vars_kw={
    "position_var": FakeVar("右下"), "font_size_var": FakeVar("60"),
    "x_offset_var": FakeVar("-30"), "y_offset_var": FakeVar("20"),
    "font_color_var": FakeVar("红"), "outline_w_var": FakeVar("3"),
    "outline_color_var": FakeVar("白"), "add_text_var": FakeVar("星期三"),
    "time_format_var": FakeVar("YYYY年MM月DD日 HH:MM:SS"),
    "start_time_var": FakeVar("2026年12月16日 14:05:09"),
})
add_drawtext_case("scaled crop + jk override", vars_kw={
    "enable_outline_var": FakeVar(True), "outline_w_var": FakeVar("2"),
    "outline_color_var": FakeVar("自动"), "position_var": FakeVar("正中"),
    "font_color_var": FakeVar("#ffffff"), "font_size_var": FakeVar("49"),
    "add_text_var": FakeVar(""),
}, call_kw={
    "time_format": "YYYY年MM月DD日 HH:MM:SS", "start_time": "2026年12月16日 14:05:09",
    "x_offset": "0", "char_rules": "1-4=#ffffff", "size_scale": 1.333333,
    "x_scale": 1.333333, "y_scale": 1.0,
})
add_drawtext_case("custom rule override", call_kw={
    "char_rules": "1-4=#ffffff;5=#000000@60", "x_offset": "12",
})
add_drawtext_case("outline disabled", vars_kw={
    "enable_outline_var": FakeVar(False), "outline_w_var": FakeVar("5"),
})
add_drawtext_case("auto outline dark text", vars_kw={
    "font_color_var": FakeVar("#000000"), "outline_color_var": FakeVar("自动"),
})
add_drawtext_case("outline named color", vars_kw={
    "font_color_var": FakeVar("#ffffff"), "outline_color_var": FakeVar("红色"),
})
add_drawtext_case("no prepared font", prepared=False)
add_drawtext_case("font size too small fallback", vars_kw={"font_size_var": FakeVar("5")})
add_drawtext_case("bad x offset", vars_kw={"x_offset_var": FakeVar("abc")})
data["drawtext"] = drawtext_cases

# ---------------- 6) misc pure helpers ----------------
misc = {}

misc["normalize_color"] = [
    {"raw": raw, "expected": app._normalize_color(raw)}
    for raw in ["#fff", "#FFF", "#112233", "#11223344", "#12345", "红", "红色", "black",
                "RED", "not a color", "", None, " 白 ", "#gggggg"]
]

misc["contrast_outline"] = [
    {"color": c, "expected": app._contrast_outline(c)}
    for c in ["#ffffff", "#000000", "#808080", "#ffcc00", "#00ff00", "yellow", "white",
              "红", "白色", "灰色", "black", "no_color", ""]
]

setup()
resolve_cases = []
for outline_raw, text_color in [("自动", "#ffffff"), ("自动", "#000000"), ("红色", "#ffffff"),
                                 ("", "#ffffff"), ("blue", "#ffffff"), ("胡说", "#000000"),
                                 ("#00ff00", "#000000"), ("AUTO", "#ffffff"), ("auto", "#ffffff")]:
    app.outline_color_var.set(outline_raw)
    resolve_cases.append({"raw": outline_raw, "text_color": text_color,
                          "expected": app._resolve_outline_color(text_color)})
misc["resolve_outline_color"] = resolve_cases

ow_cases = []
for enable, wstr, scale in [(True, "2", 1.0), (True, "2", 1.3333), (True, "0", 2.0),
                            (True, "-3", 1.0), (True, "25", 1.0), (True, "abc", 1.0),
                            (False, "5", 1.0), (True, "20", 0.5), (True, "1", 2.0)]:
    setup(enable_outline_var=FakeVar(enable), outline_w_var=FakeVar(wstr))
    ow_cases.append({"enable": enable, "w": wstr, "scale": scale,
                     "expected": app._outline_width(scale)})
misc["outline_width"] = ow_cases

misc["crop_scale_filters"] = [
    {"enable": e, "crop": list(c), "expected": app._crop_scale_filters(e, c)}
    for e in (True, False)
    for c in [(0, 0, 0, 0), (10, 20, 30, 40), (0, 20, 0, 40), (10, 0, 30, 0), (1, 1, 1, 1)]
]

sf_cases = []
for src_w, src_h, enable, crop in [(1920, 1080, True, [0, 0, 0, 0]), (2560, 1440, True, [0, 0, 0, 0]),
                                   (1920, 1080, True, [10, 20, 30, 40]), (1080, 1920, True, [0, 0, 120, 0]),
                                   (3840, 2160, False, [100, 100, 100, 100]), (1920, 1080, True, [0, 0, 0, 9999])]:
    app._src_video_size = lambda exe, path, _w=src_w, _h=src_h: (_w, _h)
    kx, ky = app._scale_factors("ffmpeg", "x", enable, crop)
    sf_cases.append({"src_w": src_w, "src_h": src_h, "enable": enable, "crop": crop,
                     "expected": [kx, ky]})
misc["scale_factors"] = sf_cases

misc["scaled_fontsize"] = [
    {"font_size": fs, "k": k, "expected": app._scaled_fontsize(fs, k)}
    for fs, k in [("49", 1.0), ("49", 1.333333), ("49", 0.5), ("5", 2.0), ("abc", 1.0),
                  ("60", 1.077922), ("300", 1.0), ("10", 1.0)]
]

sr_cases = []
for raw, k in [("1-4=#ffffff", 1.333), ("5=#000000@32;6=#123456", 2.0), ("", 1.5), ("3=红色@60", 1.0)]:
    rules = app._parse_char_rules_str(raw)
    scaled = app._scale_rules(rules, k)
    sr_cases.append({"raw": raw, "k": k,
                     "expected": {str(i): {"color": r.get("color"), "size": r.get("size")}
                                  for i, r in scaled.items()}})
misc["scale_rules"] = sr_cases

misc["image_output_ext"] = [
    {"path": p, "expected": v.image_output_ext(p)}
    for p in ["a.jpg", "a.JPEG", "a.png", "a.webp", "a.BMP", "a.tiff", "a.tif", "a.mp4", "无扩展名"]
]
misc["is_image_file"] = [
    {"path": p, "expected": v.is_image_file(p)}
    for p in ["a.jpg", "a.JPEG", "a.png", "a.webp", "a.TIF", "a.tiff", "a.mp4", "a.mkv", "a.gif", "a"]
]

jk_cases = []
for fn in ["JK16_test.mp4", "my_jk5_pic.jpg", "normal.mp4", "jk16.JPG", "JK5", "ajk16b.png", ""]:
    rule, ov = app._detect_jk_rule(fn)
    jk_cases.append({"filename": fn, "rule": rule, "overrides": ov})
misc["detect_jk_rule"] = jk_cases

enc_cases = []
for preset in ["极速模式 (ultrafast - 强烈推荐)", "快速模式 (fast - 速度与体积兼顾)",
               "标准模式 (medium - 高压缩率)"]:
    setup(preset_var=FakeVar(preset))
    for codec in ["h264", "hevc", "h265", "vp9", "av1"]:
        enc_cases.append({"preset": preset, "codec": codec,
                          "expected": app.get_encoder_params(codec, "ffmpeg")})
misc["get_encoder_params"] = enc_cases

misc["image_encode_args"] = [
    {"ext": e, "expected": app._image_encode_args(e)}
    for e in [".jpg", ".jpeg", ".JPG", ".webp", ".png", ".bmp", ".tif", ".tiff", ""]
]

misc["fmt_hms"] = [
    {"seconds": s, "expected": app._fmt_hms(s)}
    for s in [0, 59.4, 59.6, 3600, 3661.4, 86399, -5]
]

reformat_cases = []
for old_fmt_disp, cur, new_fmt_disp in [
    ("YYYY-MM-DD HH:MM:SS", "2026-12-16 14:05:09", "YYYY年MM月DD日 HH:MM:SS"),
    ("YYYY-MM-DD HH:MM:SS", "2026-12-16 14:05:09", "YYYY/MM/DD HH:MM:SS"),
    ("YYYY年MM月DD日 HH:MM:SS", "2026年01月02日 03:04:05", "DD-MM-YYYY HH:MM:SS"),
    ("YYYY-MM-DD HH:MM:SS", "2026-12-16 14:05:09", "HH:MM"),
    ("YYYY-MM-DD HH:MM", "2026-12-16 14:05", "YYYY-MM-DD HH:MM:SS"),
    ("YYYY-MM-DD HH:MM:SS", "bad input", "YYYY/MM/DD HH:MM:SS"),
]:
    setup(time_format_var=FakeVar(new_fmt_disp), start_time_var=FakeVar(cur))
    old_before = app.start_time_var.get()
    app.on_time_format_changed()
    reformat_cases.append({"old_format": old_fmt_disp, "cur": cur, "new_format": new_fmt_disp,
                           "expected": app.start_time_var.get()})
misc["reformat_start_time"] = reformat_cases

# auto weekday
wd_cases = []
for fmt_disp, cur in [("YYYY-MM-DD HH:MM:SS", "2026-12-16 14:05:09"),
                      ("YYYY-MM-DD HH:MM:SS", "2026-12-20 00:00:00"),
                      ("YYYY年MM月DD日 HH:MM:SS", "2026年01月01日 08:00:00"),
                      ("YYYY-MM-DD HH:MM:SS", "invalid")]:
    setup(time_format_var=FakeVar(fmt_disp), start_time_var=FakeVar(cur))
    try:
        entry = app._format_entry(fmt_disp)
        dt = datetime.strptime(cur, entry[2])
    except Exception:
        dt = datetime.now()
    wd_cases.append({"fmt": fmt_disp, "cur": cur, "has_weekday": True,
                     "weekday": v.WEEKDAY_CN[dt.weekday()]})
misc["weekday"] = wd_cases

data["misc"] = misc

out_path = os.path.join(ROOT, "android", "app", "src", "test", "resources", "golden.json")
with open(out_path, "w", encoding="utf-8") as fh:
    json.dump(data, fh, ensure_ascii=False, indent=1)
print("wrote", out_path)
print("counts:", {k: (len(v) if isinstance(v, list) else {kk: len(vv) for kk, vv in v.items()})
                  for k, v in data.items()})