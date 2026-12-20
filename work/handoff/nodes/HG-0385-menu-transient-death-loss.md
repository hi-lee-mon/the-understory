---
{
  "id": "HG-0385",
  "title": "死亡時の作業台menu入力品を喪失計算へ乗せる",
  "type": "implementation",
  "status": "completed",
  "canonicality": "operational",
  "truth": "github",
  "updated": "2026-12-20",
  "summary": "作業台系menuを開いたまま死亡したときtransient入力slotの品が喪失計算をすり抜ける問題を、drain拡張とmayPlace規則で修正する",
  "priority": 3,
  "issues": [544],
  "prs": [545],
  "refs": [
    "mod/src/main/java/com/understory/death/DeathRespawnService.java",
    "mod/src/main/java/com/understory/verify/Vs04DeathRespawnVerification.java",
    "work/audits/menu_transient_death_544_2026-12-20.md",
    "work/scrum/review_checklist.md"
  ],
  "links": [
    {
      "rel": "references",
      "target": "HG-0360"
    }
  ]
}
---

# 死亡時の作業台menu入力品を喪失計算へ乗せる

## 現在有効な前提

- 死亡計算前のtransient取り出しはカーソル・2x2に加え作業台系menuの入力slotも対象。対象menuは `DeathRespawnService.hasTransientInputSlots` のwhitelistが正本。
- 結果slotの判定はcontainer種別やSlot継承ではなく「自分の中身を置けないslot=出力専用」のmayPlace規則。Loom出力は通常SimpleContainerなのでcontainer判定では取りこぼす。
- block entity backedなcontainer（チェスト・ゴミ箱等）は死亡時に触らない。

## 残リスク

- 将来のtransient入力menu追加時はwhitelistの見直しが必要（D270で工程化済み）。

## 次の行動

- なし。PR #545はmain `49b810b` へマージ済み。

## 参照

- 監査: `work/audits/menu_transient_death_544_2026-12-20.md`
- Issue #544
