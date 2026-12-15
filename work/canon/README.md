# 正典トレーサビリティ（canon_id）規格 — HG-0109a

## canon_id とは

正典 docs/52（実文台帳）の TX-ID と実装JSONを結ぶ紐。`TX-00-F01` のような形式で、
lore_pages のJSONへ任意項目 `canon_id` として入れる（`ContentDefinitions.java` の codec）。
placements はファイル名の `tx00_grf02_*` 接頭辞が canon ID を背負う（派生規則は lint 内 `canon_id_from_placement_name`）。

## content_owner との役割分担

- **`canon_id`** — **何であるか**：正典のどの行の実文か。本文突合・実装漏れ検出のための1対1の紐。
  正典に台帳行を持たない実装（環境の写し等）は `canon_id` を付けず lint の `IMPL_EXTRA_REGISTRY` へ根拠付きで登録する。
- **`content_owner`** — **誰のものか**：章単位のコンテンツ所有（`chapter01_moon_forest` / `prologue` 等）。
  データパックのスコープ・章単位の有効化/無効化・所有権lintに使う。正典行と無関係に全コンテンツが持つ。

例: `prologue_f01_moon_picture.json` は `canon_id: TX-00-F01`（正典のどの行か）かつ
`content_owner: prologue`（序章スコープのコンテンツ）。配置 `tx00_f01_moon_picture.json` は
`content_owner: prologue` を持ち、ファイル名が `TX-00-F01` を背負う。

## lint（`scripts/check_canon_traceability.py`）

fast gate で実行。検出するもの：

| 種別 | 意味 |
| --- | --- |
| canon-missing-impl | 正典にあるのに lore page 実装がない |
| canon-missing-placement | 正典にあるのに配置がない（落書き/拾得物系） |
| impl-missing-canon | lore page に canon_id がない |
| impl-canon-unknown / placement-canon-unknown | canon_id が正典に存在しない |
| impl-canon-duplicate / placement-canon-duplicate | 同じ canon_id の重複 |
| text-mismatch | 正典本文と実装テキストの不一致（空白・頁マーカー正規化後） |
| placement-lore-missing / inconsistent | 配置が指す lore page の不存在・canon_id 不一致 |

failにしない既知のずれ（honesty 機構——黙ってゲーム内文章を書き換えず個別Issueで追跡）：

- `KNOWN_CANON_GAPS` — 正典にあるのに実装がない既知行（例: TX-00-FLV01 → Issue #316）
- `KNOWN_DIVERGENCES` — 本文が既知の形でずれているもの（例: TX-01-F10/TX-00-LET01 → Issue #315）
- `KNOWN_UNCOVERED_PREFIXES` — 語り・台詞・図鑑などコード実装の行は lint v1 対象外（Issue #317）

## 対応表

`python3 scripts/check_canon_traceability.py --report` で `work/canon/traceability_table.md` を生成する
（生成物——手編集しない）。第1章スコープ（TX-00/TX-01）の canon→実装→配置→状態の台帳。

## スコープ外（v1）

- 第2章分の canon_id 投入——第2章本体（Issue #140）で最初からこの形で追加する
- 正典への新規採番——必要になったら正典確認Issueを立てる
- NOMI/SER/図鑑などコード内文字列の本文突合——Issue #317
