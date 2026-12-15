# HG-0108a content_owner 分類表（2026-12-15）

## 目的

`content_owner` は「どの章・共通系がそのcontentの正本を持つか」を示す分類。JSONの保存パスは歴史的な配置であり、ownerとは一致しなくてよい。pathから機械推論せず、場所名・機能・正典エリアで分類する。

## 集計

| owner | production placements | 意味 |
|---|---:|---|
| `prologue` | 21 | 漂着浜・小選択・導入導線。章クリア扱いしない序章content |
| `chapter01_moon_forest` | 99 | 月照林・月下小島・第1章ボス/結末/拾得物 |
| `shared` | 17 | 集まり手の村・村の生活・結末後も共有される装置 |
| 合計 | 137 | 本番配置総数 |

検証配置は別root `placements_test` に9件あり、すべて `content_owner=test`。

## 分類規則

1. `placements/chapter01/drift_beach/...` はpath上chapter01配下でもownerは `prologue`。漂着浜は序章の正本であり、第1章の攻略進行へ属さない。
2. `placements/chapter01/village/...` はownerを `shared`。集まり手の村は章をまたぐ生活圏で、第1章だけの占有物ではない。
3. `moon_forest` / `moonlit_islet` のworld contentは `chapter01_moon_forest`。小遭遇コア・結末の欠片・章素材を含む。
4. `placements_test` はpathや内容に関わらず `test`。本番worldへ混ぜない。
5. loreは `prologue_*` を `prologue`、その他の現行第1章断片を `chapter01_moon_forest` とする。現行loreは prologue 7件・chapter01 20件。

## pathとownerが違う代表例

- `placements/chapter01/drift_beach/foreign_chunk.json` → `prologue`
- `placements/chapter01/village/archive_note.json` → `shared`
- `placements/chapter01/moon_forest/end1.json` → `chapter01_moon_forest`

この不一致をlintが許すのは意図的。一方、`content_owner` 欠落、未知owner、test境界違反、動的取得状態の混入は `scripts/check_content_definitions.py` でfailにする。
