# ADR-0011: 引き継ぎ情報のグラフ構造化

- Status: Accepted
- Date: 2026-12-13
- Deciders: 65banseki + Devin
- Related: AGENTS.md, work/handoff/SCHEMA.md, work/audits/2026-12-13_problem_inventory.md

## Context

`STATE.md` が長大化し、セッション開始時に全文を読むコストと、重要な未決事項を読み落とすリスクが増えていた。第2章量産ではIssue・PR・検証・リスク・正典の数がさらに増える。2026-12-13にユーザーから「STATE.mdのようなログを管理するファイルが大きくなっている。グラフ構造を作成して、ログを管理し、必要なときに必要な分だけ読み込む仕組みを作ると良い」という提案があった。監査レポートでも問題13として扱った。

## Decision

引き継ぎ情報の正本を `work/handoff/nodes/` の小さいノード群とし、`STATE.md` と `work/handoff/INDEX.md` を自動生成ビューにする。ノードは1話題ごとに持ち、ID・種別・状態・正本性・詳細の正本先・要約・参照関係をメタデータとして持つ。生成・検証は `scripts/handoff_graph.py` で行い、ノードID重複・参照切れ・形式違反・孤児・鮮度不足を検出する。

移行は一度に全履歴を手分割せず、導入前の大きい `STATE.md` を archive ノードへ保存し、現在進行中の作業だけを小さいノードへ分離する。過去情報は必要になったときに archive から抜き出して個別ノード化する。

## Alternatives Considered

- **STATE.mdの手運用継続**：追加コストはないが、長大化と読み落としが悪化する。却下。
- **全履歴の即時完全分割**：理想形に近いが、移行作業が大きく、意味を取り違えたまま分割する危険がある。却下。
- **外部DBや専用サービス**：検索は強いが、リポジトリ外に正本が逃げ、オフライン作業とgitレビューを弱める。却下。
- **JSON/YAMLデータだけで管理**：機械処理には強いが、日本語の長い引き継ぎを人間が読みにくい。却下。Markdown本文＋JSON frontmatterを採る。

## Consequences

良い面：セッション開始時の読込量を小さく保ちつつ、必要な詳細へgraphを辿れる。状態・依存・置換関係を機械検証できる。STATEへの直接追記で履歴が崩れる事故を防げる。

悪い面：ノード更新と生成の手順が増える。ノードを更新せずGitHubやdocsだけ変えると、生成ビューが古くなる。導入直後は archive に多くの情報が残り、必要時の抜き出しコメントが必要になる。

今後の制約：`STATE.md` と `work/handoff/INDEX.md` を直接編集しない。セッション終了時はノードを更新し、`python3 scripts/handoff_graph.py generate` と `check` を通す。長期保存が必要な情報は ephemeral メモに置かず、適切な type/canonicality のノードへ昇格する。

## Open Questions

なし。詳細schemaと日々の運用は `work/handoff/SCHEMA.md` を正本とする。
