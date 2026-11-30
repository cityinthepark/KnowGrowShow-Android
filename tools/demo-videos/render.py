#!/usr/bin/env python3
"""Renders a recorded timeline: camera zoom, cursor with trail, tap ripples, highlights and captions.

usage: render.py RECORDING_DIR OUT.mp4 short|full
short: 390x520 layout at 780x1040, the camera follows the action. full: the whole screen at 780x1732, slower.
needs: Pillow, ffmpeg.
"""
import json, math, os, subprocess, sys
from PIL import Image, ImageDraw, ImageFont

FPS, SW, SH = 24, 1080, 2400
CROSS, MOVE, CAMERA = 0.28, 0.85, 0.7

def clamp(x, a=0.0, b=1.0): return max(a, min(b, x))
def ease(u):
    u = clamp(u); return u * u * (3 - 2 * u)
def mix(p, q, u): return tuple(a + (b - a) * u for a, b in zip(p, q))

class Clip:
    def __init__(self, folder, layout):
        self.dir, self.full = folder, layout == 'full'
        data = json.load(open(os.path.join(folder, 'timeline.json')))
        self.lang = data['lang']
        self.W, self.H = (780, 1732) if self.full else (780, 1040)
        self.cache, self.fonts = {}, {}
        self.plan([s for s in data['steps'] if s.get('only') in (None, layout)])

    def plan(self, steps):
        """Gives every step a start, a duration, a camera and a cursor path."""
        slow = 1.45 if self.full else 1.0
        t, cursor, cam = 0.0, (SW / 2, SH * 0.72), None
        for i, s in enumerate(steps):
            s['t'] = t
            lines = s.get('caption') or []
            read = (0.9 + 0.075 * sum(len(l) for l in lines) * (0.55 if self.lang == 'en' else 1.2)) if lines else 0
            if s['kind'] == 'hold':
                d = s['dur'] * slow
            elif s['kind'] == 'tap':
                s['move'] = max(read * slow - 0.3, MOVE + 0.25)
                d = s['move'] + (1.05 if s.get('long') else 0.45)
                s['from'], s['to'] = cursor, tuple(s['point'])
                cursor = s['to']
            else:
                s['per'] = clamp(1.8 / max(1, len(s['imgs'])), 0.07, 0.22) * slow
                d = 0.3 + s['per'] * len(s['imgs']) + 0.7 * slow
            s['d'] = d
            s['cam'] = self.camera_for(s, cam)
            cam = s['cam']
            t += d
        self.steps, self.total = steps, t + (1.2 if self.full else 0.8)

    def camera_for(self, s, previous):
        """(x, y, width) of the part of the screen shown."""
        if self.full:
            return (0.0, 0.0, float(SW))
        focus = s.get('focus')
        if focus is None:
            focus = s.get('target') or s.get('mark')
        if focus is None:
            return previous or (0.0, 0.0, float(SW))
        if focus == 'wide':
            y = (previous[1] if previous else 0)
            return (0.0, clamp(s.get('y', y), 0, SH - SW * self.H / self.W), float(SW))
        x0, y0, x1, y1 = focus
        w = s.get('zoom') or clamp(max((x1 - x0) * 1.35, (y1 - y0) * 1.9 * self.W / self.H), 760, SW)
        h = w * self.H / self.W
        return (clamp((x0 + x1) / 2 - w / 2, 0, SW - w), clamp((y0 + y1) / 2 - h / 2, 0, SH - h), float(w))

    def image(self, name):
        if name not in self.cache:
            self.cache[name] = Image.open(os.path.join(self.dir, name)).convert('RGB')
        return self.cache[name]

    def source(self, s, u):
        if s['kind'] != 'type':
            return self.image(s['img'])
        return self.image(s['imgs'][int(clamp((u - 0.3) / s['per'], 0, len(s['imgs']) - 1))])

    def font(self, px):
        if px not in self.fonts:
            path, index = (('/System/Library/Fonts/HelveticaNeue.ttc', 1) if self.lang == 'en'
                           else ('/System/Library/Fonts/STHeiti Medium.ttc', 0))
            self.fonts[px] = ImageFont.truetype(path, px, index=index)
        return self.fonts[px]

    def frame(self, t):
        i = max(k for k, s in enumerate(self.steps) if s['t'] <= t)
        s = self.steps[i]
        u = t - s['t']
        prev = self.steps[i - 1] if i else None
        cam = mix(prev['cam'], s['cam'], ease(u / CAMERA)) if prev else s['cam']
        x, y, w = cam
        h = w * self.H / self.W
        src = self.source(s, u)
        if prev and u < CROSS:
            src = Image.blend(self.source(prev, prev['d']), src, ease(u / CROSS))
        out = src.resize((self.W, self.H), Image.BICUBIC, box=(x, y, x + w, y + h)).convert('RGBA')
        z = self.W / w
        to = lambda p: ((p[0] - x) * z, (p[1] - y) * z)
        layer = Image.new('RGBA', out.size, (0, 0, 0, 0))
        d = ImageDraw.Draw(layer, 'RGBA')

        # highlight and caption; both stay up across steps that repeat them
        same = lambda a, b, key: a is not None and b is not None and a.get(key) == b.get(key)
        nxt = self.steps[i + 1] if i + 1 < len(self.steps) else None
        def alpha(key):
            a = 1.0 if same(prev, s, key) else ease((u - 0.25) / 0.3)
            if nxt is not None and not same(s, nxt, key):
                a *= 1 - ease((u - (s['d'] - 0.22)) / 0.22)
            return a
        box = s.get('mark')
        if box:
            a = alpha('mark')
            grow = 4 + (7 * abs(math.sin(math.pi * u / 0.9)) if u < 2.7 else 0)
            (ax, ay), (bx, by) = to(box[:2]), to(box[2:])
            d.rounded_rectangle((ax - grow, ay - grow, bx + grow, by + grow), 22, fill=(255, 214, 10, int(50 * a)),
                                outline=(255, 149, 0, int(255 * a)), width=5)
        if s.get('caption'):
            anchor = s.get('mark') or s.get('target')
            self.caption(d, s['caption'], alpha('caption'), (to(anchor[:2]) + to(anchor[2:])) if anchor else None,
                         s.get('at'), bool(s.get('mark')))
        self.cursor(d, to, s, i, u)
        out.alpha_composite(layer)
        return out.convert('RGB')

    def caption(self, d, lines, a, box, at, arrow):
        if a <= 0:
            return
        px = (46 if self.lang == 'en' else 52)
        f = self.font(px)
        widest = max(d.textlength(l, font=f) for l in lines)
        while widest > self.W - 90:
            px -= 2; f = self.font(px); widest = max(d.textlength(l, font=f) for l in lines)
        lh = px * 1.32
        w, h = widest + 68, lh * len(lines) + 38
        cx, tail = self.W / 2, None
        if isinstance(at, (int, float)):
            cy = self.H * at
        elif at == 'top':
            cy = h / 2 + self.H * 0.09
        elif at == 'bottom':
            cy = self.H * 0.88 - h / 2
        elif box:
            x0, y0, x1, y1 = box
            cx = clamp((x0 + x1) / 2, w / 2 + 14, self.W - w / 2 - 14)
            below = y1 + 40 + h < self.H - 20 and (y0 + y1) / 2 < self.H * 0.55
            cy = y1 + 36 + h / 2 if below else y0 - 36 - h / 2
            cy = clamp(cy, h / 2 + 14, self.H - h / 2 - 14)
            if arrow:
                tx = clamp((x0 + x1) / 2, cx - w / 2 + 34, cx + w / 2 - 34)
                tail = ([(tx, y1 + 10), (tx - 22, cy - h / 2 + 2), (tx + 22, cy - h / 2 + 2)] if below
                        else [(tx, y0 - 10), (tx - 22, cy + h / 2 - 2), (tx + 22, cy + h / 2 - 2)])
        else:
            cy = self.H * 0.6
        cy += (1 - a) * 14
        dark = (20, 20, 22, int(238 * a))
        d.rounded_rectangle((cx - w / 2, cy - h / 2, cx + w / 2, cy + h / 2), 34, fill=dark)
        if tail:
            d.polygon(tail, fill=dark)
        white = (255, 255, 255, int(255 * a))
        for k, line in enumerate(lines):
            d.text((cx, cy - h / 2 + 19 + lh * (k + 0.5)), line, font=f, fill=white, anchor='mm',
                   stroke_width=0 if self.lang == 'en' else 1, stroke_fill=white)

    def cursor_at(self, s, u):
        p0, p1 = s['from'], s['to']
        v = ease((u - (s['move'] - MOVE)) / MOVE)
        bend = ((p0[0] + p1[0]) / 2 + (p1[1] - p0[1]) * 0.16, (p0[1] + p1[1]) / 2 - (p1[0] - p0[0]) * 0.16)
        return tuple((1 - v) ** 2 * p0[k] + 2 * (1 - v) * v * bend[k] + v ** 2 * p1[k] for k in range(2))

    def cursor(self, d, to, s, i, u):
        def dot(p, r, **kw):
            d.ellipse((p[0] - r, p[1] - r, p[0] + r, p[1] + r), **kw)
        # ripple of this step's tap, or the end of the previous one
        for step, since in ((s, u - s.get('move', 1e9)), (self.steps[i - 1] if i else None, None)):
            if step is None or step['kind'] != 'tap' or step.get('long'):
                continue
            if since is None:
                since = u + step['d'] - step['move']
            if 0 <= since <= 0.55:
                k = since / 0.55
                dot(to(step['to']), 20 + 58 * k, outline=(10, 132, 255, int(225 * (1 - k))), width=6)
        if s['kind'] != 'tap':
            return
        a = ease((u - (s['move'] - MOVE - 0.25)) / 0.2)
        if a <= 0:
            return
        for k in range(10, 0, -1):
            dot(to(self.cursor_at(s, u - k * 0.02)), 20 - k * 1.2, fill=(10, 132, 255, int(75 * a * (1 - k / 11))))
        p = to(self.cursor_at(s, u))
        press = max(0.0, 1 - abs(u - s['move']) / 0.14)
        if s.get('long') and u >= s['move']:
            press = 1.0
            ring = clamp((u - s['move']) / 0.8)
            d.arc((p[0] - 46, p[1] - 46, p[0] + 46, p[1] + 46), -90, -90 + 360 * ring, fill=(10, 132, 255, 255), width=8)
        r = 26 - 6 * press
        dot((p[0] + 2, p[1] + 4), r + 2, fill=(0, 0, 0, int(60 * a)))
        dot(p, r, fill=(255, 255, 255, int(240 * a)), outline=(10, 132, 255, int(255 * a)), width=7)

def main():
    folder, out, layout = sys.argv[1:4]
    clip = Clip(folder, layout)
    os.makedirs(os.path.dirname(os.path.abspath(out)), exist_ok=True)
    enc = subprocess.Popen(
        ['ffmpeg', '-y', '-v', 'error', '-f', 'rawvideo', '-pix_fmt', 'rgb24', '-s', '%dx%d' % (clip.W, clip.H),
         '-r', str(FPS), '-i', '-', '-an', '-c:v', 'libx264', '-crf', '28', '-preset', 'slow', '-pix_fmt', 'yuv420p',
         '-movflags', '+faststart', out], stdin=subprocess.PIPE)
    for n in range(int(clip.total * FPS)):
        enc.stdin.write(clip.frame(n / FPS).tobytes())
    enc.stdin.close()
    if enc.wait():
        sys.exit('ffmpeg failed')
    print('wrote %s (%.1fs)' % (out, clip.total))

if __name__ == '__main__':
    main()
