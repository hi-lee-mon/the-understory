# x-high TODO — Issue #576 boss勝利後の手紙屋開店の発見性設計

> このファイル1つを起点に、ローカルのx-highセッションがIssue #576の設計を再開できるようにする。対象は**手紙屋開店の非言語導線設計の確定まで**である。mainセッション側で結論を先取りしない。
>
> XHIGH_DESIGN_STATUS: INCOMPLETE
> XHIGH_DESIGN_COMPLETED_AT:
> XHIGH_DESIGN_EVIDENCE:

対象Issue: #576（実client自然進行検証2026-12-21で確定）
作成: 2026-12-21

## 0.0 他エージェント向け停止ゲート

**手紙屋の外観識別・開店effectの外向け演出・縁の羅針盤の案内対象へ関わる変更をするエージェントは、まずこのファイルの `XHIGH_DESIGN_STATUS` を確認すること。`COMPLETE` 以外なら該当の設計変更へ進まず停止する。**

例外：誤字修正やlint修正など意味を変えない変更は別Issueへ分けてよい。例外かどうか不明なら停止してx-highへ返す。

`COMPLETE` と書くだけでは完了にしない。完了時はx-highセッションが次をすべて満たし、`XHIGH_DESIGN_COMPLETED_AT` と `XHIGH_DESIGN_EVIDENCE` を埋める。

- Issue #576へ設計確定コメントがある
- 各論点について実装する/しないの判断と根拠（正典参照付き）が記録されている
- 実装する論点は個別の実装Issueが起票されている

## 背景（検証で確定した観測）

2026-12-21のtesting agent自然進行検証で確定：

1. 手紙屋の外観は他の木屋と区別できず、検証者は実際に新聞屋側へ行き過ぎた
2. 縁の羅針盤は手紙屋を指さない（target typeに手紙屋がない——edge/foreign/death leftover/affinity deliveryのみ）
3. 開店effectの灯りは入口内側のlanternと店内end rod中心で、村の外から「ここが新しく開いた店」と読めない
4. 既存worldのchapter02進行は不整合（world_effects_applied=1だがending空・lighthouse_keeper_move未完了）で、正当なboss撃破後状態の検証が不可能だった——検証手段の整備も課題

## 論点

### 論点1: 手紙屋の外観識別（緊急度: 中）

- 看板・旗・強い外灯・手紙らしい装飾など、村の外から読める識別子をどこまで入れるか
- 正典の非言語導線（docs/45）との整合——「教えすぎない」方針と「開店の喜び」のバランス
- 参照: `docs/45_nonverbal_guidance.md`、村の構造配置JSON

### 論点2: 縁の羅針盤の案内対象拡張（緊急度: 中）

- 羅針盤のtarget typeへ手紙屋（またはchapter開店先）を追加するか
- システム設計への影響——羅針盤の責務範囲の正典確認
- 参照: `docs/45_nonverbal_guidance.md`、compass実装

### 論点3: 開店セレモニーの外向け演出（緊急度: 低〜中）

- 開店effectを村の外から読める変化へ強化するか（灯り・装飾の外観配置）
- boss勝利の余韻としての達成感設計

### 論点5: 次章導線の具体性（緊急度: 中——2026-12-21結末シーケンス実機検証で追加）

- 結末後の次章導線はvoice fragment「あっちの方角、紙と潮の匂いがするよ」のみで、港の名前・方角・目印が画面文言から読めない。詩的だが具体的でない
- 方角cue（showDirectionCue）は実装済みだが、文言側の具体性は正典の「教えすぎない」バランスの問題——名前を出すか、匂いだけにするか
- 参照: `docs/45_nonverbal_guidance.md`、ChapterEndingService.showDirectionCue

### 論点4: 検証用debug手段の整備（緊急度: 中——実装の前提）

- boss完了・手紙屋開店へ正しく進める正式なdebug command/検証fixtureがないと受入確認ができない
- 現状NBT再構成ではlighthouse_keeper_moveが完了しない問題がある
- これは設計というより検証基盤——x-highで方針だけ決めて実装Issueへ分けてよい

## 設計上の注意

- chapter02の正典（配達・手紙屋の物語上の意味）を必ず読むこと
- 村の見た目設計はdocsの色・形トークンに従うこと
- 1論点ずつ完了させても、まとめて1つの導線設計パッケージとして扱ってもよい
