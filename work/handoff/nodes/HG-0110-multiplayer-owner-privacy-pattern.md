---
{
  "id": "HG-0110",
  "title": "マルチ所有者限定の型化",
  "type": "implementation",
  "status": "pending",
  "canonicality": "operational",
  "truth": "node",
  "updated": "2026-12-16",
  "summary": "所有者限定データ・容器・UIを追加するたびに穴が出ないよう、同期/操作/描画の雛形とlintを作る",
  "priority": 100,
  "refs": [
    "docs/30_adr/0008_multiplayer.md",
    "work/audits/2026-12-13_problem_inventory.md"
  ],
  "links": [
    {
      "rel": "part_of",
      "target": "HG-0100"
    },
    {
      "rel": "depends_on",
      "target": "HG-0109"
    },
    {
      "rel": "next",
      "target": "HG-0111"
    }
  ]
}
---

# マルチ所有者限定の型化

## 現在有効な前提
- 本人同期の既存実装は守られているが、owner-only container/menu/payload/renderの共通型はない。

## 残リスク
- 新しい容器・UI・操作ごとに点封じすると、マルチで個人データ漏洩や操作混入が再発する。

## 次の行動
- ~~owner-onlyの雛形とlint、他人データ非漏洩テストを設計Issueへ起票する。~~ 済（2026-12-16）：設計Issue #324を起票・checklist自己レビュー済み（payload送信方向の実測でbroadcast乱用なしを確認しlint重心を区分宣言+動的fixtureへ修正、VS-49の8観点fixture形を明確化）。実装Issue #325（a=registry+VS-49基盤）・#326（b=携行品/共同箱検査）・#327（c=payload/menu lint）・#328（d=判定語/最終証明）へ分割済み。
- ~~#325 / HG-0110a（owner-privacy registryとVS-49検査表fixture基盤）~~ 済（2026-12-16）：OwnerPrivacyAspect（8観点enum）・OwnerPrivacyRegistry（l1/l2行、各観点をserver検査/クライアント手順/適用外へ分類——分類の重複欠落は即落ち）・VS-49新設（pass=10 fail=0、GUI/hopper/破壊時国側転送/再起動保持をFakePlayerで自動検査）・check_owner_privacy.py（owner保持block entityとregistryの相互照合、fast gate組込み）。実装PR #330マージ済み。GUI検査はcanOpenPost述語レベルのproxyで、menu実開封の結合は将来拡張候補。
- ~~#326 / HG-0110b（携行品容器・stranded items・共同箱の検査表登録と漏洩検査）~~ 済（2026-12-16）：正典分析で stranded/molder＝PROVENANCE_SHARED（他人回収は正典・held_for_returnの物語が発生——漏洩でない）、携行品＝OWNER_EXCLUSIVE、共同箱＝PUBLICと判定し、registry行へprivacyClass＋正典根拠＋他fixture相互参照を追加。VS-49拡張 pass=21 fail=0。**重要な検証真正性修正**：entity照合はspawn近傍ticking chunkでしか即時効かず、遠方座標では手動spawnですら照合0——HG-0110aのL1破壊検査が空振り（常時PASS）だったことを実測で特定し座標修正した。実装PR #332マージ済み。
- 次は #327 / HG-0110c（payload/menuのプライバシー区分宣言とlint）を実装する。

## 要点

監査問題14。現行の本人同期は守られているが、新しい容器・UI・操作が増えるたびに漏洩経路が出うる。

## 推奨方針

- owner-only container/menu/payload/renderの雛形を作る
- 他人データ非漏洩テストをVS回帰へ組み込む
- 新規UIのレビュー観点へ必須化する
