---
{
  "id": "HG-0371",
  "title": "改善メモ残件の棚卸し",
  "type": "audit",
  "status": "completed",
  "canonicality": "operational",
  "truth": "github",
  "updated": "2026-12-20",
  "summary": "改善メモ未対応4件を対応済/方針決定へ仕分け、公開jar分離の完了・音声/shader/巨大serviceの所有者を固定する",
  "priority": 2,
  "issues": [507],
  "prs": [509],
  "refs": [
    "work/scrum/improvement_memos.md",
    "work/audits/memo_inventory_507_2026-12-20.md",
    "work/handoff/nodes/HG-0111-client-performance-verification.md",
    "work/handoff/nodes/HG-0334-public-jar-verification-separation.md"
  ],
  "links": [
    {
      "rel": "references",
      "target": "HG-0111"
    },
    {
      "rel": "references",
      "target": "HG-0112"
    }
  ]
}
---

# 改善メモ残件の棚卸し

## 現在有効な前提

- 公開jar検証コード分離はIssue #413で完了済みで、built jarにverify classと検証専用contentは入らない。
- 音の意味をplayer別に見る第一手段はserver側sound packet記録。OS音声シンク分離は実音波形が必要な時だけ検討する。
- shader ON4件は章統合プレイテストとHG-0111の実client shader matrixで確認し、エージェントは実client計測を自律実行しない。
- measurement系巨大serviceはx-high measurement物理除去設計待ち。`ForeignChunkService` はIssue #508が第一段分割の所有者。

## 残リスク

- server側sound packet記録は実音の音量バランスやOS出力の混ざり方までは証明しない。
- shader ON4件は解決済みではなく、所有者を固定した実client確認待ちである。
- `ForeignChunkService` の巨大さはIssue #508完了まで残る。

## 次の行動

- 完了済み。参照のみ。改善メモへ新しい未対応が入ったら、消費先Issueまたは方針決定の所有者を同時に書く。

## 要点

棚卸し後、`work/scrum/improvement_memos.md` の `[未対応]` 行は0件になった。公開jar分離は対応済み、音声・shader・巨大serviceは方針決定である。方針決定は「もう確認不要」ではなく、次の所有者と採用しない手段を固定した状態を意味する。

## 完了条件

- 公開jar検証コード分離がIssue #413の完了へ接続される
- 音声分離・shader ON・巨大serviceに現行方針と次の所有者が書かれる
- ForeignChunkService第一段分割のIssue #508が起票される
- runtime・save schema・content registry・measurement contractを変更しない
- fast/standard gate・PR/CI/merge/Issue #507 close/risk受入が完了する

## 完了証跡

- built jarで `com/understory/verify/` entriesと検証専用contentが0件。
- `grep -c '^- \[未対応\]' work/scrum/improvement_memos.md` が0件。
- fast/standard gate PASS。詳細レビューは `work/audits/memo_inventory_507_2026-12-20.md`。
