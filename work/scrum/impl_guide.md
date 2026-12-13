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

## 実装の作法
1. チケット（GitHub Issue）の受入れ条件をすべて満たす。「なぜ必要か」「どんな面白さに繋がるか」も読み、面白さを損なう判断をしない
2. 仮の範囲の語彙（検証用状態/最小実体化/骨格——docs/75）を厳密に守り、本物の機構が必要な部分を仮実装で誤魔化さない
3. **作業ブランチを切る**：`git checkout -b devin/$(date +%s)-vsXX-<slug>`。main 直接 push 禁止——PR を作る
4. コミット・PR 本文は日本語。PR 本文に受入れ条件ごとの検証結果を書く
5. 正典とチケットの矛盾を発見したら独断で直さず報告に含める
6. **プロセスの改善点を見つけたら work/scrum/improvement_memos.md にメモを残す**（リポジトリにコミットしてよい）
