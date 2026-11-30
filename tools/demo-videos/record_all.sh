#!/bin/bash
# usage: record_all.sh OUT_DIR "LANG:CLIP ..."  — records each pair, retrying once; failures are listed at the end.
set -u
cd "$(dirname "$0")"; O=$1; failed=""
for pair in $2; do
  l=${pair%%:*}; c=${pair#*:}
  if python3 scenes.py "$O" "$l" "$c" > "$O/$l-$c.log" 2>&1 || python3 scenes.py "$O" "$l" "$c" > "$O/$l-$c.log" 2>&1; then
    echo "ok $pair"
  else
    echo "FAIL $pair: $(grep -v '^  ' "$O/$l-$c.log" | tail -1) @ $(grep 'scenes.py' "$O/$l-$c.log" | tail -1 | sed 's/.*line //')"
    failed="$failed $pair"
  fi
done
echo "failed:$failed"
