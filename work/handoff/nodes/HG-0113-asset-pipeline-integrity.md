---
{
  "id": "HG-0113",
  "title": "音・モデル・テクスチャpipeline整合",
  "type": "verification",
  "status": "pending",
  "canonicality": "operational",
  "truth": "node",
  "updated": "2026-12-15",
  "summary": "生成assetと台帳・再生成一致・ライセンス表記を自動で突き合わせる",
  "priority": 130,
  "refs": [
    "LICENSES-AUDIO.md",
    "scripts/generate_audio_assets.py",
    "scripts/generate_entity_textures.py",
    "work/audits/2026-12-13_problem_inventory.md"
  ],
  "links": [
    {
      "rel": "part_of",
      "target": "HG-0100"
    },
    {
      "rel": "depends_on",
      "target": "HG-0112"
    }
  ]
}
---

# 音・モデル・テクスチャpipeline整合

## 現在有効な前提
- 音・モデル・テクスチャ生成pipelineはあるが、再生成一致と権利台帳整合の自動検査はない。

## 残リスク
- 生成物だけ手修正すると、再生成時に意図しない差分や権利表示漏れが出る。

## 次の行動
- 生成scriptにmanifest/hashを出し、LICENSES-AUDIOとSoundEvent/ファイル存在をlintするIssueへ分割する。

## 要点

監査問題17。音・モデル・テクスチャの生成pipelineはあるが、再生成一致と権利台帳整合を自動確認していない。

## 推奨方針

- 生成スクリプトにmanifest/hashを出す
- `LICENSES-AUDIO.md` とSoundEvent/ファイル存在をlintする
- 再生成時に差分がないことをCIで確認する
