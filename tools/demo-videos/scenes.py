#!/usr/bin/env python3
"""The demo clips: what is seeded, what is tapped and what the captions say.

usage: scenes.py OUT_DIR LANG[,LANG] CLIP...   (needs the recording emulator, see README.md)
"""
import os, sys, time
import ui, seed
from seed import pick, sermon, note, reading
from record import Recorder, set_text

HERE = os.path.dirname(os.path.abspath(__file__))

def today_word(lang):
    return pick(lang, 'Today', '今天', '今天')

TYPING = (0, 900, 1080, 1960)

def sermonVerse(r):
    t = r.t
    title = t('Sermon on the Mount', '登山宝训', '登山寶訓')
    chapter = t('Matthew 5', '马太福音 5', '馬太福音 5')
    seed.reset(r.lang, [sermon(1, title, chapter=None), reading((4,))])
    open_sermon(r, title)
    edit, save = r.s('action_edit'), r.s('action_save')
    r.say(t(['First set the', 'sermon’s chapter'], ['先给讲道', '设定章节'], ['先給講道', '設定章節']), dur=3, only='full', at=0.4)
    r.tap(edit, t(['Tap Edit'], ['点击“编辑”'], ['點擊「編輯」']), only='full')
    ref = r.s('bible_ref_placeholder')
    r.tap(ref, t(['Enter the chapter', 'here'], ['在这里', '填写章节'], ['在這裡', '填寫章節']), only='full')
    r.type(chapter, only='full', chunk=2, mark=None)
    r.tap(save, t(['Tap Save'], ['点击保存'], ['點擊儲存']), only='full', wait=2.5)
    chip = {'q': chapter, 'contains': True}
    r.say(t(['Chapter set', 'for this sermon'], ['此讲道', '已设定章节'], ['此講道', '已設定章節']), mark=chip, dur=2.4)
    plus = r.s('new_note')
    r.tap(plus, t(['Tap + to', 'add a note'], ['点击 +', '添加笔记'], ['點擊 +', '新增筆記']), wait=2)
    comment = t('v3 Stay humble', 'v3 要谦卑', 'v3 要謙卑')
    ph = r.s('note_placeholder')
    r.tap(ph, t(['Tap to type'], ['点这里输入'], ['點這裡輸入']), mark=False, only='full', wait=1.5)
    field = list(ui.find(ph)['bounds'])
    r.type('v3', focus=TYPING, caption=t(['Type v3 =', 'verse 3 of this chapter'], ['输入 v3 =', '此章的第 3 节'], ['輸入 v3 =', '此章的第 3 節']))
    field = ui.find('v3')['bounds']
    v3 = (field[0] + 22, field[1] + 20, field[0] + 100, field[1] + 100)
    r.say(t(['v3 = verse 3'], ['v3 = 第 3 节'], ['v3 = 第 3 節']), mark=v3, dur=2, focus=TYPING)
    r.type(comment[2:], prefix='v3', caption=t(['Then add', 'your comment'], ['再写下', '你的评论'], ['再寫下', '你的評論']),
           only='full', focus=TYPING)
    r.type(comment[2:], prefix='v3', only='short', focus=TYPING)
    r.tap(r.s('note_save'), t(['Tap Save'], ['点击保存'], ['點擊儲存']), wait=3, focus=TYPING)
    verse = [{'q': '5:3', 'contains': True}, {'q': t('Blessed', '虛心的人', '虛心的人'), 'contains': True}, {'q': comment[3:], 'contains': True}]
    r.say(t(['Verse 3 is added', 'with your comment'], ['第 3 节已加入，', '并带有你的评论'], ['第 3 節已加入，', '並帶有你的評論']),
          mark=verse, dur=3.4, focus=(0, 260, 1080, 1300))


def open_sermon(r, title):
    ui.tap(r.t('Sermons (1)', '讲道 (1)', '講道 (1)')); time.sleep(1)
    ui.tap(title); time.sleep(3)

def dismiss_picker_notices(r):
    for _ in range(3):
        try:
            ui.tap(r.t('Dismiss', '关闭', '關閉'), timeout=2); time.sleep(1)
        except LookupError:
            return

def photoOCR(r):
    t = r.t
    title = t('Sermon on the Mount', '登山宝训', '登山寶訓')
    seed.photos(os.path.join(HERE, 'assets', 'note_%s.jpg' % r.lang))
    seed.reset(r.lang, [sermon(1, title), reading((4,))])
    open_sermon(r, title)
    gallery = r.s('choose_photos')
    picture = {'q': t('Photo taken', '照片拍摄于', '拍攝時間'), 'contains': True}
    ui.tap(gallery); time.sleep(3); dismiss_picker_notices(r); ui.back(); time.sleep(2)
    r.say(t(['Photo of the sermon content?', 'We’ll extract the text'], ['拍下讲道内容？', '我们会抓出其中文字'], ['拍下講道內容？', '我們會抓出其中文字']),
          dur=3, only='full', at=0.5)
    r.tap(gallery, t(['Take or add', 'a picture'], ['拍照或', '添加图片'], ['拍照或', '新增圖片']), mark=False, wait=3)
    r.tap(picture, mark=False, wait=2)
    r.tap(t('Done', '完成', '完成'), mark=False, wait=8, focus='wide', y=960)
    image = r.s('image_full')
    r.say(t(['Picture is added'], ['图片已添加'], ['圖片已新增']), mark=image, dur=2.4, focus=(0, 300, 1080, 1300))
    words = {'q': t('light', '世上', '世上'), 'contains': True}
    r.say(t(['and its text', 'is captured too'], ['并提取了', '图片中的文字'], ['並擷取了', '圖片中的文字']), mark=words, dur=3.6,
          focus=(0, 500, 1080, 1700))

def chapterSermons(r):
    t = r.t
    chapter = t('Matthew', '马太福音', '馬太福音')
    old = [('Blessed Are the Pure in Heart', '清心的人有福了', '清心的人有福了', '5:1-12', '20240107'),
           ('Salt and Light', '世上的盐和光', '世上的鹽和光', '5:13-16', '20240114'),
           ('Fulfilling the Law', '成全律法', '成全律法', '5:17-20', '20250309'),
           ('Love Your Enemies', '要爱你们的仇敌', '要愛你們的仇敵', '5:43-48', '20250316')]
    rows = [sermon(10 + i, t(en, hans, hant), preached=day, chapterRange='%s %s' % (chapter, ref))
            for i, (en, hans, hant, ref, day) in enumerate(old)]
    seed.reset(r.lang, rows + [reading((4,))])
    ui.tap('5'); time.sleep(2)
    row = {'q': t('Chapter Read', '阅读章节', '閱讀章節'), 'contains': True}
    r.say(t(['Chapter', 'you read'], ['已读的', '章节'], ['已讀的', '章節']), mark='5', dur=2.4)
    r.tap(row, mark=False, wait=1.5)
    sermons = t('Sermons', '讲道', '講道')
    r.tap({'q': sermons, 'nth': -1}, t(['Tap “Sermons”'], ['点击“讲道”'], ['點擊「講道」']), wait=2.5)
    r.say(t(['Sermons by chapter,', 'easy to look back'], ['讲道按章节整理，', '方便查看历史讲道'], ['講道按章節整理，', '方便查看歷史講道']),
          dur=4, focus=(0, 150, 1080, 1500), at='bottom')

VERSE = {3: ('Blessed are the poor in spirit: for theirs is the kingdom of heaven.', '虛心的人有福了！因為天國是他們的。')}

def verse_note(r, n=21, minutes_ago=2):
    en, zh = VERSE[3]
    version = 'KJV' if r.lang == 'en' else 'CUV'
    return note(n, 'bibleVerse', en if r.lang == 'en' else zh, minutes_ago=minutes_ago, bookOrd=40, chapterOrd=5,
                verseStart=3, verseEnd=3, versionAbbr=version, refKey='VS:40:5:3-3', chapterKey='CH:40:5')

def prayer_text(r):
    return r.t('Lord, please heal my mother.', '主啊，求你医治我的妈妈。', '主啊，求你醫治我的媽媽。')

def prayer_note(r, n=20, minutes_ago=3, **extra):
    return note(n, 'prayer', prayer_text(r), minutes_ago=minutes_ago, **extra)

def contains(text, **more):
    return dict(q=text, contains=True, **more)

def tile(r, key):
    """A Today activity tile, e.g. "Prayer (1)"."""
    return contains(r.s(key) + ' (')

def youtubeSermon(r):
    t, s = r.t, r.s
    seed.reset(r.lang, [reading((4,))])
    video = s('note_type_video')
    r.tap(video, t(['Have a YouTube', 'link?'], ['有 YouTube', '链接？'], ['有 YouTube', '連結？']), wait=2)
    r.say(t(['Save as a video…'], ['可存为视频'], ['可存為影片']), mark={'q': s('video_new'), 'nth': -1}, dur=1.8)
    r.tap(s('video_add_as_sermon'), t(['…or as a sermon'], ['或存为讲道'], ['或存為講道']))
    r.tap(s('youtube_paste_link'), t(['Paste the link'], ['粘贴链接'], ['貼上連結']), wait=1.5)
    link = 'https://youtu.be/QHi1UUCJou8'
    r.type(link, chunk=len(link), focus=TYPING)
    r.tap(s('bible_ref_placeholder'), t(['Add the chapter', 'and verses'], ['填写章节', '经文'], ['填寫章節', '經文']), wait=1.5, focus=TYPING)
    ref = t('Matthew 5:1-12', '马太福音 5:1-12', '馬太福音 5:1-12')
    r.type(ref, chunk=3, focus=TYPING)
    r.tap(s('action_create'), mark=False, wait=9, focus=TYPING)
    r.say(t(['With a chapter, find it', 'under Chapter Sermons'], ['有章节经文，就能在', '“章节讲道”里查看'], ['有章節經文，就能在', '「章節講道」裡查看']),
          dur=4, at='bottom', focus='wide', y=0)

def churchImport(r):
    t, s = r.t, r.s
    seed.reset(r.lang)
    ui.tap(s('tab_settings')); time.sleep(1); ui.tap('Riverside Calvary Chapel'); time.sleep(4)
    button = s('online_import_all')
    r.tap(button, t(['Import your', 'church’s sermons'], ['导入教会', '的讲道'], ['匯入教會', '的講道']), wait=1)
    ui.find(s('ok'), timeout=400); time.sleep(1)
    r.say(t(['All sermons', 'imported'], ['讲道全部', '导入完成'], ['講道全部', '匯入完成']), dur=2.8, mark=contains(s('online_import_done').split('%')[0]),
          focus=(100, 800, 980, 1600))
    r.tap(s('ok'), mark=False, wait=1.5, focus=(100, 800, 980, 1600))
    ui.back(); time.sleep(1.5)
    r.tap(s('tab_series'), t(['Open Series'], ['打开“系列”'], ['打開「系列」']), wait=2.5)
    r.say(t(['Organized by series', 'and by book'], ['按系列和', '经卷整理'], ['按系列和', '經卷整理']), dur=3,
          mark=[contains('Genesis – 2020'), contains('Genesis – 2002')], focus='wide', y=500)
    r.tap('Genesis – 2020', t(['Open a series'], ['打开一个系列'], ['打開一個系列']), wait=2.5, focus='wide', y=500)
    r.say(t(['Every sermon', 'is there'], ['讲道都在', '这里'], ['講道都在', '這裡']), dur=3, at='bottom', focus='wide', y=0)

def quickAdd(r):
    t, s = r.t, r.s
    seed.reset(r.lang, [reading((4,))])
    buttons = [s('note_type_prayer'), s('note_type_note'), s('note_type_sermon'), s('note_type_video')]
    r.say(t(['Quick add'], ['快速添加'], ['快速新增']), mark=[buttons[0], buttons[3]], dur=2.2, focus=(0, 760, 1080, 1250))
    names = [t(['Prayer'], ['祷告'], ['禱告']), t(['Quick note'], ['快速笔记'], ['快速筆記']), t(['Sermon'], ['讲道'], ['講道']),
             t(['YouTube video'], ['YouTube 视频'], ['YouTube 影片'])]
    for button, name in zip(buttons, names):
        r.tap(button, name, wait=2, focus=(0, 760, 1080, 1250))
        r.say(name, dur=1.8, focus='wide', y=960, at=0.14)
        for _ in range(3):
            if any(n['text'] == s('quick_add') for n in ui.nodes()) and not any(n['text'] == s('cancel') for n in ui.nodes()):
                break
            ui.back(); time.sleep(1.2)

def flashcard(r):
    t, s = r.t, r.s
    seed.reset(r.lang, [reading((4,)), verse_note(r)])
    r.tap(tile(r, 'tile_bible'), t(['A verse note'], ['经文笔记'], ['經文筆記']), wait=2)
    body = contains(t('Blessed are', '虛心的人', '虛心的人'))
    r.tap(body, t(['Press and hold', 'the verse'], ['长按经文'], ['長按經文']), long=True, wait=1.5)
    r.tap(s('flash_add_to_card'), t(['Add to', 'flash cards'], ['加入抽认卡'], ['加入抽認卡']), wait=2)
    ui.back(); time.sleep(1.5)
    r.tap(contains(s('flashcard')), t(['Open flash cards'], ['打开记忆卡片'], ['打開記憶卡片']), wait=2)
    r.say(t(['The verse is now', 'a flash card'], ['经文变成', '记忆卡片'], ['經文變成', '記憶卡片']), mark=contains('5:3'), dur=2.5, focus=(0, 100, 1080, 1100))
    r.tap(contains('5:3'), t(['Open the card'], ['打开卡片'], ['打開卡片']), wait=2.5, focus=(0, 100, 1080, 1100))
    r.say(t(['Recite it from', 'the reference'], ['看着题目', '背诵经文'], ['看著題目', '背誦經文']), dur=2.8, at=0.12, focus='wide', y=520)
    r.tap((300, 1000, 780, 1480), t(['Tap to flip'], ['点一下翻面'], ['點一下翻面']), mark=False, wait=2, focus='wide', y=520, at=0.12)
    r.say(t(['Check yourself'], ['对照经文'], ['對照經文']), dur=3.2, at=0.12, focus='wide', y=520)

def answeredPrayer(r):
    t, s = r.t, r.s
    seed.reset(r.lang, [reading((4,)), prayer_note(r), verse_note(r)])
    r.tap(contains(s('note_type_prayer') + ' ('), t(['Open prayers'], ['打开祷告'], ['打開禱告']), wait=2)
    r.tap(prayer_text(r), t(['Press and hold', 'a prayer'], ['长按祷告'], ['長按禱告']), long=True, wait=1.5, focus=(0, 300, 1080, 900))
    r.tap({'q': s('answered'), 'nth': -1}, t(['Mark it answered'], ['标记已应允'], ['標記已應允']), wait=2.5, focus='wide', y=960)
    ui.back(); time.sleep(1.5)
    r.say(t(['Answered'], ['已应允'], ['已應允']), mark=prayer_text(r), dur=1.8, focus=(0, 200, 1080, 1000))
    r.tap(contains('🙌 ' + s('answered'), nth=0), t(['Filter answered'], ['筛选已应允'], ['篩選已應允']), wait=2, focus=(300, 100, 1080, 800))
    r.say(t(['All answered prayers', 'at a glance'], ['所有已应允', '祷告一目了然'], ['所有已應允', '禱告一目了然']), mark=prayer_text(r), dur=3.6,
          focus=(0, 200, 1080, 1300))

def pinned(r):
    t, s = r.t, r.s
    seed.reset(r.lang, [reading((4,)), prayer_note(r), verse_note(r)])
    r.say(t(['Something to keep', 'praying for? Pin it'], ['有想持续祷告的事？', '把它置顶'], ['有想持續禱告的事？', '把它置頂']), dur=3.2, at='bottom', focus='wide', y=300)
    r.tap(contains(s('note_type_prayer') + ' ('), t(['Open prayers'], ['打开祷告'], ['打開禱告']), wait=2)
    r.tap(prayer_text(r), t(['Press and hold'], ['长按祷告'], ['長按禱告']), long=True, wait=1.5, focus=(0, 300, 1080, 900))
    r.tap(s('action_pin'), t(['Pin'], ['置顶'], ['置頂']), wait=2.5, focus='wide', y=960)
    ui.back(); time.sleep(1.5)
    r.say(t(['Pinned'], ['已置顶'], ['已置頂']), mark=prayer_text(r), dur=1.8, focus=(0, 200, 1080, 1000))
    r.tap(s('back'), mark=False, wait=2, focus=(0, 0, 700, 800))
    r.tap(contains(s('tile_pinned') + ' ('), t(['Open Pinned'], ['打开置顶'], ['打開置頂']), wait=2)
    r.say(t(['Pinned notes stay', 'on the Today page'], ['置顶笔记', '留在今天页面'], ['置頂筆記', '留在今天頁面']), mark=prayer_text(r), dur=3.4, focus=(0, 200, 1080, 1300))

def moments(r):
    t, s = r.t, r.s
    quick = t('Be salt and light this week.', '这周要作盐作光。', '這週要作鹽作光。')
    seed.reset(r.lang, [reading((4,)), prayer_note(r, minutes_ago=30), verse_note(r, minutes_ago=20),
                        note(22, 'note', quick, minutes_ago=10)])
    r.tap(s('tab_moments'), t(['Open Moments'], ['打开“时刻”'], ['打開「時刻」']), wait=2.5)
    r.say(t(['Your notes,', 'by date'], ['笔记按日期', '排列'], ['筆記按日期', '排列']), dur=3, at='bottom', focus='wide', y=0)
    r.tap(contains('🌿 ' + s('note_type_prayer')), t(['Filter by type'], ['按类型筛选'], ['按類型篩選']), wait=2, focus=(0, 100, 1080, 900))
    r.say(t(['Only prayers'], ['只看祷告'], ['只看禱告']), mark=prayer_text(r), dur=3, focus=(0, 100, 1080, 1100))

def readingProgress(r):
    t, s = r.t, r.s
    seed.reset(r.lang, [reading((3, 4))])
    r.tap('5', t(['Tap a chapter', 'you read'], ['点已读章节'], ['點已讀章節']), wait=2.5, focus=(0, 300, 760, 900))
    r.say(t(['Progress', 'by book'], ['按书卷看进度'], ['按書卷看進度']), mark=[t('MATTHEW', '马太福音', '馬太福音'), '5'], dur=2.6, focus=(0, 300, 760, 900))
    r.tap(contains(s('card_chapter_read') + ' ('), mark=True, wait=1.5)
    r.say(t(['Chapters read', 'today'], ['今天读过的', '章节'], ['今天讀過的', '章節']), mark=[contains(s('card_chapter_read') + ' ('), t('Matthew 5', '马太福音 5', '馬太福音 5')],
          dur=3.4, focus='wide', y=760)

def verseInput(r):
    t, s = r.t, r.s
    title = t('Sermon on the Mount', '登山宝训', '登山寶訓')
    seed.reset(r.lang, [sermon(1, title), reading((4,))])
    open_sermon(r, title)
    plus, save, ph = s('new_note'), s('note_save'), s('note_placeholder')
    samples = [(t(['Type the full', 'book name'], ['输入完整书卷名'], ['輸入完整書卷名']), t('Matthew 5:3 Stay humble', '马太福音 5:3 要谦卑', '馬太福音 5:3 要謙卑')),
               (t(['Abbreviations', 'work too'], ['缩写也可以'], ['縮寫也可以']), t('Matt 5:4 God comforts', '太 5:4 神安慰人', '太 5:4 神安慰人'))]
    for caption, text in samples:
        r.tap(plus, mark=True, wait=1.5)
        ui.tap(ph); time.sleep(1.5)
        r.type(text, chunk=3 if r.lang == 'en' else 2, caption=caption, focus=TYPING, at=0.1)
        r.tap(save, mark=False, wait=3, focus=TYPING)
    pickit = t(['Or pick from', 'the book list'], ['或从书卷列表选'], ['或從書卷清單選'])
    r.tap(plus, pickit, wait=1.5)
    r.tap(s('bible_ref_book'), pickit, wait=2, focus=(0, 900, 760, 1900))
    book = contains(t('Matthew', '馬太福音', '馬太福音'))
    for _ in range(10):
        try:
            ui.find(timeout=1, **book)
            break
        except LookupError:
            ui.adb('shell', 'input', 'swipe', '540', '2200', '540', '1400', '250'); time.sleep(1)
    r.tap(book, pickit, wait=2, focus=(0, 900, 760, 2300))
    picked = ui.find(timeout=5, **book)['text']
    r.type(t('5:5 Be gentle', '5:5 要温柔', '5:5 要溫柔'), prefix=picked, chunk=3 if r.lang == 'en' else 2, focus=(0, 500, 1080, 1500), at=0.8)
    r.tap(save, mark=False, wait=3, focus=(0, 500, 1080, 1500))
    r.say(t(['All three ways', 'add the verse'], ['三种方法', '都能加经文'], ['三種方法', '都能加經文']), dur=3.4, at=0.9, focus='wide', y=300)

SCENES = {f.__name__: f for f in [sermonVerse, photoOCR, chapterSermons, youtubeSermon, churchImport, quickAdd,
                                  flashcard, answeredPrayer, pinned, moments, readingProgress, verseInput]}

if __name__ == '__main__':
    out, langs, names = sys.argv[1], sys.argv[2].split(','), sys.argv[3:]
    for lang in langs:
        for name in names or SCENES:
            r = Recorder(lang, name, out)
            SCENES[name](r)
            r.save()
            print('recorded', lang, name)
