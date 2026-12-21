# 監査: 結末選択hintと拾得文書フォントの視認性 (Issue #559)

## 調査の確定事項
- 結末選択画面のhint・警告・欠片カウントは`faded`フォントで描かれていた。faded.ttfはRounded Mplusを**意図的に歪めた**派生字形（generate_understory_fonts.pyで回転/剪断/ずらし）——可読性を犠牲にした演出フォントであり、不可逆選択の警告へ使うのは設計ミスマッチ。
- 本文用`body`はRounded Mplus 1c Regular無改変で、字形自体は細くない。滲みはsize 9.0・oversample 2.0の描画鮮明度の問題。
- 色コントラストはINK #2B2E33 on PAPER #E6E1D3で十分。FADED #6A6E70は中程度。

## 3案比較
- 案A: 警告/hint等の情報テキストを`body`へ切替＋oversample 2.0→3.0で描画鮮明化。**採用**。レイアウト不変で事故リスクなし。
- 案B: フォントsize 9.0→10.5へ拡大——可読性には最も効くが行折り返し・頁収まりが変わる。実機確認で案A不足なら後続で検討。
- 案C: faded生成の歪み量を弱める——演出意図（崩れた文字の世界観）を損なう。却下。

## 実装レビュー記録（内部往復）
- 第1回指摘: hintをUI_INKへ変えると画面内の情報階層が崩れないか → 結末選択画面ではhintこそ意思決定に直結する一次情報なのでINKが正しい。装飾はタイトル・枠・stitch演出へ残る。解決
- 第2回指摘: oversample 3.0はメモリ/描画負荷 → font textureの微小増のみでレイアウト不変。解決
- 第3回指摘: 書物本文（memo #13側）はfont自体を変えていないので不足の可能性 → oversampleで鮮明度は上がる。実機確認で不足ならsize変更を後続Issueへ分ける。解決

## 検証
- compile・fast/standard gateの結果をPR本文へ記載
- 実機clientでの視認確認（配信解像度相当）をtesting agentで実施——受入条件
- client描画のみの変更でserver runtime/save/registryへ触れないため全件回帰不要

## 残リスク
- 低: size 9.0自体の小ささは残る。実機で不足と判明した場合はsize変更を別Issueへ

## 実機反復の記録（2026-12-21追記——根本原因の特定）

testing agentとの実機反復で4回の仮説検証を行った：
1. faded→body切替＋oversample 3.0：書物本文は改善したが結末画面は不変
2. shadowなし描画：効果ほぼなし
3. size 11 variant（body_large）：「推測できる」程度へ改善するが根本解決せず
4. vanillaフォント化：ボタンと同じはずが依然滲む——fontではないことが確定

最終的にtesting agentが構造原因を特定：`Screen.render()`が内部で`renderBackground`を呼ぶため、render()で自前renderBackground→custom描画→super.renderすると**背景が二度描かれ、custom描画全体が2回目の背景blurへ巻き込まれる**。ボタンだけがblur後に描かれて鮮明だった現象と完全一致。panel/textを`renderBackground`のoverrideへ移し`super.renderBackground`の後で描く構造へ直し、**EndingScreen・UnderstoryBookScreenの両方**で実機PASSを確認した。

最終形：
- 画面UIの実用テキスト（結末選択画面）はvanillaフォント＋vanilla shadow——可読優先の原則を維持
- 書物本文はcustom bodyフォントのまま（世界内オブジェクトの演出は残す）——二重blur修正で追読可能
- body_large variantはvanilla化で不要となり削除
- 再発防止としてD272をreview_checklistへ追加

## 検証（確定）
- compile PASS
- 実機1280×720相当で結末選択画面のhint・警告・タイトル・カウント「一目で読める」PASS（testing agent確認）
- 書物UI本文の退行なし確認
- client描画のみでserver runtime/save/registryへ触れないため全件回帰不要
