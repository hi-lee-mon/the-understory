#!/usr/bin/env bash
# handoff生成物のmerge自動解消をcloneへ登録する（cloneごとに1回）。
# merge driver（conflict自体を消す）と post-merge hook（merge後の正しい再生成）の両方を設定する。
# blueprint initialize でも実行され、新規snapshotでは登録済みの状態で始まる（Issue #579）。
set -eu
cd "$(git rev-parse --show-toplevel)"
git config merge.handoffgen.driver 'bash scripts/handoff_merge_driver.sh %O %A %B %P'
git config merge.handoffgen.name 'handoff生成物（nodes/から再生成して解消）'
cp scripts/handoff_post_merge_hook.sh .git/hooks/post-merge
chmod +x .git/hooks/post-merge
echo "handoff merge driver + post-merge hook を登録しました"
