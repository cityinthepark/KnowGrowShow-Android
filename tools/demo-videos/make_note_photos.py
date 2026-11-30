#!/usr/bin/env python3
"""The sample "sermon notes" photos (Matthew 5:14) the photoOCR clip picks. Output: assets/note_<lang>.jpg"""
import os
from PIL import Image, ImageDraw, ImageFont
HERE = os.path.dirname(os.path.abspath(__file__))
TEXT = {
    'en': ('/System/Library/Fonts/Supplemental/Georgia.ttf', 0,
           ['Sermon notes', '', 'You are the light', 'of the world.', 'A city set on a hill', 'cannot be hidden.']),
    'zh-Hans': ('/System/Library/Fonts/Hiragino Sans GB.ttc', 0, ['主日笔记', '', '你们是世上的光。', '城造在山上，', '是不能隐藏的。']),
    'zh-Hant': ('/System/Library/Fonts/Hiragino Sans GB.ttc', 0, ['主日筆記', '', '你們是世上的光。', '城造在山上，', '是不能隱藏的。']),
}
for lang, (path, index, lines) in TEXT.items():
    im = Image.new('RGB', (1200, 1200), (250, 247, 236)); d = ImageDraw.Draw(im)
    f = ImageFont.truetype(path, 82 if lang == 'en' else 104, index=index)
    step = 126 if lang == 'en' else 160
    y = (1200 - step * len(lines)) // 2
    for line in lines:
        d.text((120, y), line, font=f, fill=(30, 30, 30)); y += step
    im.save(os.path.join(HERE, 'assets', 'note_%s.jpg' % lang), quality=95)
