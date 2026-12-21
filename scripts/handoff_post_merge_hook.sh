#!/usr/bin/env bash
# post-merge hook（setup_handoff_merge.sh が .git/hooks/post-merge へ配置する）。
# merge driver は ort の in-memory merge 中に走るため working tree の nodes/ が merge 前の状態で、
# 生成される STATE.md/INDEX.md は conflict 無し・破損無しだが古い内容になりうる。
# merge 完了後に nodes/ が確定してから再生成し、ずれがあれば merge commit へ amend で畳み込む。
# fast-forward merge や自分が作った merge commit 以外は触らない。
set -u
root="$(git rev-parse --show-toplevel 2>/dev/null)" || exit 0
cd "$root" || exit 0
# HEADがmerge commit（親2以上）のときだけamend対象。ff mergeの場合はpulledな他人commitを書き換えないよう何もしない。
parents="$(git rev-list --parents -n1 HEAD 2>/dev/null | wc -w)"
[ "$parents" -ge 3 ] || exit 0
python3 scripts/handoff_graph.py generate >/dev/null 2>&1 || exit 0
if ! git diff --quiet -- STATE.md work/handoff/INDEX.md 2>/dev/null; then
    git add STATE.md work/handoff/INDEX.md 2>/dev/null || exit 0
    git commit --amend --no-edit --no-verify >/dev/null 2>&1
fi
exit 0
