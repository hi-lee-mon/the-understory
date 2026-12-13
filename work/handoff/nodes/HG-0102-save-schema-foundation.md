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
  ]
}
---

# 保存schema統一の土台

## 要点

監査問題02。`PlayerDiscards` にはschema_versionがあるが、raw `CompoundTag` の個別状態やSavedDataで版管理が統一されていない。章量産前に、保存データの分類・版・移行テストを共通化する。

## 推奨する最初のPR分割

1. 保存データの棚卸し表とschema規約
2. 共通loader/migration helper
3. raw CompoundTag系のversioned record化
4. 旧データからの移行検証

正典変更ではなく、ADR-0007で承認済みの実装不足として扱う。
