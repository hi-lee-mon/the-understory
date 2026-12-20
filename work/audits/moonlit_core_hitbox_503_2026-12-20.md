# Issue #503 小島の大きな結晶の接触判定の監査メモ

## 目的と判断

小島の固定核はrendererで1.65倍へ拡大していたが、server側の接触hitboxは全拾得物共通の0.65四方だった。見えている大ものへ触れても反応しない違和感を消し、初めての大ものが身体感覚どおり拾えるようにした。

## 設計判断

- 接触hitboxを大きくするのは `moonlit_trial_core` だけに限定する。通常の頁・素材まで大きくすると、密集配置で誤拾得しやすい。
- rendererの拡縮とentity hitboxの倍率は `MOONLIT_TRIAL_CORE_SCALE` へ寄せる。片方だけを変えて同じズレが戻ることを防ぐ。
- 基準寸法も `BASE_WIDTH` / `BASE_HEIGHT` へ寄せ、entity type登録と検証期待が別literalでずれないようにした。
- Display entityの `width/height` はculling boxのため接触判定へ使わない。`getDimensions(Pose)` をoverrideし、configureとNBT復元後に `refreshDimensions()` する。
- save schema、content registry意味、measurement contractは変えない。

## 実装レビュー1回目

初回実装ではhitboxを1.65倍へしていたが、検証は「1.0より大きい」だけだった。倍率の片側変更やentity type基準寸法の変更を検出しにくいため、`BASE_WIDTH` / `BASE_HEIGHT` をentity type登録とVS-32へ共通利用し、通常品・核・NBT復元後の寸法を実数倍率で固定した。

## 実装レビュー2回目

Display entityの `width/height` を使う案はculling boxであり、接触hitboxを変えないことを確認した。さらに、custom fieldの `placementId` はclient spawnへ自動同期されないため、rendererがentity fieldだけを見るとclientで大きな表示へ追随できない。同期済みの表示品component内の配置IDをfallbackへ使い、client-like実体でも核と寸法を識別できることをVS-32へ追加した。save schemaへ新項目を足さない判断を維持した。クリティカル指摘なし。

## 実装レビュー3回目

rendererだけで実体を拡大し、server側hitboxをtype既定へ残す型は今後の大型拾得物でも再発しうる。D260としてchecklistへ追加し、client系とentity系の両方でreview_contextへ出るようにした。クリティカル指摘なし。

## review checklist通過

主な確認はC5/C14、D25/D30/D31/D34/D260、E5/E18、U3/U6。拾得権利や露出条件は変えていない。通常の拾得物は従来サイズ、核だけが表示倍率と同じhitboxになることを確認した。画面そのものは変更していないため `work/ui_specimen/` は更新しない。

## 検証

- `scripts/gradle-run.sh compileJava` PASS
- `python3 scripts/check_review_checklist_sync.py` PASS
- `python3 scripts/check_review_checklist_sync.py selftest` PASS
- `python3 scripts/review_context.py --selftest` PASS
- VS-32 最終 `pass=42 fail=0`（`/tmp/vs32_corehit_final2.log`）
- VS-16 `pass=36 fail=0`
- VS-28 `pass=69 fail=0`
- fast gate PASS（`/tmp/gate_fast_corehit.log`）
- standard gate PASS（`/tmp/gate_standard_corehit_final.log`）

## 全件回帰の判断

codec/schema必須項目・保存schema・measurement contract・content registry意味は変更していない。runtime差は `moonlit_trial_core` 1件のentity dimensionsだけで、通常品と核の寸法、NBT復元、拾得端到端をVS-32/16/28で覆えるため、全件通常/再起動回帰は実施しない。

## 残リスク

- hitbox倍率はrenderer倍率と同じで、item textureの透明端まで厳密に物理一致させたものではない。実clientで極端に外側まで拾える感覚が出た場合は、倍率ではなく表示側の余白を調整する。
