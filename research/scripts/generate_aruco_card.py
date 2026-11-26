#!/usr/bin/env python3
"""Printable ArUco card for MUAC-Scan card mode (spec §2.5, T0.6).

- Marker: dictionary DICT_4X4_50, id 0 (MeasurementConfig.Card), 50 mm side (black border included).
- White quiet zone around the marker (needed for detection).
- 100 mm control ruler with millimetre ticks, plus a 50 mm square outline, to check that the
  printer did not rescale the page. Print at 100 % ("actual size"), never "fit to page".

Usage:
    python research/scripts/generate_aruco_card.py --out docs/carte_aruco_50mm.pdf
"""
from __future__ import annotations

import argparse
from pathlib import Path

import cv2
import numpy as np
from reportlab.lib.pagesizes import A4
from reportlab.lib.units import mm
from reportlab.pdfgen import canvas

MARKER_SIDE_MM = 50.0
MARKER_ID = 0
DICTIONARY = cv2.aruco.DICT_4X4_50


def marker_bits(marker_id: int) -> np.ndarray:
    """Returns the marker as a (6×6) array of 0/1 cells (4×4 payload + 1-cell black border)."""
    dictionary = cv2.aruco.getPredefinedDictionary(DICTIONARY)
    cells = 4 + 2
    img = cv2.aruco.generateImageMarker(dictionary, marker_id, cells * 10)
    # Sample the centre of each 10×10 cell.
    return (img[5::10, 5::10] > 127).astype(np.uint8)


def draw_marker(c: canvas.Canvas, x_mm: float, y_mm: float, side_mm: float, bits: np.ndarray) -> None:
    n = bits.shape[0]
    cell = side_mm / n
    # Solid black square first, then white cells: avoids hairline seams between black cells.
    c.setFillColorRGB(0, 0, 0)
    c.rect(x_mm * mm, y_mm * mm, side_mm * mm, side_mm * mm, stroke=0, fill=1)
    c.setFillColorRGB(1, 1, 1)
    for r in range(n):
        for col in range(n):
            if bits[r, col] == 1:  # white cell
                # PDF origin is bottom-left; row 0 is the top of the marker.
                c.rect((x_mm + col * cell) * mm, (y_mm + side_mm - (r + 1) * cell) * mm, cell * mm, cell * mm, stroke=0, fill=1)


def draw_ruler(c: canvas.Canvas, x_mm: float, y_mm: float, length_mm: int = 100) -> None:
    c.setLineWidth(0.3)
    c.line(x_mm * mm, y_mm * mm, (x_mm + length_mm) * mm, y_mm * mm)
    for i in range(length_mm + 1):
        h = 5 if i % 10 == 0 else (3.5 if i % 5 == 0 else 2)
        c.line((x_mm + i) * mm, y_mm * mm, (x_mm + i) * mm, (y_mm + h) * mm)
        if i % 10 == 0:
            c.setFont("Helvetica", 7)
            c.drawCentredString((x_mm + i) * mm, (y_mm + 6.5) * mm, str(i // 10))
    c.setFont("Helvetica", 7)
    c.drawString((x_mm + length_mm + 2) * mm, (y_mm + 0.5) * mm, "cm")


def build(out: Path) -> None:
    c = canvas.Canvas(str(out), pagesize=A4)
    page_w, page_h = A4[0] / mm, A4[1] / mm
    c.setTitle("MUAC-Scan - carte ArUco 50 mm")

    c.setFont("Helvetica-Bold", 14)
    c.drawCentredString(page_w / 2 * mm, (page_h - 20) * mm, "MUAC-Scan — carte de référence (mode carte)")
    c.setFont("Helvetica", 9)
    lines = [
        "IMPRIMER À 100 % (taille réelle). Ne pas cocher « ajuster à la page ».",
        "Vérifier avec une vraie règle : la règle ci-dessous doit mesurer exactement 10 cm et le carré noir 5 cm.",
        "Si ce n'est pas le cas, ne pas utiliser la carte : réimprimer avec la bonne échelle.",
        f"Marqueur ArUco DICT_4X4_50, identifiant {MARKER_ID}, côté {MARKER_SIDE_MM:.0f} mm.",
        "Utilisation : poser la carte à plat contre le bras gauche, dans le même plan, bien visible.",
    ]
    for i, t in enumerate(lines):
        c.drawCentredString(page_w / 2 * mm, (page_h - 30 - 5 * i) * mm, t)

    bits = marker_bits(MARKER_ID)
    # Card outline (cut line) with a 10 mm white quiet zone around the marker.
    quiet = 10.0
    card = MARKER_SIDE_MM + 2 * quiet
    cx0 = (page_w - card) / 2
    cy0 = page_h - 70 - card
    c.setDash(3, 3)
    c.setLineWidth(0.3)
    c.rect(cx0 * mm, cy0 * mm, card * mm, card * mm, stroke=1, fill=0)
    c.setDash()
    draw_marker(c, cx0 + quiet, cy0 + quiet, MARKER_SIDE_MM, bits)
    c.setFont("Helvetica", 7)
    c.drawCentredString(page_w / 2 * mm, (cy0 - 4) * mm, "découper le long des pointillés")

    # Control ruler.
    ruler_y = cy0 - 25
    draw_ruler(c, (page_w - 100) / 2, ruler_y)
    c.setFont("Helvetica", 8)
    c.drawCentredString(page_w / 2 * mm, (ruler_y - 5) * mm, "Règle de contrôle : 10 cm")

    # Second marker copy (spare).
    c.setFont("Helvetica", 8)
    c.drawCentredString(page_w / 2 * mm, (ruler_y - 20) * mm, "Carte de rechange")
    cy1 = ruler_y - 25 - card
    c.setDash(3, 3)
    c.rect(cx0 * mm, cy1 * mm, card * mm, card * mm, stroke=1, fill=0)
    c.setDash()
    draw_marker(c, cx0 + quiet, cy1 + quiet, MARKER_SIDE_MM, bits)

    c.setFont("Helvetica", 7)
    c.drawCentredString(page_w / 2 * mm, 12 * mm, "SupNum — MUAC-Scan — outil de dépistage en cours de validation")
    c.showPage()
    c.save()


def self_check(out_png: Path | None = None) -> None:
    """Renders the marker and checks that OpenCV detects id MARKER_ID (sanity test)."""
    bits = marker_bits(MARKER_ID)
    cell = 20
    img = np.full(((bits.shape[0] + 4) * cell,) * 2, 255, np.uint8)
    for r in range(bits.shape[0]):
        for col in range(bits.shape[1]):
            if bits[r, col] == 0:
                img[(r + 2) * cell:(r + 3) * cell, (col + 2) * cell:(col + 3) * cell] = 0
    detector = cv2.aruco.ArucoDetector(cv2.aruco.getPredefinedDictionary(DICTIONARY), cv2.aruco.DetectorParameters())
    corners, ids, _ = detector.detectMarkers(img)
    # Shapes differ between OpenCV 4.x ((N,1) ids, (1,4,2) corners) and 5.x: flatten both.
    assert ids is not None and int(np.asarray(ids).ravel()[0]) == MARKER_ID, f"marker not detected: {ids}"
    quad = np.asarray(corners[0]).reshape(-1, 2)
    side = np.mean([np.linalg.norm(quad[i] - quad[(i + 1) % 4]) for i in range(4)])
    expected = bits.shape[0] * cell
    assert abs(side - expected) < 2.0, f"side {side} px != {expected} px"
    if out_png:
        cv2.imwrite(str(out_png), img)


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--out", type=Path, default=Path("docs/carte_aruco_50mm.pdf"))
    args = ap.parse_args()
    self_check()
    args.out.parent.mkdir(parents=True, exist_ok=True)
    build(args.out)
    print(f"wrote {args.out} (marker id {MARKER_ID}, {MARKER_SIDE_MM:.0f} mm, detection self-check OK)")


if __name__ == "__main__":
    main()
