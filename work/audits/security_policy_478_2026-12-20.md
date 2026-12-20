# 脆弱性報告窓口整備監査 — Issue #478（2026-12-20）

## 目的

docs/76の残件「脆弱性報告窓口」をrepo内で使える形へする。GitHub側Private Vulnerability Reporting有効化は所有者操作なので実施せず、報告者が詳細を公開場所へ書かない導線と、repo/docs間の整合を機械検査へ入れる。

## 実装レビュー1回目：連絡導線の実効性

### 指摘

- 初版は「Private Vulnerability Reportingが無ければ低暴露Issueを作る」だけで、メンテナーがどう非公開連絡を返すかが曖昧だった。GitHubには通常のprivate messageがないため、公開Issueを作っただけでは非公開経路へ移れない。

### 対応

- メンテナーがdraft security advisory等の非公開経路を用意し、詳細はそこへ移すことを `SECURITY.md` へ明記した。
- 低暴露Issueには再現手順・悪用コード・影響範囲・save・ログを書かないことを明記した。

## 実装レビュー2回目：lint selftestの実効性

### 指摘

- 初版selftestの `missing-security` は空ファイルを作るだけで、ファイル欠落そのものを試していなかった。
- fixture作成へ `shutil.copytree` が残り、検査対象と無関係なscripts複製があった。

### 対応

- `missing-security` では `SECURITY.md` を作らない形へ変えた。
- 不要なcopytreeを削除し、欠落・Private Vulnerability Reporting欠落・公開詳細禁止欠落・docs接続欠落の4悪例をfailへ写す形へした。

## 実装レビュー3回目：残件表現の曖昧さ

### 指摘

- docs/76の「残件はGitHub側private vulnerability reportingの有効化だけ」は、security全体の残件がそれだけだと誤読できた。

### 対応

- 「脆弱性報告窓口についての残件は」と限定した。
- tag CI初回疎通と実公開手順の運用練習は別残件として残した。

### 打切り判断

- 英語版併記は外部報告者へ有利だが、本プロジェクトの正本は日本語で、公開物言語範囲はPhase 4以降の判断である。今回は日本語正本のみとし、英語要約は将来の公開準備Issueで判断する。クリティカルではない。

## checklist確認

- E6/E7：開発コマンド・認証情報を増やしていない。
- D247：外部security toolの形式や失敗を曖昧化していない。今回はtool実行結果を署名済みと偽らない方針である。
- D252：外部Action追加なし。
- D253：設計委譲Issueではなく、repo内で完結する運用文書とlintの実装である。

## 検証

```text
security policy check passed
security policy selftest passed
bash -n scripts/run-verification-gate.sh PASS
standard gate PASS（asset再生成一致・Gradle build・公開package artifact・公開build gate・production startup smoke・production jar startup smoke・startup smoke5件・VS-37再起動 pass=50 fail=0・OSV direct 0件）
```

## PR

- PR #479: https://github.com/hi-lee-mon/the-understory/pull/479

## 結論

`SECURITY.md` は公開Issueへ脆弱性詳細を書かせない導線、Private Vulnerability Reporting、過渡期の低暴露連絡、対象範囲、必要情報、個人情報除去、SLAを約束しない対応方針を持つ。docs/76との接続はfast gateで検査できる。
