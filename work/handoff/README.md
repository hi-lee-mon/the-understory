# Handoff Graph

The Understory の引き継ぎ情報を、単一の長大な `STATE.md` ではなく、小さいノードのグラフで管理する仕組み。

## 使い方

### セッション開始時

1. `STATE.md` を読む。これは生成ビューで、現在のフェーズ・優先順位・直近完了だけを持つ。
2. 担当Issueや作業に関係するノードを `work/handoff/INDEX.md` で探す。
3. 必要なノードだけを開く。関係する `links` を必要に応じて辿る。

### 情報を更新するとき

1. `work/handoff/nodes/` の既存ノードを更新するか、新しいノードを作る。
2. `python3 scripts/handoff_graph.py generate` を実行する。
3. `STATE.md` と `work/handoff/INDEX.md` が再生成されたことを確認する。
4. `python3 scripts/handoff_graph.py check` を実行する。

`STATE.md` と `work/handoff/INDEX.md` は生成物なので直接編集しない。

## ノードの作り方

`work/handoff/SCHEMA.md` のテンプレートを使う。最小限、次を決める。

- 何の話題か（1ノード1話題）
- 今読むべきか、将来読むべきか（`status`）
- 詳細の正本はどこか（`truth`）
- どの作業の一部か、何に依存するか（`links`）

## 移行方針

2026-12-13時点の大きい `STATE.md` は `HG-9001` へアーカイブし、現行の作業状態は小さいノードへ分離した。過去の履歴をすべて最初から分割はしない。必要になったとき、該当部分をarchiveから抜き出して新しいノードへ分ける。これにより移行直後の情報欠落を避けつつ、日常の読み込み量だけを先に下げる。
