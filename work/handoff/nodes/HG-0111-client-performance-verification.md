---
{
  "id": "HG-0111",
  "title": "クライアント性能と描画検証",
  "type": "verification",
  "status": "pending",
  "canonicality": "operational",
  "truth": "node",
  "updated": "2026-12-16",
  "summary": "FPS/frame time/VRAM/実体数とshader 3系統+Distant Horizonsの検証行列を作る",
  "priority": 110,
  "refs": [
    "docs/30_adr/0009_performance_policy.md",
    "docs/75_vertical_slice_implementation_design.md",
    "work/audits/2026-12-13_problem_inventory.md"
  ],
  "links": [
    {
      "rel": "part_of",
      "target": "HG-0100"
    },
    {
      "rel": "depends_on",
      "target": "HG-0110"
    },
    {
      "rel": "next",
      "target": "HG-0112"
    }
  ]
}
---

# クライアント性能と描画検証

## 現在有効な前提
- サーバー側性能計測はあるが、配信者clientのFPS/frame time/VRAM/描画実体数とshader行列は未整備である。

## 残リスク
- direct server検証だけでは、実client描画や物理的な重さを証明できない。
- 計測中はmeasurement側のper-tick走査（isle visit・foreign discoveryが全サイト対象・20Hz）がserver tickへ乗る。本番では無効化されるため計測値は悲観側へずれうる（2026-12-16レビューで確認）。

## 次の行動
- 同一観測点のclient計測手順とshader OFF/ON・Complementary/BSL/Sildur・Distant Horizons有無の行列を作る。

## 要点

監査問題15。サーバー負荷は測っているが、配信者のクライアントで重いかどうかの証拠が弱い。Complementary以外とDistant Horizonsは未確認。

## 推奨方針

- 同じ観測点でFPS/frame time/描画実体数を記録する
- shader OFF/ON、Complementary/BSL/Sildur、Distant Horizons有無を行列化する
- 未確認組合せを完了扱いしない
