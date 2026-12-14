"""Kreye ikòn Android yo apati yon imaj (PNG/JPG/WEBP). Itilize pa prepare.py."""
from PIL import Image, ImageDraw
import os

SIZES = {'mdpi': 48, 'hdpi': 72, 'xhdpi': 96, 'xxhdpi': 144, 'xxxhdpi': 192}
NOTIF = {'mdpi': 24, 'hdpi': 36, 'xhdpi': 48, 'xxhdpi': 72, 'xxxhdpi': 96}

def square(im, bg=None):
    im = im.convert('RGBA')
    w, h = im.size
    s = max(w, h)
    out = Image.new('RGBA', (s, s), bg or (0, 0, 0, 0))
    out.paste(im, ((s - w) // 2, (s - h) // 2), im)
    return out

def launcher(src, res, bg='#FFFFFF', pad=0.12):
    """Ikòn kare ak kwen won + ikòn won."""
    im = square(Image.open(src))
    for d, px in SIZES.items():
        folder = os.path.join(res, 'mipmap-' + d)
        os.makedirs(folder, exist_ok=True)
        inner = int(px * (1 - 2 * pad))
        logo = im.resize((inner, inner), Image.LANCZOS)
        for name, rnd in (('ic_launcher.png', px // 5), ('ic_launcher_round.png', px // 2)):
            base = Image.new('RGBA', (px, px), (0, 0, 0, 0))
            mask = Image.new('L', (px, px), 0)
            ImageDraw.Draw(mask).rounded_rectangle((0, 0, px - 1, px - 1), radius=rnd, fill=255)
            fill = Image.new('RGBA', (px, px), bg)
            base.paste(fill, (0, 0), mask)
            off = (px - inner) // 2
            base.alpha_composite(logo, (off, off))
            base.save(os.path.join(folder, name))

def splash(src, res):
    folder = os.path.join(res, 'drawable-nodpi')
    os.makedirs(folder, exist_ok=True)
    im = square(Image.open(src)).resize((432, 432), Image.LANCZOS)
    im.save(os.path.join(folder, 'splash_logo.png'))

def notification(src, res):
    """Ikòn notifikasyon: silwèt blan sou fon transparan (règ Android)."""
    im = square(Image.open(src))
    alpha = im.split()[3]
    if alpha.getextrema()[0] == 255:  # pa gen transparans: nou itilize klète a kòm mask
        alpha = im.convert('L').point(lambda v: 255 if v < 200 else 0)
    white = Image.new('RGBA', im.size, (255, 255, 255, 255))
    white.putalpha(alpha)
    xml = os.path.join(res, 'drawable', 'ic_stat_notify.xml')
    if os.path.exists(xml):
        os.remove(xml)
    for d, px in NOTIF.items():
        folder = os.path.join(res, 'drawable-' + d)
        os.makedirs(folder, exist_ok=True)
        white.resize((px, px), Image.LANCZOS).save(os.path.join(folder, 'ic_stat_notify.png'))
