"""Fresh demo data on the recording emulator: wipe the app, skip Welcome, insert the rows a clip needs."""
import json, os, sqlite3, subprocess, sys, tempfile, time
import ui

PKG = 'com.stoneofhope.stoneofhope'
LOCALE = {'en': 'en-US', 'zh-Hans': 'zh-Hans-CN', 'zh-Hant': 'zh-Hant-TW'}
MATTHEW = 40

def pick(lang, en, hans, hant):
    return {'en': en, 'zh-Hans': hans, 'zh-Hant': hant}[lang]

def oid(n):
    return '6b0c000000000000000d%04x' % n

def micros(minutes_ago=0):
    return int((time.time() - minutes_ago * 60) * 1_000_000)

def today():
    return ui.adb('shell', 'date', '+%Y%m%d').strip()     # the emulator's day, not the host's

def run_as(*cmd):
    return subprocess.run(ui.ADB + ['exec-out', 'run-as', PKG, *cmd], capture_output=True, check=True).stdout

def write(path, data):
    """Writes [data] to [path] in the app's folder (through /data/local/tmp: `adb exec-in` does not wait)."""
    with tempfile.NamedTemporaryFile(delete=False) as f:
        f.write(data)
    ui.adb('push', f.name, '/data/local/tmp/demo_seed')
    ui.adb('shell', 'chmod', '644', '/data/local/tmp/demo_seed')
    run_as('cp', '/data/local/tmp/demo_seed', path)
    os.unlink(f.name)

def status_bar():
    ui.adb('shell', 'settings', 'put', 'global', 'sysui_demo_allowed', '1')
    def demo(*extra):
        ui.adb('shell', 'am', 'broadcast', '-a', 'com.android.systemui.demo', '-e', 'command', *extra)
    demo('enter')
    demo('clock', '-e', 'hhmm', '0941')
    demo('notifications', '-e', 'visible', 'false')
    demo('network', '-e', 'wifi', 'show', '-e', 'level', '4', '-e', 'fully', 'true')
    demo('network', '-e', 'mobile', 'hide')
    demo('battery', '-e', 'level', '100', '-e', 'plugged', 'false')

def launch(wait=5):
    ui.adb('shell', 'am', 'start', '-W', '-n', PKG + '/.MainActivity')
    time.sleep(wait)

def stop():
    ui.adb('shell', 'am', 'force-stop', PKG)

def sql(statements):
    """Applies (sql, params) rows to a pulled copy of the app database and puts it back."""
    stop()
    with tempfile.TemporaryDirectory() as tmp:
        db = os.path.join(tmp, 'stoneofhope.db')
        for ext in ('', '-wal'):
            open(db + ext, 'wb').write(run_as('cat', 'databases/stoneofhope.db' + ext))
        c = sqlite3.connect(db)
        for statement, params in statements:
            c.execute(statement, params)
        c.commit()
        c.execute('pragma wal_checkpoint(truncate)'); c.close()
        run_as('rm', '-f', 'databases/stoneofhope.db-wal', 'databases/stoneofhope.db-shm')
        write('databases/stoneofhope.db', open(db, 'rb').read())

def insert(table, **values):
    keys = ','.join(values)
    return ('insert or replace into %s (%s) values (%s)' % (table, keys, ','.join('?' * len(values))),
            [json.dumps(v) if isinstance(v, list) else v for v in values.values()])

def sermon(n, title, chapter=5, preached=None, **extra):
    row = dict(id=oid(n), title=title, preachedOn=preached or today(), createdAt=micros(), chapters=[], tagIds=[],
               needsSync=0, isUserData=1)
    if chapter:
        row.update(bookOrd=MATTHEW, chapters=[chapter])
    row.update(extra)
    return insert('sermons', **row)

def note(n, kind, content, minutes_ago=5, **extra):
    row = dict(id=oid(n), noteType=kind, content=content, createdAt=micros(minutes_ago), updatedAt=micros(minutes_ago),
               starLevel=0, tagIds=[], isDeleted=0, needsSync=0)
    row.update(extra)
    return insert('notes', **row)

def reading(read=(4,), chapters=28, book=MATTHEW):
    counts = [1 if i + 1 in read else 0 for i in range(chapters)]
    return insert('bookProgress', id=oid(900 + book), bookOrd=book, readChapters=counts, createdOn=micros(60),
                  lastUpdatedOn=micros(60), needsSync=0)

PICKER = 'com.google.android.photopicker'

def photos(*paths):
    """Makes [paths] the only pictures in the emulator's gallery."""
    ui.adb('shell', 'rm', '-rf', '/sdcard/Pictures/*', '/sdcard/DCIM/*')
    ui.adb('shell', 'content', 'delete', '--uri', 'content://media/external/images/media')
    for path in paths:
        # A new name each time: the photo picker caches thumbnails by file.
        target = '/sdcard/Pictures/%d_%s' % (time.time(), os.path.basename(path))
        ui.adb('push', path, target)
        ui.adb('shell', 'am', 'broadcast', '-a', 'android.intent.action.MEDIA_SCANNER_SCAN_FILE', '-d', 'file://' + target)

def reset(lang, rows=()):
    """Wipes the app, completes onboarding for [lang], inserts [rows] and leaves the app on Today."""
    stop()
    ui.adb('shell', 'pm', 'clear', PKG)
    ui.adb('shell', 'cmd', 'locale', 'set-app-locales', PKG, '--locales', LOCALE[lang])
    prefs = ("<?xml version='1.0' encoding='utf-8' standalone='yes' ?><map>"
             '<boolean name="hasCompletedWelcomeOnboarding" value="true" />'
             '<boolean name="showDailyBibleVerseCardsOnLaunch" value="false" />'
             '<string name="selectedBibleVersions">%s</string></map>' % ('KJV' if lang == 'en' else 'CUV'))
    ui.adb('shell', 'cmd', 'locale', 'set-app-locales', PICKER, '--locales', LOCALE[lang])
    run_as('mkdir', '-p', 'shared_prefs')
    write('shared_prefs/app_prefs.xml', prefs.encode())
    launch(12)          # creates the database and imports the Bible text
    ui.find(pick(lang, 'Today', '今天', '今天'), timeout=60)
    time.sleep(4)
    if rows:
        sql(rows)
    status_bar()
    stop()
    launch(5)

if __name__ == '__main__':
    lang = sys.argv[1]
    reset(lang, [sermon(1, pick(lang, 'Sermon on the Mount', '登山宝训', '登山寶訓'), chapter=None), reading((4,))])
