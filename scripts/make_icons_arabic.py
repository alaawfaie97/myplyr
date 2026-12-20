# -*- coding: utf-8 -*-
"""أيقونة نسخة العربي: نفس هوية MyPlyr لكن بدرجة أخضر مزرق + حرف «ع»
   حتى يفرّق المستخدم بين النسختين على الشاشة الرئيسية."""
import os
from PIL import Image, ImageDraw, ImageFont

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
BASE = os.path.join(ROOT, "app", "src", "arabic", "res")
SIZES = {"mdpi": 48, "hdpi": 72, "xhdpi": 96, "xxhdpi": 144, "xxxhdpi": 192}
C1, C2 = (45, 212, 191), (15, 118, 110)   # teal-400 -> teal-700

FONT_CANDIDATES = [
    r"C:\Windows\Fonts\tahoma.ttf",
    r"C:\Windows\Fonts\segoeui.ttf",
    r"C:\Windows\Fonts\arial.ttf",
]


def font(size):
    for path in FONT_CANDIDATES:
        if os.path.exists(path):
            try:
                return ImageFont.truetype(path, size)
            except Exception:
                pass
    return None


def gradient(size):
    img = Image.new("RGBA", (size, size))
    d = ImageDraw.Draw(img)
    for y in range(size):
        t = y / max(1, size - 1)
        c = tuple(int(a + (b - a) * t) for a, b in zip(C1, C2))
        d.line([(0, y), (size, y)], fill=c + (255,))
    return img


def make(size, round_icon):
    img = gradient(size)
    if round_icon:
        mask = Image.new("L", (size, size), 0)
        ImageDraw.Draw(mask).ellipse([0, 0, size - 1, size - 1], fill=255)
        img.putalpha(mask)
    d = ImageDraw.Draw(img)
    # مثلث التشغيل
    cx, cy = size * 0.46, size * 0.52
    r = size * 0.14
    d.polygon(
        [(cx + r * 0.95, cy), (cx - r * 0.55, cy - r), (cx - r * 0.55, cy + r)],
        fill=(255, 255, 255, 255),
    )
    # حرف «ع» صغير أعلى اليمين (يُقرأ حتى على 48px)
    f = font(int(size * 0.34))
    if f is not None:
        try:
            d.text((size * 0.68, size * 0.10), "ع", font=f, fill=(255, 255, 255, 245), anchor="mm")
        except Exception:
            pass
    return img


for density, size in SIZES.items():
    outdir = os.path.join(BASE, "mipmap-" + density)
    os.makedirs(outdir, exist_ok=True)
    make(size, False).save(os.path.join(outdir, "ic_launcher.png"))
    make(size, True).save(os.path.join(outdir, "ic_launcher_round.png"))
    print(density + ": " + str(size) + "px ok")

# أيقونة تكييفية (API 26+): نفس الشكل بخلفية متدرجة بلا صورة نقطية
drawable = os.path.join(BASE, "drawable")
os.makedirs(drawable, exist_ok=True)
with open(os.path.join(drawable, "ic_launcher_background.xml"), "w", encoding="utf-8") as fh:
    fh.write("""<?xml version="1.0" encoding="utf-8"?>
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    xmlns:aapt="http://schemas.android.com/aapt"
    android:width="108dp"
    android:height="108dp"
    android:viewportWidth="108"
    android:viewportHeight="108">
    <path android:pathData="M0,0h108v108h-108z">
        <aapt:attr name="android:fillColor">
            <gradient
                android:endX="108"
                android:endY="108"
                android:startX="0"
                android:startY="0"
                android:type="linear">
                <item
                    android:color="#FF2DD4BF"
                    android:offset="0.0" />
                <item
                    android:color="#FF0F766E"
                    android:offset="1.0" />
            </gradient>
        </aapt:attr>
    </path>
</vector>
""")
print("adaptive background ok")
