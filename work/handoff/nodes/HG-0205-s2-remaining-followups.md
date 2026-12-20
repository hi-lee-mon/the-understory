---
{
  "id": "HG-0205",
  "title": "S2残件の設計/実装列",
  "type": "workstream",
  "status": "pending",
  "canonicality": "operational",
  "truth": "github",
  "updated": "2026-12-15",
  "summary": "S2-08/09/13とN-DEV-301/N-ECO-301は監査フォロー後に順序再評価する。S2-09/13とN-DEV-301はx-high TODO待ち、S2-07とは分けて追跡する",
  "priority": 155,
  "issues": [
    138,
    139,
    157,
    160,
    171
  ],
  "links": [
    {
      "rel": "part_of",
      "target": "HG-0002"
    },
    {
      "rel": "depends_on",
      "target": "HG-0101"
    },
    {
      "rel": "references",
      "target": "HG-0201"
    },
    {
      "rel": "references",
      "target": "HG-0343"
    },
    {
      "rel": "references",
      "target": "HG-0344"
    },
    {
      "rel": "references",
      "target": "HG-0345"
    }
  ]
}
---

# S2残件の設計/実装列

## 現在有効な前提
- S2-07以外の残件は#138/#139/#157/#160/#171として追跡されている。
- S2-09は`work/todo/xhigh_carry_provenance_139.md`、S2-13は`work/todo/xhigh_base_interior_common_bin_171.md`、N-DEV-301は`work/todo/xhigh_salvage_forge_crafting_157.md`のx-high設計完了を待つ。
- 監査の推奨順ではschema・実体・計測・章量産基盤を先に直す。

## 残リスク
- 正典変更が必要な設計Issueと実装不足で進められるIssueを混ぜると、承認要否を誤る。

## 次の行動
- 監査フォロー後に順序を再評価し、正典変更要否ごとにIssueを分けて再開する。

## 要点

S2-07以外の残件として、#138（携行品UI）、#139（携行証明/復路フィルタ）、#157（拾得鍛錬台の正典製作手続）、#160（宝箱戦利品）、#171（拠点内装の個別発見と共同UI）がある。

監査の推奨順ではschema・実体・計測・章量産基盤を先に直す。これらを再開するときは、正典変更が必要な設計Issueと実装不足で進められるIssueを分ける。S2-13は月見の小屋内装・接触拾得距離・共同箱UI・共同捨て場権限を跨ぐため、mainで実装せずx-high TODOの完了を待つ。N-DEV-301も正典コスト・制作体系・素材供給章・JEI案内を跨ぐため同じくx-high TODOの完了を待つ。
