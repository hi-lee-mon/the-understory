# Issue #424 build-security CI concurrency調査・実装記録（2026-12-19）

## 観測

- PR #423の最終commit `15667e1` は20:02:24 UTCに作成された。
- PR #423は20:03:19 UTCにmergeされ、main merge commitは `6e4b83c`。
- main post-merge run `50533380393`（`6e4b83c`）は20:03:22開始後、20:04:00にcancelledになった。
- pull_request run `50533439032`（同じtreeの`15667e1`）は20:03:57に作成され、20:08:38にsuccessになった。
- このpull_request runは、最終commitへのsynchronize runがmerge直後に作成/開始されたものと判断するのが自然である。GitHub公式docsでは、pull_request triggerの既定activityは `opened` / `synchronize` / `reopened` で、merge/closeは含まない。
- したがって「closed PR runが走った」という初回仮説は成立しない。取りこぼしだったpull_request最終head CI自体は必要な実行だった。因果として直接確認できるのは、main run cancelとPR run開始が同秒だったことまでである。
- 一方でconcurrency groupはevent種別を分けておらず、main pushでも古いrunをcancelする設定だった。mainの各commit検証を守る観点では、原因断定できなくてもこの境界は弱い。

## 実装判断

- pull_request triggerは変えない。既定でclosedは走らず、最終headのsynchronize CIは必要だからである。
- concurrency groupへevent名を入れ、仮に同じref文字列へ落ちるイベントがあってもpull_requestとmain pushを分ける。
- mainの検証はcancelしない。連続mergeがあっても各main commitをqueueで確認する。PR側は新しいpushで古いrunをcancelする。
- 各runの先頭でevent/ref/run id/attemptとconcurrency groupを出し、次回同じcancelが起きたときに推論ではなくログで切り分けられるようにする。

## 実装レビュー記録

適用context: `python3 scripts/review_context.py --git-base origin/main` でcoreとverification-automation。最後に `work/scrum/review_checklist.md` を通した。

### 第1レビューで検出・修正したもの

1. 初回仮説「closed PR runが走った」はGitHub公式docsの既定activityと矛盾した。pull_request trigger限定は撤回し、必要なsynchronize CIを止めない形へ修正した。
2. `closed` 実行を止めるだけでは、本当にmainをcancelした原因がconcurrency衝突だった場合に残る。event名をgroupへ入れ、main pushではcancel-in-progressを無効化した。
3. 原因を一度のcancelled runから断定できないため、workflow先頭へevent/ref/run id/attempt/concurrency groupの診断ログを追加した。次回はAPI推論ではなくrunログで切り分けられる。
4. checkerはconcurrency境界と診断ログだけを見る形へ絞り、誤ったtrigger固定を残さない。
5. 診断stepが存在だけではCheckout後ろへ移りうるため、先頭stepであることまでlintへ入れた。

### 残る限界

- workflow expression自体はGitHub Actions上でしか最終評価できない。形はYAML parseとstatic lintで確認し、実挙動はPR CIで確認する。
- main連続pushをqueueへ変えるため、短時間に多数mergeした場合はrunner待ちが増えうる。mainの各commit検証を優先する判断である。

## 検証

- `python3 scripts/check_workflow_ci_concurrency.py check` PASS
- `python3 scripts/check_workflow_ci_concurrency.py selftest` PASS（event未分離・main cancellation復帰・cancel境界欠落・診断step/ref欠落・診断step順序退化を検出）
- 最終修正後のfast gate PASS、standard gate PASS。ただしstandardはtrigger初版を含む状態で実行したため、server/build系の実動確認として扱い、最終修正後の静的境界はfastとPR #425 CIで再確認する
- PR #425 CIは初回pushでpull_request run 50535467380を開始し、closeout push後に同runがcancelledになった。PR側では新しいpushで古いrunを止める意図どおりの挙動である
- 最終treeのpull_request run 50535570272はsuccess。先頭ログに `workflow event=pull_request ref=refs/pull/425/merge run_id=50535570272 attempt=1` と `concurrency group=build-security-pull_request-refs/pull/425/merge` が出た
- main push側のcancel無効化はmerge後の実runでしか最終確認できないが、workflow expression自体はpull_request runで評価済みである
