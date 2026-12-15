---
{
  "id": "HG-0302",
  "title": "引き継ぎグラフ導入",
  "type": "implementation",
  "status": "completed",
  "canonicality": "operational",
  "truth": "node",
  "updated": "2026-12-15",
  "summary": "STATE肥大化を止めるため、ノード正本・生成STATE/INDEX・validate/generate/check scriptを導入した",
  "priority": 11,
  "issues": [
    180
  ],
  "refs": [
    "work/handoff/SCHEMA.md",
    "scripts/handoff_graph.py",
    "docs/30_adr/0011_handoff_graph.md"
  ],
  "links": [
    {
      "rel": "part_of",
      "target": "HG-0101"
    },
    {
      "rel": "verifies",
      "target": "HG-0101"
    }
  ],
  "prs": [
    181
  ]
}
---
# 引き継ぎグラフ導入

## 現在有効な前提
- node正本・生成STATE/INDEX・validate/generate/check scriptによるhandoff graph v1は導入済みである。
- HG-0305でschema v2・固定3項目・`brief`・selftestが追加され、現行運用はschema v2である。

## 残リスク
- このnodeの詳細にはv1導入時点の説明が残るため、現行手順と混同しないこと。

## 次の行動
- 完了済み。現行運用は`work/handoff/SCHEMA.md` schema v2とHG-0305を参照し、このnodeは導入経緯の確認にだけ使う。

## 要点

ユーザー提案に基づく運用止血の残件として、ノードを正本にし、STATE.mdを生成ビューへ変える基盤を導入した。過去STATEはHG-9001へ保存し、CIで生成物ずれと構造崩れを検出する。

## 導入後の更新手順

1. `work/handoff/nodes/` のノードを追加/更新
2. `python3 scripts/handoff_graph.py generate`
3. `python3 scripts/handoff_graph.py check`
4. 変更をPRへ入れる

## 導入後レビューの補完

初回移行では現在作業を優先しすぎて、Phase境界手続き・環境更新承認待ち・GitHub security設定など、旧STATEの未決/長期監視項目の一部が初期ノードへ漏れた。closeoutで HG-0006/HG-0206/HG-0207/HG-0208 を追加し、この型を review_checklist C36 へ登録した。旧STATEの残表記の棚卸しは HG-0208 で追う。
