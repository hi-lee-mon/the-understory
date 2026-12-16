---
{
  "id": "HG-0307",
  "title": "開発プロセス改善v2（macOSローカル検証ループ修復と実装全体レビュー）",
  "type": "implementation",
  "status": "completed",
  "canonicality": "operational",
  "truth": "node",
  "updated": "2026-12-16",
  "summary": "macOSで検証が動かなかった4層を修復しローカル回帰を実証。実装全体レビューと振り返りv2を記録",
  "priority": 5,
  "issues": [341],
  "prs": [],
  "refs": [
    "work/audits/2026-12-16_implementation_review_and_retrospective_v2.md",
    "scripts/process-utils.sh",
    "scripts/gradle-run.sh",
    "mod/gradle/verification-metadata.xml"
  ],
  "links": [
    {
      "rel": "references",
      "target": "HG-0306"
    },
    {
      "rel": "references",
      "target": "HG-0004"
    }
  ]
}
---

# 開発プロセス改善v2

## 現在有効な前提
- macOSでbash 5+とJava 21があればfast gate・Gradle build・VS回帰がローカルで動く。vs02/vs03で実証済み。
- 本ノードのcloseoutはIssue #341の実装PR本体へ同梱する運用で、PR番号はIssue #341のタイムラインから辿る。
- プロセス停止・検出は`scripts/process-utils.sh`へ集約済み。`/proc`を直接読む新規コードは禁止。
- 実装全体レビューの結論：品質は反復レビューで担保されているが、欠陥は実機レビューで後発見される構造。

## 残リスク
- Linux側のCIでprocess-utils経由の停止挙動が完全に同じかはCIでのみ確認できる。
- VS回帰の並列化（Issue #339）と単体テスト基盤（Issue #340）は未着手。検証jar同梱はHG-0112で追跡。

## 次の行動
- 完了済み。参照のみ。週次点検ではprocess_metrics.pyに加えてstandard gate時間とローカル回帰の利用有無を追う。後続はIssue #339（並列化）とIssue #340（単体テスト基盤）。

## 要点

- 修復した4層：bash 3.2非互換（`local -A`/`local -n`）、依存検証ピンのmacOSアーティファクト欠落、`gradle-run.sh`のLinux固定パス、`/proc`依存のserver停止。
- `process-utils.sh`は`/proc`（Linux）と`lsof`（macOS）を吸収し、15スクリプト30箇所以上の複写を1関数群へ集約した。
- ローカル実測：vs03は52秒（サーバー起動支配）。CIのstartup smoke回帰153秒（5件直列）と同じ構造で、並列化（Issue #339）の根拠。
- 実装レビューは標本調査。空catch・printStackTrace等は実質ゼロ、保存正本とネットワーク受入口の防御は良好。構造課題は検証ハーネス39.6%・単体テストゼロ・巨大サービス3件・per-tick全走査。

## 詳細

### 振り返りv2の改善提案と対応先

- P0 VS回帰の並列化 → Issue #339
- P1 純粋ロジックの単体テスト基盤 → Issue #340
- P2 検証ハーネスのjar分離 → HG-0112（公開前ゲート）で追跡
- P3 CIキャッシュ → 並列化の効果確認後に再評価

### 根拠計測（2026-12-16）

- CI（PR #338）：標準ゲート247秒のうちサーバー起動系202秒（82%）。startup smoke回帰5件153秒・vs37再起動49秒。
- ローカル（macOS）：vs02 pass=22 fail=0、vs03 pass=15 fail=0・52秒・残留ゼロ。Gradle build初回4分9秒。
