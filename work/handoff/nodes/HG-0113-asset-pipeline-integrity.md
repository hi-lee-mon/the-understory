---
{
  "id": "HG-0113",
  "title": "音・モデル・テクスチャpipeline整合",
  "type": "verification",
  "status": "active",
  "canonicality": "operational",
  "truth": "node",
  "updated": "2026-12-20",
  "summary": "生成assetと台帳・再生成一致・ライセンス表記を自動で突き合わせる",
  "priority": 130,
  "issues": [
    409,
    511,
    513
  ],
  "refs": [
    "LICENSES-AUDIO.md",
    "work/assets/generated_asset_manifest.json",
    "work/assets/static_asset_manifest.json",
    "work/assets/vanilla_reference_allowlist.json",
    "work/assets/generator_inputs/",
    "scripts/check_asset_provenance.py",
    "scripts/check_static_asset_integrity.py",
    "scripts/generate_understory_fonts.py",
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
    },
    {
      "rel": "references",
      "target": "HG-0373"
    },
    {
      "rel": "references",
      "target": "HG-0374"
    }
  ]
}
---

# 音・モデル・テクスチャpipeline整合

## 現在有効な前提

- Issue #409で、既存generatorが出すaudio/texture/model/geo/compass assetのprovenance manifestと再生成一致lintはmainへ入る。正本は `work/assets/generated_asset_manifest.json`。
- Issue #511で、生成対象外assetの来歴正本 `work/assets/static_asset_manifest.json` と全asset coverage lintが入る。Issue #513で派生TTF 3件はgenerated manifestへ移り、現行243件はgenerated 139件・static 104件で未分類0件である。
- hand-authoredなgeo/model入力は `work/assets/generator_inputs/` へ分離し、生成fieldを実際に再計算する。入力兼出力のまま再生成比較へ合格した形にはしない。
- CIのbyte再現条件は `ubuntu-22.04`・ffmpeg 4.4.2系・hash pin済みPython wheel。toolchain更新はasset再生成を伴う変更として扱う。

## 残リスク

- font生成はproject-frozen inputを使うdeterministic生成へ移った。upstream原本へ戻す場合は版とlicense確認が必要。
- 公開jarへのLICENSE同梱、mod metadata、署名、dev-only分離はHG-0112側に残る。
- ffmpeg/Python toolchainを更新するとencoder出力bytesが変わりうる。更新時はPCM/音質確認とbaseline更新を同じPRで行う。

## 次の行動

- Issue #399以降のstem/cue/読み上げ音源を追加するとき、生成assetならgenerated manifestとverify-regenerationへ、生成対象外ならstatic manifestへ登録する。font inputやfontToolsを変えるときはHG-0374を参照する。
- 新しいvanilla参照を追加するときはclient-extra jarで実在確認し、`work/assets/vanilla_reference_allowlist.json` へ登録する。
- 公開パッケージ側のLICENSE同梱はHG-0112で扱う。

## 要点

監査問題17。音・モデル・テクスチャの生成pipelineはあるが、再生成一致と権利台帳整合を自動確認していなかった。Issue #409で、生成assetの作者・入力・出力をmanifestへ集約し、standard gateで一時output rootへの再生成byte一致を確認する構造を入れた。Issue #511で生成対象外assetの分類、coverage、blockstates/model/font参照、vanilla参照allowlistをfast gateへ追加した。

## 推奨方針

- 新しい生成assetはscript追加と同じPRでgenerated manifestへ登録し、生成対象外assetはstatic manifestへ登録する
- `LICENSES-AUDIO.md` は人間向けの音素材説明として残し、機械判定はmanifest側へ寄せる
- toolchainを更新するときは生成byteが変わる前提で、全件再生成とPCM/reader検証を行う
