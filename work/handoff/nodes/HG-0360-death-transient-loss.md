---
{
  "id": "HG-0360",
  "title": "死亡時カーソル/2x2クラフト欄の喪失計算",
  "type": "implementation",
  "status": "completed",
  "canonicality": "operational",
  "truth": "github",
  "updated": "2026-12-20",
  "summary": "画面を開いたまま国で死んでも、カーソルと2x2クラフト入力が同じ死亡喪失計算へ乗るようにした",
  "priority": 2,
  "issues": [486],
  "prs": [487],
  "refs": [
    "docs/75_vertical_slice_implementation_design.md",
    "mod/src/main/java/com/understory/death/DeathRespawnService.java",
    "mod/src/main/java/com/understory/transfer/DeathLossCalculator.java",
    "mod/src/main/java/com/understory/verify/Vs04DeathRespawnVerification.java",
    "work/audits/death_transient_loss_486_2026-12-20.md"
  ],
  "links": [
    {
      "rel": "references",
      "target": "HG-0359"
    },
    {
      "rel": "references",
      "target": "HG-0205"
    }
  ]
}
---

# 死亡時カーソル/2x2クラフト欄の喪失計算

## 現在有効な前提

- カーソル上と2x2クラフト入力は「携行中」の品として、通常インベントリと同じ1回の死亡喪失計算へ入る。
- 仮想スロットはインベントリの後へ並べ、25%・最大8個の選択順を再現可能に保つ。
- 保持分はcustody保存前に死亡後インベントリへ畳み込み、満杯で入らない分だけ通常ドロップへ退かす。
- クラフト結果欄は未取得の成果物なので喪失計算へ入れない。custody schemaは変えない。

## 残リスク

- 別MODが同priorityで死亡を後からcancelする特殊環境では、死亡イベント中に実スロットを外す設計の兼ね合いが残る。
- 満杯overflowはvanillaの返却不能時と同じ通常ドロップであり、没腐遺留物やcustodyへは入らない。

## 次の行動

- 完了済み。参照のみ。死亡喪失やプレイヤー紐付き領域を変える変更では、カーソル/2x2クラフト入力を対象外へ戻さずVS-04を確認する。

## 要点

死亡喪失は画面操作状態へ依存してはいけない。インベントリ画面を開いたまま死んだ場合だけ品が消えたり、逆に未登録品が喪失を免れたりすると、国の法則ではなくUI事故に見える。そこで死亡イベント内でカーソル/クラフト入力を取り出し、通常インベントリと同じ計算へ通す。

保持分を古いmenuへ残すと、後からcloseされたときに再びdropしてcustody分と二重化しうる。そのため実スロットは死亡計算前に空へし、保持分はインベントリへ畳み込む。merge順はvanillaの返却順へ近づけ、防具欄や空のオフハンドへは入れない。

## 完了条件

- カーソル/2x2クラフト入力の未登録拾得物が合算した25%・最大8個の喪失計算へ入る
- 仮想スロット内の携行品の中身も未登録・未加工拾得物だけ喪失へ移る
- 保持分がrespawn後インベントリへ戻り、消滅・重複しない
- 満杯overflowだけ通常ドロップになる
- VS-04/28/31、全件通常/再起動回帰、fast/standard gateがPASSする

## 完了証跡

- VS-04 `pass=16 fail=0`、VS-28 `pass=69 fail=0`、VS-31 `pass=47 fail=0`。
- 全件通常回帰50件ALL PASS、全件再起動回帰11件ALL PASS。
- fast/standard gate PASS。
- PR #487を作成した。
- 詳細レビューは `work/audits/death_transient_loss_486_2026-12-20.md`。
