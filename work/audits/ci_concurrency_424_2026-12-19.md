# Issue #424 build-security CI concurrency調査・実装記録（2026-12-19）

## 観測

- PR #423の最終commit `15667e1` は20:02:24 UTCに作成された。
- PR #423は20:03:19 UTCにmergeされ、main merge commitは `6e4b83c`。
- main post-merge run `50533380393`（`6e4b83c`）は20:03:22開始後、20:04:00にcancelledになった。
- pull_request run `50533439032`（同じtreeの`15667e1`）は20:03:57に作成され、20:08:38にsuccessになった。
- このpull_request runは最終commitへのsynchronize runが遅れて作成された可能性と、merge/closeに伴うrunだった可能性の両方がある。GitHub APIだけではactivity typeを直接確認できなかった。
- ただしworkflowは `pull_request:` の全activity typeを受け、concurrency groupもevent種別を分けていなかった。closed系runの重複起動を許す設定であることはworkflow sourceから直接確認できる。

## 実装判断

- closed/edited/labeledなど審査対象でないactivityでbuild-securityを起こさない。対象は `opened` / `reopened` / `synchronize` / `ready_for_review` に限定する。
- concurrency groupへevent名を入れ、pull_requestとmain pushが同じgroupへ落ちないようにする。
- mainの検証はcancelしない。連続mergeがあっても各main commitをqueueで確認する。PR側は新しいpushで古いrunをcancelする。

## 実装レビュー記録

適用context: `python3 scripts/review_context.py --git-base origin/main` でcoreとverification-automation。最後に `work/scrum/review_checklist.md` を通した。

### 第1レビューで検出・修正したもの

1. `closed` 実行を止めるだけでは、本当にmainをcancelした原因がconcurrency衝突だった場合に残る。event名をgroupへ入れ、main pushではcancel-in-progressを無効化した。
2. checkerがcomment文言まで完全一致で見ると、意味が同じでも保守しにくい。pull_request triggerのtypesだけをinline/multiline両対応で読む形へ修正した。
3. inline typesの順序差までfailにすると意味のないstyle固定になる。set比較へ修正した。
4. APIだけではactivity typeを断定できないため、本ファイルでは観測事実と推論を分けた。

### 残る限界

- workflow expression自体はGitHub Actions上でしか最終評価できない。形はYAML parseとstatic lintで確認し、実挙動はPR CIで確認する。
- main連続pushをqueueへ変えるため、短時間に多数mergeした場合はrunner待ちが増えうる。mainの各commit検証を優先する判断である。

## 検証

- `python3 scripts/check_workflow_ci_concurrency.py check` PASS
- `python3 scripts/check_workflow_ci_concurrency.py selftest` PASS（types欠落・closed復帰・event未分離・main cancellation復帰・cancel境界欠落・余分項目を検出）
- fast gateとPR CIはPR作成後に記録する
