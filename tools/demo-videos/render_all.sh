#!/bin/bash
# usage: render_all.sh OUT_DIR [LANG...] — renders every recording into app/src/main/assets/demo.
set -eu
cd "$(dirname "$0")"; O=$1; shift; A=../../app/src/main/assets/demo
langs=${*:-"en zh-Hans zh-Hant"}
for l in $langs; do
  [ "$l" = en ] && x="" || x="_$l"
  for dir in "$O/$l"/*/; do
    c=$(basename "$dir"); [ -f "$dir/timeline.json" ] || continue
    [ "$c" = dbg ] && continue
    echo "python3 render.py '$dir' '$A/demo_$c$x.mp4' short"
    case $c in sermonVerse|photoOCR|chapterSermons) echo "python3 render.py '$dir' '$A/demo_${c}_full$x.mp4' full";; esac
  done
done | tr '\n' '\0' | xargs -0 -P 4 -n 1 sh -c
