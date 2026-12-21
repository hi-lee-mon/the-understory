# 拾得鍛錬台UIスロットずれ（Issue #584）の監査記録

## 3問

1. **なぜやらないといけないのか**——拾得鍛錬は没腐素材を道具へ戻す正典の鍛錬ループの入口。背景枠と実スロットが大きくずれ、初見では素材の置き場が分からず、機能が正しくても体験へ辿り着けない
2. **ゲームにどんな面白さを与えるか**——「拾ったものを自分の手で直す」手触り。UIが読めて初めて鍛錬の発見が成立する
3. **成果はどこで使われるのか**——`salvage_forge.png`/`naming_stand.png`のtextureと`check_gui_texture_layout.py`。prologue以降の鍛錬体験すべて

## 根本原因

vanillaの`GuiGraphics.blit(texture, x, y, 0, 0, w, h)`はtexture canvasを**256x256と仮定**する。本projectのcontainer textureは正確size（176x166）で authoring されていたため、UV 0〜176/256 の部分だけがsampleされて176x166の描画領域へ引き伸ばされ、装飾枠が実スロット座標から大きくずれて表示されていた。texture自体の枠座標はスロット座標（8,48）等へ正確に合わせてあった——canvas sizeだけがbug。`naming_stand.png`も同じ構造で同じ潜在ずれを持っていた。

## 潰した仮説

- スロット座標とtexture枠の設計ずれ——否。pixel計測で枠は(7,47)-(24,65)等、スロット(8,48)へ正確に対応していた
- ItemCombinerScreenの描画offset問題——否。texture canvas sizeが原因で、screen javaは正しかった

## 対応

- 両textureを256x256 canvasへpadding（左上に元の描画、残りは透明）
- `check_gui_texture_layout.py`を新設——(1)container textureが256x256 canvasであること、(2)menu javaの`.withSlot`/`.withResultSlot`座標に対応する装飾枠borderがtextureへ存在すること、をfast gateで固定。selftestとend-to-end負例（176x166で必ずFAIL）を確認済み

## 検証

- 実機（testing agent）：入力3枠とスロットが正確に重なる・インベントリラベル非重なり・鍛錬で結果が出力枠へ出る・名付けの台も整合——全て確認（スクリーンショット証跡あり）
- fast gate PASS（新lintを含む）
- 全件回帰要否判断：**不要**——変更はclient resource（texture）と静的lintのみで、game logic/save schema/content registry意味へ触れていない。server側の挙動は不変

## PR Review指摘の対応記録

- BUG_0001（生成器が176x166で出力しregeneration不一致）——実害あり。初回対応がtextureの手編集だった誤りで、正しい修正は生成器の修正だった。`generate_ui_textures.py`が256x256 canvas出力へ修正し再生成。D273として再発防止
- BUG_0002（Pillow未導入で未検査合格）——実害あり。一度目の修正（Pillow必須化）はCI fast gateがpip install前に走る構造と衝突し、それ自体がCI failを招いた。最終的にpure-python PNG decoder（zlib+unfilter、約60行）へ書き換え依存自体を除去——decoderはPILとのpixel突合で検証済み。D274として再発防止

## 残リスク

- なし（textureとlintのみ。将来のcontainer画面追加時もlintがcanvas sizeを強制する）
