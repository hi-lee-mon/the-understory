---
{
  "id": "HG-0114",
  "title": "第1章語り・本文欠落の修正列",
  "type": "workstream",
  "status": "completed",
  "canonicality": "operational",
  "truth": "github",
  "updated": "2026-12-17",
  "summary": "#317/#315/#316は完了。第1章語りの修正列は閉じ、性能検証はHG-0111へ進める",
  "priority": 95,
  "issues": [
    315,
    316,
    317
  ],
  "refs": [
    "work/audits/2026-12-16_process_retrospective.md"
  ],
  "links": [
    {
      "rel": "part_of",
      "target": "HG-0100"
    },
    {
      "rel": "depends_on",
      "target": "HG-0109"
    }
  ]
}
---

# 第1章語り・本文欠落の修正列

## 現在有効な前提
- Issue #317/#315/#316はclosedで、語りlint拡張・本文ずれ修正・FLV01フレーバー群実装がPR #348/#349/#351で完了した。
- #317から分かれた核心語りIssue #343/#344/#345/#346は完了済みである。preview正典帰属の確認だけIssue #347へ残る。

## 残リスク
- Issue #347はx-high設計TODO `work/todo/xhigh_forecast_page_canon_347.md` へ委譲済みで、COMPLETEになるまでcanon_id帰属やpreview章キーを変更しない。
- lint通過は実装行の存在を示すが、核心台詞の感情効果そのものは実機プレイでしか評価できない。

## 次の行動
- この修正列は完了済み。グローバルな次順はHG-0111のclient性能検証手順整備である。

## 要点

章量産基盤はできたが、量産前に第1章の体験欠落を塞ぐ順序へ変わった。#317はlint拡張と実装精査、#315は本文ずれ修正、#316はFLV01フレーバー群の実装を追跡する。核心台詞の欠落が見つかった場合は、HG-0111より先に実装Issueへ分ける。
