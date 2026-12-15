---
{
  "id": "HG-0108",
  "title": "章量産基盤",
  "type": "implementation",
  "status": "active",
  "canonicality": "operational",
  "truth": "node",
  "updated": "2026-12-15",
  "summary": "章schema v2・共通章状態・結末adapter/effect・村書物/予告・宝箱lootを7実装Issueで整え、第2章をデータ追加中心で作れるようにする",
  "priority": 80,
  "issues": [
    281,
    282,
    283,
    284,
    285,
    286,
    287,
    288,
    289,
    140
  ],
  "refs": [
    "work/audits/2026-12-13_problem_inventory.md",
    "work/design/2026-12-15_hg0108_inventory.md"
  ],
  "links": [
    {
      "rel": "part_of",
      "target": "HG-0100"
    },
    {
      "rel": "depends_on",
      "target": "HG-0107"
    },
    {
      "rel": "blocks",
      "target": "HG-0200"
    },
    {
      "rel": "next",
      "target": "HG-0109"
    }
  ]
}
---

# 章量産基盤

## 現在有効な前提
- 棚卸しと設計Issue #281が完了し、実装Issue #282〜#288へ分割済みである。
- 現行実装は章1前提の箇所が残り、第2章をデータ追加中心では作れない。
- 正典変更が必要な本体設計はないが、docs/48のマルチ予告記述は #289 でユーザー確認へ分離した。

## 残リスク
- schema v2・registry contract・canonical text contractを先に入れるため、consumer実装までの間はplanned entryの放置に注意する。
- 共有/個別保存migrationとnetwork payload変更はVS-26/28/36/37/42へ影響しやすい。
- 村報・予告頁の正典文言修正は内部適合だが、既存fixtureの期待文を更新する必要がある。

## 次の行動
- まず #282 / HG-0108a で章schema v2・preview definition・content lintを実装し、その後 #283〜#288 を依存順に進める。

## 要点

監査問題01。現行は `PLAYER_CHAPTER01` など章1前提で、第2章はデータ追加だけでは作れない。章の場所列・進行・結末・救出条件・検証をschema化する。

## 実装Issue分割

1. #282 / HG-0108a：章schema v2・preview definition・content lint
2. #283 / HG-0108b：共通章状態schema v3と個別`PlayerChapterStates` migration
3. #284 / HG-0108c：結末ライフサイクル本体の章汎化
4. #285 / HG-0108d：第1章ending effectsのtyped effect migration
5. #286 / HG-0108e：村書物・予告頁・淀み計算のデータ消費
6. #287 / HG-0108f：宝箱loot table化と正典構成への適合
7. #288 / HG-0108g：第2章試験データでの端到端証明

レビュー子セッションはorg quotaで起動できないため、設計とチケットは親セッションでchecklist自己レビュー済み。主要な追加修正はIssue #281のレビュー記録に記載している。
