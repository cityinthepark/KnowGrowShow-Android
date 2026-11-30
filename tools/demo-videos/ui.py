"""adb helpers for the recording emulator: tap by visible text / content-desc."""
import subprocess, re, sys, time, os, xml.etree.ElementTree as ET
SERIAL = os.environ.get('ANDROID_SERIAL', 'emulator-5580')
ADB = [os.path.expanduser('~/Library/Android/sdk/platform-tools/adb'), '-s', SERIAL]
def adb(*a, binary=False):
    r = subprocess.run(ADB + list(a), capture_output=True, check=True)
    return r.stdout if binary else r.stdout.decode()
def nodes():
    for _ in range(5):
        try:
            x = adb('exec-out', 'uiautomator', 'dump', '/dev/tty')
            root = ET.fromstring(x[x.index('<?xml'):x.rindex('</hierarchy>') + 12])
            break
        except (ValueError, ET.ParseError, subprocess.CalledProcessError):
            time.sleep(1)
    else:
        raise RuntimeError('no ui dump')
    out = []
    for n in root.iter('node'):
        b = tuple(map(int, re.findall(r'-?\d+', n.get('bounds'))))
        out.append(dict(text=n.get('text'), desc=n.get('content-desc'), cls=n.get('class'), bounds=b,
                        id=n.get('resource-id'), focused=n.get('focused')))
    return out
def find(q, nth=0, timeout=12, contains=False):
    end = time.time() + timeout
    while True:
        hit = [n for n in nodes() if any((q in v) if contains else (q == v) for v in (n['text'], n['desc'], n['id']) if v)]
        if len(hit) > (nth if nth >= 0 else -nth - 1): return hit[nth]
        if time.time() > end: raise LookupError('not on screen: %r' % q)
        time.sleep(0.5)
def center(b): return ((b[0] + b[2]) // 2, (b[1] + b[3]) // 2)
def tap_at(x, y): adb('shell', 'input', 'tap', str(x), str(y))
def long_at(x, y): adb('shell', 'input', 'swipe', str(x), str(y), str(x), str(y), '900')
def tap(q, **kw): tap_at(*center(find(q, **kw)['bounds']))
def shot(path): open(path, 'wb').write(adb('exec-out', 'screencap', '-p', binary=True))
def dump():
    for n in nodes():
        if n['text'] or n['desc'] or n['id']: print(repr(n['text']), repr(n['desc']), n['id'], n['bounds'])
def back(): adb('shell', 'input', 'keyevent', '4')
if __name__ == '__main__':
    for arg in sys.argv[1:]:
        cmd, _, val = arg.partition(':')
        if cmd == 'tap': tap(val)
        elif cmd == 'has': tap(val, contains=True)
        elif cmd == 'at': tap_at(*map(int, val.split(',')))
        elif cmd == 'sleep': time.sleep(float(val))
        elif cmd == 'shot':
            shot(val); subprocess.run(['sips', '-Z', '1200', val], capture_output=True)
        elif cmd == 'dump': dump()
        elif cmd == 'back': back()
        elif cmd == 'type': adb('shell', 'input', 'text', val.replace(' ', '%s'))
