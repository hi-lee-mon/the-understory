# スクラムチーム運用（The Understory）

> 2026-12-06 ユーザー確定の運用。要件＝正典（docs/）に確定済みで、ユーザーへの確認は求めず進める。

## 役割

- **オーケストレーター**（親セッション）：設計・チケット起票の判断・修正仕様の決定・マージ判断・チーム編成
- **チケットレビュアー**（子セッション）：チケットの正しさと面白さのレビュー
- **実装者**（子セッション）：チケットの実装と PR 作成
- **実装レビュアー**（子セッション）：PR のレビュー
- **UI/UXレビュアー**（画面系PRでの明示ロール——HG-0109c）：画面・UIを含むPRでは、実装レビューの中でUI/UX担当ロールを明示し、checklist U節（U1〜U8）を必ず通す。画面の見た目を変えるPRでは見本台（`work/ui_specimen/`）の基準画像との差分確認を行う

## フロー

1. 設計して実装チケット（受入れ条件つき GitHub Issue）を作成
2. **チケットレビュー**——指摘がなくなるまで修正を繰り返す。**3回目で指摘が出た場合、クリティカルでなければ修正せず実装へ進む**
3. 実装（ブランチ→PR）
4. **実装レビュー**——同じく指摘がなくなるまで修正・3回目で打ち切り、マージ前に **`python3 scripts/pr_merge_readiness.py <PR番号>` でbuild成功とレビュー証跡を確認してからマージ**する
5. Issue完了時のhandoff/risk更新は**原則として実装PRへ含める**。closeout専用PRは作らず、複数Issueをまたぐ整理だけが必要なときはbatched closeoutへまとめる
6. ある程度実装したら**必ずリファクタリング**する

## レビューのガード（2026-12-06 ユーザー確定）

- レビューは**最後に必ず `work/scrum/review_checklist.md` を通し**、全項目の確認を報告に含める
- **画面系PRではUI/UX担当ロールをレビュー内で明示する**（2026-12-16・HG-0109c）：実装レビュー報告に「UI/UX担当としてU1〜U8を確認」と明記する。画面を含まないPRでは不要
- 新しい指摘の型が見つかったら**チェックリストに項目を追記**する（誰でも追記してよい——追記は即時、判断が要るものは改善メモへ）。新規IDは必ずcheckbox本文へ入れ、更新記録は同じIDの履歴として追記する
- 繰り返し指摘が入るパターンは必ずチェックリスト項目化する

## merge readinessとレビュー証跡（2026-12-16・HG-0306）

- マージ前に `python3 scripts/pr_merge_readiness.py <PR番号>` を実行し、build checkの成功とレビュー証跡を確認する。GitHubの緑表示を目視で信用しない
- `Devin Review: SUCCESS` でも、descriptionが `Full review skipped` / `trial expired` / `no credits remaining` のものは**実施済みレビューに数えない**
- 独立レビュー子セッションを起動できない場合は、PR本文へ `独立レビュー記録` を書く。最低限、checklist自己レビュー範囲、`review_context.py` の適用結果、検証範囲、残リスクを残す
- standard変更PRでは、`.github/workflows/pr-review-evidence.yml` がPR本文の証跡を確認する。markerだけ・HTMLコメントだけの空証跡はFAILなので、実際に確認した内容を書く
- docs/work/handoffだけのfast-only変更では独立レビューを必須にしない。ただしfast gateとmerge readiness確認は省略しない
- mainのbranch protection設定はGitHub所有者作業なので、設定完了まではmerge readinessのFAILをmergeしない停止線として運用する

## レビュー文脈の抽出

レビュー開始時に `python3 scripts/review_context.py --git-base <base>` を実行し、変更pathから該当するchecklist IDを出す。全項目を毎回読むのでなく、core項目＋抽出された領域を確認し、最後のガードとして `review_checklist.md` 本体を通す。抽出漏れに気づいたらpathルールを直す。

## 純粋ロジック単体テスト（2026-12-19・Issue #340）

- server/world/registry bootstrap/event busへ触れず、NBT・record・判定・変換だけで検証できる純粋ロジックを新規実装・修正するときは `mod/src/test` のJUnit testを伴わせる
- 最初に固定するのは保存schema migration・unknown field保全・配置圧縮のような、欠陥がrestart後の正典破壊へ繋がる領域。実機検証を置き換えず、欠陥発見を実機より前へ移す
- `mod/src/test` では `net.minecraft.server`・`net.minecraft.client`・`com.understory.verify`・`NeoForge.EVENT_BUS`・GameTest・bootstrap前提APIを使わない。境界は `python3 scripts/check_pure_unit_tests.py check` がfast gateで確認する
- `./gradlew test`（通常は `scripts/gradle-run.sh test`）はserverを起動しない。CIではstandard gate内のGradle build経由で実行する。fast gateはserver実行中のGradle競合を避けるため静的checkのみへ留める。個別testには `mod/src/test/resources/junit-platform.properties` の5秒timeoutを付け、この層が分単位の検証へ戻らないようにする
- ModDevGradleの `unitTest.enable()` はFML/NeoForge bootstrap経由なので、この層では使わない。registryやgame bootstrapが必要な検証が出たら、純粋ロジック層へ混ぜず別sourceSet/taskとして設計する
- worldgen・実体挙動・複数tickの時間進行が必要な検証は無理に単体test化せず、従来どおりVS回帰へ残す

## 分割Issueの三問継承

実装Issueを親設計Issueから分割するときは、親Issueへの明示リンクをもって「なぜ必要か」「どんな面白さに繋がるか」「どこで使われるか」の継承とする。子Issueでは差分と追加の面白さだけを書き、同じ文を機械的に複写しない。

## dependabot依存更新の取り込み（2026-12-20・Issue #547）

- dependabot PRは**通知**として受け取り、直接mergeしない。取り込みは手動branchで行う
- 構造理由：review-evidence gateはPR本文へ実装レビュー証跡を要求するがbotは書かない。Gradle dependency verification（`mod/gradle/verification-metadata.xml`）は新版をpinしていないため、bumpだけではbuildがfailする
- 手順：(1) 更新対象を手動branchでbumpする。GitHub ActionsはSHA pinなのでtagのdereference済みcommit SHAへ更新し、commentのversion表記も揃える。(2) `bash scripts/update-verification-metadata.sh` でmetadataを再生成し、差分に意図しない削除がないかレビューする。(3) fast/standard gateで検証する——build pluginの更新ではjar再現性が特に効く。(4) dependabot PRはcloseし、取り込み先PRをコメントで追跡できるようにする
- 更新内容の確認：breaking変更がないかrelease noteを見てから取り込む。cooldown 3日はdependabot.ymlで設定済みなので、公開直後の版ではない
- security updateはcooldownが効かないため単独で速く出る。通常更新と混ぜずに扱う

## 改善 loop（2026-12-06 ユーザー確定）

- スクラムチームの誰もが、プロセス・ツール・ドキュメントの改善点を見つけたら **`work/scrum/improvement_memos.md` に改善メモを残す**（小さなことでもよい——報告の末尾に「改善メモ: 〜」と書くだけでなく、必ずファイルにも記録する）
- メモが**3件以上溜まった**とき、または**緊急度の高いもの**が入ったとき、オーケストレーターが**チーム会話**を開く（関係するエージェントのセッションに論点を送り、見解を集めて方針を決める）
- 方針はレビュー（チケットレビューと同じ反復ルール）を経て**改善対応を実施**し、効果を次のサイクルで確認する
- 改善対応の実施例：プロンプト雛形の改良・チェックリスト項目の追加/廃止・script 化・検証ハーネスの強化・ドキュメント構造の整理

## コンテキスト効率（ユーザー確定）

- コンテキストを無駄に圧迫する資料は script 化するか消す。skill に頼らず script で解決できるものは script にする
- 繰り返し使う手順は `mod/` またはリポジトリ内の script として置く

## ファイル

- `review_checklist.md`——レビュー終盤のガード
- `improvement_memos.md`——改善メモの蓄積
- `vs_review_r*.json`／`vs_revision_spec_r*.md`——レビュー反復の記録

## handoff生成物のmerge自動解消（Issue #579）

`STATE.md`/`work/handoff/INDEX.md`は派生ファイルのためmerge conflictの正解は常に再生成一意。cloneごとに1回 `bash scripts/setup_handoff_merge.sh` を実行するとmerge driver（conflict消去）とpost-merge hook（merge後の正しい再生成commit）が登録され、以降は並行PRのconflictが自動解消される。未登録cloneでは従来通り手動解消（退化なし）。nodes/自体がconflictする場合は従来通り手動で解消してからgenerateする。
