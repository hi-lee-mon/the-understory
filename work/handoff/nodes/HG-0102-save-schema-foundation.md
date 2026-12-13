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
    183,
    186,
    187,
    188,
    189
  ],
  "prs": [
    184
  ]
}
---

# 保存schema統一の土台

## 要点

監査問題02。SAVE-01（Issue #183 / PR #184）で、15 SavedDataと8 attachmentの棚卸しmanifest、schema lint、CI組込み、未版管理だった4件の共有SavedDataへの `schema_version=1` 追加、旧tagの初版1読み替え、`PlayerDiscards` の未来版押し戻し禁止を完了した。

SAVE-02設計（Issue #186）も完了した。raw `CompoundTag` attachment 7件をimmutable Java record＋`IAttachmentSerializer<CompoundTag,T>`へ移し、schema_versionは1のまま保存へ明示し、欠損=1・int以外=警告修復・未来版=保持警告・未知キー再帰保全で扱う方針が確定した。small encounterは `sites` を正本、rootは `latestSite` からの後方互換投影とする。ItemStack NBTは `SerializedItemStack` 相当で保全する。

残る中核は、SAVE-02a/b/cの実装である。ここが終わるまでHG-0102は完了にしない。

## 次の推奨PR分割

1. SAVE-02a（Issue #187）：共通helperと `player_village` / `player_chapter01` / `player_prologue` / `player_molder`、lint語彙拡張、vs36新設
2. SAVE-02b（Issue #188）：`player_small_encounter` / `player_foreign_leftovers`、sites正本化、SerializedItemStack
3. SAVE-02c（Issue #189）：`player_nomi`、`said_*` / `sniffed_*` / `salvage_records` のtyped化
4. SAVE-02完了後にHG-0103の再起動回帰へ進む

正典変更ではなく、ADR-0007で承認済みの実装不足として扱う。
