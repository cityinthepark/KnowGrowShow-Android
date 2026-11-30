"""Drives one demo clip on the emulator and writes its timeline: screenshots plus what the viewer should see."""
import io, json, os, time
from xml.etree import ElementTree
from PIL import Image, ImageChops, ImageStat
import ui, seed

RES = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', '..', 'app', 'src', 'main', 'res')

class Recorder:
    def __init__(self, lang, name, root):
        self.lang, self.name = lang, name
        self.dir = os.path.join(root, lang, name)
        os.makedirs(self.dir, exist_ok=True)
        for f in os.listdir(self.dir):
            os.remove(os.path.join(self.dir, f))
        self.steps, self.count = [], 0

    def t(self, en, hans, hant):
        return seed.pick(self.lang, en, hans, hant)

    def s(self, key, *args):
        """The app's own string [key] in this clip's language."""
        folder = {'en': 'values', 'zh-Hans': 'values-b+zh+Hans', 'zh-Hant': 'values-b+zh+Hant'}[self.lang]
        for element in ElementTree.parse(os.path.join(RES, folder, 'strings.xml')).getroot():
            if element.get('name') == key:
                text = ''.join(element.itertext()).replace("\\'", "'").replace('\\"', '"')
                return text % args if args else text
        raise KeyError(key)

    # ---- screen

    def grab(self, settle=True, timeout=8):
        """A screenshot once the screen has stopped changing (a blinking caret is tolerated)."""
        def one():
            return Image.open(io.BytesIO(ui.adb('exec-out', 'screencap', '-p', binary=True))).convert('RGB')
        image = one()
        end = time.time() + timeout
        while settle and time.time() < end:
            time.sleep(0.6)
            after = one()
            diff = ImageStat.Stat(ImageChops.difference(image.resize((270, 600)), after.resize((270, 600))).convert('L')).mean[0]
            image = after
            if diff < 0.15:
                break
        self.count += 1
        path = '%03d.png' % self.count
        image.save(os.path.join(self.dir, path), compress_level=1)
        return path

    def box(self, target, pad=14):
        """Bounds of [target]: text / content description, a dict of find() arguments, a box, or a list to join."""
        if isinstance(target, tuple):
            return list(target)
        if isinstance(target, list):
            boxes = [self.box(t, pad) for t in target]
            return [min(b[0] for b in boxes), min(b[1] for b in boxes), max(b[2] for b in boxes), max(b[3] for b in boxes)]
        args = dict(target) if isinstance(target, dict) else {'q': target}
        b = ui.find(args.pop('q'), **args)['bounds']
        return [max(0, b[0] - pad), max(0, b[1] - pad), min(1080, b[2] + pad), min(2400, b[3] + pad)]

    # ---- timeline

    def add(self, kind, **step):
        step['kind'] = kind
        self.steps.append(step)
        return step

    def say(self, caption=None, mark=None, dur=2.2, **look):
        """Holds the screen with a caption and an optional highlight. look: focus=box|'wide', at='top'|'bottom'|y."""
        box = self.box(mark) if mark is not None else None
        self.add('hold', img=self.grab(), caption=caption, mark=box, dur=dur, **look)

    def tap(self, target, caption=None, mark=True, wait=1.0, point=None, long=False, **look):
        """Moves the cursor to [target] and taps it."""
        box = self.box(target)
        img = self.grab()
        point = point or ui.center(box)
        self.add('tap', long=long, img=img, caption=caption, mark=box if mark else None, target=box, point=list(point), **look)
        (ui.long_at if long else ui.tap_at)(*point)
        time.sleep(wait)

    def type(self, text, field=None, caption=None, chunk=1, prefix='', mark=None, **look):
        """Types [text] after [prefix] into the focused field, a few characters per frame."""
        frames = [self.grab()]
        for i in range(chunk, len(text) + chunk, chunk):
            set_text(prefix + text[:i])
            frames.append(self.grab(settle=False))
        time.sleep(0.8)
        frames.append(self.grab())
        box = self.box(field) if field is not None else None
        self.add('type', imgs=frames, caption=caption, mark=self.box(mark) if mark is not None else None, target=box, **look)

    def save(self):
        json.dump({'lang': self.lang, 'name': self.name, 'steps': self.steps},
                  open(os.path.join(self.dir, 'timeline.json'), 'w'), ensure_ascii=False, indent=1)

def set_text(text):
    import base64
    b = base64.b64encode(text.encode()).decode()
    out = ui.adb('shell', 'am', 'instrument', '-w', '-e', 'b64', b, 'demo.typer/.Typer')
    if 'ok=true' not in out:
        raise RuntimeError('typing failed: ' + out)
