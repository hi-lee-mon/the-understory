---
{
  "id": "HG-0342",
  "title": "measurement foreign scan空間index",
  "type": "implementation",
  "status": "active",
  "canonicality": "operational",
  "truth": "node",
  "updated": "2026-12-19",
  "summary": "measurement foreign discoveryの毎tick全件scanを、prime意味を保つ構造世代cacheと中心cell indexへ置き換える",
  "priority": 143,
  "issues": [
    436
  ],
  "prs": [
    437
  ],
  "refs": [
    "mod/src/main/java/com/understory/foreign/ForeignWorldData.java",
    "mod/src/main/java/com/understory/measurement/MeasurementGameplayService.java",
    "mod/src/test/java/com/understory/foreign/ForeignWorldDataIndexTest.java",
    "scripts/check_measurement_foreign_scan.py",
    "work/audits/measurement_foreign_index_436_2026-12-19.md"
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
      "target": "HG-0335"
    }
  ]
}
---

# measurement foreign scan空間index

## 現在有効な前提

- measurement foreign discoveryは64B cellの中心indexから近傍候補だけを見る。
- 遠方primeの意味は、site構造世代ごとに1回だけvisible siteを走査するcacheで維持する。
- `ForeignWorldData.sites()`は読み取り専用で、追加/削除/復元は構造世代を進める。

## 残リスク

- gameplay側の接触/共有発見scanは全件scanのままである。
- indexは候補集中時には全件scanへ近づくが、通常の分散配置では走査を減らす。

## 次の行動

- PR/CI/merge/Issue #436 close/risk受入を完了する。
- HG-0111の計測歪み記述を、foreign discovery分は緩和済みと更新する。

## 要点

実client性能計測ではmeasurement自身の負荷を混ぜないことが重要である。foreign siteは投棄や章進行で増えるため、20Hz全件scanを中心cell indexへ置き換えた。

`primed`は単なる近傍cacheではなく、生成直後siteの即時発火を防ぐ意味と、遠方siteを近接初回で発火させる意味を持つ。index化でこの順序が変わらないよう、構造世代cacheとVS-40 fixtureで固定した。

## 完了条件

- JUnitとVS-40がPASSする
- fast/standard gateがPASSする
- measurement foreign scan lintが全件scan回帰を防ぐ
- PR/CI/merge/Issue close/risk受入が完了する
