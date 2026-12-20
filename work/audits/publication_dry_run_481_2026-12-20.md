# Issue #481 公開手順dry-run監査メモ

対象: GitHub Releases / Modrinth / CurseForge の実公開前に、公開操作をしないまま公開実施票draftを生成する仕組み。

## 目的と境界

- docs/76の残件だった「実際の公開手順の運用練習」を、repo内で機械化できる範囲へ切り分ける。
- scriptは公開操作・tag push・外部投稿・GitHub/Modrinth/CurseForge API呼び出しを行わない。
- 実際の掲載可否、審査、アイコン/説明文/トレーラー素材の品質は本Issueで確認しない。
- 公式軽量パックはdocs/43の判断どおり本体正式リリース時なので対象外。

## 実装レビュー1: evidenceの正本性とhash一致

初版はlocal unsigned evidenceから票を生成するだけで、tag CI署名済みartifactを実公開用の値へ使う経路が弱かった。また、SHA256SUMSの値をそのまま信用し、evidence内jarとの一致を確認していなかった。

対応:

- `--evidence-dir` を追加し、tag CI artifactを展開したrelease evidenceを指定できるようにした。
- `SHA256SUMS.txt` の1行形式、evidence内jar存在、jar実体のSHA-256一致を生成前に確認するようにした。
- hash不一致fixtureがfailすることをselftestへ追加した。

## 実装レビュー2: 生成templateのplaceholder混同

操作例へ `v{mod_version}-mc{mc_version}` を入れたところ、f-stringが実変数として評価してNameErrorになった。広い置換で直した際には、tag自動導出側まで `{{mod_version}}` 化し、生成票のrelease_refが雛形文字列へ化ける退行があった。

対応:

- 操作例は非評価placeholder、tag自動導出は実値という境界を分けた。
- positive fixtureで `release_ref: v0.2.0-mc1.21.1` の実値と、操作例placeholderが残ることを両方確認するようにした。
- 再発防止として review checklist D254 を追加した。

## 実装レビュー3: 公開実施に必要な確認項目の不足

初版はGitHub Releases添付物へ `release-evidence.md` がなく、Modrinth/CurseForgeのチャネル表記差、初回project作成時のicon/description/categories/license確認が不足していた。これではdocs/43を読み直さないと操作できず、dry-run票として不足だった。

対応:

- GitHub Releases添付物へ `release-evidence.md` を追加した。
- Modrinth `alpha/beta/release` とCurseForge `Alpha/Beta/Release` の表記対応を票へ明記した。
- Modrinthのicon 256KB以下・description・categories/tags、CurseForgeのsummary/description・categories・license表示確認を追加した。
- selftestへ必須記述を追加した。

## 実装レビュー4: checker selftestの意味不足

`check_publication_dry_run.py` の初版selftestはgeneratorの生成物だけを見て、静的validator自体がdocs欠落・gate欠落・gitignore欠落を検出することを確認していなかった。

対応:

- 最小static fixtureを作り、valid fixtureがpassすることを確認するようにした。
- docs/43参照欠落、verification gate工程欠落、`mod/.gitignore` の `build/` 欠落が個別にfailすることを確認するようにした。
- これによりE31の「悪例の連鎖」を避け、各破壊を戻してから次を検査している。

## レビューチェックリスト通過結果

- C系: docs/43/76の実在する節だけを参照し、公開正本はdocs/43のまま。runtime game logic・正典挙動へ触れない。
- D系: schema/content registry/measurement contractを変更しない。D250どおりscript pathと生成先を実在確認した。D254を新規追加した。
- E系: selftestは自明な真偽式ではなく、不正channel・不正release_ref・hash不一致・static fixture欠落でfailすることを確認する。秘密情報・外部API呼び出しはない。
- U系: 画面変更なし。

## 検証結果

- `python3 scripts/create_publication_dry_run.py selftest` PASS
- `python3 scripts/check_publication_dry_run.py check` PASS
- `python3 scripts/check_publication_dry_run.py selftest` PASS
- 実生成: `python3 scripts/create_publication_dry_run.py create --evidence-dir mod/build/release-evidence/understory-1.21.1-0.2.0` で `mod/build/publication-dry-run/RP-DRAFT.md` を生成
- `python3 scripts/check_review_checklist_sync.py check` PASS
- fast gate PASS（static checks only）
- standard gate PASS（asset再生成一致・Gradle build・公開package artifact・公開build gate・production startup smoke・production jar startup smoke・startup smoke5件・VS-37再起動 `pass=50 fail=0`・OSV direct 0件）

## 全件回帰判断

runtime game logic・保存schema・measurement contract・content registry・build.gradleを変更しない。docs/scripts/workfileのみの変更なので、全件通常/再起動回帰は不要と判断する。fast/standard gateで十分。

## 残件

- 実際のtag pushによるSigstore OIDC端到端疎通は、初回公開tagの実施時に確認する。
- 実際のGitHub Releases/Modrinth/CurseForge公開操作と審査結果は、このdry-runでは確認できない。所有者判断の実公開工程で実施する。
- dry-run票はあくまでdraftであり、実施時は `RP-YYYY-MM-DD-NN` へ転記して使う。
