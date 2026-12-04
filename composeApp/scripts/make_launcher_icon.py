#!/usr/bin/env python3
"""生成 Android 桌面图标的旧版 PNG（API 24/25 用；26+ 走 res/drawable 里的自适应图标矢量）。

和矢量图标（drawable/ic_launcher_*.xml）是同一套几何，改图标时两边一起改：
108×108 的画布，可见区域是中间 72×72；图形是一个渐变圆环 = 字母 O（ONE）。
只用标准库（本机 python3 没有 PIL）。用法：python3 composeApp/scripts/make_launcher_icon.py
带一个目录参数时只出预览图，不覆盖 res 里的 PNG。
"""
import math
import os
import struct
import sys
import zlib

VIEW = 72          # 可见区域边长（取 108 画布的正中间）
OFFSET = 18        # 可见区域在画布里的偏移
CX = CY = 54       # 圆心
R_RING, W_RING = 27, 6.5
# 底色：左上 → 右下
BG_A, BG_B = (0x14, 0x30, 0x2C), (0x0A, 0x0E, 0x12)
# 圆环：从 (30,28) 到 (80,82) 的渐变
RING_FROM, RING_TO = (30.0, 28.0), (80.0, 82.0)
RING_STOPS = [(0.0, (0x7C, 0xF0, 0xDC)), (0.55, (0x3F, 0xD3, 0xC0)), (1.0, (0x5B, 0x8D, 0xEF))]

SIZES = {"mdpi": 48, "hdpi": 72, "xhdpi": 96, "xxhdpi": 144, "xxxhdpi": 192}


def mix(a, b, t):
    return tuple(x + (y - x) * t for x, y in zip(a, b))


def gradient(stops, t):
    t = min(max(t, 0.0), 1.0)
    for (t0, c0), (t1, c1) in zip(stops, stops[1:]):
        if t <= t1:
            return mix(c0, c1, (t - t0) / (t1 - t0))
    return stops[-1][1]


def design_color(u, v):
    """画布坐标 (u, v) 处的底色和圆环色"""
    color = mix(BG_A, BG_B, (u + v) / 216.0)
    ax, ay = RING_FROM
    bx, by = RING_TO
    k = ((u - ax) * (bx - ax) + (v - ay) * (by - ay)) / ((bx - ax) ** 2 + (by - ay) ** 2)
    return color, gradient(RING_STOPS, k)


def coverage(signed_distance, unit):
    """有符号距离 → 0~1 的覆盖度，边缘过渡一个输出像素"""
    return min(max(0.5 - signed_distance * unit, 0.0), 1.0)


def render(size, shape):
    """shape: 'square'（圆角方块）或 'round'（圆形）。返回 PNG 的行字节。"""
    unit = size / VIEW
    radius = size * 0.2
    half = size / 2.0
    rows = []
    for y in range(size):
        row = bytearray([0])            # PNG 行过滤类型：None
        for x in range(size):
            # 输出像素中心 → 画布坐标
            cx, cy = x + 0.5, y + 0.5
            u, v = OFFSET + cx / unit, OFFSET + cy / unit
            if shape == "round":
                tile_sd = math.hypot(cx - half, cy - half) - half
            else:
                qx = abs(cx - half) - (half - radius)
                qy = abs(cy - half) - (half - radius)
                tile_sd = math.hypot(max(qx, 0.0), max(qy, 0.0)) + min(max(qx, qy), 0.0) - radius
            bg, ring = design_color(u, v)
            ring_cov = coverage(abs(math.hypot(u - CX, v - CY) - R_RING) - W_RING / 2, unit)
            color = mix(bg, ring, ring_cov)
            alpha = coverage(tile_sd, 1.0)
            # PNG 存非预乘的 RGB；全透明的像素也写上颜色，缩放时边缘不发黑
            row += bytes(int(round(c)) for c in color)
            row += bytes([int(round(alpha * 255))])
        rows.append(bytes(row))
    return rows


def png(rows):
    def chunk(kind, data):
        return struct.pack(">I", len(data)) + kind + data + struct.pack(">I", zlib.crc32(kind + data) & 0xFFFFFFFF)
    size = len(rows)
    header = struct.pack(">IIBBBBB", size, size, 8, 6, 0, 0, 0)
    return b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", header) + chunk(b"IDAT", zlib.compress(b"".join(rows), 9)) + chunk(b"IEND", b"")


def main():
    res = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "src", "androidMain", "res")
    preview_dir = sys.argv[1] if len(sys.argv) > 1 else None
    if preview_dir:
        os.makedirs(preview_dir, exist_ok=True)
        for shape, name, size in (("round", "icon_round_512", 512), ("square", "icon_square_512", 512), ("round", "icon_round_48", 48)):
            with open(os.path.join(preview_dir, name + ".png"), "wb") as f:
                f.write(png(render(size, shape)))
            print("wrote", name)
        return
    for dpi, size in SIZES.items():
        folder = os.path.join(res, "mipmap-" + dpi)
        for shape, name in (("square", "ic_launcher"), ("round", "ic_launcher_round")):
            with open(os.path.join(folder, name + ".png"), "wb") as f:
                f.write(png(render(size, shape)))
        print("wrote mipmap-%s (%dpx)" % (dpi, size))


if __name__ == "__main__":
    main()
