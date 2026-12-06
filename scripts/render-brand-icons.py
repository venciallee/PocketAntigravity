#!/usr/bin/env python3
"""Single-Source-of-Truth Brand Icon Sync Engine for Pocket AGY.

Copyright (c) 2026 PocketAntigravity Contributors. All rights reserved.

Edit ONLY the master files in `assets/brand/`:
  - `assets/brand/icon-spec.json`          (palette, gradients, bloom, splash hex)
  - `assets/brand/app-icon.svg`            (1024x1024 color vector master; or drop `app-icon.png`)
  - `assets/brand/app-icon-monochrome.svg` (1024x1024 monochrome silhouette master)

Then run:
  python3 scripts/render-brand-icons.py

This single command synchronizes EVERY brand icon surface across:
  - iOS AppIcon (Default, Dark, Tinted 1024x1024 opaque sRGB)
  - iOS LaunchScreen logo (`LaunchLogo@{2x,3x}.png` continuous squircle RGBA)
  - iOS in-app preview badge (`AntigravityAppIconPreview@{2x,3x}.png`)
  - Shared Apple SwiftUI vector brand mark (`apps/ios/SharedUI/Brand/AntigravityBrandMark.swift`)
    compiled into iOS App, Live Activity / Dynamic Island, Share Extension, Watch & WatchWidgets
  - Apple Watch AppIcon (1024x1024 opaque sRGB)
  - Android Adaptive Icon (`ic_launcher_background.xml`, `ic_launcher_foreground.xml`, `ic_launcher_monochrome.xml`)
  - Android 12+ Splash Screen background color (`values-v31/themes.xml`)
  - Android 24dp status-bar / Live Update notification icon (`core-platform/.../ic_stat_brand.xml`)
  - Android legacy mipmaps (`mipmap-{mdpi..xxxhdpi}/ic_launcher{,_round}.png`), in-app badge & Google Play 512x512 icon

Use `--check` in CI to verify deterministic generated files have zero drift from `assets/brand/`.
"""
from __future__ import annotations

import argparse
import base64
import io
import json
import math
import platform
import re
import shutil
import socket
import subprocess
import sys
import tempfile
import time
import urllib.request
import xml.etree.ElementTree as ET
from dataclasses import dataclass
from pathlib import Path
from typing import Any
from urllib.parse import urlparse


SVG_NS = "http://www.w3.org/2000/svg"
TAG_RE = re.compile(r"^\{[^}]+\}")
NUM_RE = re.compile(r"[+-]?(?:\d+\.?\d*|\.\d+)(?:[eE][+-]?\d+)?")
TOKEN_RE = re.compile(r"[MmZzLlHhVvCcSsQqTtAa]|[+-]?(?:\d+\.?\d*|\.\d+)(?:[eE][+-]?\d+)?")
URL_REF_RE = re.compile(r"url\(#([^)]+)\)")


def strip_ns(tag: str) -> str:
    return TAG_RE.sub("", tag)


def hex_to_argb(color: str, alpha: float = 1.0) -> str:
    raw = color.strip().lstrip("#")
    if len(raw) == 3:
        raw = "".join(c * 2 for c in raw)
    if len(raw) == 6:
        a = max(0, min(255, round(alpha * 255)))
        return f"#{a:02X}{raw.upper()}"
    if len(raw) == 8:
        return f"#{raw.upper()}"
    return "#FFFFFFFF"


def hex_to_rgb_floats(color: str) -> tuple[float, float, float]:
    raw = color.strip().lstrip("#")
    if len(raw) == 3:
        raw = "".join(c * 2 for c in raw)
    r = int(raw[0:2], 16) / 255.0
    g = int(raw[2:4], 16) / 255.0
    b = int(raw[4:6], 16) / 255.0
    return r, g, b


def parse_viewbox(root: ET.Element) -> tuple[float, float, float, float]:
    vb = root.attrib.get("viewBox")
    if vb:
        nums = [float(x) for x in NUM_RE.findall(vb)]
        if len(nums) == 4:
            return nums[0], nums[1], nums[2], nums[3]
    w = float(NUM_RE.findall(root.attrib.get("width", "1024"))[0])
    h = float(NUM_RE.findall(root.attrib.get("height", "1024"))[0])
    return 0.0, 0.0, w, h


@dataclass
class GradientDef:
    kind: str  # "linear" | "radial"
    attrs: dict[str, float]
    stops: list[tuple[float, str, float]]  # (offset, hex, opacity)


def parse_gradients(root: ET.Element) -> dict[str, GradientDef]:
    grads: dict[str, GradientDef] = {}
    for elem in root.iter():
        tag = strip_ns(elem.tag)
        if tag not in ("linearGradient", "radialGradient"):
            continue
        gid = elem.attrib.get("id")
        if not gid:
            continue
        stops: list[tuple[float, str, float]] = []
        for child in elem:
            if strip_ns(child.tag) != "stop":
                continue
            off_s = child.attrib.get("offset", "0").strip()
            off = float(off_s[:-1]) / 100.0 if off_s.endswith("%") else float(off_s)
            col = child.attrib.get("stop-color", "#FFFFFF")
            opa = float(child.attrib.get("stop-opacity", "1.0"))
            stops.append((off, col, opa))
        if tag == "linearGradient":
            attrs = {
                "x1": float(elem.attrib.get("x1", "0")),
                "y1": float(elem.attrib.get("y1", "0")),
                "x2": float(elem.attrib.get("x2", "1024")),
                "y2": float(elem.attrib.get("y2", "0")),
            }
            grads[gid] = GradientDef("linear", attrs, stops)
        else:
            attrs = {
                "cx": float(elem.attrib.get("cx", "512")),
                "cy": float(elem.attrib.get("cy", "512")),
                "r": float(elem.attrib.get("r", "512")),
            }
            grads[gid] = GradientDef("radial", attrs, stops)
    return grads


@dataclass
class SvgShape:
    tag: str
    d: str
    fill: str
    stroke: str
    stroke_width: float
    stroke_linecap: str
    stroke_linejoin: str
    opacity: float
    role: str


def shape_to_path_d(elem: ET.Element) -> str | None:
    tag = strip_ns(elem.tag)
    if tag == "path":
        return elem.attrib.get("d", "").strip() or None
    if tag == "line":
        x1 = float(elem.attrib.get("x1", "0"))
        y1 = float(elem.attrib.get("y1", "0"))
        x2 = float(elem.attrib.get("x2", "0"))
        y2 = float(elem.attrib.get("y2", "0"))
        return f"M{x1:g} {y1:g} L{x2:g} {y2:g}"
    if tag == "circle":
        cx = float(elem.attrib.get("cx", "0"))
        cy = float(elem.attrib.get("cy", "0"))
        r = float(elem.attrib.get("r", "0"))
        return f"M{cx:g} {cy - r:g} A{r:g} {r:g} 0 1 1 {cx:g} {cy + r:g} A{r:g} {r:g} 0 1 1 {cx:g} {cy - r:g} Z"
    if tag == "rect":
        x = float(elem.attrib.get("x", "0"))
        y = float(elem.attrib.get("y", "0"))
        w = float(elem.attrib.get("width", "0"))
        h = float(elem.attrib.get("height", "0"))
        rx = min(float(elem.attrib.get("rx", elem.attrib.get("ry", "0"))), w / 2.0)
        ry = min(float(elem.attrib.get("ry", elem.attrib.get("rx", "0"))), h / 2.0)
        if rx <= 0 or ry <= 0:
            return f"M{x:g} {y:g} L{x + w:g} {y:g} L{x + w:g} {y + h:g} L{x:g} {y + h:g} Z"
        return (
            f"M{x + rx:g} {y:g} L{x + w - rx:g} {y:g} "
            f"A{rx:g} {ry:g} 0 0 1 {x + w:g} {y + ry:g} L{x + w:g} {y + h - ry:g} "
            f"A{rx:g} {ry:g} 0 0 1 {x + w - rx:g} {y + h:g} L{x + rx:g} {y + h:g} "
            f"A{rx:g} {ry:g} 0 0 1 {x:g} {y + h - ry:g} L{x:g} {y + ry:g} "
            f"A{rx:g} {ry:g} 0 0 1 {x + rx:g} {y:g} Z"
        )
    if tag in ("polygon", "polyline"):
        nums = [float(v) for v in NUM_RE.findall(elem.attrib.get("points", ""))]
        if len(nums) < 4:
            return None
        parts = [f"M{nums[0]:g} {nums[1]:g}"]
        for idx in range(2, len(nums) - 1, 2):
            parts.append(f"L{nums[idx]:g} {nums[idx + 1]:g}")
        if tag == "polygon":
            parts.append("Z")
        return " ".join(parts)
    return None


def collect_shapes(root: ET.Element) -> list[SvgShape]:
    shapes: list[SvgShape] = []

    def walk(node: ET.Element, parent_opacity: float, parent_role: str) -> None:
        tag = strip_ns(node.tag)
        if tag in ("defs", "title", "desc", "metadata"):
            return
        opa = parent_opacity * float(node.attrib.get("opacity", "1.0"))
        role = node.attrib.get("data-role", parent_role)
        if tag in ("path", "line", "circle", "rect", "polygon", "polyline"):
            d = shape_to_path_d(node)
            if d:
                shapes.append(
                    SvgShape(
                        tag=tag,
                        d=d,
                        fill=node.attrib.get("fill", "none"),
                        stroke=node.attrib.get("stroke", "none"),
                        stroke_width=float(node.attrib.get("stroke-width", "0")),
                        stroke_linecap=node.attrib.get("stroke-linecap", "butt"),
                        stroke_linejoin=node.attrib.get("stroke-linejoin", "miter"),
                        opacity=opa,
                        role=role,
                    )
                )
            return
        for child in node:
            walk(child, opa, role)

    walk(root, 1.0, "")
    return shapes


# ---------------------------------------------------------------------------
# SVG Path Parser + Affine Transform + W3C Arc-to-Cubic-Bezier Conversion
# ---------------------------------------------------------------------------

def _arc_to_cubics(
    x1: float,
    y1: float,
    rx: float,
    ry: float,
    phi_deg: float,
    large_arc: int,
    sweep: int,
    x2: float,
    y2: float,
) -> list[tuple[float, float, float, float, float, float]]:
    """Convert an SVG elliptical arc into 1..4 cubic Bezier segments (W3C SVG F.6.5/F.6.6)."""
    if abs(x1 - x2) < 1e-9 and abs(y1 - y2) < 1e-9:
        return []
    rx, ry = abs(rx), abs(ry)
    if rx < 1e-9 or ry < 1e-9:
        return [(x1, y1, x2, y2, x2, y2)]

    phi = math.radians(phi_deg % 360.0)
    cos_p, sin_p = math.cos(phi), math.sin(phi)
    dx2 = (x1 - x2) / 2.0
    dy2 = (y1 - y2) / 2.0
    x1p = cos_p * dx2 + sin_p * dy2
    y1p = -sin_p * dx2 + cos_p * dy2

    lam = (x1p * x1p) / (rx * rx) + (y1p * y1p) / (ry * ry)
    if lam > 1.0:
        s = math.sqrt(lam)
        rx *= s
        ry *= s

    num = max(0.0, rx * rx * ry * ry - rx * rx * y1p * y1p - ry * ry * x1p * x1p)
    den = rx * rx * y1p * y1p + ry * ry * x1p * x1p
    coef = math.sqrt(num / den) if den > 1e-12 else 0.0
    if large_arc == sweep:
        coef = -coef
    cxp = coef * (rx * y1p / ry)
    cyp = coef * (-ry * x1p / rx)

    cx = cos_p * cxp - sin_p * cyp + (x1 + x2) / 2.0
    cy = sin_p * cxp + cos_p * cyp + (y1 + y2) / 2.0

    def vec_angle(ux: float, uy: float, vx: float, vy: float) -> float:
        dot = ux * vx + uy * vy
        mag = math.hypot(ux, uy) * math.hypot(vx, vy)
        ang = math.acos(max(-1.0, min(1.0, dot / max(1e-12, mag))))
        if ux * vy - uy * vx < 0:
            ang = -ang
        return ang

    ux, uy = (x1p - cxp) / rx, (y1p - cyp) / ry
    vx, vy = (-x1p - cxp) / rx, (-y1p - cyp) / ry
    theta1 = vec_angle(1.0, 0.0, ux, uy)
    dtheta = vec_angle(ux, uy, vx, vy)
    if sweep == 0 and dtheta > 0:
        dtheta -= 2.0 * math.pi
    elif sweep == 1 and dtheta < 0:
        dtheta += 2.0 * math.pi

    segs = max(1, int(math.ceil(abs(dtheta) / (math.pi / 2.0))))
    delta = dtheta / segs
    alpha = (4.0 / 3.0) * math.tan(delta / 4.0)

    def map_pt(px: float, py: float) -> tuple[float, float]:
        return (
            cx + cos_p * (rx * px) - sin_p * (ry * py),
            cy + sin_p * (rx * px) + cos_p * (ry * py),
        )

    cubics: list[tuple[float, float, float, float, float, float]] = []
    for i in range(segs):
        t0 = theta1 + i * delta
        t1 = t0 + delta
        c0, s0 = math.cos(t0), math.sin(t0)
        c1, s1 = math.cos(t1), math.sin(t1)
        p1 = map_pt(c0 - alpha * s0, s0 + alpha * c0)
        p2 = map_pt(c1 + alpha * s1, s1 - alpha * c1)
        pe = map_pt(c1, s1)
        cubics.append((p1[0], p1[1], p2[0], p2[1], pe[0], pe[1]))
    return cubics


def parse_svg_path_commands(d: str) -> list[tuple[str, list[float]]]:
    """Parse an SVG path string into absolute primitives: M, L, C, Q, A, Z."""
    tokens = TOKEN_RE.findall(d)
    idx = 0
    cmd = ""
    cx = cy = sx = sy = 0.0
    out: list[tuple[str, list[float]]] = []

    def next_f() -> float:
        nonlocal idx
        v = float(tokens[idx])
        idx += 1
        return v

    while idx < len(tokens):
        if tokens[idx].isalpha():
            cmd = tokens[idx]
            idx += 1
        if cmd in ("Z", "z"):
            out.append(("Z", []))
            cx, cy = sx, sy
            cmd = ""
        elif cmd in ("M", "m"):
            x, y = next_f(), next_f()
            if cmd == "m":
                x += cx
                y += cy
            cx, cy = x, y
            sx, sy = x, y
            out.append(("M", [cx, cy]))
            cmd = "L" if cmd == "M" else "l"
        elif cmd in ("L", "l"):
            x, y = next_f(), next_f()
            if cmd == "l":
                x += cx
                y += cy
            cx, cy = x, y
            out.append(("L", [cx, cy]))
        elif cmd in ("H", "h"):
            x = next_f()
            cx = cx + x if cmd == "h" else x
            out.append(("L", [cx, cy]))
        elif cmd in ("V", "v"):
            y = next_f()
            cy = cy + y if cmd == "v" else y
            out.append(("L", [cx, cy]))
        elif cmd in ("C", "c"):
            x1, y1, x2, y2, x, y = [next_f() for _ in range(6)]
            if cmd == "c":
                x1 += cx; y1 += cy; x2 += cx; y2 += cy; x += cx; y += cy
            cx, cy = x, y
            out.append(("C", [x1, y1, x2, y2, x, y]))
        elif cmd in ("Q", "q"):
            x1, y1, x, y = [next_f() for _ in range(4)]
            if cmd == "q":
                x1 += cx; y1 += cy; x += cx; y += cy
            cx, cy = x, y
            out.append(("Q", [x1, y1, x, y]))
        elif cmd in ("A", "a"):
            rx, ry, rot, la, sw, x, y = [next_f() for _ in range(7)]
            if cmd == "a":
                x += cx
                y += cy
            out.append(("A", [rx, ry, rot, la, sw, x, y]))
            cx, cy = x, y
        else:
            raise ValueError(f"Unsupported SVG path command: {cmd!r} in {d!r}")
    return out


def transform_path_for_android(d: str, scale: float, tx: float, ty: float) -> str:
    cmds = parse_svg_path_commands(d)
    parts: list[str] = []
    for op, vals in cmds:
        if op == "Z":
            parts.append("Z")
        elif op in ("M", "L"):
            parts.append(f"{op}{vals[0] * scale + tx:.2f},{vals[1] * scale + ty:.2f}")
        elif op == "C":
            p = [vals[i] * scale + (tx if i % 2 == 0 else ty) for i in range(6)]
            parts.append(f"C{p[0]:.2f},{p[1]:.2f} {p[2]:.2f},{p[3]:.2f} {p[4]:.2f},{p[5]:.2f}")
        elif op == "Q":
            p = [vals[i] * scale + (tx if i % 2 == 0 else ty) for i in range(4)]
            parts.append(f"Q{p[0]:.2f},{p[1]:.2f} {p[2]:.2f},{p[3]:.2f}")
        elif op == "A":
            rx, ry, rot, la, sw, x, y = vals
            parts.append(
                f"A{rx * scale:.2f},{ry * scale:.2f} {rot:g} {int(la)},{int(sw)} "
                f"{x * scale + tx:.2f},{y * scale + ty:.2f}"
            )
    return " ".join(parts)


def compute_shapes_bbox(shapes: list[SvgShape]) -> tuple[float, float, float, float]:
    xs: list[float] = []
    ys: list[float] = []
    for sh in shapes:
        pad = sh.stroke_width / 2.0
        cx = cy = 0.0
        for op, vals in parse_svg_path_commands(sh.d):
            if op in ("M", "L"):
                cx, cy = vals[0], vals[1]
                xs.extend([cx - pad, cx + pad])
                ys.extend([cy - pad, cy + pad])
            elif op == "C":
                for i in (0, 2, 4):
                    xs.extend([vals[i] - pad, vals[i] + pad])
                    ys.extend([vals[i + 1] - pad, vals[i + 1] + pad])
                cx, cy = vals[4], vals[5]
            elif op == "Q":
                for i in (0, 2):
                    xs.extend([vals[i] - pad, vals[i] + pad])
                    ys.extend([vals[i + 1] - pad, vals[i + 1] + pad])
                cx, cy = vals[2], vals[3]
            elif op == "A":
                for c in _arc_to_cubics(cx, cy, vals[0], vals[1], vals[2], int(vals[3]), int(vals[4]), vals[5], vals[6]):
                    for i in (0, 2, 4):
                        xs.extend([c[i] - pad, c[i] + pad])
                        ys.extend([c[i + 1] - pad, c[i + 1] + pad])
                cx, cy = vals[5], vals[6]
    if not xs:
        return 0.0, 0.0, 1024.0, 1024.0
    return min(xs), min(ys), max(xs), max(ys)


# ---------------------------------------------------------------------------
# Deterministic Generators: Android XMLs + Android Splash + Apple SwiftUI BrandMark
# ---------------------------------------------------------------------------

def generate_android_background_xml(spec: dict[str, Any]) -> str:
    c = spec["canvas"]["default"]
    top = hex_to_argb(c["gradientTop"])
    mid = hex_to_argb(c["gradientMid"])
    bot = hex_to_argb(c["gradientBottom"])
    aura = hex_to_argb(c["auraColor"], c["auraAlpha"])
    aura_mid = hex_to_argb(c["auraMidColor"], c["auraMidAlpha"])
    aura_end = hex_to_argb(c["gradientBottom"], 0.0)
    aura_cy = round(108.0 * float(c.get("auraCenterY", 0.476)), 2)

    return f"""<?xml version="1.0" encoding="utf-8"?>
<!-- Auto-generated from assets/brand/icon-spec.json by scripts/render-brand-icons.py. Do not edit manually. -->
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    xmlns:aapt="http://schemas.android.com/aapt"
    android:width="108dp"
    android:height="108dp"
    android:viewportWidth="108"
    android:viewportHeight="108">

    <path android:pathData="M0,0 L108,0 L108,108 L0,108 Z">
        <aapt:attr name="android:fillColor">
            <gradient
                android:endX="54"
                android:endY="108"
                android:startX="54"
                android:startY="0"
                android:type="linear">
                <item
                    android:color="{top}"
                    android:offset="0.0" />
                <item
                    android:color="{mid}"
                    android:offset="0.52" />
                <item
                    android:color="{bot}"
                    android:offset="1.0" />
            </gradient>
        </aapt:attr>
    </path>

    <path android:pathData="M0,0 L108,0 L108,108 L0,108 Z">
        <aapt:attr name="android:fillColor">
            <gradient
                android:centerX="54"
                android:centerY="{aura_cy:g}"
                android:gradientRadius="56"
                android:type="radial">
                <item
                    android:color="{aura}"
                    android:offset="0.0" />
                <item
                    android:color="{aura_mid}"
                    android:offset="0.55" />
                <item
                    android:color="{aura_end}"
                    android:offset="1.0" />
            </gradient>
        </aapt:attr>
    </path>
</vector>
"""


def _render_android_gradient_attr(attr_name: str, grad: GradientDef, scale: float, tx: float, ty: float) -> str:
    items = "\n".join(
        f'                <item\n'
        f'                    android:color="{hex_to_argb(col, opa)}"\n'
        f'                    android:offset="{off:g}" />'
        for off, col, opa in grad.stops
    )
    if grad.kind == "linear":
        sx = grad.attrs["x1"] * scale + tx
        sy = grad.attrs["y1"] * scale + ty
        ex = grad.attrs["x2"] * scale + tx
        ey = grad.attrs["y2"] * scale + ty
        return (
            f'        <aapt:attr name="android:{attr_name}">\n'
            f'            <gradient\n'
            f'                android:endX="{ex:.2f}"\n'
            f'                android:endY="{ey:.2f}"\n'
            f'                android:startX="{sx:.2f}"\n'
            f'                android:startY="{sy:.2f}"\n'
            f'                android:type="linear">\n'
            f'{items}\n'
            f'            </gradient>\n'
            f'        </aapt:attr>'
        )
    cx = grad.attrs["cx"] * scale + tx
    cy = grad.attrs["cy"] * scale + ty
    r = grad.attrs["r"] * scale
    return (
        f'        <aapt:attr name="android:{attr_name}">\n'
        f'            <gradient\n'
        f'                android:centerX="{cx:.2f}"\n'
        f'                android:centerY="{cy:.2f}"\n'
        f'                android:gradientRadius="{r:.2f}"\n'
        f'                android:type="radial">\n'
        f'{items}\n'
        f'            </gradient>\n'
        f'        </aapt:attr>'
    )


def generate_android_foreground_xml(
    color_svg_path: Path,
    mono_svg_path: Path,
    spec: dict[str, Any],
) -> str:
    root = ET.fromstring(color_svg_path.read_text(encoding="utf-8"))
    vx, vy, vw, vh = parse_viewbox(root)
    grads = parse_gradients(root)
    shapes = collect_shapes(root)

    safe_scale = float(spec["canvas"].get("androidAdaptiveSafeScale", 0.7373))
    target_box = 102.4 * safe_scale  # ~75.5dp box centered in 108dp -> keeps 342px radius well inside 66dp safe circle
    scale = target_box / max(vw, vh)
    tx = 54.0 - (vx + vw / 2.0) * scale
    ty = 54.0 - (vy + vh / 2.0) * scale

    blocks: list[str] = []

    # Optional subtle optical bloom halo derived from monochrome `data-role="ring"` path
    outer_a = float(spec["canvas"].get("androidForegroundHaloOuterAlpha", 0.0))
    inner_a = float(spec["canvas"].get("androidForegroundHaloInnerAlpha", 0.0))
    if outer_a > 0 or inner_a > 0:
        mono_root = ET.fromstring(mono_svg_path.read_text(encoding="utf-8"))
        mvx, mvy, mvw, mvh = parse_viewbox(mono_root)
        m_scale = target_box / max(mvw, mvh)
        m_tx = 54.0 - (mvx + mvw / 2.0) * m_scale
        m_ty = 54.0 - (mvy + mvh / 2.0) * m_scale
        for msh in collect_shapes(mono_root):
            if msh.role != "ring" or msh.stroke_width <= 0:
                continue
            md = transform_path_for_android(msh.d, m_scale, m_tx, m_ty)
            msw = msh.stroke_width * m_scale
            if outer_a > 0:
                blocks.append(
                    f'    <path\n'
                    f'        android:fillColor="#00000000"\n'
                    f'        android:pathData="{md}"\n'
                    f'        android:strokeAlpha="{outer_a:.2f}"\n'
                    f'        android:strokeColor="{hex_to_argb(spec["canvas"]["androidForegroundHaloOuterColor"])}"\n'
                    f'        android:strokeLineCap="{msh.stroke_linecap}"\n'
                    f'        android:strokeWidth="{msw * 1.95:.2f}" />'
                )
            if inner_a > 0:
                blocks.append(
                    f'    <path\n'
                    f'        android:fillColor="#00000000"\n'
                    f'        android:pathData="{md}"\n'
                    f'        android:strokeAlpha="{inner_a:.2f}"\n'
                    f'        android:strokeColor="{hex_to_argb(spec["canvas"]["androidForegroundHaloInnerColor"])}"\n'
                    f'        android:strokeLineCap="{msh.stroke_linecap}"\n'
                    f'        android:strokeWidth="{msw * 1.38:.2f}" />'
                )

    for sh in shapes:
        d_and = transform_path_for_android(sh.d, scale, tx, ty)
        attrs: list[str] = []
        aapt_children: list[str] = []

        if sh.fill and sh.fill != "none":
            m = URL_REF_RE.match(sh.fill)
            if m and m.group(1) in grads:
                aapt_children.append(_render_android_gradient_attr("fillColor", grads[m.group(1)], scale, tx, ty))
            else:
                attrs.append(f'android:fillColor="{hex_to_argb(sh.fill)}"')
        else:
            attrs.append('android:fillColor="#00000000"')

        attrs.append(f'android:pathData="{d_and}"')

        if sh.stroke and sh.stroke != "none" and sh.stroke_width > 0:
            m = URL_REF_RE.match(sh.stroke)
            if m and m.group(1) in grads:
                aapt_children.append(_render_android_gradient_attr("strokeColor", grads[m.group(1)], scale, tx, ty))
            else:
                attrs.append(f'android:strokeColor="{hex_to_argb(sh.stroke)}"')
            if sh.stroke_linecap in ("butt", "round", "square"):
                attrs.append(f'android:strokeLineCap="{sh.stroke_linecap}"')
            if sh.stroke_linejoin in ("miter", "round", "bevel") and sh.stroke_linejoin != "miter":
                attrs.append(f'android:strokeLineJoin="{sh.stroke_linejoin}"')
            attrs.append(f'android:strokeWidth="{sh.stroke_width * scale:.2f}"')
            if sh.opacity < 0.999:
                attrs.append(f'android:strokeAlpha="{sh.opacity:.2f}"')
        elif sh.opacity < 0.999:
            attrs.append(f'android:fillAlpha="{sh.opacity:.2f}"')

        attr_str = "\n".join(f"        {a}" for a in attrs)
        if aapt_children:
            inner = "\n".join(aapt_children)
            blocks.append(f"    <path\n{attr_str}>\n{inner}\n    </path>")
        else:
            blocks.append(f"    <path\n{attr_str} />")

    return f"""<?xml version="1.0" encoding="utf-8"?>
<!-- Auto-generated from assets/brand/app-icon.svg by scripts/render-brand-icons.py. Do not edit manually. -->
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    xmlns:aapt="http://schemas.android.com/aapt"
    android:width="108dp"
    android:height="108dp"
    android:viewportWidth="108"
    android:viewportHeight="108">

{chr(10).join(blocks)}
</vector>
"""


def generate_android_monochrome_xml(
    mono_svg_path: Path,
    viewport_dp: int,
    safe_box_dp: float,
    min_stroke_dp: float,
    header_comment: str,
) -> str:
    root = ET.fromstring(mono_svg_path.read_text(encoding="utf-8"))
    vx, vy, vw, vh = parse_viewbox(root)
    shapes = collect_shapes(root)

    if viewport_dp <= 24:
        # Fit actual artwork bbox crisply inside [2..22] for maximum 24dp status-bar clarity
        x0, y0, x1, y1 = compute_shapes_bbox(shapes)
        bw, bh = max(1.0, x1 - x0), max(1.0, y1 - y0)
        scale = safe_box_dp / max(bw, bh)
        tx = (viewport_dp / 2.0) - ((x0 + x1) / 2.0) * scale
        ty = (viewport_dp / 2.0) - ((y0 + y1) / 2.0) * scale
    else:
        scale = safe_box_dp / max(vw, vh)
        tx = (viewport_dp / 2.0) - (vx + vw / 2.0) * scale
        ty = (viewport_dp / 2.0) - (vy + vh / 2.0) * scale

    blocks: list[str] = []
    for sh in shapes:
        d_and = transform_path_for_android(sh.d, scale, tx, ty)
        attrs: list[str] = []
        if sh.fill and sh.fill != "none":
            attrs.append('android:fillColor="#FFFFFFFF"')
        else:
            attrs.append('android:fillColor="#00000000"')
        attrs.append(f'android:pathData="{d_and}"')
        if sh.stroke and sh.stroke != "none" and sh.stroke_width > 0:
            attrs.append('android:strokeColor="#FFFFFFFF"')
            if sh.stroke_linecap in ("butt", "round", "square"):
                attrs.append(f'android:strokeLineCap="{sh.stroke_linecap}"')
            if sh.stroke_linejoin in ("round", "bevel"):
                attrs.append(f'android:strokeLineJoin="{sh.stroke_linejoin}"')
            sw = max(min_stroke_dp, sh.stroke_width * scale)
            attrs.append(f'android:strokeWidth="{sw:.2f}"')
        attr_str = "\n".join(f"        {a}" for a in attrs)
        blocks.append(f"    <path\n{attr_str} />")

    return f"""<?xml version="1.0" encoding="utf-8"?>
<!-- {header_comment} -->
<!-- Auto-generated from assets/brand/app-icon-monochrome.svg by scripts/render-brand-icons.py. Do not edit manually. -->
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="{viewport_dp}dp"
    android:height="{viewport_dp}dp"
    android:viewportWidth="{viewport_dp}"
    android:viewportHeight="{viewport_dp}">

{chr(10).join(blocks)}
</vector>
"""


def _emit_swift_path_statements(
    shapes: list[SvgShape],
    norm_x0: float,
    norm_y0: float,
    norm_span: float,
    min_line_width: float,
) -> list[str]:
    """Emit SwiftUI Path drawing statements for normalized 0..1 coordinates."""
    lines: list[str] = []
    for idx, sh in enumerate(shapes):
        cmds = parse_svg_path_commands(sh.d)
        body: list[str] = []
        cx = cy = 0.0
        for op, vals in cmds:
            if op == "M":
                cx, cy = vals[0], vals[1]
                nx, ny = (cx - norm_x0) / norm_span, (cy - norm_y0) / norm_span
                body.append(f"                path.move(to: CGPoint(x: size * {nx:.5f}, y: size * {ny:.5f}))")
            elif op == "L":
                cx, cy = vals[0], vals[1]
                nx, ny = (cx - norm_x0) / norm_span, (cy - norm_y0) / norm_span
                body.append(f"                path.addLine(to: CGPoint(x: size * {nx:.5f}, y: size * {ny:.5f}))")
            elif op == "C":
                p = [
                    (vals[i] - (norm_x0 if i % 2 == 0 else norm_y0)) / norm_span
                    for i in range(6)
                ]
                body.append(
                    f"                path.addCurve(\n"
                    f"                    to: CGPoint(x: size * {p[4]:.5f}, y: size * {p[5]:.5f}),\n"
                    f"                    control1: CGPoint(x: size * {p[0]:.5f}, y: size * {p[1]:.5f}),\n"
                    f"                    control2: CGPoint(x: size * {p[2]:.5f}, y: size * {p[3]:.5f})\n"
                    f"                )"
                )
                cx, cy = vals[4], vals[5]
            elif op == "Q":
                p = [
                    (vals[i] - (norm_x0 if i % 2 == 0 else norm_y0)) / norm_span
                    for i in range(4)
                ]
                body.append(
                    f"                path.addQuadCurve(\n"
                    f"                    to: CGPoint(x: size * {p[2]:.5f}, y: size * {p[3]:.5f}),\n"
                    f"                    control: CGPoint(x: size * {p[0]:.5f}, y: size * {p[1]:.5f})\n"
                    f"                )"
                )
                cx, cy = vals[2], vals[3]
            elif op == "A":
                for c in _arc_to_cubics(cx, cy, vals[0], vals[1], vals[2], int(vals[3]), int(vals[4]), vals[5], vals[6]):
                    p = [
                        (c[i] - (norm_x0 if i % 2 == 0 else norm_y0)) / norm_span
                        for i in range(6)
                    ]
                    body.append(
                        f"                path.addCurve(\n"
                        f"                    to: CGPoint(x: size * {p[4]:.5f}, y: size * {p[5]:.5f}),\n"
                        f"                    control1: CGPoint(x: size * {p[0]:.5f}, y: size * {p[1]:.5f}),\n"
                        f"                    control2: CGPoint(x: size * {p[2]:.5f}, y: size * {p[3]:.5f})\n"
                        f"                )"
                    )
                cx, cy = vals[5], vals[6]
            elif op == "Z":
                body.append("                path.closeSubpath()")

        path_expr = "            Path { path in\n" + "\n".join(body) + "\n            }"
        if sh.stroke and sh.stroke != "none" and sh.stroke_width > 0:
            w_ratio = sh.stroke_width / norm_span
            cap = {"round": ".round", "square": ".square"}.get(sh.stroke_linecap, ".butt")
            join = {"round": ".round", "bevel": ".bevel"}.get(sh.stroke_linejoin, ".miter")
            lines.append(
                f"{path_expr}\n"
                f"            .stroke(\n"
                f"                tint,\n"
                f"                style: StrokeStyle(\n"
                f"                    lineWidth: max({min_line_width:.2f}, size * {w_ratio:.5f}),\n"
                f"                    lineCap: {cap},\n"
                f"                    lineJoin: {join}\n"
                f"                )\n"
                f"            )"
            )
        else:
            lines.append(f"{path_expr}\n            .fill(tint)")
    return lines


def generate_apple_swift_brand_mark(mono_svg_path: Path, spec: dict[str, Any]) -> str:
    root = ET.fromstring(mono_svg_path.read_text(encoding="utf-8"))
    shapes = collect_shapes(root)

    # Full monochrome mark normalized tightly to its own artwork bbox
    fx0, fy0, fx1, fy1 = compute_shapes_bbox(shapes)
    f_span = max(1.0, max(fx1 - fx0, fy1 - fy0))
    f_ox = (fx0 + fx1) / 2.0 - f_span / 2.0
    f_oy = (fy0 + fy1) / 2.0 - f_span / 2.0
    full_layers = _emit_swift_path_statements(shapes, f_ox, f_oy, f_span, min_line_width=1.25)

    # Core-only mark (elements tagged data-role="core", fallback to full shapes if untagged)
    core_shapes = [s for s in shapes if s.role == "core"] or shapes
    cx0, cy0, cx1, cy1 = compute_shapes_bbox(core_shapes)
    c_span = max(1.0, max(cx1 - cx0, cy1 - cy0))
    c_ox = (cx0 + cx1) / 2.0 - c_span / 2.0
    c_oy = (cy0 + cy1) / 2.0 - c_span / 2.0
    core_layers = _emit_swift_path_statements(core_shapes, c_ox, c_oy, c_span, min_line_width=1.25)

    bg_top = hex_to_rgb_floats(spec["canvas"]["default"]["gradientTop"])
    bg_bot = hex_to_rgb_floats(spec["canvas"]["default"]["gradientBottom"])
    accent = hex_to_rgb_floats(spec["canvas"].get("vectorBadgeAccentColor", "#8EB4FF"))

    return f"""// Auto-generated from assets/brand/app-icon-monochrome.svg & assets/brand/icon-spec.json
// by scripts/render-brand-icons.py. Do not edit manually.

import SwiftUI
#if canImport(UIKit)
import UIKit
#endif

// MARK: - Single-Source-of-Truth Brand Icon Primitives (iOS, Live Activity, Share, Watch & Complications)

/// Pure-vector monochrome Pocket AGY brand mark derived directly from `assets/brand/app-icon-monochrome.svg`.
/// Safe for all Apple targets (iOS App, WidgetKit Live Activity, Share Extension, watchOS App & Complications)
/// with zero raster memory overhead and zero `UIApplication.shared` usage.
public struct AntigravityBrandMonochromeMark: View {{
    public let tint: Color
    public let size: CGFloat

    public init(tint: Color, size: CGFloat) {{
        self.tint = tint
        self.size = size
    }}

    public var body: some View {{
        ZStack {{
{chr(10).join(full_layers)}
        }}
        .frame(width: size, height: size)
    }}
}}

/// Ultra-compact inner core glyph (`data-role="core"` in `assets/brand/app-icon-monochrome.svg`)
/// for tiny 9–14pt slots such as inside Dynamic Island's determinate progress ring.
public struct AntigravityBrandCoreGlyph: View {{
    public let tint: Color
    public let size: CGFloat

    public init(tint: Color, size: CGFloat) {{
        self.tint = tint
        self.size = size
    }}

    public var body: some View {{
        ZStack {{
{chr(10).join(core_layers)}
        }}
        .frame(width: size, height: size)
    }}
}}

/// Self-contained vector brand icon tile using the canonical `assets/brand/icon-spec.json` palette.
/// Works seamlessly inside extensions (Share, Watch, Complications) without duplicating PNG catalogs.
public struct AntigravityBrandVectorBadge: View {{
    public let size: CGFloat
    public let cornerRadius: CGFloat

    private static let bgTop = Color(red: {bg_top[0]:.4f}, green: {bg_top[1]:.4f}, blue: {bg_top[2]:.4f})
    private static let bgBottom = Color(red: {bg_bot[0]:.4f}, green: {bg_bot[1]:.4f}, blue: {bg_bot[2]:.4f})
    private static let accent = Color(red: {accent[0]:.4f}, green: {accent[1]:.4f}, blue: {accent[2]:.4f})

    public init(size: CGFloat, cornerRadius: CGFloat? = nil) {{
        self.size = size
        self.cornerRadius = cornerRadius ?? (size * 0.2237)
    }}

    public var body: some View {{
        ZStack {{
            LinearGradient(
                colors: [Self.bgTop, Self.bgBottom],
                startPoint: .top,
                endPoint: .bottom
            )
            RadialGradient(
                colors: [Self.accent.opacity(0.24), Color.clear],
                center: .center,
                startRadius: 0,
                endRadius: size * 0.56
            )
            AntigravityBrandMonochromeMark(tint: Color.white.opacity(0.96), size: size * 0.68)
        }}
        .frame(width: size, height: size)
        .clipShape(RoundedRectangle(cornerRadius: cornerRadius, style: .continuous))
        .overlay(
            RoundedRectangle(cornerRadius: cornerRadius, style: .continuous)
                .strokeBorder(Self.accent.opacity(0.26), lineWidth: max(0.75, size * 0.015))
        )
    }}
}}

/// Unified in-app Pocket AGY icon badge (Welcome hero, Settings About card, etc.).
/// Loads the rendered `AntigravityAppIconPreview` asset when present in the main app bundle,
/// and falls back cleanly to `AntigravityBrandVectorBadge` in extensions or previews.
public struct AntigravityBrandAppIconView: View {{
    public let size: CGFloat
    public let cornerRadius: CGFloat

    public init(size: CGFloat, cornerRadius: CGFloat? = nil) {{
        self.size = size
        self.cornerRadius = cornerRadius ?? (size * 0.2237)
    }}

    public var body: some View {{
        #if canImport(UIKit) && !os(watchOS)
        if let uiImage = UIImage(named: "AntigravityAppIconPreview") {{
            Image(uiImage: uiImage)
                .resizable()
                .interpolation(.high)
                .scaledToFill()
                .frame(width: size, height: size)
                .clipShape(RoundedRectangle(cornerRadius: cornerRadius, style: .continuous))
        }} else {{
            AntigravityBrandVectorBadge(size: size, cornerRadius: cornerRadius)
        }}
        #else
        AntigravityBrandVectorBadge(size: size, cornerRadius: cornerRadius)
        #endif
    }}
}}
"""


def update_android_splash_theme(themes_path: Path, splash_hex: str) -> str:
    content = themes_path.read_text(encoding="utf-8")
    updated, count = re.subn(
        r'(<item\s+name="android:windowSplashScreenIconBackgroundColor">)#[0-9A-Fa-f]{6,8}(</item>)',
        rf"\g<1>{splash_hex.upper()}\g<2>",
        content,
    )
    if count == 0:
        raise RuntimeError(f"Could not locate android:windowSplashScreenIconBackgroundColor in {themes_path}")
    return updated


# ---------------------------------------------------------------------------
# Raster Rendering Backends: macOS Native Swift (Zero Deps) & Linux Chromium
# ---------------------------------------------------------------------------

MACOS_SWIFT_RENDERER = r"""
import Accelerate
import AppKit
import CoreGraphics
import Foundation
import ImageIO
import SwiftUI
import UniformTypeIdentifiers

let srgbSpace = CGColorSpace(name: CGColorSpace.sRGB)!

struct RGB {
    let r: CGFloat
    let g: CGFloat
    let b: CGFloat
    init(_ hex: String) {
        let clean = hex.trimmingCharacters(in: .whitespacesAndNewlines).replacingOccurrences(of: "#", with: "")
        var val: UInt64 = 0
        Scanner(string: clean).scanHexInt64(&val)
        self.r = CGFloat((val >> 16) & 0xFF) / 255.0
        self.g = CGFloat((val >> 8) & 0xFF) / 255.0
        self.b = CGFloat(val & 0xFF) / 255.0
    }
    func cgColor(alpha: CGFloat = 1.0) -> CGColor {
        CGColor(colorSpace: srgbSpace, components: [r, g, b, alpha])!
    }
}

func makeContext(width: Int, height: Int, opaque: Bool) -> CGContext {
    let alphaInfo: CGImageAlphaInfo = opaque ? .noneSkipLast : .premultipliedLast
    guard let ctx = CGContext(
        data: nil, width: width, height: height, bitsPerComponent: 8,
        bytesPerRow: width * 4, space: srgbSpace, bitmapInfo: alphaInfo.rawValue
    ) else { fatalError("Failed to allocate CGContext") }
    ctx.setAllowsAntialiasing(true)
    ctx.setShouldAntialias(true)
    ctx.interpolationQuality = .high
    return ctx
}

func gaussianBlur(_ image: CGImage, radius: CGFloat) -> CGImage {
    let w = image.width
    let h = image.height
    let rowBytes = w * 4
    var src = [UInt8](repeating: 0, count: h * rowBytes)
    var tmp = [UInt8](repeating: 0, count: h * rowBytes)
    let ctx = CGContext(
        data: &src, width: w, height: h, bitsPerComponent: 8,
        bytesPerRow: rowBytes, space: srgbSpace,
        bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue
    )!
    ctx.draw(image, in: CGRect(x: 0, y: 0, width: w, height: h))
    var k = Int(floor(radius * 1.88))
    if k < 3 { k = 3 }
    if k % 2 == 0 { k += 1 }
    let kernel = UInt32(k)
    for _ in 0..<3 {
        src.withUnsafeMutableBytes { sp in
            tmp.withUnsafeMutableBytes { tp in
                var sBuf = vImage_Buffer(data: sp.baseAddress!, height: vImagePixelCount(h), width: vImagePixelCount(w), rowBytes: rowBytes)
                var dBuf = vImage_Buffer(data: tp.baseAddress!, height: vImagePixelCount(h), width: vImagePixelCount(w), rowBytes: rowBytes)
                vImageBoxConvolve_ARGB8888(&sBuf, &dBuf, nil, 0, 0, kernel, kernel, nil, vImage_Flags(kvImageEdgeExtend))
            }
        }
        swap(&src, &tmp)
    }
    let outCtx = CGContext(
        data: &src, width: w, height: h, bitsPerComponent: 8,
        bytesPerRow: rowBytes, space: srgbSpace,
        bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue
    )!
    return outCtx.makeImage()!
}

func rasterizeVectorOrRaster(_ path: String, size: Int = 1024) -> CGImage {
    guard let nsImg = NSImage(contentsOfFile: path) else {
        fatalError("Unable to load icon source: \(path)")
    }
    let ctx = makeContext(width: size, height: size, opaque: false)
    NSGraphicsContext.saveGraphicsState()
    let nsCtx = NSGraphicsContext(cgContext: ctx, flipped: false)
    NSGraphicsContext.current = nsCtx
    nsImg.draw(in: NSRect(x: 0, y: 0, width: size, height: size), from: .zero, operation: .sourceOver, fraction: 1.0)
    NSGraphicsContext.restoreGraphicsState()
    return ctx.makeImage()!
}

func compositeMaster(
    sourcePath: String,
    isPreRenderedPng: Bool,
    cfg: [String: Any]
) -> CGImage {
    let size = 1024
    let f = CGFloat(size)
    if isPreRenderedPng {
        let img = rasterizeVectorOrRaster(sourcePath, size: size)
        let ctx = makeContext(width: size, height: size, opaque: true)
        ctx.draw(img, in: CGRect(x: 0, y: 0, width: f, height: f))
        return ctx.makeImage()!
    }

    let ctx = makeContext(width: size, height: size, opaque: true)
    let top = RGB(cfg["gradientTop"] as! String)
    let mid = RGB(cfg["gradientMid"] as! String)
    let bot = RGB(cfg["gradientBottom"] as! String)
    let bgGrad = CGGradient(
        colorsSpace: srgbSpace,
        colors: [top.cgColor(), mid.cgColor(), bot.cgColor()] as CFArray,
        locations: [0.0, 0.52, 1.0]
    )!
    ctx.drawLinearGradient(bgGrad, start: CGPoint(x: 512, y: 1024), end: CGPoint(x: 512, y: 0), options: [])

    let auraAlpha = CGFloat((cfg["auraAlpha"] as? NSNumber)?.doubleValue ?? 0.0)
    if auraAlpha > 0 {
        let aura = RGB(cfg["auraColor"] as! String)
        let auraMid = RGB(cfg["auraMidColor"] as! String)
        let auraMidAlpha = CGFloat((cfg["auraMidAlpha"] as? NSNumber)?.doubleValue ?? 0.0)
        let auraCY = CGFloat((cfg["auraCenterY"] as? NSNumber)?.doubleValue ?? 0.48)
        let auraGrad = CGGradient(
            colorsSpace: srgbSpace,
            colors: [aura.cgColor(alpha: auraAlpha), auraMid.cgColor(alpha: auraMidAlpha), bot.cgColor(alpha: 0.0)] as CFArray,
            locations: [0.0, 0.55, 1.0]
        )!
        ctx.drawRadialGradient(
            auraGrad,
            startCenter: CGPoint(x: 512, y: f * (1.0 - auraCY)), startRadius: 0,
            endCenter: CGPoint(x: 512, y: 512), endRadius: 540,
            options: [.drawsBeforeStartLocation, .drawsAfterEndLocation]
        )
    }

    let fg = rasterizeVectorOrRaster(sourcePath, size: size)
    let wideR = CGFloat((cfg["bloomWideRadius"] as? NSNumber)?.doubleValue ?? 0.0)
    let wideA = CGFloat((cfg["bloomWideAlpha"] as? NSNumber)?.doubleValue ?? 0.0)
    if wideR > 0 && wideA > 0 {
        let wideGlow = gaussianBlur(fg, radius: wideR)
        ctx.saveGState()
        ctx.setBlendMode(.screen)
        ctx.setAlpha(wideA)
        ctx.draw(wideGlow, in: CGRect(x: 0, y: 0, width: f, height: f))
        ctx.restoreGState()
    }

    let tightR = CGFloat((cfg["bloomTightRadius"] as? NSNumber)?.doubleValue ?? 0.0)
    let tightA = CGFloat((cfg["bloomTightAlpha"] as? NSNumber)?.doubleValue ?? 0.0)
    if tightR > 0 && tightA > 0 {
        let tightGlow = gaussianBlur(fg, radius: tightR)
        ctx.saveGState()
        ctx.setBlendMode(.screen)
        ctx.setAlpha(tightA)
        ctx.draw(tightGlow, in: CGRect(x: 0, y: 0, width: f, height: f))
        ctx.restoreGState()
    }

    ctx.draw(fg, in: CGRect(x: 0, y: 0, width: f, height: f))
    return ctx.makeImage()!
}

func renderTinted(monoSvgPath: String) -> CGImage {
    let size = 1024
    let f = CGFloat(size)
    let ctx = makeContext(width: size, height: size, opaque: true)
    ctx.setFillColor(RGB("#000000").cgColor())
    ctx.fill(CGRect(x: 0, y: 0, width: f, height: f))
    let fg = rasterizeVectorOrRaster(monoSvgPath, size: size)
    ctx.draw(fg, in: CGRect(x: 0, y: 0, width: f, height: f))
    return ctx.makeImage()!
}

func resizeOpaque(_ image: CGImage, size: Int) -> CGImage {
    let ctx = makeContext(width: size, height: size, opaque: true)
    ctx.draw(image, in: CGRect(x: 0, y: 0, width: size, height: size))
    return ctx.makeImage()!
}

func renderLaunchLogo(_ master: CGImage, size: Int, rimHex: String, rimAlpha: CGFloat) -> CGImage {
    let ctx = makeContext(width: size, height: size, opaque: false)
    let f = CGFloat(size)
    let rect = CGRect(x: 0, y: 0, width: f, height: f)
    let squircle = RoundedRectangle(cornerRadius: f * 0.2237, style: .continuous).path(in: rect).cgPath
    ctx.saveGState()
    ctx.addPath(squircle)
    ctx.clip()
    ctx.draw(master, in: rect)
    ctx.restoreGState()

    let inset = max(1.0, f * 0.006)
    let rimRect = rect.insetBy(dx: inset / 2.0, dy: inset / 2.0)
    let rimPath = RoundedRectangle(cornerRadius: rimRect.width * 0.2237, style: .continuous).path(in: rimRect).cgPath
    ctx.saveGState()
    ctx.addPath(rimPath)
    ctx.setStrokeColor(RGB(rimHex).cgColor(alpha: rimAlpha))
    ctx.setLineWidth(inset)
    ctx.strokePath()
    ctx.restoreGState()
    return ctx.makeImage()!
}

func savePNG(_ image: CGImage, to path: String, opaque: Bool) {
    let url = URL(fileURLWithPath: path)
    try? FileManager.default.createDirectory(at: url.deletingLastPathComponent(), withIntermediateDirectories: true)
    let outImg: CGImage
    if opaque {
        let ctx = makeContext(width: image.width, height: image.height, opaque: true)
        ctx.draw(image, in: CGRect(x: 0, y: 0, width: image.width, height: image.height))
        outImg = ctx.makeImage()!
    } else {
        outImg = image
    }
    guard let dest = CGImageDestinationCreateWithURL(url as CFURL, UTType.png.identifier as CFString, 1, nil) else {
        fatalError("Cannot create PNG destination: \(path)")
    }
    CGImageDestinationAddImage(dest, outImg, nil)
    guard CGImageDestinationFinalize(dest) else {
        fatalError("Cannot write PNG: \(path)")
    }
}

let jobPath = CommandLine.arguments[1]
let data = try Data(contentsOf: URL(fileURLWithPath: jobPath))
let job = try JSONSerialization.jsonObject(with: data) as! [String: Any]
let root = job["repoRoot"] as! String
let spec = job["spec"] as! [String: Any]
let canvas = spec["canvas"] as! [String: Any]

let defaultImg = compositeMaster(
    sourcePath: job["defaultSource"] as! String,
    isPreRenderedPng: job["defaultIsPng"] as! Bool,
    cfg: canvas["default"] as! [String: Any]
)
let darkImg = compositeMaster(
    sourcePath: job["darkSource"] as! String,
    isPreRenderedPng: job["darkIsPng"] as! Bool,
    cfg: canvas["dark"] as! [String: Any]
)
let tintedImg = renderTinted(monoSvgPath: job["monoSvg"] as! String)

let iosAppIcon = "\(root)/apps/ios/App/Resources/Assets.xcassets/AppIcon.appiconset"
savePNG(defaultImg, to: "\(iosAppIcon)/AppIcon.png", opaque: true)
savePNG(darkImg, to: "\(iosAppIcon)/AppIcon-Dark.png", opaque: true)
savePNG(tintedImg, to: "\(iosAppIcon)/AppIcon-Tinted.png", opaque: true)

let iosPreview = "\(root)/apps/ios/App/Resources/Assets.xcassets/AntigravityAppIconPreview.imageset"
savePNG(resizeOpaque(defaultImg, size: 128), to: "\(iosPreview)/AntigravityAppIconPreview@2x.png", opaque: true)
savePNG(resizeOpaque(defaultImg, size: 192), to: "\(iosPreview)/AntigravityAppIconPreview@3x.png", opaque: true)

let launchDir = "\(root)/apps/ios/App/Resources/Assets.xcassets/LaunchLogo.imageset"
let rimHex = (canvas["launchLogoRimColor"] as? String) ?? "#C6DCFF"
let rimAlpha = CGFloat((canvas["launchLogoRimAlpha"] as? NSNumber)?.doubleValue ?? 0.22)
savePNG(renderLaunchLogo(defaultImg, size: 160, rimHex: rimHex, rimAlpha: rimAlpha), to: "\(launchDir)/LaunchLogo@2x.png", opaque: false)
savePNG(renderLaunchLogo(defaultImg, size: 240, rimHex: rimHex, rimAlpha: rimAlpha), to: "\(launchDir)/LaunchLogo@3x.png", opaque: false)

let watchIcon = "\(root)/apps/ios/Watch/Resources/Assets.xcassets/AppIcon.appiconset/AppIcon.png"
savePNG(defaultImg, to: watchIcon, opaque: true)

let androidRes = "\(root)/apps/android/app/src/main/res"
for (folder, px) in [("mipmap-mdpi", 48), ("mipmap-hdpi", 72), ("mipmap-xhdpi", 96), ("mipmap-xxhdpi", 144), ("mipmap-xxxhdpi", 192)] {
    let resized = resizeOpaque(defaultImg, size: px)
    savePNG(resized, to: "\(androidRes)/\(folder)/ic_launcher.png", opaque: true)
    savePNG(resized, to: "\(androidRes)/\(folder)/ic_launcher_round.png", opaque: true)
}
savePNG(resizeOpaque(defaultImg, size: 192), to: "\(androidRes)/drawable-nodpi/ic_brand_badge.png", opaque: true)
savePNG(resizeOpaque(defaultImg, size: 512), to: "\(root)/docs/store/google-play/ic_play_store_512.png", opaque: true)
print("[OK] macOS native Swift renderer exported all 20 raster PNG targets")
"""


def render_rasters_macos(repo_root: Path, brand_dir: Path, spec: dict[str, Any]) -> None:
    sources = spec["sources"]
    color_png = brand_dir / sources.get("colorPngOverride", "app-icon.png")
    color_svg = brand_dir / sources["colorSvg"]
    dark_png = brand_dir / sources.get("darkPngOverride", "app-icon-dark.png")
    dark_svg = brand_dir / sources.get("darkSvgOverride", "app-icon-dark.svg")
    mono_svg = brand_dir / sources["monochromeSvg"]

    default_is_png = color_png.is_file()
    default_source = str(color_png if default_is_png else color_svg)
    if dark_png.is_file():
        dark_is_png, dark_source = True, str(dark_png)
    elif dark_svg.is_file():
        dark_is_png, dark_source = False, str(dark_svg)
    else:
        dark_is_png, dark_source = default_is_png, default_source

    with tempfile.TemporaryDirectory(prefix="pocketagy-icons-") as tmpdir:
        tmp = Path(tmpdir)
        swift_file = tmp / "render.swift"
        job_file = tmp / "job.json"
        swift_file.write_text(MACOS_SWIFT_RENDERER, encoding="utf-8")
        job_file.write_text(
            json.dumps(
                {
                    "repoRoot": str(repo_root),
                    "spec": spec,
                    "defaultSource": default_source,
                    "defaultIsPng": default_is_png,
                    "darkSource": dark_source,
                    "darkIsPng": dark_is_png,
                    "monoSvg": str(mono_svg),
                }
            ),
            encoding="utf-8",
        )
        cmd = [
            "swift",
            "-module-cache-path",
            "/tmp/pocketagy-swift-modcache",
            str(swift_file),
            str(job_file),
        ]
        subprocess.run(cmd, check=True)


def render_rasters_chromium(repo_root: Path, brand_dir: Path, spec: dict[str, Any]) -> None:
    from PIL import Image  # type: ignore
    from wsproto import ConnectionType, WSConnection  # type: ignore
    from wsproto.events import AcceptConnection, Message, Ping, Request  # type: ignore

    chromium_bin = None
    for candidate in ("chromium", "chromium-browser", "google-chrome"):
        path = shutil.which(candidate)
        if path:
            chromium_bin = path
            break
    if not chromium_bin:
        raise RuntimeError("No supported raster backend found (requires macOS Swift or Linux Headless Chromium + Pillow)")

    def capture(html: str, size: int = 1024) -> Any:
        with socket.socket(socket.AF_INET, socket.SOCK_STREAM) as s:
            s.bind(("127.0.0.1", 0))
            port = s.getsockname()[1]
        proc = subprocess.Popen(
            [
                chromium_bin,
                "--headless",
                "--no-sandbox",
                "--disable-gpu",
                "--hide-scrollbars",
                "--disable-dev-shm-usage",
                f"--remote-debugging-port={port}",
                "about:blank",
            ],
            stdout=subprocess.DEVNULL,
            stderr=subprocess.DEVNULL,
        )
        sock = None
        try:
            ws_url = None
            for _ in range(60):
                try:
                    targets = json.loads(urllib.request.urlopen(f"http://127.0.0.1:{port}/json/list", timeout=1).read())
                    for t in targets:
                        if t.get("type") == "page" and t.get("webSocketDebuggerUrl"):
                            ws_url = t["webSocketDebuggerUrl"]
                            break
                    if ws_url:
                        break
                except Exception:
                    time.sleep(0.1)
            if not ws_url:
                raise RuntimeError("Failed to attach to Headless Chromium CDP target")
            parsed = urlparse(ws_url)
            sock = socket.create_connection((parsed.hostname, parsed.port), timeout=15)
            ws = WSConnection(ConnectionType.CLIENT)
            target_path = parsed.path + (f"?{parsed.query}" if parsed.query else "")
            sock.sendall(ws.send(Request(host=f"{parsed.hostname}:{parsed.port}", target=target_path)))
            accepted = False
            while not accepted:
                ws.receive_data(sock.recv(65536))
                for ev in ws.events():
                    if isinstance(ev, AcceptConnection):
                        accepted = True
            msg_id = 0
            rx_buf = ""

            def cdp(method: str, params: dict[str, Any] | None = None) -> dict[str, Any]:
                nonlocal msg_id, rx_buf
                msg_id += 1
                req_id = msg_id
                sock.sendall(ws.send(Message(data=json.dumps({"id": req_id, "method": method, "params": params or {}}))))
                while True:
                    for ev in ws.events():
                        if isinstance(ev, Ping):
                            sock.sendall(ws.send(ev.response()))
                        elif isinstance(ev, Message):
                            rx_buf += ev.data
                            if ev.message_finished:
                                raw = rx_buf
                                rx_buf = ""
                                resp = json.loads(raw)
                                if resp.get("id") == req_id:
                                    if "error" in resp:
                                        raise RuntimeError(f"CDP {method} error: {resp['error']}")
                                    return resp.get("result", {})
                    ws.receive_data(sock.recv(65536))

            cdp("Page.enable")
            cdp("Emulation.setDeviceMetricsOverride", {"width": size, "height": size, "deviceScaleFactor": 1, "mobile": False})
            frame_id = cdp("Page.getFrameTree")["frameTree"]["frame"]["id"]
            cdp("Page.setDocumentContent", {"frameId": frame_id, "html": html})
            time.sleep(0.15)
            shot = cdp("Page.captureScreenshot", {"format": "png", "clip": {"x": 0, "y": 0, "width": size, "height": size, "scale": 1}})
            return Image.open(io.BytesIO(base64.b64decode(shot["data"]))).convert("RGB")
        finally:
            if sock:
                try:
                    sock.close()
                except Exception:
                    pass
            proc.terminate()
            try:
                proc.wait(timeout=5)
            except Exception:
                proc.kill()

    def build_html(svg_text: str, cfg: dict[str, Any]) -> str:
        aura_r, aura_g, aura_b = [round(v * 255) for v in hex_to_rgb_floats(cfg["auraColor"])]
        mid_r, mid_g, mid_b = [round(v * 255) for v in hex_to_rgb_floats(cfg["auraMidColor"])]
        cy_pct = cfg.get("auraCenterY", 0.476) * 100.0
        blur_px = cfg.get("bloomTightRadius", 10.0)
        return f"""<!DOCTYPE html><html><head><meta charset="utf-8"/><style>
* {{ box-sizing: border-box; margin: 0; padding: 0; }}
html, body {{
  width: 1024px; height: 1024px; overflow: hidden;
  background:
    radial-gradient(circle at 50% {cy_pct:.1f}%, rgba({aura_r},{aura_g},{aura_b},{cfg['auraAlpha']}) 0%, rgba({mid_r},{mid_g},{mid_b},{cfg['auraMidAlpha']}) 36%, transparent 64%),
    linear-gradient(180deg, {cfg['gradientTop']} 0%, {cfg['gradientMid']} 52%, {cfg['gradientBottom']} 100%);
  position: relative;
}}
.glow {{ position: absolute; inset: 0; filter: blur({blur_px * 2.2:.1f}px); opacity: {cfg.get('bloomWideAlpha', 0.5)}; mix-blend-mode: screen; }}
.core {{ position: absolute; inset: 0; }}
svg {{ width: 1024px; height: 1024px; display: block; }}
</style></head><body><div class="glow">{svg_text}</div><div class="core">{svg_text}</div></body></html>"""

    sources = spec["sources"]
    color_svg = (brand_dir / sources["colorSvg"]).read_text(encoding="utf-8")
    mono_svg = (brand_dir / sources["monochromeSvg"]).read_text(encoding="utf-8")

    default_img = capture(build_html(color_svg, spec["canvas"]["default"]))
    dark_img = capture(build_html(color_svg, spec["canvas"]["dark"]))
    tinted_img = capture(
        f'<!DOCTYPE html><html><body style="margin:0;width:1024px;height:1024px;background:#000">{mono_svg}</body></html>'
    )

    appicon_dir = repo_root / "apps" / "ios" / "App" / "Resources" / "Assets.xcassets" / "AppIcon.appiconset"
    preview_dir = repo_root / "apps" / "ios" / "App" / "Resources" / "Assets.xcassets" / "AntigravityAppIconPreview.imageset"
    watch_dir = repo_root / "apps" / "ios" / "Watch" / "Resources" / "Assets.xcassets" / "AppIcon.appiconset"
    default_img.save(appicon_dir / "AppIcon.png", format="PNG", optimize=True)
    dark_img.save(appicon_dir / "AppIcon-Dark.png", format="PNG", optimize=True)
    tinted_img.save(appicon_dir / "AppIcon-Tinted.png", format="PNG", optimize=True)
    default_img.save(watch_dir / "AppIcon.png", format="PNG", optimize=True)
    default_img.resize((128, 128), Image.Resampling.LANCZOS).save(preview_dir / "AntigravityAppIconPreview@2x.png", format="PNG", optimize=True)
    default_img.resize((192, 192), Image.Resampling.LANCZOS).save(preview_dir / "AntigravityAppIconPreview@3x.png", format="PNG", optimize=True)

    android_res = repo_root / "apps" / "android" / "app" / "src" / "main" / "res"
    for folder, size in (("mipmap-mdpi", 48), ("mipmap-hdpi", 72), ("mipmap-xhdpi", 96), ("mipmap-xxhdpi", 144), ("mipmap-xxxhdpi", 192)):
        r = default_img.resize((size, size), Image.Resampling.LANCZOS)
        r.save(android_res / folder / "ic_launcher.png", format="PNG", optimize=True)
        r.save(android_res / folder / "ic_launcher_round.png", format="PNG", optimize=True)
    default_img.resize((192, 192), Image.Resampling.LANCZOS).save(android_res / "drawable-nodpi" / "ic_brand_badge.png", format="PNG", optimize=True)
    default_img.resize((512, 512), Image.Resampling.LANCZOS).save(repo_root / "docs" / "store" / "google-play" / "ic_play_store_512.png", format="PNG", optimize=True)
    print("[OK] Headless Chromium backend exported raster PNG targets")


# ---------------------------------------------------------------------------
# Entrypoint & Drift Checker
# ---------------------------------------------------------------------------

EXPECTED_RASTER_OUTPUTS = [
    "apps/ios/App/Resources/Assets.xcassets/AppIcon.appiconset/AppIcon.png",
    "apps/ios/App/Resources/Assets.xcassets/AppIcon.appiconset/AppIcon-Dark.png",
    "apps/ios/App/Resources/Assets.xcassets/AppIcon.appiconset/AppIcon-Tinted.png",
    "apps/ios/App/Resources/Assets.xcassets/AntigravityAppIconPreview.imageset/AntigravityAppIconPreview@2x.png",
    "apps/ios/App/Resources/Assets.xcassets/AntigravityAppIconPreview.imageset/AntigravityAppIconPreview@3x.png",
    "apps/ios/App/Resources/Assets.xcassets/LaunchLogo.imageset/LaunchLogo@2x.png",
    "apps/ios/App/Resources/Assets.xcassets/LaunchLogo.imageset/LaunchLogo@3x.png",
    "apps/ios/Watch/Resources/Assets.xcassets/AppIcon.appiconset/AppIcon.png",
    "apps/android/app/src/main/res/mipmap-mdpi/ic_launcher.png",
    "apps/android/app/src/main/res/mipmap-mdpi/ic_launcher_round.png",
    "apps/android/app/src/main/res/mipmap-hdpi/ic_launcher.png",
    "apps/android/app/src/main/res/mipmap-hdpi/ic_launcher_round.png",
    "apps/android/app/src/main/res/mipmap-xhdpi/ic_launcher.png",
    "apps/android/app/src/main/res/mipmap-xhdpi/ic_launcher_round.png",
    "apps/android/app/src/main/res/mipmap-xxhdpi/ic_launcher.png",
    "apps/android/app/src/main/res/mipmap-xxhdpi/ic_launcher_round.png",
    "apps/android/app/src/main/res/mipmap-xxxhdpi/ic_launcher.png",
    "apps/android/app/src/main/res/mipmap-xxxhdpi/ic_launcher_round.png",
    "apps/android/app/src/main/res/drawable-nodpi/ic_brand_badge.png",
    "docs/store/google-play/ic_play_store_512.png",
]


def compute_deterministic_outputs(repo_root: Path, brand_dir: Path, spec: dict[str, Any]) -> dict[Path, str]:
    sources = spec["sources"]
    color_svg = brand_dir / sources["colorSvg"]
    mono_svg = brand_dir / sources["monochromeSvg"]
    safe_scale = float(spec["canvas"].get("androidAdaptiveSafeScale", 0.7373))
    adaptive_box = 102.4 * safe_scale

    themes_v31 = repo_root / "apps" / "android" / "app" / "src" / "main" / "res" / "values-v31" / "themes.xml"

    return {
        repo_root / "apps" / "android" / "app" / "src" / "main" / "res" / "drawable" / "ic_launcher_background.xml": (
            generate_android_background_xml(spec)
        ),
        repo_root / "apps" / "android" / "app" / "src" / "main" / "res" / "drawable" / "ic_launcher_foreground.xml": (
            generate_android_foreground_xml(color_svg, mono_svg, spec)
        ),
        repo_root / "apps" / "android" / "app" / "src" / "main" / "res" / "drawable" / "ic_launcher_monochrome.xml": (
            generate_android_monochrome_xml(
                mono_svg,
                viewport_dp=108,
                safe_box_dp=adaptive_box,
                min_stroke_dp=2.2,
                header_comment="Android 13+ Material You Monochrome Adaptive Icon Layer",
            )
        ),
        repo_root / "apps" / "android" / "core-platform" / "src" / "main" / "res" / "drawable" / "ic_stat_brand.xml": (
            generate_android_monochrome_xml(
                mono_svg,
                viewport_dp=24,
                safe_box_dp=20.0,
                min_stroke_dp=1.85,
                header_comment="Android Status Bar & Live Update Notification Monochrome Brand Icon (24dp)",
            )
        ),
        themes_v31: update_android_splash_theme(
            themes_v31,
            spec["canvas"]["androidSplashIconBackground"],
        ),
        repo_root / "apps" / "ios" / "SharedUI" / "Brand" / "AntigravityBrandMark.swift": (
            generate_apple_swift_brand_mark(mono_svg, spec)
        ),
    }


def main() -> int:
    parser = argparse.ArgumentParser(description="Sync all Pocket AGY brand icon assets from assets/brand/.")
    parser.add_argument(
        "--check",
        action="store_true",
        help="Verify all generated vector/Swift/XML outputs are in sync with assets/brand/ without writing files.",
    )
    parser.add_argument(
        "--vectors-only",
        action="store_true",
        help="Regenerate only deterministic XML/Swift outputs (skip raster PNG rendering).",
    )
    args = parser.parse_args()

    repo_root = Path(__file__).resolve().parent.parent
    brand_dir = repo_root / "assets" / "brand"
    spec_path = brand_dir / "icon-spec.json"
    if not spec_path.is_file():
        print(f"[ERROR] Missing single source of truth spec: {spec_path}", file=sys.stderr)
        return 1

    spec = json.loads(spec_path.read_text(encoding="utf-8"))
    generated = compute_deterministic_outputs(repo_root, brand_dir, spec)

    if args.check:
        drifted: list[str] = []
        for target, expected in generated.items():
            if not target.is_file() or target.read_text(encoding="utf-8") != expected:
                drifted.append(str(target.relative_to(repo_root)))
        missing_rasters = [
            rel for rel in EXPECTED_RASTER_OUTPUTS if not (repo_root / rel).is_file()
        ]
        if drifted or missing_rasters:
            if drifted:
                print("[DRIFT] Out-of-sync generated brand assets (run `python3 scripts/render-brand-icons.py`):", file=sys.stderr)
                for p in drifted:
                    print(f"  - {p}", file=sys.stderr)
            if missing_rasters:
                print("[MISSING] Required raster icon outputs missing:", file=sys.stderr)
                for p in missing_rasters:
                    print(f"  - {p}", file=sys.stderr)
            return 1
        print(f"[OK] Brand icon SSOT verified: {len(generated)} generated vector/Swift targets + {len(EXPECTED_RASTER_OUTPUTS)} rasters in sync with assets/brand/")
        return 0

    for target, content in generated.items():
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_text(content, encoding="utf-8")
        print(f"[OK] Synced {target.relative_to(repo_root)}")

    if not args.vectors_only:
        if platform.system() == "Darwin" and shutil.which("swift"):
            render_rasters_macos(repo_root, brand_dir, spec)
        else:
            render_rasters_chromium(repo_root, brand_dir, spec)

    return 0


if __name__ == "__main__":
    raise SystemExit(main())
