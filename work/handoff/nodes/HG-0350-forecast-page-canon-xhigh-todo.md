---
{
  "id": "HG-0350",
  "title": "予告頁正典帰属のx-high TODO",
  "type": "implementation",
  "status": "completed",
  "canonicality": "operational",
  "truth": "node",
  "updated": "2026-12-20",
  "summary": "Issue #347の予告頁variants正典帰属をx-highへ渡す自己完結TODOを整備する",
  "priority": 144,
  "issues": [
    347,
    457
  ],
  "prs": [
    458
  ],
  "refs": [
    "work/todo/xhigh_forecast_page_canon_347.md",
    "work/todo/xhigh_design_delegation.md",
    "work/audits/xhigh_forecast_page_canon_todo_457_2026-12-20.md",
    "docs/52_lore_fragments.md",
    "docs/42_risk_register.md",
    "work/schema/canonical_text_contract.json",
    "mod/src/main/java/com/understory/chapter/ChapterEndingService.java",
    "mod/src/main/java/com/understory/attachment/PlayerChapterStates.java"
  ],
  "links": [
    {
      "rel": "part_of",
      "target": "HG-0002"
    },
    {
      "rel": "references",
      "target": "HG-0109"
    },
    {
      "rel": "references",
      "target": "HG-0114"
    }
  ]
}
---

# 予告頁正典帰属のx-high TODO

## 現在有効な前提

- Issue #347は正典解釈・TX-ID taxonomy・content schema・traceability lintを跨ぐためx-highへ委譲する。
- `work/todo/xhigh_forecast_page_canon_347.md` が自己完結TODOである。
- TODOは `XHIGH_DESIGN_STATUS: INCOMPLETE`。COMPLETEになるまでcanon_id帰属、preview章キー、docs/52配置、lint照合方法を変更しない。
- target05は02/03/04の順不同攻略でどの章を最後にクリアしても発火しうる。TX-02-NOMI02とtarget側TX-04-NOMI02のずれは「挙動差なし」と決めずにx-highで検証する。
- `work/schema/canonical_text_contract.json` には `preview_shared_direction` と `preview_target` の二分が既にあるが、それが正規設計かは未確定である。

## 残リスク

- 正典表現のずれをdocs明確化だけで処理すると、target05の発行章依存文や将来章追加時のlint照合を残す可能性がある。
- preview保存keyやcanon_idを変える場合は、旧save migrationとread_only witness表示の影響がある。

## 次の行動

- 完了済み。参照のみ。x-highへは `work/todo/xhigh_forecast_page_canon_347.md` を渡す。
- main/通常エージェントは別のx-high非依存backlogを進める。

## 要点

予告頁は「どの章が発行したか」と「どの章を指すか」が別の意味を持つ。現行実装は対象章でpreview definitionを引き、個人stateも対象章keyで持つ。一方docs/52には発行章側正本と読める記述と、TX-01の共有方角表、TX-02の→05固有分が混在する。ここを正典確認なしに実装変更しない。

## 完了条件

- `work/todo/xhigh_forecast_page_canon_347.md` がmainへある
- 委譲索引へ登録され、lintがPASSする
- Issue #347へpathと停止ゲートをコメントする
- PR/CI/merge/Issue #457 close/risk受入が完了する
