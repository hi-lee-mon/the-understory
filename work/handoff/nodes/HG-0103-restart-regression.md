---
{
  "id": "HG-0103",
  "title": "保存・停止・再起動回帰",
  "type": "verification",
  "status": "completed",
  "canonicality": "operational",
  "truth": "node",
  "updated": "2026-12-13",
  "summary": "正常停止・全dimension保存・同一world再起動・再起動後の永続化読み戻しを通る代表回帰を導入した",
  "priority": 30,
  "refs": [
    "scripts/run-vs-regression.sh",
    "scripts/run-vs-restart-regression.sh",
    "scripts/write_legacy_save_fixture.py",
    "mod/src/main/java/com/understory/verify/Vs37RestartPersistenceVerification.java",
    "work/audits/2026-12-13_problem_inventory.md"
  ],
  "links": [
    {
      "rel": "part_of",
      "target": "HG-0100"
    },
    {
      "rel": "depends_on",
      "target": "HG-0102"
    },
    {
      "rel": "verifies",
      "target": "HG-0102"
    },
    {
      "rel": "next",
      "target": "HG-0104"
    }
  ],
  "issues": [
    198
  ],
  "prs": [
    199
  ]
}
---

# 保存・停止・再起動回帰

## 現在有効な前提
- 正常停止・全dimension保存・同一world再起動・再起動後読み戻しの代表回帰は導入済みである。

## 残リスク
- 代表回帰は全フローの証明ではなく、対象外の保存/次元移動パターンは個別検証が必要である。

## 次の行動
- 完了済み。保存構造や次元移動へ触れる変更では再起動回帰を使う。

## 要点

監査問題07。Issue #198 / PR #199で完了した。`VerificationChecker.finish` に検証サーバー自然停止を集約し、再起動専用script `scripts/run-vs-restart-regression.sh` が使い捨てworldをkillせず自然終了・全dimension保存・同一run dir再起動まで確認する。高速回帰 `scripts/run-vs-regression.sh` は従来どおり集計後切断へ固定した。

`VS-37` はwrite/verify phaseで、共有SavedData、typed attachmentを含むplayerdata、配置台帳/`SalvageObjectEntity` の冪等化、legacy章進行fixtureのschema補完を再起動後に読み戻す。`VS-35` は再起動時のworldgen台帳復元とhidden chunk実体の遅延読込を分けて検証する。

## 実績

- 再起動回帰：`vs28` first/restart `pass=63 fail=0`、`vs35` first `pass=64 fail=0` / restart `pass=62 fail=0`、`vs37` write `pass=4 fail=0` / verify `pass=17 fail=0`。各runとも exit 0・`All dimensions are saved` あり。
- 通常回帰：`vs28 pass=63`、`vs35 pass=64`、`vs36 pass=60`、すべて `fail=0`。
- `scripts/gradle-run.sh build`、`python3 scripts/check_save_schema.py check`、`python3 scripts/handoff_graph.py check` PASS。
- legacy fixture未注入probeは原因が分かるFAILになる。`-Dunderstory.verificationHalt=false` で対話確認用の停止無効化も確認済み。
- Devin Reviewで見つかった、VS-37単体起動による開発world汚染、既存`JAVA_TOOL_OPTIONS`によるphase誤上書き、旧形式`[VS-XX]`集計の読み落としも修正済み。`vs14` restart回帰で旧形式集計を実際に確認した。

## 残る非スコープ

- 全VSを再起動回帰へ入れること。重いため代表シナリオから開始し、必要に応じて追加する。
- 実クライアント2人接続を伴う再起動検証。
- hidden chunk実体ライフサイクルそのものの再設計。これはHG-0104で共通基盤として扱う。
- 固定バイナリ旧world全体の配布・管理。今回は対象を絞ったlegacy SavedData fixtureに留める。

## 次の推奨

HG-0104へ進む。HG-0103で再起動後の読み戻しを確認できるようになったため、住人・拾得物・看板の点封じを共通の実体再構成サービスへ寄せる設計がしやすくなった。
