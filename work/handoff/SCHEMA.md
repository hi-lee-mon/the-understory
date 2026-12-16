# Handoff Graph schema v2（2026-12-16更新）

## 目的

`STATE.md` の単一長大ログをやめ、引き継ぎ情報を小さいノードへ分ける。各ノードは1話題だけを持ち、ノード同士の参照関係でつながる。セッション開始時は生成された小さい `STATE.md` と `work/handoff/INDEX.md` を読み、必要なノードだけを開く。

## 正本と生成ビュー

- **正本**：`work/handoff/nodes/HG-0000-slug.md`
- **生成ビュー**：`STATE.md` と `work/handoff/INDEX.md`
- **検証・生成**：`python3 scripts/handoff_graph.py validate|generate|check`

生成ビューを直接編集しない。情報を更新するときはノードを追加または修正し、`generate` を実行する。

## ノード文件形

```markdown
---
{
  "id": "HG-0101",
  "title": "例：schema統一の土台",
  "type": "workstream",
  "status": "pending",
  "canonicality": "operational",
  "truth": "node",
  "updated": "2026-12-13",
  "summary": "保存データのschema_versionと移行手続きを統一する",
  "priority": 20,
  "issues": [180],
  "prs": [],
  "refs": ["work/audits/2026-12-13_problem_inventory.md"],
  "links": [
    {"rel": "part_of", "target": "HG-0100"},
    {"rel": "depends_on", "target": "HG-0102"}
  ]
}
---

# 例：schema統一の土台

## 現在有効な前提
- いま有効な前提を1項目ずつ箇条書きで書く。

## 残リスク
- 残っている危険・未証明・読み違いやすい点を箇条書きで書く。なければ「なし（理由）」と書く。

## 次の行動
- 次にやることを箇条書きで書く。完了済みなら「完了済み。参照のみ」などと書く。

## 要点

短く書く。

## 詳細

必要な場合だけ書く。長い証拠やログは別ファイル・PR・Issueへリンクする。
```


## 本文先頭の固定3項目

schema v2では、タイトル直後に次の3項目をこの順で置く。`validate` は存在・順序・重複・空項目・箇条書き以外をerrorにする。code fence内の見出し例は重複扱いしない。

1. `## 現在有効な前提`
2. `## 残リスク`
3. `## 次の行動`

ルール：

- 各項目は空行を除いて `- ` の箇条書きだけを置く。1行1事実にし、長い説明は下の詳細節へ書く。
- 非archiveノードでは、箇条書きの本文を180字以内にする。完了ログや検証詳細は詳細節へ移す。`validate` は180字超をerrorにする。
- 「なし」で済ませてよいのは、本当に残リスクや次行動がないときだけ。完了nodeでは次行動へ「完了済み。参照のみ」などを書く。
- archive/superseded nodeでも省略しない。現行前提ではないこと・いつ読むかを3項目へ書く。
- 3項目は詳細を複写する場所ではない。再開判断に必要な最小限だけを書き、証拠や手順は後続節・Issue・PR・docsへ置く。

必要な分だけ読むときは、次を使う。

```bash
python3 scripts/handoff_graph.py brief HG-0108
python3 scripts/handoff_graph.py brief active
python3 scripts/handoff_graph.py brief completed
python3 scripts/handoff_graph.py brief actionable
```

`brief` はfrontmatterの状態・要約と固定3項目だけを表示し、後続の詳細節は表示しない。status名（`active` / `pending` / `blocked` / `completed` / `archived` / `superseded`）も選べる。`actionable` はSTATEの「現在の作業/次に進める順序/未決事項」と同じく、standing参照を除く workflow/workstream/implementation/verification/audit/release/decision の active/pending/blocked nodeだけを選ぶ。

## 必須フィールド

| field | 意味 |
|---|---|
| `id` | `HG-0000` 形の安定ID。ファイル名先頭と一致させる |
| `title` | 人間向け題名 |
| `type` | 下記の種別 |
| `status` | 下記の状態 |
| `canonicality` | 情報の正本性 |
| `truth` | 詳細の正本がどこにあるか |
| `updated` | ノードが表す状態を最後に確認/更新した日。`YYYY-MM-DD`。意味を変えない機械的なschema migrationだけでは進めない |
| `summary` | 220字以内の1行要約。索引とSTATEへ出る |

## 任意フィールド

| field | 意味 |
|---|---|
| `priority` | 小さいほど先に読む/やる。STATEの優先順位ソートに使う |
| `standing` | `true` の場合、作業優先順位ではなく「常時参照」へ出す。運用ルールや検証コマンド入口に使う |
| `review_after` | この日以降に見直す日。期限切れはvalidateが警告する |
| `issues` | 関連GitHub Issue番号の配列 |
| `prs` | 関連GitHub PR番号の配列 |
| `refs` | 関連ファイル・外部資料の短い参照列 |
| `external_blocker` | blocked理由が他ノードではなく外部判断/設定作業である場合の短い説明。blockedノードだけで使う |
| `links` | グラフエッジ。`rel` と `target` を持つ |

## type

| type | 使い方 |
|---|---|
| `orientation` | プロジェクト概要・読み方など常に有効な入口 |
| `phase` | 現在のフェーズや大きい工程状態 |
| `workflow` | 作業手順・優先順位など運用の流れ |
| `workstream` | 継続中の作業列 |
| `decision` | 後続作業へ効く決定。正典化済みならdocs/ADRへの橋渡しに留める |
| `issue` | GitHub Issueの状態ではなく、Issueを追うための橋渡し |
| `implementation` | 実装中/実装済みの構造や注意点 |
| `verification` | 検証方法・結果・盲点 |
| `risk` | リスク台帳の行ではなく、今注意すべきリスクの橋渡し |
| `audit` | 監査結果や監査フォロー |
| `handoff` | 上記に入らない引き継ぎ事実 |
| `archive` | 過去ログの保存。原則として追記せず、新しい情報は別ノードへ作る |
| `canon` | docs/ADRなど正典への索引。本文を複写しない |
| `release` | 配布・公開準備の状態 |

## status

| status | 意味 |
|---|---|
| `active` | 今の作業で読むべきもの |
| `pending` | 依存解消後にやるもの |
| `blocked` | 外部判断・欠損・競合で止まっているもの。未解決の`depends_on`または`external_blocker`を必ず持つ |
| `completed` | 完了済みだが参照価値があるもの |
| `archived` | 過去記録。現行判断の正本にしない |
| `superseded` | 別ノードへ置き換えられたもの |

## canonicality と truth

`canonicality` は情報の性質、`truth` は詳細をどこへ見に行くかを示す。

- `canonicality=canon`：ゲーム要件・正典に関わる。原則としてdocs/ADRを正本とし、ノードは複写しない
- `canonicality=operational`：開発運用の正本または橋渡し
- `canonicality=evidence`：検証結果・監査証拠
- `canonicality=ephemeral`：短期メモ。長期保存が必要になったら昇格して別ノードへ分ける

`truth` の値：

- `node`：ノード本文が正本
- `docs`：docs/ADRなどリポジトリ内正典が正本
- `github`：Issue/PR/コメントが正本
- `external`：外部資料が正本

## エッジ rel

| rel | 意味 |
|---|---|
| `part_of` | 大きい作業・テーマの一部 |
| `depends_on` | 先に target が必要 |
| `implements` | target の設計/要件を実装する |
| `verifies` | target を検証する |
| `supersedes` | target を置き換える |
| `archived_from` | target の過去状態を保存する |
| `tracks` | GitHub Issue/監査問題などを追跡する |
| `references` | 判断材料として参照する |
| `blocks` | target を止めている |
| `next` | 推奨される次ノード。active/pending/blocked nodeからcompleted/archived/superseded nodeへは張らない（過去chainはcompleted node同士に限定する） |

## 運用ルール

1. ノードは小さく保つ。1ノード1話題。長い履歴はarchiveノードか外部ファイルへ逃がす。
2. GitHub Issueやdocsの内容を大量に複写しない。`truth` を見て正本へ辿る。
3. 状態が変わったら `status`・`updated`・必要なら `priority` を更新する。
4. 完了しても後続判断に効くものは `completed` で残す。単なる過去ログは `archive` にする。
5. `STATE.md` に書きたくなったら、まずノードを作る/更新する。直接編集は生成時に消える。
6. PRでは `python3 scripts/handoff_graph.py check` と `python3 scripts/handoff_graph.py selftest` が通ること。
7. node本文を更新したら、固定3項目が現在の状態と矛盾しないかを先に直す。詳細節だけ更新して3項目を古いままにしない。
8. blockedノードは、未解決の`depends_on`が残っている間だけ依存名で止める。依存先がcompleted/archived/supersededへ解消されたら、pending/activeへ戻すか、外部要因で止まっているなら`external_blocker`を明記する。`validate`は依存解消済みなのにblockedのまま残り、外部blockerもないノードをerrorにする。
