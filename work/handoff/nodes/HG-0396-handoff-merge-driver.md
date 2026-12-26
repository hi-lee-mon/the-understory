---
{
  "id": "HG-0396",
  "title": "handoff生成物のmerge conflict自動解消",
  "type": "implementation",
  "status": "completed",
  "canonicality": "operational",
  "truth": "github",
  "updated": "2026-12-21",
  "summary": "STATE.md/INDEX.mdのmerge conflictをmerge driver（conflict消去）とpost-merge hook（正しい再生成commit）の二段構成で自動解消する",
  "priority": 3,
  "issues": [579],
  "refs": [
    "scripts/handoff_merge_driver.sh",
    "scripts/handoff_post_merge_hook.sh",
    "scripts/setup_handoff_merge.sh",
    ".gitattributes",
    "work/audits/handoff_merge_driver_579_2026-12-21.md"
  ],
  "links": [],
  "prs": [580]
}
---

# handoff生成物のmerge conflict自動解消

## 現在有効な前提

- merge driver（`merge=handoffgen`）はconflictを消すが、ortのin-memory merge制約で出力は古い内容になりうる。正しい内容への修正はpost-merge hookが担う二段構成。
- 登録はcloneローカル——`bash scripts/setup_handoff_merge.sh`をcloneごとに1回。blueprint initializeで新規snapshotへ自動配備。未登録cloneでは従来通りの挙動で退化なし。
- textual mergeはentries重複の構造破損を黙って混入しうる（実機で再現）——再生成driverは常にnodes/の一意の写像で原理的に安全。

## 残リスク

- nodes/自体がconflictするmergeではhookが走らず従来通り手動解消＋generate。
- 再生成commitはmergeのたびに1つ増えうる（conflict発生時のみ）。

## 次の行動

- blueprint initialize登録が次回snapshotで有効になったことを確認したら完了化。
