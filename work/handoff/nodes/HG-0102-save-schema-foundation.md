---
{
  "id": "HG-0102",
  "title": "保存schema統一の土台",
  "type": "implementation",
  "status": "completed",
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
    194,
    196
  ]
}
---

# 保存schema統一の土台

## 現在有効な前提
- 全保存データのschema_version・移行手続き・raw CompoundTag脱却方針は統一済みである。

## 残リスク
- 新しい保存データを追加するときにlintやschema手続きへ載せなければ、同型の負債が再発する。

## 次の行動
- 完了済み。新規保存データを追加するときだけ、このnodeとsave schema lintの前提を参照する。

## 要点

監査問題02。SAVE-01（Issue #183 / PR #184）で、15 SavedDataと8 attachmentの棚卸しmanifest、schema lint、CI組込み、未版管理だった4件の共有SavedDataへの `schema_version=1` 追加、旧tagの初版1読み替え、`PlayerDiscards` の未来版押し戻し禁止を完了した。

SAVE-02設計（Issue #186）も完了した。raw `CompoundTag` attachment 7件をimmutable Java record＋`IAttachmentSerializer<CompoundTag,T>`へ移し、schema_versionは1のまま保存へ明示し、欠損=1・int以外=警告修復・未来版=保持警告・未知キー再帰保全で扱う方針が確定した。small encounterは `sites` を正本、rootは `latestSite` からの後方互換投影とする。ItemStack NBTは `SerializedItemStack` 相当で保全する。

SAVE-02a（Issue #187 / PR #192）も完了した。`SaveSchemaSupport` / `UnknownTagFields` / `NbtAttachmentSerializer` を導入し、`player_village` / `player_chapter01` / `player_prologue` / `player_molder` をimmutable typed record化した。lintは `typed_nbt_serializer` を検出し、VS-36は欠損・未来版・malformed schema、未知キー再帰copy、dynamic型不正、CSV順序、molder全固定キーを pass=18 fail=0 で検証した。必須8件回帰はALL PASS。

SAVE-02aレビューでは2つの型が重要だった。1つはimmutable更新で副作用後に古いsnapshotを全量上書きする欠陥（D38）、もう1つは `chest:<id>` と `chest:<id>:first` のsuffix衝突をNBT型まで見ずに誤分類する欠陥（D39）である。SAVE-02b/cでは同型を設計・実装レビューの必須観点にする。

SAVE-02b（Issue #188 / PR #194）も完了した。`player_small_encounter` は `sites` 正本・root互換投影・root-only旧データ移行を持つ `PlayerSmallEncounterState` へ移し、`player_foreign_leftovers` は固定slotと `next_slot` を保つ `PlayerForeignLeftoversState`＋`SerializedItemStack` へ移した。missing item・未知component・item内未知キー・malformed nested entryを再保存まで残し、完了/再未完でも反対側の履歴時刻を消さない。VS-36は pass=41 fail=0、必須回帰 `vs21/vs29/vs32/vs36` はALL PASS。レビューではraw container影付け（D40）、正本索引と派生投影の二重保持（D41）、履歴時刻0クリア（D42）を再発防止へ追加した。

SAVE-02c（Issue #189 / PR #196）も完了した。`player_nomi` を `PlayerNomiState` へ移し、出会い/命名/entity UUID/異物経路/迷子状態、`said_*` / `sniffed_*`、順序つき `visited_cells`、item idキーの `salvage_records` を既存保存形のままtyped化した。`ForeignChunkService` の異物経路更新もtyped APIへ統一し、copyOnDeath=true・syncなしは不変。VS-36は pass=60 fail=0、必須回帰 `vs19/vs20/vs21/vs28/vs29/vs36` はALL PASS。これでSAVE-02対象7件のtyped化が完了し、意図的なraw attachment例外は残っていない。

SAVE-02cレビューでは2つの型が重要だった。1つは `CompoundTag#get*` が数値tag全般を受けるのに、typed migrationが厳格な単一型だけを有効扱いしてv1意味を落とす欠陥（D43）。もう1つはcompound record内の1項目だけが不正なとき、record全体を作り直して正常な初回時刻・累計・未知キーまで消す欠陥（D44）である。後続のtyped migrationでは、数値互換と「有効fieldはtyped・不正fieldだけunknown隔離」を必須観点にする。

malformed containerの防御規則はSAVE-02bと同じである。同一NBTキーへcanonical containerとraw不正値を両立できないため、有効recordが無い間はrawを優先し、typed更新で有効recordができた後はcanonicalを優先する。通常データでは発生しない制約だが、実データで更新消失が観測された場合はschema v2/退避キー設計を別途再検討する。

## 次の推奨PR分割

1. SAVE-02a（Issue #187）：**完了**（PR #192。共通helper、4件のtyped record、lint語彙拡張、vs36新設）
2. SAVE-02b（Issue #188）：**完了**（PR #194。`player_small_encounter` / `player_foreign_leftovers`、sites正本化、SerializedItemStack）
3. SAVE-02c（Issue #189）：**完了**（PR #196。`player_nomi`、dynamic key、salvage record、malformed fixture）
4. HG-0102は完了。次はHG-0103の再起動回帰へ進む——**次の推奨着手**

正典変更ではなく、ADR-0007で承認済みの実装不足として扱う。
