---
{
  "id": "HG-0113",
  "title": "音・モデル・テクスチャpipeline整合",
  "type": "verification",
  "status": "active",
  "canonicality": "operational",
  "truth": "node",
  "updated": "2026-12-19",
  "summary": "生成assetと台帳・再生成一致・ライセンス表記を自動で突き合わせる",
  "priority": 130,
  "issues": [
    409
  ],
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
      "rel": "references",
      "target": "HG-0112"
    }
  ]
}
---

# 音・モデル・テクスチャpipeline整合

## 現在有効な前提
- 生成assetのprovenance/再生成一致は公開パッケージ本体へ先行してよい。Issue #409で機械化を実装中である。

## 残リスク
- hand-authored assetは今回の再生成一致の対象外。公開jarへのLICENSE同梱はHG-0112側に残る。

## 次の行動
- Issue #409を完了し、音楽stem量産前にmanifestと再生成一致lintをmainへ入れる。

## 要点

監査問題17。音・モデル・テクスチャの生成pipelineはあるが、再生成一致と権利台帳整合を自動確認していない。

## 推奨方針

- 生成スクリプトにmanifest/hashを出す
- `LICENSES-AUDIO.md` とSoundEvent/ファイル存在をlintする
- 再生成時に差分がないことをCIで確認する
