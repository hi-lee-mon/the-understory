---
{
  "id": "HG-0356",
  "title": "measurement物理除去のx-high TODO",
  "type": "release",
  "status": "completed",
  "canonicality": "operational",
  "truth": "node",
  "updated": "2026-12-20",
  "summary": "Issue #474のmeasurement物理除去設計をx-highへ渡す自己完結TODOを整備する",
  "priority": 179,
  "issues": [
    474,
    475
  ],
  "prs": [
    476
  ],
  "refs": [
    "work/todo/xhigh_measurement_physical_removal_474.md",
    "work/todo/xhigh_design_delegation.md",
    "work/audits/xhigh_measurement_physical_removal_todo_475_2026-12-20.md",
    "docs/76_security_supply_chain.md",
    "docs/43_release_plan.md",
    "mod/src/main/java/com/understory/MeasurementRuntime.java",
    "mod/src/main/java/com/understory/attachment/PlayerMeasurementState.java",
    "mod/src/main/java/com/understory/network/UnderstoryNetwork.java",
    "scripts/check_measurement_release_gate.py"
  ],
  "links": [
    {
      "rel": "part_of",
      "target": "HG-0112"
    },
    {
      "rel": "references",
      "target": "HG-0335"
    },
    {
      "rel": "references",
      "target": "HG-0107"
    },
    {
      "rel": "references",
      "target": "HG-0304"
    }
  ]
}
---

# measurement物理除去のx-high TODO

## 現在有効な前提

- `work/todo/xhigh_measurement_physical_removal_474.md` が自己完結TODOである。
- TODOは `XHIGH_DESIGN_STATUS: INCOMPLETE`。COMPLETEになるまでmeasurement物理除去、hook抽象化、`PlayerMeasurementState` migration、public/playtest build分離へ進まない。
- 現行の正式判断はHG-0335のhardened inclusionである。classは残すが、公開buildではmeasurement listener/network/client経路を登録しない。
- verify外99行はgrep概数であり、一意なgameplay hook数ではない。x-highで実hook・登録・marker文字列・誤検出へ分類する。
- measurement resource/catalogとchapter JSONの `measurement_hooks` / `measurement_trigger_files` はcontent schemaへ関わる。class除去と同じ扱いで消せない。

## 残リスク

- save attachmentをpublic buildで登録しない場合の既存save挙動と、measurement payloadが片側に無い場合のoptional channel挙動は未実証である。x-highでNeoForge docs/codeまたは最小実験を必須とする。
- `PlayerMeasurementState` をsave schema型として残すか、measurement実装として扱うかで公開jar残留範囲が変わる。
- playtest検証を残すため、単一public jar前提ではなくpublic/playtest成果物境界が必要になりうる。

## 次の行動

- 完了済み。参照のみ。x-highへは `work/todo/xhigh_measurement_physical_removal_474.md` を渡す。
- main/通常エージェントは別のx-high非依存backlogを進める。measurement物理除去実装へは進まない。

## 要点

measurement物理除去は、classを消す作業ではなく、gameplay hook・save schema・network optional channel・build artifact・measurement verificationを同時に設計する作業である。現行hardened inclusionを否定せず、次段として公開jar残留物をclass/resource単位で定義する必要がある。

## 完了条件

- `work/todo/xhigh_measurement_physical_removal_474.md` がmainへある
- 委譲索引へ登録され、lintがPASSする
- Issue #474へpathと停止ゲートをコメントする
- PR/CI/merge/Issue #475 close/risk受入が完了する

## 完了証跡

- PR #476はmain `f152a6e` へマージ済みである。
- x-high design todo check/selftest PASS（14 todo）、TODO内repo参照欠落0件。
- measurement release gate check PASS、measurement contract check PASS。
- handoff graph generate/check/selftest PASS（88 nodes / 0 warnings）、fast gate PASS。
- RV-2026-12-20-11をdocs/42へ記録済みである。
