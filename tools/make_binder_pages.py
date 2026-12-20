"""Genera fotos sintéticas de páginas de carpeta (3×3 cartas en fundas) a partir de los
escaneos de Scryfall ya descargados, para medir el reconocimiento de varias cartas a la vez.

Uso:
    tools/.venv/Scripts/python.exe tools/make_binder_pages.py [--pages 20] [--seed 1]

Salida: testset/binder/page_NNN.jpg + testset/binder/labels.csv (una fila por carta,
con su fila y columna en la página).
"""

import argparse
import csv
import math
import os
import random
import sqlite3
import sys

import numpy as np
from PIL import Image, ImageDraw, ImageFilter

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import make_testset as mt  # noqa: E402
from build_catalog import OUT_PATH as CATALOG, ROOT  # noqa: E402

# Foto de móvil de 12 MP en vertical.
W, H = 3000, 4000
CARD_MM = (63, 88)
GAP_MM = 4  # bolsillos de la funda: separación entre cartas


def cached_cards(rng):
    db = sqlite3.connect(CATALOG)
    ids = {f[:-4] for f in os.listdir(mt.CACHE_DIR) if f.endswith(".png")}
    rows = db.execute(
        "SELECT id, name, set_code, collector_number, released_at FROM cards WHERE promo = 0 AND lang = 'en'"
    ).fetchall()
    rows = [r for r in rows if r[0] in ids]
    rng.shuffle(rows)
    return rows


def era(released):
    if released >= "2023":
        return "nuevo_2023"
    if released >= "2014-07":
        return "m15_2022"
    if released >= "2003-07":
        return "2003_2014"
    return "antigua"


def page(cards, hard, rng):
    """Página 3×3 (con huecos vacíos a veces) en una funda, fotografiada con algo de perspectiva."""
    cols, rows = 3, 3
    page_w_mm = cols * CARD_MM[0] + (cols + 1) * GAP_MM
    page_h_mm = rows * CARD_MM[1] + (rows + 1) * GAP_MM
    fill = rng.uniform(0.80, 0.95) if hard else rng.uniform(0.88, 0.97)
    mm = min(W * fill / page_w_mm, H * fill / page_h_mm)
    pw, ph = int(page_w_mm * mm), int(page_h_mm * mm)

    # La hoja: fondo oscuro de la carpeta y las cartas en su sitio.
    sheet = Image.new("RGB", (pw, ph), tuple(rng.randint(10, 60) for _ in range(3)))
    placed = []
    for i, card in enumerate(cards):
        if card is None:
            continue
        r, c = divmod(i, cols)
        img = mt.scan(card[0])
        cw, ch = int(CARD_MM[0] * mm), int(CARD_MM[1] * mm)
        img = img.resize((cw, ch), Image.LANCZOS)
        # Cada carta un poco torcida dentro de su bolsillo.
        img = img.rotate(rng.uniform(-1.5, 1.5), Image.BICUBIC, expand=False)
        x = int((GAP_MM + c * (CARD_MM[0] + GAP_MM)) * mm + rng.uniform(-1, 1) * mm)
        y = int((GAP_MM + r * (CARD_MM[1] + GAP_MM)) * mm + rng.uniform(-1, 1) * mm)
        sheet.paste(img, (x, y), img)
        placed.append((r, c, card))
    # Costuras de los bolsillos: líneas claras del plástico.
    d = ImageDraw.Draw(sheet)
    for c in range(cols + 1):
        x = int((c * (CARD_MM[0] + GAP_MM) + GAP_MM / 2) * mm)
        d.line([(x, 0), (x, ph)], fill=(150, 150, 150), width=max(2, int(mm * 0.4)))
    for r in range(rows + 1):
        y = int((r * (CARD_MM[1] + GAP_MM) + GAP_MM / 2) * mm)
        d.line([(0, y), (pw, y)], fill=(150, 150, 150), width=max(2, int(mm * 0.4)))

    # Mesa + perspectiva de toda la hoja.
    mt.CANVAS_W, mt.CANVAS_H = W, H
    bg = mt.background(rng)
    cx = W / 2 + rng.uniform(-0.02, 0.02) * W
    cy = H / 2 + rng.uniform(-0.02, 0.02) * H
    angle = math.radians(rng.uniform(-4, 4) if hard else rng.uniform(-1.5, 1.5))
    jitter = (0.04 if hard else 0.015) * pw
    corners = []
    for dx, dy in [(-pw / 2, -ph / 2), (pw / 2, -ph / 2), (pw / 2, ph / 2), (-pw / 2, ph / 2)]:
        x = cx + dx * math.cos(angle) - dy * math.sin(angle) + rng.uniform(-jitter, jitter)
        y = cy + dx * math.sin(angle) + dy * math.cos(angle) + rng.uniform(-jitter, jitter)
        corners.append((x, y))
    src = [(0, 0), (pw, 0), (pw, ph), (0, ph)]
    rgba = sheet.convert("RGBA")
    warped = rgba.transform((W, H), Image.PERSPECTIVE, mt.perspective_coeffs(src, corners), Image.BICUBIC)
    bg.paste(warped, (0, 0), warped)

    # Brillo de la funda: una banda clara ancha y suave.
    a = mt.lighting(bg, hard, rng)
    if rng.random() < (0.6 if hard else 0.3):
        yy, xx = np.mgrid[0:H, 0:W].astype(np.float32)
        t = rng.uniform(0, math.pi)
        dist = (xx - rng.uniform(0.2, 0.8) * W) * math.cos(t) + (yy - rng.uniform(0.2, 0.8) * H) * math.sin(t)
        a += np.exp(-(dist / rng.uniform(80, 250)) ** 2)[:, :, None] * rng.uniform(30, 90)
    return mt.sensor(a, hard, rng), placed


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--pages", type=int, default=20)
    ap.add_argument("--seed", type=int, default=1)
    ap.add_argument("--hard-ratio", type=float, default=0.3)
    ap.add_argument("--out", default="binder")
    args = ap.parse_args()
    rng = random.Random(args.seed)
    pool = cached_cards(rng)
    out_dir = os.path.join(ROOT, "testset", args.out)
    os.makedirs(out_dir, exist_ok=True)
    with open(os.path.join(out_dir, "labels.csv"), "w", newline="", encoding="utf-8") as f:
        w = csv.writer(f)
        w.writerow(["file", "row", "col", "card_id", "name", "set_code", "collector_number", "group", "difficulty"])
        for p in range(args.pages):
            hard = rng.random() < args.hard_ratio
            cards = [pool.pop() for _ in range(9)]
            if rng.random() < 0.25:  # algún bolsillo vacío
                cards[rng.randrange(9)] = None
            data, placed = page(cards, hard, rng)
            fname = f"page_{p:03d}.jpg"
            with open(os.path.join(out_dir, fname), "wb") as out:
                out.write(data)
            for r, c, (cid, name, s, n, rel) in placed:
                w.writerow([fname, r, c, cid, name, s, n, era(rel), "dificil" if hard else "normal"])
            print(f"\r{p + 1}/{args.pages}", end="", flush=True)
    print(f"\nGeneradas {args.pages} páginas en {out_dir}")


if __name__ == "__main__":
    main()
