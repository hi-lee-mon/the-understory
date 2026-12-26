# 監査：複数章完了局面の予告交付ゲート (Issue #606) — 2026-12-21

## 対象

chapter02結末後の暗転/epilogueが、古い予告頁の自動表示で隠れるbug（chapter02 E2E実機検証で発見）。

## 根本原因（3層）

1. **交付タイミング**：結末を綴んだ直後の章は暗転終了まで`worldEffectsApplied`が立たず`applied`へ入らない。
   交付窓の計算が`applied`限定だと新しい章の暗転が窓へ一切効かず、古い章の（とっくに過ぎた）窓で
   暗転開始1秒後に即交付された。実機証拠：交付記録がchapter02でなくchapter01へ付いた。
2. **重複交付**：交付済み判定が章ごとの`previewWritten`だったため、複数章の完了で同じtargetが各章へ重複記録された。
3. **開く頁**：書物内の予告頁の順序は章entryの格納順であって交付順ではない。「最新＝最終頁」の仮定で
   古いchapter02予告が開かれた（chapter02 entryがchapter01より先に格納される局面）。

## 修正

1. 窓計算と直近章の選定を`activeChapters`全体（`blackoutEndsAt`を持つ章）へ拡大——暗転中の章も窓へ効く。
2. 交付はtargetにつきプレイヤー全体で1度（全章のpreviewWrittenを横断判定）。記録は直近の完了章へ。
3. 交付した本文そのものを頁から探して開く`forecastInitialPage`へ分離。

## 検証証跡

- VS-26 pass=84 fail=0——複数章局面fixture3件＋頁選定3件を含む
- fixtureは実機どおり`worldEffectsApplied=false`で再現（trueだと実機のbug経路を検証できない——実機検証の教訓）
- 陰性対照：窓計算を`applied`限定へ戻すとfail=2。fail型が「交付されない」系になった理由は
  `verifyEffectLifecycle`がchapter01の`blackoutEndsAt`をリセットするfixture固有事情（applied限定では`latest=null`となる）。
  実機ではchapter01にblackoutEndsAtが残り実バグ経路（即交付）になる——弁別力は維持されている
- 実機検証3ラウンド（testing agent・world_issue606_verify・offline NBT resetで結末だけ再現）：
  - R1: 初版修正で暗転保護が効いていないことを検出（applied限定の欠陥）
  - R2: 暗転保護・帰属・重複は修正、ただし開く頁が古いchapter02予告である残存bugを検出
  - R3: 全項目PASS——予告はepilogue開始13秒後（epilogue10秒+余韻2秒の待機どおり）、
    開く頁はchapter03本文、記録はchapter02へ1件のみ

## 実機タイムライン証拠（R3）

- 01:34:04 結末を綴じた → 01:34:14 幕が開いた → 01:34:27 ノミの予告台詞

## 残リスク

- 既存worldの重複記録は migration しない（新たな重複は構造的に防止済み。既存の重複表示は残るが無害）
- `limitPages`の80頁capで予告節が欠ける pre-existing edge は未対応（実用上到達困難）

## 教訓

- **実機の状態遷移をfixtureへ正確に写す**：`worldEffectsApplied`をtrueで鍛えた初版fixtureは
  実機と違う経路（applied入り）を検証していた。実機検証で初版が不十分と判明し、fixtureのforgeを
  実機どおりfalseへ直して初めて真のbug経路を回帰へ固定できた。「fixtureは実機の観測から逆算して作る」
