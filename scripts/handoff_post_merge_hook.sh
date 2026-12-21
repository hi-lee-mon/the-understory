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
# 真のmerge完了かを MERGE_HEAD で判定する。squash mergeではMERGE_HEADが作られないため、
# HEADがたまたまmerge commitのときに誤爆してreview前のsquash変更をcommitしない（Review指摘BUG_0003）。
# ff mergeでもMERGE_HEADは残らないので、pulled commitを書き換える心配はない。
git rev-parse -q --verify MERGE_HEAD >/dev/null 2>&1 || exit 0
# merge対象外のnodeに未commitの編集があると、再生成がそれを呑んでviewだけ先行commitし
# committed nodesとviewが不整合になる（Review指摘BUG_0002）。汚れているときは自動commitせず、
# fast gateのcheckが検出する通常運用へ任せる。
if ! git diff --quiet -- work/handoff/nodes 2>/dev/null; then
    exit 0
fi
if ! git diff --cached --quiet -- work/handoff/nodes 2>/dev/null; then
    exit 0
fi
python3 scripts/handoff_graph.py generate >/dev/null 2>&1 || exit 0
if ! git diff --quiet -- STATE.md work/handoff/INDEX.md 2>/dev/null; then
    git add STATE.md work/handoff/INDEX.md 2>/dev/null || exit 0
    git commit -m "handoff生成物をmerge後のnodesから再生成" --no-verify >/dev/null 2>&1
fi
exit 0
