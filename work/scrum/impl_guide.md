# 実装チーム共通手順（The Understory スクラム）

> 実装者セッションは必ず最初にこのファイルと AGENTS.md・生成ビューの STATE.md・必要な引き継ぎノード・docs/75 を読むこと。

## 環境
- MOD コードは `mod/` 配下。NeoForge 21.1.268 / Minecraft 1.21.1 / Java 21
- ビルド・実行は `scripts/gradle-run.sh <タスク>` を使う（JAVA_HOME 前置を保証——直接 gradlew を叩く場合は必ず `JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64` を前置。既定 Java 17 では失敗）
- 検証ハーネスは `VERIFY=h05 scripts/gradle-run.sh runServer` のように VERIFY 環境変数で有効化
- 初回の Gradle セットアップは依存ダウンロードで時間がかかる

## 既存資産（スパイク——本実装の土台）
`mod/src/main/java/com/understory/` に先行ゲートのスパイク実装がある：
- `worldgen/`（H-01 次元生成）・`transfer/`（H-03 転移骨格＋H-05 CarryFilter）・`attachment/`（H-15 個別層）・`item/`（由来コンポーネント）・`foreign/`（H-06 可視性）・`verify/`（自動検証ハーネス群）
- スパイクは検証目的の簡略実装——docs/75 §1 の棚卸しに従い、本実装に作り替えるか再利用するか判断する

## 検証の構造（docs/75 §2 A-4）
- サーバー起動時自動検証が回帰テストの役割。`-Dunderstory.<識別子>verify=true` で有効化。新しい検証はこのパターンに倣う
- デバッグコマンドは権限レベル0に開放済み（`/understory ...`）

## 所有者限定対象の検査表必須化（2026-12-16・HG-0110）

**新しい容器・装置・搬出入経路を追加するチケットは、受入れ条件に以下を必須で含めること：**

1. `OwnerPrivacyRegistry`（mod/src/main/java/com/understory/privacy/）への行追加——8観点（GUI/他人視点/hopper/破壊/死亡/dimension移動/server再起動/copyOnDeath）それぞれを server検査/クライアント手順/適用外（理由つき）へ分類し、privacyClass（OWNER_EXCLUSIVE/PROVENANCE_SHARED/PUBLIC）を正典根拠つきで宣言する
2. server検査と分類した観点をVS-49で自動検査しPASSすること
3. server→client payloadを追加する場合は `PayloadPrivacyRegistry` への宣言とlint通過

判定語の意味は docs/32 §6-0 を参照——`held_for_return`は正典の物語分岐で漏洩ではない。`check_owner_privacy.py`/`check_payload_privacy.py` がfast gateで登録漏れを落とす。

## 実装の作法
1. チケット（GitHub Issue）の受入れ条件をすべて満たす。「なぜ必要か」「どんな面白さに繋がるか」も読み、面白さを損なう判断をしない
2. 仮の範囲の語彙（検証用状態/最小実体化/骨格——docs/75）を厳密に守り、本物の機構が必要な部分を仮実装で誤魔化さない
3. **作業ブランチを切る**：`git checkout -b devin/$(date +%s)-vsXX-<slug>`。main 直接 push 禁止——PR を作る
4. コミット・PR 本文は日本語。PR 本文に受入れ条件ごとの検証結果を書く
5. Issue完了時のhandoff node更新・STATE再生成・リスク受入は**同じ実装PRへ含める**。closeout専用PRは原則作らない
6. PR作成後・マージ前に `python3 scripts/pr_merge_readiness.py <PR番号>` を実行し、build成功とレビュー証跡を確認する
7. 正典とチケットの矛盾を発見したら独断で直さず報告に含める
8. **プロセスの改善点を見つけたら work/scrum/improvement_memos.md にメモを残す**（リポジトリにコミットしてよい）

## closeout統合・merge readiness・レビュー代替記録

1. **closeout統合**：handoff更新やリスク受入だけのPRを量産しない。実装PRの差分へ入れ、PR本文で受入れ条件と一緒に確認する。複数Issueの棚卸しなど、実装PRへ入れられない整理だけbatched closeoutを使う
2. **CI分類**：`scripts/classify_change_risk.py` がdocs/work/handoffだけの変更をfast-only、mod/resources/scripts/workflow/schema等を含む変更をstandardへ分ける。迷ったらstandardを選ぶ
3. **レビュー文脈**：レビュー前に `python3 scripts/review_context.py --git-base origin/main`（baseが違う場合は適切なref）を実行し、core＋該当領域のchecklist IDを使う
4. **レビュー証跡**：Devin Reviewがquotaでskipなら、PR本文へ `独立レビュー記録` を書く。記録にはchecklist自己レビューの対象ID、`review_context.py` の出力要約、実行したgate/回帰、残リスクを入れる。standard変更PRでは `pr-review-evidence` workflowがこの記録を確認し、markerだけの空証跡はFAILになる
5. **merge readiness**：`pr_merge_readiness.py` がFAILのままマージしない。build失敗・レビュー証跡なし・review skipだけの状態は停止線である
