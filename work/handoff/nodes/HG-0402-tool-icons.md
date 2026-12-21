---
{
  "id": "HG-0402",
  "title": "使い古した農具と拾い人の鉤の専用アイコン化",
  "type": "implementation",
  "status": "completed",
  "canonicality": "operational",
  "truth": "github",
  "updated": "2026-12-21",
  "summary": "vanilla texture借りだった2アイテムをprocedural生成の専用アイコンへ。鉤は円弧の鉤爪で釣竿と識別可能。実機で識別性を確認済み",
  "priority": 3,
  "issues": [595],
  "prs": [597],
  "refs": [
    "work/audits/tool_icons_595_2026-12-21.md",
    "scripts/generate_item_textures.py"
  ],
  "depends_on": [],
  "canonical_refs": []
}
---

# 使い古した農具と拾い人の鉤の専用アイコン化

## 現在有効な前提

- 2件のアイコンはgenerate_item_textures.pyでprocedural生成され、asset provenance/再生成一致lintで固定される
- vanilla参照allowlistからiron_block/fishing_rodは除去済み——今後vanilla textureを参照するとlintが落ちる

## 残リスク

- なし

## 次の行動

- なし——本件は完了
