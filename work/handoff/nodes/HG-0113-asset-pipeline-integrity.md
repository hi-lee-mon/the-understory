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
    "work/assets/generated_asset_manifest.json",
    "work/assets/generator_inputs/",
    "scripts/check_asset_provenance.py",
    "scripts/generate_audio_assets.py",
    "scripts/generate_entity_textures.py",
    "requirements-assets.txt",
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
    },
    {
      "rel": "references",
      "target": "HG-0206"
    }
  ]
}
---

# 音・モデル・テクスチャpipeline整合

## 現在有効な前提

- Issue #409で、既存generatorが出すaudio/texture/model/geo/compass assetのprovenance manifestと再生成一致lintはmainへ入る。正本は `work/assets/generated_asset_manifest.json`。
- hand-authoredなgeo/model入力は `work/assets/generator_inputs/` へ分離し、生成fieldを実際に再計算する。入力兼出力のまま再生成比較へ合格した形にはしない。
- CIのbyte再現条件は `ubuntu-22.04`・ffmpeg 4.4.2系・hash pin済みPython wheel。toolchain更新はasset再生成を伴う変更として扱う。

## 残リスク

- hand-authored asset全般は今回の再生成一致の対象外。
- 公開jarへのLICENSE同梱、mod metadata、署名、dev-only分離はHG-0112側に残る。
- ffmpeg/Python toolchainを更新するとencoder出力bytesが変わりうる。更新時はPCM/音質確認とbaseline更新を同じPRで行う。

## 次の行動

- Issue #399以降のstem/cue/読み上げ音源を追加するとき、同じmanifestとverify-regenerationへ登録する。
- 公開パッケージ側のLICENSE同梱はHG-0112で扱う。

## 要点

監査問題17。音・モデル・テクスチャの生成pipelineはあるが、再生成一致と権利台帳整合を自動確認していなかった。Issue #409で、生成assetの作者・入力・出力をmanifestへ集約し、standard gateで一時output rootへの再生成byte一致を確認する構造を入れた。

## 推奨方針

- 新しい生成assetはscript追加と同じPRでmanifestへ登録する
- `LICENSES-AUDIO.md` は人間向けの音素材説明として残し、機械判定はmanifest側へ寄せる
- toolchainを更新するときは生成byteが変わる前提で、全件再生成とPCM/reader検証を行う
