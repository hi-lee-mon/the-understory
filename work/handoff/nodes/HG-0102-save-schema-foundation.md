---
{
  "id": "HG-0102",
  "title": "保存schema統一の土台",
  "type": "implementation",
  "status": "active",
  "canonicality": "operational",
  "truth": "node",
  "updated": "2026-12-13",
  "summary": "全保存データのschema_version・移行手続き・raw CompoundTag脱却方針を統一する",
  "priority": 20,
  "refs": [
    "docs/30_adr/0007_save_state_sync.md",
    "work/audits/2026-12-13_problem_inventory.md"
  ],
  "links": [
    {
      "rel": "part_of",
      "target": "HG-0100"
    },
    {
      "rel": "depends_on",
      "target": "HG-0101"
    },
    {
      "rel": "next",
      "target": "HG-0103"
    }
  ],
  "issues": [
    183
  ],
  "prs": [
    184
  ]
}
---

# 保存schema統一の土台

## 要点

監査問題02。SAVE-01（Issue #183 / PR #184）で、15 SavedDataと8 attachmentの棚卸しmanifest、schema lint、CI組込み、未版管理だった4件の共有SavedDataへの `schema_version=1` 追加、旧tagの初版1読み替え、`PlayerDiscards` の未来版押し戻し禁止を完了した。

残る中核は、raw `CompoundTag` attachment 7件の型付きrecord化と、schema欠損/未来版/未知フィールドを統一的に扱う共通loader・migration helperである。ここが終わるまでHG-0102は完了にしない。

## 次の推奨PR分割

1. raw attachmentの構造と既存キーの棚卸しをコードから確定し、共通schema/migration helperの設計レビューを行う
2. 単純進行状態（村・第1章・没腐時計）を型付きrecord化する
3. 複合状態（ノミ・序章・小遭遇・異物残置）を型付きrecord化し、未知キー保全方針を実装する
4. 旧データからの移行検証をVERIFYへ追加する

正典変更ではなく、ADR-0007で承認済みの実装不足として扱う。
