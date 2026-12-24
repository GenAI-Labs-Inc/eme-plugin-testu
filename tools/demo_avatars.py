"""Flat illustrated portraits for the demo cohort (no photos of real people): one SVG per person, rendered to a 256px
JPEG data URL with ImageMagick, written where TestUBaseModule.avatarFile reads it.

    avatar_svg(seed, gender, field)  -> SVG text      (field=True: hard hat + hi-vis collar; False: office shirt/blazer)
    write_avatar(server_root, catalog, uid, svg)      -> stores the data URL (needs `magick` on PATH)
"""
import base64
import hashlib
import os
import random
import subprocess

SKIN = ["#8d5a3b", "#9c6644", "#a86f4c", "#b47b56", "#c08a64", "#cd9a74", "#d9ab86", "#e3bc98"]
HAIR = ["#1b1410", "#231a14", "#2e2119", "#3b2a1e", "#4a3527", "#2a2a2a", "#5b4636"]
GREY = ["#8a8580", "#a8a39d"]
BG = ["#e8eef7", "#eaf3ee", "#f6efe4", "#f1eaf4", "#e9f1f3", "#f4ece9", "#eef0e6"]
OFFICE = ["#2f4a6d", "#3d5a80", "#4b5563", "#1f3b57", "#5a3d5c", "#2d5d4f", "#6b4f3a"]
SHIRT = ["#ffffff", "#e6eef8", "#f3f4f6", "#eef6f1"]
HELMET = ["#f5f5f2", "#f7c948", "#f5f5f2", "#3b82c4"]


def avatar_svg(seed, gender, field):
    r = random.Random(seed)
    skin, bg = r.choice(SKIN), r.choice(BG)
    hair = r.choice(GREY) if r.random() < 0.08 else r.choice(HAIR)
    shade = "#00000022"
    parts = [f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 256 256" width="256" height="256">',
             f'<rect width="256" height="256" fill="{bg}"/>']
    # body
    if field:
        vest = r.choice(["#f97316", "#facc15", "#fb923c"])
        parts.append(f'<path d="M28 256 C34 196 78 178 128 178 C178 178 222 196 228 256 Z" fill="#3f4b5b"/>')
        parts.append(f'<path d="M40 256 C46 204 84 186 112 182 L128 230 L144 182 C172 186 210 204 216 256 Z" fill="{vest}"/>')
        parts.append('<path d="M58 228 L198 228 L202 242 L54 242 Z" fill="#e5e7eb" opacity="0.9"/>')
    else:
        coat = r.choice(OFFICE)
        parts.append(f'<path d="M28 256 C34 196 78 178 128 178 C178 178 222 196 228 256 Z" fill="{coat}"/>')
        parts.append(f'<path d="M104 182 L128 236 L152 182 Z" fill="{r.choice(SHIRT)}"/>')
        if gender == "m" and r.random() < 0.6:
            parts.append(f'<path d="M124 196 L132 196 L136 232 L128 242 L120 232 Z" fill="{r.choice(["#7f1d1d", "#1e3a8a", "#374151", "#14532d"])}"/>')
    # neck + head
    parts.append(f'<rect x="110" y="148" width="36" height="40" rx="14" fill="{skin}"/>')
    parts.append(f'<rect x="110" y="160" width="36" height="14" fill="{shade}"/>')
    long_hair = gender == "f" and r.random() < 0.75
    if long_hair and not field:
        parts.append(f'<path d="M70 110 C66 60 96 40 128 40 C160 40 190 60 186 110 L192 196 C170 206 86 206 64 196 Z" fill="{hair}"/>')
    parts.append(f'<ellipse cx="78" cy="118" rx="9" ry="13" fill="{skin}"/><ellipse cx="178" cy="118" rx="9" ry="13" fill="{skin}"/>')
    parts.append(f'<ellipse cx="128" cy="112" rx="50" ry="58" fill="{skin}"/>')
    # hair on top (hidden under a helmet for field roles)
    if not field:
        if gender == "f":
            parts.append(f'<path d="M78 104 C76 64 100 50 128 50 C160 50 182 66 178 104 C164 84 136 74 112 76 C98 80 86 92 78 104 Z" fill="{hair}"/>')
            if not long_hair:
                parts.append(f'<circle cx="128" cy="48" r="18" fill="{hair}"/>')
        else:
            style = r.randrange(3)
            if style == 0:
                parts.append(f'<path d="M78 100 C74 62 100 50 128 50 C158 50 184 62 178 100 C170 80 150 72 128 72 C106 72 86 80 78 100 Z" fill="{hair}"/>')
            elif style == 1:
                parts.append(f'<path d="M78 102 C74 60 104 48 132 50 C162 52 184 70 178 100 C160 76 120 70 96 84 C88 90 82 96 78 102 Z" fill="{hair}"/>')
            else:
                parts.append(f'<path d="M80 96 C80 66 102 54 128 54 C154 54 176 66 176 96 C160 84 96 84 80 96 Z" fill="{hair}"/>')
    else:
        if gender == "f":
            parts.append(f'<path d="M80 110 C78 132 82 150 92 160 L84 116 Z" fill="{hair}"/><path d="M176 110 C178 132 174 150 164 160 L172 116 Z" fill="{hair}"/>')
        helmet = r.choice(HELMET)
        parts.append(f'<path d="M68 96 C68 52 96 36 128 36 C160 36 188 52 188 96 Z" fill="{helmet}"/>')
        parts.append(f'<rect x="58" y="90" width="140" height="12" rx="6" fill="{helmet}"/>')
        parts.append(f'<rect x="58" y="96" width="140" height="6" rx="3" fill="{shade}"/>')
        parts.append(f'<path d="M122 40 L134 40 L134 92 L122 92 Z" fill="{shade}"/>')
    # face
    brow = hair if hair not in GREY else "#5b5551"
    ey = 118
    parts.append(f'<path d="M98 {ey - 14} Q108 {ey - 19} 116 {ey - 14}" stroke="{brow}" stroke-width="4" fill="none" stroke-linecap="round"/>')
    parts.append(f'<path d="M140 {ey - 14} Q148 {ey - 19} 158 {ey - 14}" stroke="{brow}" stroke-width="4" fill="none" stroke-linecap="round"/>')
    parts.append(f'<circle cx="107" cy="{ey}" r="4.5" fill="#1f1a17"/><circle cx="149" cy="{ey}" r="4.5" fill="#1f1a17"/>')
    if r.random() < 0.22:
        parts.append(f'<circle cx="107" cy="{ey}" r="13" stroke="#2b2b2b" stroke-width="3" fill="none"/>'
                     f'<circle cx="149" cy="{ey}" r="13" stroke="#2b2b2b" stroke-width="3" fill="none"/>'
                     f'<path d="M120 {ey} L136 {ey}" stroke="#2b2b2b" stroke-width="3"/>')
    parts.append(f'<path d="M128 {ey + 4} Q124 {ey + 20} 130 {ey + 22}" stroke="{shade}" stroke-width="3" fill="none" stroke-linecap="round"/>')
    smile = r.choice([6, 8, 10])
    parts.append(f'<path d="M112 {ey + 34} Q128 {ey + 34 + smile} 144 {ey + 34}" stroke="#6b2f24" stroke-width="4" fill="none" stroke-linecap="round"/>')
    if gender == "m" and r.random() < 0.18:
        parts.append(f'<path d="M110 {ey + 30} Q128 {ey + 24} 146 {ey + 30}" stroke="{hair}" stroke-width="5" fill="none" stroke-linecap="round"/>')
    parts.append(f'<circle cx="96" cy="{ey + 22}" r="7" fill="#e07a5f" opacity="0.18"/><circle cx="160" cy="{ey + 22}" r="7" fill="#e07a5f" opacity="0.18"/>')
    parts.append("</svg>")
    return "".join(parts)


def avatar_path(server_root, catalog, uid):
    return os.path.join(server_root, "webapp/WEB-INF/data", catalog, "originals/testu/avatars",
                        hashlib.md5(uid.encode()).hexdigest() + ".txt")


def write_avatar(server_root, catalog, uid, svg):
    jpg = subprocess.run(["magick", "svg:-", "-quality", "86", "jpg:-"], input=svg.encode(), capture_output=True, check=True).stdout
    path = avatar_path(server_root, catalog, uid)
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w", encoding="ascii") as f:
        f.write("data:image/jpeg;base64," + base64.b64encode(jpg).decode())


def remove_avatar(server_root, catalog, uid):
    try:
        os.remove(avatar_path(server_root, catalog, uid))
    except FileNotFoundError:
        pass


if __name__ == "__main__":   # contact sheet for a visual check: python3 tools/demo_avatars.py /tmp/sheet.png
    import sys
    import tempfile
    out = sys.argv[1] if len(sys.argv) > 1 else "avatars_sheet.png"
    d = tempfile.mkdtemp()
    files = []
    for i in range(16):
        p = os.path.join(d, f"{i}.svg")
        with open(p, "w") as f:
            f.write(avatar_svg(i, "f" if i % 2 else "m", i % 3 == 0))
        files.append(p)
    rows = [["(", *files[k:k + 8], "+append", ")"] for k in (0, 8)]
    subprocess.run(["magick", *rows[0], *rows[1], "-append", "-resize", "50%", out], check=True)
    assert open(out, "rb").read(4) == b"\x89PNG"
    print(out)
