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
    184,
    190,
    192,
    194
  ]
}
---

# 保存schema統一の土台

## 要点

監査問題02。SAVE-01（Issue #183 / PR #184）で、15 SavedDataと8 attachmentの棚卸しmanifest、schema lint、CI組込み、未版管理だった4件の共有SavedDataへの `schema_version=1` 追加、旧tagの初版1読み替え、`PlayerDiscards` の未来版押し戻し禁止を完了した。

SAVE-02設計（Issue #186）も完了した。raw `CompoundTag` attachment 7件をimmutable Java record＋`IAttachmentSerializer<CompoundTag,T>`へ移し、schema_versionは1のまま保存へ明示し、欠損=1・int以外=警告修復・未来版=保持警告・未知キー再帰保全で扱う方針が確定した。small encounterは `sites` を正本、rootは `latestSite` からの後方互換投影とする。ItemStack NBTは `SerializedItemStack` 相当で保全する。

SAVE-02a（Issue #187 / PR #192）も完了した。`SaveSchemaSupport` / `UnknownTagFields` / `NbtAttachmentSerializer` を導入し、`player_village` / `player_chapter01` / `player_prologue` / `player_molder` をimmutable typed record化した。lintは `typed_nbt_serializer` を検出し、VS-36は欠損・未来版・malformed schema、未知キー再帰copy、dynamic型不正、CSV順序、molder全固定キーを pass=18 fail=0 で検証した。必須8件回帰はALL PASS。

SAVE-02aレビューでは2つの型が重要だった。1つはimmutable更新で副作用後に古いsnapshotを全量上書きする欠陥（D38）、もう1つは `chest:<id>` と `chest:<id>:first` のsuffix衝突をNBT型まで見ずに誤分類する欠陥（D39）である。SAVE-02b/cでは同型を設計・実装レビューの必須観点にする。

SAVE-02b（Issue #188 / PR #194）も完了した。`player_small_encounter` は `sites` 正本・root互換投影・root-only旧データ移行を持つ `PlayerSmallEncounterState` へ移し、`player_foreign_leftovers` は固定slotと `next_slot` を保つ `PlayerForeignLeftoversState`＋`SerializedItemStack` へ移した。missing item・未知component・item内未知キー・malformed nested entryを再保存まで残し、完了/再未完でも反対側の履歴時刻を消さない。VS-36は pass=41 fail=0、必須回帰 `vs21/vs29/vs32/vs36` はALL PASS。レビューではraw container影付け（D40）、正本索引と派生投影の二重保持（D41）、履歴時刻0クリア（D42）を再発防止へ追加した。

残る中核は、SAVE-02cの実装である。ここが終わるまでHG-0102は完了にしない。

## 次の推奨PR分割

1. SAVE-02a（Issue #187）：**完了**（PR #192。共通helper、4件のtyped record、lint語彙拡張、vs36新設）
2. SAVE-02b（Issue #188）：**完了**（PR #194。`player_small_encounter` / `player_foreign_leftovers`、sites正本化、SerializedItemStack）
3. SAVE-02c（Issue #189）：`player_nomi`、`said_*` / `sniffed_*` / `salvage_records` のtyped化——**次の推奨着手**
4. SAVE-02完了後にHG-0103の再起動回帰へ進む

正典変更ではなく、ADR-0007で承認済みの実装不足として扱う。
