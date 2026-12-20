---
{
  "id": "HG-0353",
  "title": "TX-VIL後続住人のx-high TODO",
  "type": "implementation",
  "status": "completed",
  "canonicality": "operational",
  "truth": "node",
  "updated": "2026-12-20",
  "summary": "Issue #354のSER11原案の守とSER05〜07将来章接続をx-highへ渡す自己完結TODOを整備する",
  "priority": 143,
  "issues": [
    354,
    465
  ],
  "prs": [
    466
  ],
  "refs": [
    "work/todo/xhigh_villager_aftermath_spawn_354.md",
    "work/todo/xhigh_design_delegation.md",
    "work/audits/xhigh_villager_aftermath_todo_465_2026-12-20.md",
    "docs/52_lore_fragments.md",
    "docs/25_characters.md",
    "docs/34_chapter_plots/06_final_seat.md",
    "mod/src/main/java/com/understory/village/VillagerDialogueService.java",
    "mod/src/main/java/com/understory/village/VillageNpcService.java",
    "mod/src/main/java/com/understory/chapter/effect/handlers/RescuerMoveEffectHandler.java",
    "mod/src/main/java/com/understory/chapter/effect/handlers/LighthouseKeeperMoveEffectHandler.java"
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
      "target": "HG-0309"
    },
    {
      "rel": "references",
      "target": "HG-0310"
    },
    {
      "rel": "references",
      "target": "HG-0322"
    }
  ]
}
---

# TX-VIL後続住人のx-high TODO

## 現在有効な前提

- Issue #354のうちSER08/SER09/SER10/SER12は完了済みで、SER04灯台守もchapter02で村接続済みである。
- 残る主列はSER11原案の守と、SER05祭囃子/SER06鍛冶師/SER07歌姫の将来章接続である。
- `work/todo/xhigh_villager_aftermath_spawn_354.md` が自己完結TODOである。
- TODOは `XHIGH_DESIGN_STATUS: INCOMPLETE`。COMPLETEになるまでSER11/SER05〜07の村接続や関連effectを変えない。
- K5の「原案の座区画へ王が村同行する」正典は承認済みなので再審議しない。詰めるのは実装設計である。
- 村の住人は共有actorで、player個数や見た人ごとに増やさない。

## 残リスク

- 既存 `rescuer_move` はconfigがあるように見えて月見翁へhardcodeされており、SER05〜07へそのまま再利用できない。
- 原案の座区画、安置原案の実体表現、王の外見/entity種、座の書庫との関係は未確定である。
- 最終章をクリア済みだが村側が未生成なlegacy saveのmigration/reconcile方法は未確定である。

## 次の行動

- 完了済み。参照のみ。x-highへは `work/todo/xhigh_villager_aftermath_spawn_354.md` を渡す。
- main/通常エージェントは別のx-high非依存backlogを進める。
- x-highへは `work/todo/xhigh_villager_aftermath_spawn_354.md` を渡す。

## 要点

「拾う」結末で王が村へ来ると、最終選択が村の未来へ返る。祭囃子・鍛冶師・歌姫も各章救出の成果として村へ接続したいが、実装はpersistent NPC・ending effects・planned章・save migrationを跨ぐためx-highで設計する。

## 完了条件

- `work/todo/xhigh_villager_aftermath_spawn_354.md` がmainへある
- 委譲索引へ登録され、lintがPASSする
- Issue #354へpathと停止ゲートをコメントする
- PR/CI/merge/Issue #465 close/risk受入が完了する
