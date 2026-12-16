# 開発プロセス振り返り（2026-12-16）

## サマリー

方向は合っている。2026-12-13監査の上位問題どおり、章量産基盤、正典追跡、所有者限定データの型化まで進んでいる。問題は進む方向より、進め方の費用にある。記録・引き継ぎ・CIの仕組みが増えた結果、本体実装とほぼ同じ数のcloseout PRが生まれ、レビュー完了前のマージを止める仕組みもない。

主な数値は次のとおり。

| 観測 | 値 | 意味 |
|---|---:|---|
| 直近120件中のmerged PR | 118件 | 分類可能な母集団 |
| closeout/handoff系PR | 50件 | 全体の42% |
| 2026-12-15以降のcloseout/handoff系PR | 20/45件 | 約44% |
| 直近60PRでDevin ReviewがskipだったPR | 54件 | 緑statusでも実レビューなし |
| closeout系PRとmerge後pushのCI | 約219分 | 対象サンプル内の合計 |
| docs/workのみだった直近closeout PR | 17/18件 | ほぼ全件でstandard gateを実行 |
| 非archiveノードのquick行180字超 | 13行 | quick-read再崩壊の兆候 |

この振り返りで目指す「200倍」は、字面どおりの計測目標ではない。待ち時間、手戻り、コンテキスト消費、レビュー漏れを桁違いに減らすという意味で使う。そのためには運用を増やすのでなく、分類・生成・検査を機械へ移す必要がある。

## 目的と範囲

この文書は、HG-0110完了時点の進め方を検証し、次の開発へ進む前に直すべき運用上の問題を固定する。対象はIssue運用、PR分割、レビュー、CI、引き継ぎ、リスク受入、優先順位付けである。ゲーム正典そのものの良し悪しは扱わない。没mob、装置の記憶同一性、予告頁の正典判断など、ユーザー承認待ちの個別課題もここでは結論を出さない。

## 方法と母集団

観測にはGitHubのPR/Issue/Actionsデータ、リポジトリ内のhandoff graph、検証gate、スクラム資料を使った。PR分類は直近120件を対象に、タイトルと本文から closeout/handoff、implementation、design/split、improvement、その他へ手作業で仕分けた。CI時間はサンプル取得できたsuccessful/cancelled runを対象にし、PR実行とmain push実行を分けた。レビュー有無はGitHubのreviews/review threadsに加え、commit statusの `Devin Review` descriptionも見た。handoffの行長は `work/handoff/nodes/` のquick sectionを機械集計した。

この集計には限界がある。PR分類は自動化しておらず、タイトルが曖昧なものは本文を見て判断した。レビュー数はGitHub上の記録だけを見るため、別セッション内だけで完結したレビューはここでは見えない。CI時間はAPIから取得できたサンプルであり、全履歴の網羅ではない。したがって数値は厳密な課金額としてではなく、構造問題を判断する規模感として読む。

## 観測結果

### closeout PRが本体実装と同じ規模に育っている

直近120件中、implementationは49件、closeout/handoffは50件だった。2026-12-15以降だけ見ると、merged 45件中20件がcloseout/handoff系である。PRのopen時間は中央値5.5分、平均8.1分と短い。つまり実装後に別PRを作り、CIが通ったらすぐ畳む事務処理が、開発フローの半分を占めている。

直近のcloseout PR 18件を見ると、17件は `docs/`、`work/`、`STATE.md` だけを変更していた。それでもstandard gateが走り、PR側とmerge後main push側を合わせてサンプル内約219分のCI時間を使っている。検証そのものを削るべきではないが、Java・resources・scriptsを一切触らない変更に同じ重さの検証を課す根拠は弱い。

根本原因は、Issue完了時の記録更新が実装PRから切り離されていることにある。closeoutを後追いPRにすると、変更量は小さくてもPR作成、CI待ち、merge、main push検証が毎回発生する。

### レビュー証跡が実質的に欠けている

直近60PR中55PRで、GitHub上のreviewsとreview threadsが0だった。ただし commit status を見ると、59件に `Devin Review: SUCCESS` がある。一見レビュー済みに見えるが、うち54件のdescriptionは `Full review skipped: trial expired and no credits remaining` だった。つまり緑のstatusは、実際にはレビュー未実施を意味していた。実施形跡があるのはPR #241〜#255ごろまでで、PR #256以降はほぼ全件skipである。

この問題は形式的な未遵守では済まない。PR #329ではbuildがFAILUREのままマージされている。原因は生成物の不一致という軽いものだったが、赤いCIを止める仕組みがないこと自体が本質である。mainにはbranch protectionがなく、required status checkも設定されていない。レビューskipをsuccessで表示する仕組みと合わさり、未レビューであることが見えなくなっている。

レビュー子セッションを起動できない事情は繰り返し記録されている。独立レビューをすぐ復活できないなら、自己レビューで進める判断を明示し、適用したchecklist節・回帰範囲・残リスクをPRに残す必要がある。skipの緑statusをレビュー済みとして数えてはいけない。

### handoff graphは形式が改善し、内容の密度で再び崩れている

schema v2で「現在有効な前提」「残リスク」「次の行動」は強制された。これは正しい改善である。一方、完了ノードのquick sectionへ完了ログをそのまま追記する運用が続き、再び長文化している。HG-0108/HG-0109/HG-0110では180字を超える行が13行あり、最長は462字である。詳細セクションと重複する内容も多い。

意味の陳腐化も残っている。HG-0002はHG-0108を次の優先と書いたままだが、HG-0108からHG-0110まで完了済みである。HG-0200はHG-0108にblockedのままだが、依存先はcompletedである。依存関係は機械的に検査できるのに、状態遷移だけが人手の記憶に依存している。

### レビューchecklistは資産だが、毎回の適用コストが高すぎる

`work/scrum/review_checklist.md` は414行あり、再発した指摘の型が蓄積されている。知識としては貴重である。ただし全項目を毎回読む運用は現実的でない。canon/schema/UI/measurement/network/persistenceのどれを変更したかで、必要な節は大きく変わる。人が全項目を頭で絞り込むのでなく、diffから該当節を出す仕組みが必要である。

### 優先順位の正本が古く、新しい証拠を反映できていない

Issue #33は優先順位の正本だが、2026-12-13監査順のまま残っている。HG-0108/HG-0109/HG-0110の完了や、traceability lintが見つけた正典欠落をまだ反映していない。

#317は体験の核に触れる。TX-01-NOMI01「摘みに来る人、じゃなかったね。……でも、会えてよかったと思うよ」やTX-01-SER01は、第1章の感情の落ちを支える行である。traceability tableでは語り/セリフ系が未実装の既知隙間として扱われている。性能検証や配布基盤は必要だ。ただ、第1章の結末の感情線が欠けたままなら、垂直スライスとしての面白さが先に崩れる。監査順を機械的になぞらず、新しく見つかった体験欠落を優先順位へ戻すべきである。

### よかった点も明確である

問題ばかりではない。章量産基盤を先に作った判断は正しかった。HG-0108でschemaとadapterを整えたため、第2章をdata追加中心で作れる状態に近づいた。traceability lintは実害のある欠落を見つけた。owner/payload privacyもlintと検査表で再発防止に移せた。検証gate、handoff graph、measurement contractの方向は維持すべきである。

つまり今回直すのは「検証と記録をやめる」方向ではない。証拠を残しつつ、人が繰り返す部分を機械化し、PRとCIの単位を変更に合わせる方向である。

## 優先順位づけ

### P0 — まず事故を止める

1. **merge readinessを機械化する**。CI成功、レビュー証跡、PRの変更種別を1コマンドで確認できるようにする。
2. **mainのbranch protectionを有効化する**。required status checkにbuildを入れる。これはGitHub設定なのでユーザー操作が必要である。
3. **CIを変更種別で分ける**。docs/work/handoffだけのPRはfast gateまで、mod/resources/scripts/workflowを含むPRはstandard gateを維持する。

### P1 — 繰り返し費用を減らす

4. **closeout PRを原則廃止する**。Issue完了時のhandoff/risk更新は実装PRへ含める。複数Issueの整理だけが必要なときだけ、batched closeoutを使う。
5. **handoff quick-readの行長とblocked遷移を検査する**。quick行は詳細ログの置き場にしない。依存先完了時にblockedのまま残る状態をlintで検出する。
6. **レビューchecklistの該当節をdiffから出す**。414行を毎回読むのでなく、今回触った領域の節だけを提示する。

### P2 — 次の進行判断を正す

7. **プロセスメトリクスを再実行可能にする**。closeout比率、レビュー証跡、CI時間、quick行長を定期的に測る。
8. **Issue #33の優先順位を更新する**。#317の語り/セリフ精査をHG-0111より前へ置き、必要なら核心行の実装Issueへ分ける。#315/#316は正典文言修正としてまとめて処理する。
9. **実装Issueの3問運用を軽くする**。分割チケットでは、親設計Issueへの明示リンクをもって「なぜ/面白さ/利用箇所」の継承を認める。写し漏れと冗長な複写を同時に減らす。

## 実装する改善v1

この振り返りから、次を1つの改善PRで実装する。

- `classify_change_risk.py`：変更pathをfast-only/standardへ分類し、CIのstandard gateを制御する
- `pr_merge_readiness.py`：CI成功とレビュー証跡をmerge前に確認する
- `review_context.py`：変更pathからレビューchecklistの該当領域を出す
- `process_metrics.py`：closeout比率・レビュー証跡・quick行長などを再計測する
- handoff graph schema検査：quick行長、blocked依存遷移を検査する
- 運用文書：closeout統合、merge readiness、CI分類、Issue継承ルールを明文化する
- 既存ノード修正：HG-0002、HG-0108、HG-0109、HG-0110、HG-0200、HG-0202、HG-0206、HG-0207を更新する
- Issue #33：優先順位と今回の方針変更を記録する

## ユーザーに必要な操作

GitHubリポジトリ設定はエージェントから変えない。次はユーザーが設定する必要がある。

1. mainのbranch protectionを有効化し、PR経由とbuild成功を必須にする
2. 必要ならadminにも同じ制限を適用し、赤いCIでのマージを止める
3. HG-0207で既に課題化しているDependabot security updates等の設定を確認する

## 次に進むべき開発順

改善v1を mainへ入れた後は、次の順を推奨する。

1. #317：語り・台詞系正典行の実装精査とlint拡張
2. #317の結果に応じた核心台詞/語り実装Issue
3. #315/#316：正典本文ずれとFLV01フレーバー群の修正
4. HG-0111：クライアント性能検証
5. HG-0112/HG-0113または第2章本体設計

#140の第2章本体へ進むのは、少なくとも第1章の感情線に関わる #317 の結論が出てからにする。章量産基盤はできた。次に必要なのは、量産前に第1章の体験欠落を塞ぐことである。
