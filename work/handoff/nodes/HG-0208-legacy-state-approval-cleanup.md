---
{
  "id": "HG-0208",
  "title": "旧STATEの承認待ち残表記の棚卸し",
  "type": "decision",
  "status": "completed",
  "canonicality": "operational",
  "truth": "node",
  "updated": "2026-12-20",
  "summary": "旧STATEの未決欄5系統を現行有効・別Issue移行・運用前提化へ分類した",
  "priority": 185,
  "issues": [
    483
  ],
  "prs": [
    484
  ],
  "refs": [
    "work/audits/legacy_state_approval_cleanup_483_2026-12-20.md"
  ],
  "links": [
    {
      "rel": "part_of",
      "target": "HG-0002"
    },
    {
      "rel": "references",
      "target": "HG-9001"
    },
    {
      "rel": "references",
      "target": "HG-0300"
    },
    {
      "rel": "references",
      "target": "HG-0202"
    },
    {
      "rel": "references",
      "target": "HG-0206"
    },
    {
      "rel": "references",
      "target": "HG-0207"
    }
  ]
}
---

# 旧STATEの承認待ち残表記の棚卸し

## 現在有効な前提
- 旧STATEの打ち消し線なし未決5系統は棚卸し済みである。
- Blueprint/skill更新はHG-0206、GitHub security設定はHG-0207、Issue #39の27件はHG-0202で追跡する現行有効な待ちである。
- Issue #1の判断2件はIssue #179/HG-0355へ移行済みで、旧Issueの未決として復活させない。
- 再設計方向は明示承認へ書き換えず、現行未決でもない運用前提として扱う。

## 残リスク
- 再設計方向そのものを覆す場合は、棚卸し済みとせず新たな方向性判断としてユーザーへ提示する必要がある。

## 次の行動
- 完了済み。参照のみ。現行有効な待ちはHG-0202/HG-0206/HG-0207を見る。

## 要点

旧STATEの未決欄をそのまま現行へ移すと、完了・移行済みの判断を復活させる。ただし、明示承認のない方向性を後続進行だけで承認済みへ昇格してもいけない。分類表の正本は `work/audits/legacy_state_approval_cleanup_483_2026-12-20.md`。

## 完了条件

- 打ち消し線なし5系統を列挙し、証拠つきで分類する
- 現行有効な待ちをHG-0202/HG-0206/HG-0207へ接続する
- 再設計方向を明示承認なしに承認済みと書かない
- PR/CI/merge/Issue #483 close/risk受入が完了する

## 完了証跡

- Issue #1/#37/#38 closed、Issue #39/#179 openを確認した。
- handoff graph validation PASS。
