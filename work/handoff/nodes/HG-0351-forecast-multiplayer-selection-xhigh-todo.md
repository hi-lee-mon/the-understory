---
{
  "id": "HG-0351",
  "title": "予告頁マルチ選択のx-high TODO",
  "type": "implementation",
  "status": "active",
  "canonicality": "operational",
  "truth": "node",
  "updated": "2026-12-20",
  "summary": "Issue #289の予告頁マルチ選択正典整合をx-highへ渡す自己完結TODOを整備する",
  "priority": 145,
  "issues": [
    289,
    459
  ],
  "prs": [
    460
  ],
  "refs": [
    "work/todo/xhigh_forecast_multiplayer_selection_289.md",
    "work/todo/xhigh_design_delegation.md",
    "work/audits/xhigh_forecast_multiplayer_selection_todo_459_2026-12-20.md",
    "docs/48_fusion_elements/01_episode_production.md",
    "docs/40_vertical_slice_plan.md",
    "docs/38_numeric_tables/04_mobs_economy.md",
    "mod/src/main/java/com/understory/chapter/ChapterForecastService.java",
    "mod/src/main/java/com/understory/chapter/ChapterEndingService.java",
    "mod/src/main/java/com/understory/attachment/PlayerChapterStates.java",
    "mod/src/main/java/com/understory/verify/Vs46ChapterForecastVerification.java"
  ],
  "links": [
    {
      "rel": "part_of",
      "target": "HG-0002"
    },
    {
      "rel": "references",
      "target": "HG-0108"
    },
    {
      "rel": "references",
      "target": "HG-0202"
    },
    {
      "rel": "references",
      "target": "HG-0350"
    }
  ]
}
---

# 予告頁マルチ選択のx-high TODO

## 現在有効な前提

- Issue #289は正典解釈・multiplayer層帰属・save schema・measurement/privacy・没腐コンパスを跨ぐためx-highへ委譲する。
- `work/todo/xhigh_forecast_multiplayer_selection_289.md` が自己完結TODOである。
- TODOは `XHIGH_DESIGN_STATUS: INCOMPLETE`。COMPLETEになるまで、予告頁選択入力の層、forecast cacheの保存場所、multiplayer時の対象一致/個別派生、N-ECO-901の正典表現を変更しない。
- 現行実装はplayerごとの未取得断片/素材source消費を見る個別派生で、VS-46はA/Bでforecastが分かれることを期待する。ただしこれはHG-0108当時の暫定優先であり、docs/48/01との矛盾を解消した確定ではない。
- 「同じ対象」と「同じ方角ベクトル」は別物。対象が同じでも方角cueは各player位置からずれうる。
- binder/witnessそれぞれへ個別recordとpreview deliveryが作られうる。全員一律を選ぶなら入力の主体、cache、章別registry記録、migrationを別途決める必要がある。

## 残リスク

- docs/48/01の「共有層の章進行状態を見る」だけでは、N-ECO-901の未取得断片/素材見込みを計算できない可能性がある。全員一律を選ぶ場合は計算入力の再定義が必要である。
- 個別targetやpreview deliveryはpersonal dataなので、measurementやnetwork broadcastへ共有集計として漏らしてはいけない。
- #347の発行章/対象章/canon_id帰属とは接点があるが、別問題なので結論を混ぜてはいけない。

## 次の行動

- 進行中。PR作成後は #459 のcloseoutとしてstatusをcompletedへ更新する。
- x-highへは `work/todo/xhigh_forecast_multiplayer_selection_289.md` を渡す。
- main/通常エージェントは別のx-high非依存backlogを進める。

## 要点

予告頁選択は、個人の読み残しへ滲む物語か、全員で同じ次回予告を共有する配信体験かの分岐である。実装都合で決めず、N-ECO-901の意味、層帰属、binder/witness、没腐コンパス、measurement/privacy、save migrationまでx-highで比較する。

## 完了条件

- `work/todo/xhigh_forecast_multiplayer_selection_289.md` がmainへある
- 委譲索引へ登録され、lintがPASSする
- Issue #289へpathと停止ゲートをコメントする
- PR/CI/merge/Issue #459 close/risk受入が完了する
