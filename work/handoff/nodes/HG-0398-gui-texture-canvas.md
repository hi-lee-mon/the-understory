---
{
  "id": "HG-0398",
  "title": "container GUI textureの256x256 canvas修正（鍛錬台UIずれ）",
  "type": "implementation",
  "status": "completed",
  "canonicality": "operational",
  "truth": "github",
  "updated": "2026-12-21",
  "summary": "vanilla blitの256x256 canvas仮定に合わせcontainer textureをpaddingし、拾得鍛錬台・名付けの台の装飾枠とスロットのずれを解消。gui texture layoutlintで再発を防ぐ",
  "priority": 3,
  "issues": [584],
  "prs": [586],
  "refs": [
    "mod/src/main/resources/assets/understory/textures/gui/container/salvage_forge.png",
    "mod/src/main/resources/assets/understory/textures/gui/container/naming_stand.png",
    "scripts/check_gui_texture_layout.py",
    "work/audits/forge_ui_layout_584_2026-12-21.md"
  ],
  "links": []
}
---

# container GUI textureの256x256 canvas修正（鍛錬台UIずれ）

## 現在有効な前提

- vanillaの`GuiGraphics.blit`はtexture canvasを256x256と仮定する。正確size（176x166）のtextureはUVずれで引き伸ばされ、装飾枠とスロット座標が大きくずれる
- texture内の枠座標自体はスロット座標へ正確に合っていた——canvas sizeだけがbugだった
- `check_gui_texture_layout.py`がcanvas sizeとスロット↔枠整合をfast gateで固定する

## 残リスク

- なし。将来のcontainer画面追加時もlintがcanvas sizeを強制する

## 次の行動

- 完了後は新規container画面追加時にlintへ対象を足すだけでよい
