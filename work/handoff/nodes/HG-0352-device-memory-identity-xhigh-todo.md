---
{
  "id": "HG-0352",
  "title": "装置記憶同一性のx-high TODO",
  "type": "implementation",
  "status": "completed",
  "canonicality": "operational",
  "truth": "node",
  "updated": "2026-12-20",
  "summary": "Issue #239の装置置き直し時の個別記憶同一性をx-highへ渡す自己完結TODOを整備する",
  "priority": 144,
  "issues": [
    239,
    462
  ],
  "prs": [
    463
  ],
  "refs": [
    "work/todo/xhigh_device_memory_identity_239.md",
    "work/todo/xhigh_design_delegation.md",
    "work/audits/xhigh_device_memory_identity_todo_462_2026-12-20.md",
    "docs/23_discard_grammar.md",
    "docs/75_vertical_slice_implementation_design.md",
    "mod/src/main/java/com/understory/discard/OriginDeliveryService.java",
    "mod/src/main/java/com/understory/discard/OriginDeliveryData.java",
    "mod/src/main/java/com/understory/trashbin/L1TrashBinService.java"
  ],
  "links": [
    {
      "rel": "part_of",
      "target": "HG-0002"
    },
    {
      "rel": "references",
      "target": "HG-0106"
    },
    {
      "rel": "references",
      "target": "HG-0108"
    },
    {
      "rel": "references",
      "target": "HG-0205"
    }
  ]
}
---

# 装置記憶同一性のx-high TODO

## 現在有効な前提

- Issue #239は正典解釈・save schema・multiplayerの所有/投入・容量・将来L3を跨ぐためx-highへ委譲する。
- `work/todo/xhigh_device_memory_identity_239.md` が自己完結TODOである。
- TODOは `XHIGH_DESIGN_STATUS: INCOMPLETE`。COMPLETEになるまでdeviceKeyや置き直し時の記憶引き継ぎを変えない。
- 現行実装は `dimension|pos|deviceType` で、同じ位置・同種への置き直しは記憶を引き継ぐが、これは暫定実装であり正典確定ではない。
- 「個別記憶」は共有層台帳へ入るが、意味としては由来物の個体性をowner単位で失わない仕組みである。
- 他人投入は正典どおり可能なので、容量圧迫による他者記憶degradeをグリーフィングとして扱うかも論点である。

## 残リスク

- ownerや箱個体IDを新しいdevice identityへ足す場合、既存recordには復元材料がなく、migration不能になる可能性がある。
- docs/23の「中身」がポスト内物理itemだけか、未配達active memoryまで含むか未確定である。
- L1/L2差、名づけ版容量×2、L3複数ブロック構造を同一の規則で扱えるかは未確定である。

## 次の行動

- 完了済み。参照のみ。x-highへは `work/todo/xhigh_device_memory_identity_239.md` を渡す。
- main/通常エージェントは別のx-high非依存backlogを進める。
- x-highへは `work/todo/xhigh_device_memory_identity_239.md` を渡す。

## 要点

装置が物理箱か、その場所へ開いた流れの口かで、壊す・運ぶ・名付ける行為の意味が変わる。実装都合で決めず、所有者/投入者、upgrade、破壊、degrade/custody/closed、save migrationまでx-highで比較する。

## 完了条件

- `work/todo/xhigh_device_memory_identity_239.md` がmainへある
- 委譲索引へ登録され、lintがPASSする
- Issue #239へpathと停止ゲートをコメントする
- PR/CI/merge/Issue #462 close/risk受入が完了する
