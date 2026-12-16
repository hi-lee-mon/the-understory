---
{
  "id": "HG-0110",
  "title": "マルチ所有者限定の型化",
  "type": "implementation",
  "status": "completed",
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
      "target": "HG-0114"
    }
  ]
}
---

# マルチ所有者限定の型化

## 現在有効な前提
- HG-0110a〜dが完了し、owner/payload privacy台帳・VS-49検査表・2種lint・判定語の正典固定がmainへ入っている。
- stranded/molderはPROVENANCE_SHARED、携行品はOWNER_EXCLUSIVE、共同箱/共用施設はPUBLICと分類済みである。

## 残リスク
- L1 GUI検査はcanOpenPost述語proxyで、menu実開封の結合検査は将来拡張候補である。
- personal payload受信者選定の動的fixture化は見送りで、ネットワークレベル検証が残っている。
- 新しい容器・UI・搬出入経路を追加するときはregistry行とVS-49検査の更新が必要である。

## 次の行動
- 完了済み。参照のみ。Issue #33では#317→核心台詞実装→#315/#316→HG-0111の順へ更新済みである。

## 要点

監査問題14。現行の本人同期は守られているが、新しい容器・UI・操作が増えるたびに漏洩経路が出うる。

## 推奨方針

- owner-only container/menu/payload/renderの雛形を作る
- 他人データ非漏洩テストをVS回帰へ組み込む
- 新規UIのレビュー観点へ必須化する

## 完了ログ

### owner-onlyの雛形とlint、他人データ非漏洩テストを設計Issueへ起票する。（2026-12-16）

設計Issue #324を起票・checklist自己レビュー済み（payload送信方向の実測でbroadcast乱用なしを確認しlint重心を区分宣言+動的fixtureへ修正、VS-49の8観点fixture形を明確化）。実装Issue #325（a=registry+VS-49基盤）・#326（b=携行品/共同箱検査）・#327（c=payload/menu lint）・#328（d=判定語/最終証明）へ分割済み。

### #325 / HG-0110a（owner-privacy registryとVS-49検査表fixture基盤）（2026-12-16）

OwnerPrivacyAspect（8観点enum）・OwnerPrivacyRegistry（l1/l2行、各観点をserver検査/クライアント手順/適用外へ分類——分類の重複欠落は即落ち）・VS-49新設（pass=10 fail=0、GUI/hopper/破壊時国側転送/再起動保持をFakePlayerで自動検査）・check_owner_privacy.py（owner保持block entityとregistryの相互照合、fast gate組込み）。実装PR #330マージ済み。GUI検査はcanOpenPost述語レベルのproxyで、menu実開封の結合は将来拡張候補。

### #326 / HG-0110b（携行品容器・stranded items・共同箱の検査表登録と漏洩検査）（2026-12-16）

正典分析で stranded/molder＝PROVENANCE_SHARED（他人回収は正典・held_for_returnの物語が発生——漏洩でない）、携行品＝OWNER_EXCLUSIVE、共同箱＝PUBLICと判定し、registry行へprivacyClass＋正典根拠＋他fixture相互参照を追加。VS-49拡張 pass=21 fail=0。**重要な検証真正性修正**：entity照合はspawn近傍ticking chunkでしか即時効かず、遠方座標では手動spawnですら照合0——HG-0110aのL1破壊検査が空振り（常時PASS）だったことを実測で特定し座標修正した。実装PR #332マージ済み。

### #327 / HG-0110c（payload/menuのプライバシー区分宣言とlint）（2026-12-16）

PayloadPrivacyRegistry（playToClient全13件をpersonal/sharedへ分類——personal＝招待状・羅針盤・書物UI・個別層シルエット・転移演出・計測系、shared＝月齢・結末演出・容量同期）・check_payload_privacy.py（personal broadcast禁止lint・fast gate組込み——初回実働でCloseBook等3件がclient→serverだった実害を検出修正）・menu検査表（salvage_forge/naming_standは共用施設PUBLIC、L1TrashBinMenuをl1検査面へ）。VS-49 pass=28 fail=0。実装PR #334マージ済み。personal payload受信者選定の**動的**fixture化（ネットワークレベル検証）は複雑なため見送り——将来候補。

### #328 / HG-0110d（判定語統一・チケット雛形必須化・最終証明）（2026-12-16）

docs/32 §6-0に判定語の語彙を固定（held_for_return＝正典の物語分岐で漏洩でない／漏洩3形態／privacyClass 3値）。impl_guideへ新規容器・搬出入チケットの検査表必須化を明文化。実装PR #335マージ済み。**HG-0110シリーズ全4実装Issue完了**——owner-privacy/payload privacyの2台帳＋VS-49検査表（pass=28 fail=0）＋2 lint（fast gate組込み）＋判定語の正典固定が揃った。
