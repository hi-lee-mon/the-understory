---
{
  "id": "HG-0321",
  "title": "第2章ボス「未読の座礁船」",
  "type": "implementation",
  "status": "completed",
  "canonicality": "operational",
  "truth": "github",
  "updated": "2026-12-18",
  "summary": "C2-05の3幕boss、wave供給、boss供給手紙、貨物室封鎖、F11配送、intermission/restart、VS-56を実装。全件回帰まで完了し、次はC2-06結末/救出/手紙屋",
  "priority": 2,
  "issues": [391],
  "prs": [
    392
  ],
  "refs": [
    "mod/src/main/java/com/understory/encounter/UnreadShipEncounterService.java",
    "mod/src/main/java/com/understory/encounter/UnreadShipEncounterData.java",
    "mod/src/main/java/com/understory/encounter/LetterProjectileEntity.java",
    "mod/src/main/java/com/understory/encounter/MailbagProjectileEntity.java",
    "mod/src/main/java/com/understory/encounter/SenderlessLetterEntity.java",
    "mod/src/main/java/com/understory/verify/Vs56UnreadShipBossVerification.java",
    "mod/src/main/resources/data/understory/understory_content/reef_layouts/unread_harbor.json",
    "docs/79_chapter02_slice_implementation_plan.md"
  ],
  "links": [
    {
      "rel": "part_of",
      "target": "HG-0209"
    },
    {
      "rel": "references",
      "target": "HG-0320"
    },
    {
      "rel": "implements",
      "target": "HG-0315"
    }
  ]
}
---

# 第2章ボス「未読の座礁船」

## 現在有効な前提
- bossは動く巨大Monsterではなく、固定構造物へ結びついたshared encounter。`UnreadShipEncounterData` schema v1がstate・armor progress・参加者・wave seed・boss供給ledger・F11 carriage・cargo封鎖・報酬台帳を持つ。
- wave供給は帆telegraph1.5秒・飛行2.0秒・20〜25秒間隔。供給は1波3〜4枚×人数係数で、backpressureは最大1波の2波分を見る。命中・intermissionで止まった投射物は現在位置へ近い歩行anchorへ落ちる。
- boss供給手紙は30tick開封でarmorだけを進め、霧cell・`delivered_letter`即時dropへ混ざらない。P1=40%、P2=60%で端数はP2へ寄る。
- P3では残った供給手紙・投射物・swarmを安全側へ収束し、貨物室を開けてF11を出す。F11はinventory itemではなくcarrier UUIDで管理し、読了後だけ拾える。
- chapter02は`planned`のまま。`unread_ship_chapter02` adapterはあるが、結末・救出・村の手紙屋はC2-06までactive化しない。

## 残リスク
- R-58の実client pop-in/tick負荷、R-60の展示集積は残る。boss戦はentity数をbackpressureと最大1群でboundedにしたが、実clientの見え方と音は未確認。
- measurement trigger/event schemaはlintとserver経路で確認したが、通常回帰ではmeasurementを無効化しているため、Chapter 1 VS-42相当の実計測runnerは未追加。
- boss演出のparticle密度、船体装甲の見た目、帆telegraphの最終的な視認性はC2-09の実client polish対象。

## 次の行動
- 完了済み。C2-06でchapter02 adapterをactive化し、結末選択・灯台守救出・村の手紙屋・世界差分を実装する。

## 要点

- `LetterProjectileEntity`は飛行中だけ敵性で、着地・命中・intermissionではboss供給手紙へ変わる。P3/restartでは厳密な飛行途中時刻へ依存せず安全側へ収束する。
- `MailbagProjectileEntity`は2.5秒telegraph、半径4B、中心8HP/端6HP、knockback付きで、targetはtelegraph開始時位置へ固定される。
- boss swarmは新規entity種ではなく既存`UnreadCharacterEntity`のboss-owned利用で、前の群れが残る間は重ねない。boss由来は素材をdropしない。
- 貨物室封鎖は`sealed_mail_cargo`の物理blockで、survival破壊・爆破・pistonを防ぎ、player後置きblockや占有実体を上書きしない。gate locked中は置かない。
- 死亡は現在phaseのarmor進行だけを巻き戻し、完了済みphaseと他参加者の戦闘は壊さない。全員離脱は100tick猶予のintermission、新規入場者もparticipantへ追加して再開する。
- 完了報酬は参加者1人`delivered_letter`2個まで。offline/full inventoryはpending rewardへ入り、二重配布しない。

## 検証

- VS-56通常 `pass=71 fail=0`、restart `pass=6 fail=0`、restart_f11 `pass=2 fail=0`。
- 全件通常回帰46件ALL PASS、全件再起動回帰7件ALL PASS、fast/standard gate PASS。
- 実装レビューでcargo chunk読込、爆破/piston迂回、backpressure基準、late join armor、telegraph持続、block占有、hit位置変換を修正し、D193〜D200を追加した。

## 詳細

C2-05の正本はIssue #391とPR番号確定後のPR。`boss_supply`手紙は開封すると光になって消え、armor progressだけを進める。`SenderlessLetterEntity`は初回interactionで`OpenBookPayload`の表書きを見せ、playerの`acquiredLoreIds`へTX-02-F11を記録する。carrierは死亡・arena離脱・logoutで解除され、crash再起動後は短い再login猶予のあと貨物室へ戻る。measurementは既存schema keyだけを使い、`attack_kind=letter_storm/mailbag_throw`とshared/individual momentを記録する。
