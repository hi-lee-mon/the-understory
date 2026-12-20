---
{
  "id": "HG-0332",
  "title": "生成asset provenanceと再生成一致",
  "type": "verification",
  "status": "completed",
  "canonicality": "operational",
  "truth": "github",
  "updated": "2026-12-19",
  "summary": "生成assetの作者・入力・出力をmanifestへ集約し、Ogg正規化とCI toolchain pinで再生成byte一致を機械確認する",
  "priority": 5,
  "issues": [409],
  "prs": [410],
  "refs": [
    "work/assets/generated_asset_manifest.json",
    "work/assets/generator_inputs/",
    "scripts/check_asset_provenance.py",
    "scripts/asset_ogg.py",
    "scripts/generate_understory_fonts.py",
    "scripts/generate_audio_assets.py",
    "scripts/generate_entity_textures.py",
    "scripts/generate_affinity_compass_assets.py",
    "requirements-assets.txt",
    ".github/workflows/build-security.yml",
    "scripts/run-verification-gate.sh",
    "work/scrum/review_checklist.md"
  ],
  "links": [
    {
      "rel": "part_of",
      "target": "HG-0113"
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

# 生成asset provenanceと再生成一致

## 現在有効な前提

- 生成assetの正本は `work/assets/generated_asset_manifest.json`。Issue #513からRounded M+派生fontだけkind別contractのOFL派生生成物として登録する。
- fast gateはmanifest schema・asset存在・重複出力・未登録input/output・audio Ogg serial/CRCをlintし、selftestで悪例が落ちることを確認する。
- standard gateは一時output rootへ再生成し、production assetとbyte一致を比較する。作業treeは汚さない。
- audioはOgg bitstream serialの固定とOgg仕様CRCの再計算だけを行う。音声packet本体は正規化しない。
- geo JSONと `edge_compass.json` のhand-authored入力、fontのproject-frozen sourceは `work/assets/generator_inputs/` へ分離する。生成fieldを除いた入力から再計算し、入力兼出力の自己再確認を防ぐ。
- CIは `ubuntu-22.04`、ffmpeg `7:4.4.2-0ubuntu0.22.04.1`、hash pin済みPython wheelを使う。byte再現性を持つ生成assetのtoolchainを浮かせない。

## 残リスク

- hand-authored asset全般の再生成化は対象外。公開jarへのLICENSE同梱・mod metadata・署名はHG-0112側に残る。
- ffmpegやPython wheelの版を上げるとencoder出力bytesが変わりうる。更新するときは意図的に全audioを再生成し、PCM/音質確認とbaseline更新を同じPRで行う。
- manifestは入力の存在と未登録inputをlintできるが、generatorが将来manifest外の場所へ新しい暗黙入力を増やすことまでは完全には防げない。generator変更時はD238/D239をレビューで確認する。

## 次の行動

- 完了済み。Issue #399以降でstem/cue/読み上げ音源を追加するときは、同じmanifestへgenerator・input・outputを登録し、standard gateの再生成一致へ乗せる。
- 公開パッケージのLICENSE同梱へ進むときはHG-0112を参照する。

## 要点

Issue #409では、音楽stem量産前に生成assetの再現性と権利台帳を機械化した。Issue #513時点のmanifestは7 entry・139出力・7入力を持ち、audio 51件、entity geo/texture 8件、item 5件、UI 2件、block 4件、compass 66件、font 3件を対象にする。

Ogg正規化では、ffmpegが毎回変えるbitstream serialだけを固定し、Ogg page CRCをMSB-first CRC32で計算し直す。zlib CRCとは算法が違うため、既存fileのCRC一致で実装を確認した。selftestはserial不一致・不正CRC・serial/CRC以外のbyte変化を悪例で検出する。

geo JSONと `edge_compass.json` は当初、生成済みoutputを入力として読んでいた。このままではUV割付やoverride生成が退化しても、productionに残る正しい出力を写すだけで合格しうる。そこでhand-authored部分を `work/assets/generator_inputs/` へ分離し、geo cubeのUV key位置もcanonical化した。manifestのinputs登録と未登録input lintで、入力の隠れ追加を抑える。

CIは当初ubuntu-latestへ依存を用意していなかった。ffmpeg package versionとPython wheel hashを固定し、runnerをubuntu-22.04へpinした。これによりlocalとCIで同じencoder/toolchainを使う。

レビューで見つかった型はD237（binary container checksum取り違え）、D238（生成入力兼出力の自己再確認）、D239（byte再現性のtoolchain浮動）としてchecklistへ登録した。

## 完了証跡

- `python3 scripts/check_asset_provenance.py check` PASS
- `python3 scripts/check_asset_provenance.py selftest` PASS
- `python3 scripts/check_asset_provenance.py verify-regeneration` PASS（最終commit、作業tree変更なし）
- audio PCM比較: 51/51件が正規化前記録と一致、missing 0・mismatch 0・decode error 0
- ffprobe: 51/51件がogg/vorbisとしてdecode可能、bad 0
- hash pin確認: clean venvへ `requirements-assets.txt` を `--require-hashes` でinstall可能
- fast gate PASS（最終commit）
- standard gate PASS（実装状態。asset再生成一致・Gradle build・production startup smoke・startup smoke・VS-37再起動・OSV auditまで確認）
