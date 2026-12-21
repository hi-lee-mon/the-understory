#!/usr/bin/env bash
# post-merge hook（setup_handoff_merge.sh が .git/hooks/post-merge へ配置する）。
# merge driver は ort の in-memory merge 中に走るため working tree の nodes/ が merge 前の状態で、
# 生成される STATE.md/INDEX.md は conflict 無し・破損無しだが古い内容になりうる。
# merge 完了後に nodes/ が確定してから再生成し、ずれがあれば小さな follow-up commit として畳み込む。
# amend は post-merge 時点で MERGE_HEAD が残っており git が拒否するため使えない（実機検証済み）。
# fast-forward merge では merge commit が無いので何もしない（pulled な他人 commit を書き換えない）。
set -u
root="$(git rev-parse --show-toplevel 2>/dev/null)" || exit 0
cd "$root" || exit 0
# HEADがmerge commit（親2以上）のときだけ再生成commitを載せる。ff mergeの場合は触らない。
parents="$(git rev-list --parents -n1 HEAD 2>/dev/null | wc -w)"
[ "$parents" -ge 3 ] || exit 0
python3 scripts/handoff_graph.py generate >/dev/null 2>&1 || exit 0
if ! git diff --quiet -- STATE.md work/handoff/INDEX.md 2>/dev/null; then
    git add STATE.md work/handoff/INDEX.md 2>/dev/null || exit 0
    git commit -m "handoff生成物をmerge後のnodesから再生成" --no-verify >/dev/null 2>&1
fi
exit 0
