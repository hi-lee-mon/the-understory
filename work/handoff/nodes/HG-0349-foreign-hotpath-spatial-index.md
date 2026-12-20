---
{
  "id": "HG-0349",
  "title": "foreign gameplay hot path中心index",
  "type": "implementation",
  "status": "completed",
  "canonicality": "operational",
  "truth": "node",
  "updated": "2026-12-20",
  "summary": "foreign/edgeのplayer近傍判定をall-site中心indexへ移し、長期投棄・複数人でもplayer tickの全件scanを避ける",
  "priority": 142,
  "issues": [
    455
  ],
  "prs": [
    456
  ],
  "refs": [
    "mod/src/main/java/com/understory/foreign/ForeignWorldData.java",
    "mod/src/main/java/com/understory/foreign/ForeignChunkService.java",
    "mod/src/main/java/com/understory/world/ZoneResolver.java",
    "mod/src/test/java/com/understory/foreign/ForeignWorldDataIndexTest.java",
    "scripts/check_foreign_hotpath_scan.py",
    "work/audits/foreign_hotpath_index_455_2026-12-20.md"
  ],
  "links": [
    {
      "rel": "part_of",
      "target": "HG-0003"
    },
    {
      "rel": "references",
      "target": "HG-0111"
    },
    {
      "rel": "references",
      "target": "HG-0342"
    }
  ]
}
---

# foreign gameplay hot path中心index

## 現在有効な前提

- `ForeignWorldData`の中心indexはforeignとedge landを両方持ち、`foreignSitesNear`はforeign filterを保つ。
- player近傍の接触・共有発見・残置品・縁の地offer・羅針盤・cue・overlay操作・chunk再送・reality zone判定は中心indexの候補から厳密filterする。
- queryは候補を取るだけで、kind/owner/discoverer/距離/垂直/chunk交差/overlay位置の意味は従来の厳密filterが持つ。
- `synchronizeRealBlocks`・`processWorldgenStaging`・`occupiedSiteCenters`はglobal責務のため全件scanを残す。

## 残リスク

- query半径やcell補正を誤ると近傍判定を黙って落としうる。R-64で監視し、lint・pure unit test・全件回帰で抑える。
- indexは候補集中時には全件scanへ近づく。通常の分散配置では走査を減らすが、極端な密集配置の性能は未計測である。

## 次の行動

- 完了済み。参照のみ。
- 実client計測（HG-0111）でserver tick負荷を読むとき、foreign近傍処理は中心index前提で解釈する。

## 要点

measurement向けindexをforeign-onlyのまま流用するとedge landを落とすため、index自体をall-site化した。foreign専用の呼び出しではfilterを保ち、既存のmeasurement意味を変えない。

## 検証

- `ForeignWorldDataIndexTest` 9件PASS
- fast/standard gate PASS
- 全件通常回帰50件ALL PASS
- 全件再起動回帰11件ALL PASS
- VS-40 measurement・VS-40 restart・VS-41 discovery measurement PASS
