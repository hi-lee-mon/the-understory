#!/usr/bin/env bash
# handoff生成物（STATE.md / work/handoff/INDEX.md）用の git merge driver。
# これらは handoff_graph.py generate で nodes/ から一意に再生成できる派生ファイルなので、
# textual mergeをせず nodes/ の merge 結果から再生成した内容を正解とする。
# git からの呼び出し: driver %O %A %B %P —— 結果は %A へ書く。失敗時は非0で返し通常のconflictへ倒す。
set -u
[ $# -ge 4 ] || exit 1
A="$2"
P="$4"
root="$(git rev-parse --show-toplevel 2>/dev/null)" || exit 1
cd "$root" || exit 1
# nodes/ 自体が conflict している場合は再生成内容が不正になるが、その場合 merge 自体が
# 止まっているため人間が解消した後に generate をやり直す運用になり、ここでの結果は使われない。
python3 scripts/handoff_graph.py generate >/dev/null 2>&1 || exit 1
[ -f "$P" ] || exit 1
cp -- "$P" "$A" || exit 1
exit 0
