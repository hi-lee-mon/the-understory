---
{
  "id": "HG-0324",
  "title": "第2章報酬・羅針盤強化・素材経済",
  "type": "implementation",
  "status": "completed",
  "canonicality": "operational",
  "truth": "github",
  "updated": "2026-12-19",
  "summary": "C2-08のboss報酬ORIGIN、羅針盤attunement、アフィニティ配達物案内、再取得、返信素材識別、VS-59を実装。次はC2-09音/演出/性能/最終polish",
  "priority": 2,
  "issues": [397],
  "prs": [398],
  "refs": [
    "mod/src/main/java/com/understory/discard/AffinityDeliveryCompassService.java",
    "mod/src/main/java/com/understory/encounter/UnreadShipEncounterService.java",
    "mod/src/main/java/com/understory/foreign/ForeignChunkService.java",
    "mod/src/main/java/com/understory/network/EdgeCompassTargetPayload.java",
    "mod/src/main/java/com/understory/verify/Vs59CompassAttunementVerification.java",
    "scripts/generate_affinity_compass_assets.py",
    "scripts/run-vs59-compass-attunement-measurement.sh",
    "docs/79_chapter02_slice_implementation_plan.md"
  ],
  "links": [
    {"rel": "part_of", "target": "HG-0209"},
    {"rel": "references", "target": "HG-0323"},
    {"rel": "implements", "target": "HG-0315"}
  ]
}
---

# 第2章報酬・羅針盤強化・素材経済

## 現在有効な前提
- boss報酬の`delivered_letter`2通は開封素材と同じORIGIN/flavorを持ち、捨てれば第2章アフィニティ配達へ戻る。
- 第2章クリア者は`chapter02_compass_attunement`を個別進行状態として持つ。クリア者はboss参加者または個人結末record保持者で、共有recordだけの後到達者へは自動付与しない。
- Understory次元で縁の羅針盤を持つクリア者は、自分のactiveな第2章アフィニティ配達物だけを指す。港外では倉庫、港内では最寄り候補、160B内に候補がなければ倉庫へ戻る。
- `TYPE_DEATH_LEFTOVER=2`は港風装備用に予約し、第2章sliceでは送信しない。アフィニティ配達は`TYPE_AFFINITY_DELIVERY=3`で、client側dimensionはtarget typeから一意に引く。
- 羅針盤を失っても再提示され、別の縁の羅針盤でも同じ案内を使える。所持中は二重提示しない。
- 返信・誤配written bookは`REPLY_LETTER`で識別し、将来の鍛錬素材recipeが任意の署名本と混ざらないようにする。

## 残リスク
- R-58の実client pop-in/tick負荷、R-60の展示集積/可読性、R-16の章量産最終確認はC2-09まで残る。
- chestへ預けた場合の羅針盤複数所持は受容済み。attunementはitemでなくplayer状態で、羅針盤自体に経済価値はない。
- affinity案内は最寄り1点・港内160B・undeliveredはanchor近似に限定する。実clientで探索感情を潰す場合だけ範囲/精度を調整する。

## 次の行動
- 完了済み。次はC2-09で音・演出・measurement scene・shader OFF・multiplayer/restart/performanceの最終polishを熟考し、実装Issueを起票する。

## 要点

- 容量判定はcomponent厳密で、`Inventory#add`の部分成功時はinventoryを直前状態へ戻す。1通だけの報酬喪失や無由来品との混同を防ぐ。
- 初回attunement通知は機能状態の付与とは分離し、救出会話や開放セレモニーなど一度きり対話の後ろへ送る。
- 配達target選定は自分所有・active-in-flow・activeMemoryCount>0・第2章destinationに限定し、custody/closedや他人所有を除外する。
- undelivered recordはslot anchor近似だけを使い、休眠chunkを探しに行かない。materialized recordは保存済み実位置を使う。
- affinity compassは金色/parchmentの針を持つ32方向の生成textureで、type1 recoveryより後ろのoverrideとして見た目を分ける。

## 検証

- VS-59通常 `pass=36 fail=0`、restart first `pass=2 fail=0` / restart `pass=6 fail=0`。
- VS-59 measurement `pass=38 fail=0`、privacy PASS files=2、contract rows=19 files=2。
- VS-57通常 `pass=86 fail=0`、VS-29通常 `pass=67 fail=0`。
- 全件通常回帰49件ALL PASS、全件再起動回帰10件ALL PASS、fast/standard gate PASS。
- 実装レビューでD221〜D225を追加した。

## 詳細

C2-08の正本はIssue #397とPR #398。`届いた手紙の刃`・港風装備・死亡遺留物案内はdocs/79の第2章slice対象外で、type2予約と素材識別の接続面だけを残した。羅針盤案内は回収物を全件可視化する装置ではなく、倉庫密度で配達幻想が負けないための副導線である。R-16/R-58/R-60のwatching判断と行化しない5件の判断はRV-2026-12-19-03を参照する。
