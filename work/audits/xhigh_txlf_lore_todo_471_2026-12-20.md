# x-high TODO整備監査 — Issue #471 / Issue #179（2026-12-20）

## 目的

Issue #179（TX-LF系実文をdocs/52へ着地）をx-highへ渡す自己完結TODO `work/todo/xhigh_txlf_lore_landing_179.md` の品質を確認する。実文そのものは書かず、x-highが迷わず設計・制作へ入れるかだけを見る。

## レビュー1回目：参照と機械検証

### 指摘

- 初版は存在しない `docs/26_ui_text_style.md` を参照していた。

### 対応

- 実在する `docs/26_narrative_vectors.md` へ修正した。

### 検証

```text
TODO内repo参照欠落: 0件
x-high design todo check passed: 13 todo(s)
x-high design todo selftest passed
```

## レビュー2回目：正本関係の実態

### 指摘

- 初版は「docs/64にTX-LF専用H行がない」ことだけを問題にしていたが、より根本の矛盾があった。docs/52 §0.2は「採番はdocs/64 §4の台帳が正本」と書く一方、docs/64 §4はH-01〜27の文の種の棚卸しであり、序章〜終章の既存TX-IDも個別行としては載っていない。
- この矛盾を書かないと、x-highがTX-LFだけをdocs/64へ足しても正本関係は解消しない。
- 実文制作はテストで正しさを判定できない長文設計なので、制作・レビュー・横断レビュー・独立検証を分ける工程が必要だった。

### 対応

- 採番正本の矛盾を現行差分・確定前提・未決論点へ明記した。
- `multi-agent-deep-design` 相当の制作工程を推奨工程として追加した。
- docs/52を全文読み、特に共有規定と村・横断定型を見るよう読書順を修正した。

### 検証

```text
x-high design todo check passed: 13 todo(s)
```

## レビュー3回目：x-highへ渡す設計責務

### 指摘

- 初版は「実文Issueを起票する」だけでも完了にできた。しかしこのIssueでは日本語の実文そのものが設計成果であり、「実文は実装側で考える」Issueへ逃がすとx-high設計の意味がない。
- そのままではmain/通常エージェントが文章設計を担い、ユーザー方針（設計はx-high）へ反する。

### 対応

- 完了条件を「初回実文がdocs/52へ着地しているか、一字一句まで確定した最終文案が実装Issueへ入っている」ことへ強化した。
- 「実文を書く」だけのIssueは設計未完了と明記した。
- この指摘型をreview checklist D253へ登録した。

### 検証

```text
x-high design todo check passed: 13 todo(s)
x-high design todo selftest passed
```

## 最終静的確認

```text
TODO内repo参照欠落: 0件
x-high design todo check passed: 13 todo(s)
x-high design todo selftest passed
canon traceability lint passed: canon=104 lore=43/42 placements=56/56
content definitions check passed: 6 chapters, 5 preview definitions
content definitions selftest passed: 51 bad examples failed as expected
review checklist sync check passed
```

## PR

- PR #472: https://github.com/hi-lee-mon/the-understory/pull/472

## 結論

`work/todo/xhigh_txlf_lore_landing_179.md` は、x-highがIssue #179を再開するための前提・差分・正本矛盾・制作工程・未決論点・禁止事項・検証を自己完結で持つ。main側では実文や分量を確定していない。
