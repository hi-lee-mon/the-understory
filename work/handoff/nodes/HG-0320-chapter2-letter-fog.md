---
{
  "id": "HG-0320",
  "title": "第2章開封・霧・読まれなかった文字",
  "type": "implementation",
  "status": "completed",
  "canonicality": "operational",
  "truth": "github",
  "updated": "2026-12-18",
  "summary": "C2-04の開封行為、共有霧cell、N-MOB-003、素材drop、VS-55を実装。全件回帰まで完了し、次はC2-05船ボス",
  "priority": 2,
  "issues": [388],
  "prs": [390],
  "refs": [
    "mod/src/main/java/com/understory/letter/SealedLetterEntity.java",
    "mod/src/main/java/com/understory/letter/LetterOpeningService.java",
    "mod/src/main/java/com/understory/letter/UnreadHarborFogService.java",
    "mod/src/main/java/com/understory/letter/UnreadCharacterEntity.java",
    "mod/src/main/java/com/understory/verify/Vs55LetterFogVerification.java",
    "mod/src/main/resources/data/understory/understory_content/chapter_fog_rules.json",
    "docs/79_chapter02_slice_implementation_plan.md"
  ],
  "links": [
    {
      "rel": "part_of",
      "target": "HG-0209"
    },
    {
      "rel": "references",
      "target": "HG-0319"
    },
    {
      "rel": "implements",
      "target": "HG-0315"
    }
  ]
}
---

# 第2章開封・霧・読まれなかった文字

## 現在有効な前提
- authored探索手紙は`personal_instance`で4件、mob由来の静止手紙は共有の一点物。boss供給手紙はC2-05の別modeへ分ける。
- 霧cellは16block単位の共有状態で、開封は中心cellと周囲8cellを晴らす。個人ごとの霧状態は持たない。
- N-MOB-003は飛行中だけ敵性で、着地後は位置・姿勢を保って開封できる手紙へ変わる。clear済みcellでは新規spawnしない。
- Chapter 1未綴じでは開封・霧cell進行・章mob spawnを止める。locked中も初期霧の見え方だけは同期する。

## 残リスク
- R-58の実client pop-in/tick負荷とR-60の展示集積は残る。霧・mob・静止手紙を加えた実見た目は未確認。
- 実clientでの霧密度、群体音、灰particle、開封演出の最終調整はC2-09。shader/postchainへは依存しない。
- mobの長時間driftや極端なunload時のcap見え方はboundedな運用範囲でwatching。boss経済へ同じ構えを流用する前に再確認する。

## 次の行動
- 完了済み。C2-05で船ボス、boss供給手紙、letter_projectile、貨物室開放を設計・実装する。

## 要点

- `SealedLetterEntity`はauthored personalとmob sharedを分け、authoredは開封者だけ即時非表示、mob sharedは一度きりの共有資源として消費する。
- 開封は30tickで、移動・damage event・死亡・別target・距離・生存・gateをserver側で再検証する。
- `UnreadHarborFogData` schema v1はclear bit、initialized/allCleared、mob手紙cap台帳を保存し、未知root fieldを落とさない。
- `chapter_fog_rules.json`がactive region、初期clear、density矩形、spawn zone、mob数値、renewable materialを持ち、Javaへ港座標を直書きしない。
- `FogCellSyncPayload`はSHAREDで、login/dimension入場/cell clear/mode変化/cell境界で同期する。clientはvanilla `RenderFog`を使う。
- `delivered_letter`・`paper_piece`・`unanswered_letter`はORIGINを持ち、再投棄でgarbage化しない。forecastはfinite/renewable sourceを区別する。

## 検証

- VS-55 `pass=42 fail=0`、VS-55 restart `pass=7 fail=0`。
- 全件通常回帰45件ALL PASS、全件再起動回帰6件ALL PASS、fast/standard gate PASS。
- 実装レビューでcap台帳、TickTask即時実行、payload radius、自然湧きcooldown、晴れcell発生、検証player無敵、VS-28 entity preloadを修正した。

## 詳細

C2-04の正本はIssue #388とPR #390。VS-28の再起動entity preloadは検証ハーネス側の安定化で、本番の結末effectは従来どおり実tickのreconcileで収束する。`TickTask` delay全般の棚卸しはIssue #389を参照する。C2-05ではboss供給手紙を既存modeへ混ぜず、shared encounter resourceとして別台帳/進行へ接続すること。
