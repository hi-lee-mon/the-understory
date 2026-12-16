---
{
  "id": "HG-0109",
  "title": "正典追跡・アクセシビリティ・UI品質",
  "type": "workstream",
  "status": "completed",
  "canonicality": "operational",
  "truth": "node",
  "updated": "2026-12-16",
  "summary": "正典IDトレーサビリティ、docs/63コンフィグ、UI/UX事前レビューとshader検証を量産前に整える",
  "priority": 90,
  "refs": [
    "docs/63_accessibility_config.md",
    "docs/18_ui_ux_detail.md",
    "docs/20_art_ui_design_system.md",
    "docs/45_nonverbal_guidance/README.md",
    "work/audits/2026-12-13_problem_inventory.md"
  ],
  "links": [
    {
      "rel": "part_of",
      "target": "HG-0100"
    },
    {
      "rel": "depends_on",
      "target": "HG-0108"
    },
    {
      "rel": "next",
      "target": "HG-0110"
    }
  ]
}
---

# 正典追跡・アクセシビリティ・UI品質

## 現在有効な前提
- HG-0109a〜dが完了し、正典IDトレーサビリティ・docs/63 config・UI token/見本台・shader/perf観測の土台がmainへ入っている。
- 正典追跡lintは本文ずれ#315・FLV01未実装#316・語り/台詞系の不在懸念#317を検出し、既知ずれとして台帳化した。

## 残リスク
- EndingScreen警告文言のui_vermilion使用は正典逸脱の可能性があるが、見た目変更は非目標で現行維持である。
- shader計測はGPUなしVMの相対比較で、実機GPUでの性能証明はHG-0111側に残る。
- UI見本台は4画面の基準画像のみで、今後追加される画面は同じ手順で増やす必要がある。

## 次の行動
- 完了済み。参照のみ。次は#317の語り/台詞精査を優先し、その結果に応じて核心台詞実装と#315/#316を処理する。

## 要点

監査問題08/09/10/15を束ねる。正典IDから実装・検証へ辿れる仕組み、アクセシビリティ設定、UI/UXの事前レビューが不足している。

## 推奨方針

- TX/N-ITEM/N-DEV/CM等のIDを実装リソースへ埋め込むか、対応表lintを作る
- docs/63のclient/serverコンフィグを実装する
- UI実装前に色・字・画面遷移・実機確認点をチケットへ書く
- shader/Distant Horizons検証を行列化する

## 完了ログ

### 正典IDトレーサビリティ、コンフィグ、UI事前レビュー、shader行列を別Issueへ分けて順序を決める。（2026-12-15）

設計Issue #307を起票——4分割（a=トレーサビリティlint・b=a11y/config基盤・c=UIデザイントークン/見本台・d=shader行列/性能観測）と推奨順 b→a→c→d を提示済み。

### 設計レビューを行い、受理後に実装Issueを起票する。（2026-12-15）

checklist自己レビューで受理（字幕表示時フィルタ・即時反映・見本台容量・spark dev-onlyをチケット明記事項として確認）。実装Issue #308（a=トレーサビリティ）・#309（b=config基盤）・#310（c=UIトークン）・#311（d=shader/性能）を起票済み。

### 次はチケットレビュー（3回打ち切り）を経て #309 / HG-0109b から実装する。（2026-12-15）

HG-0109b完了——docs/63全15項目のconfig基盤とaccessor API、章1実在consumer 7件の接続、VS-48（既定中立＋scaled fixture、pass=20 fail=0両mode）、PR #313マージ済み。#5a/#3等の前向きentryはconsumerなしで章2前提として引き継ぎ（Issue #140の前提）。

### 次は #308 / HG-0109a（正典トレーサビリティlint）を実装する。（2026-12-16）

PR #318マージ済み——canon_id規格（lore_pages codec・placementsファイル名規則）、lint 7種検出をfast gateへ組込み、対応表 work/canon/traceability_table.md（52行全台帳化）。lintが実害を検出：TX-00-FLV01フレーバー群未実装（Issue #316）・語り/台詞系本文の一部不在懸念（Issue #317）・本文ずれ2件（Issue #315）——既知ずれとして台帳化。全件回帰実施（full gate: 通常33件・再起動2件・measurement 8件 fail 0）。

### 次は #310 / HG-0109c（UIデザイントークン/見本台）を実装する。（2026-12-16）

PR #320マージ済み——UnderstoryUiTokens中央集約（正典8色・幕/overlay色・モーション定数・tooltip書式）、4画面+EndingClientHooks/OriginTooltipHandler移行、check_ui_tokens lintをfast gateへ組込み、review checklist U節（U1〜U8）とUI/UXレビュアーロール明記、画面見本台 work/ui_specimen/（撮影手順+基準画像4枚・fixture devコマンド specimen_book/specimen_ending）。build・fast gate・VS-26/28回帰PASS。既知：EndingScreen警告文言のui_vermilion使用は正典逸脱の可能性——見た目変更は非目標のため現行維持（別Issue候補）。

### 次は #311 / HG-0109d（shader行列/性能観測）を実装する——HG-0109シリーズ最終Issue。（2026-12-16）

PR #322マージ済み——ClientPerfSampler（F8・dev環境限定・画面表示中も効くキーポーリング方式）、se.server_fired（server側音発火・event catalog 48→49）とalign_sound_events.py照合手順、analyze_perf_log.py、shader行列台帳 work/shader_matrix/（8シナリオ・S2-05残件入り）、sparkはdev-only drop-inで常設しない結論。Complementary 4シナリオ定量計測を実施——book/endingのframe timeがexploreより悪い観測発見（GPUなしVMのため相対比較用）。全件回帰実施（full gate PASS fail 0）。**HG-0109シリーズ全4 Issue完了**。

### 次は #317系の精査結果に応じた語り実装とlint拡張。（2026-12-16）

#343実装——救出後会話3段逐次発火（TX-01-SER01+TX-01-NOMI01）・獣の様子見（TX-01-SER02）・場所語り（TX-01-NOMI03/04）・図鑑第一篇（TX-00-REC01）・②本文修正・救出後の翁の対話をTX-VIL-SER03の転位セリフへ（監査時の「無言」設計を正典発見で覆した——口癖の転位が正典の型）。lint v2：語り/ノミ/セリフ/図鑑行を正典から抽出しverify除外の本番ソースで突合、variants表も対象、⑦⑪のみ既知の隙間（#344/#345）で他全行実装確認。preview帰属の正典解釈は#347、村住人セリフ機構は#346へ分離。checklist E32追加。ローカル回帰 vs20/22/23/25/19/26/28 PASS。
