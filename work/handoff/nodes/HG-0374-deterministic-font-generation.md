---
{
  "id": "HG-0374",
  "title": "font deterministic generation",
  "type": "implementation",
  "status": "active",
  "canonicality": "operational",
  "truth": "github",
  "updated": "2026-12-20",
  "summary": "Rounded M+派生fontの入力分離・sha256固定・deterministic save・generated manifest登録を行う",
  "priority": 2,
  "issues": [513],
  "prs": [],
  "refs": [
    "scripts/generate_understory_fonts.py",
    "work/assets/generator_inputs/fonts/understory_body_source.ttf",
    "work/assets/generator_inputs/fonts/understory_body_source.ttf.sha256",
    "work/assets/generated_asset_manifest.json",
    "work/assets/static_asset_manifest.json",
    "scripts/check_asset_provenance.py",
    "scripts/check_static_asset_integrity.py",
    "requirements-assets.txt",
    "work/audits/deterministic_font_generation_513_2026-12-20.md"
  ],
  "links": [
    {
      "rel": "references",
      "target": "HG-0113"
    },
    {
      "rel": "references",
      "target": "HG-0332"
    },
    {
      "rel": "references",
      "target": "HG-0373"
    }
  ]
}
---

# font deterministic generation

## 現在有効な前提

- font生成scriptは `scripts/generate_understory_fonts.py`。production `body.ttf` は入力に使わず、`work/assets/generator_inputs/fonts/understory_body_source.ttf` をproject-frozen sourceとして読む。
- 入力TTFは `understory_body_source.ttf.sha256` で固定し、generatorは生成前にsha256不一致をfailにする。
- fontToolsは `recalcTimestamp=False` で開く。`head.modified` へ保存時刻を混ぜず、同一入力から同じbytesを出す。
- 派生TTF 3件はgenerated manifestの `rounded-mplus-derived-fonts` entry、OFL本文だけはstatic manifestの `rounded-mplus-license` entryが正本である。

## 残リスク

- project-frozen inputはupstream原本そのものではなく、Rounded M+派生の固定入力である。upstream原本へ戻す場合は版とlicense確認が必要。
- fontToolsやPython runnerを更新するとfont bytesが変わりうる。更新時は全font再生成と画面確認を同じPRで行う。

## 次の行動

- 実装レビュー・標準gate・PR/CI/merge/closeoutを完了し、完了後は参照のみにする。

## 要点

Issue #511で残ったfont生成のD238/D239適用を解消する。入力とoutputを分け、binary inputをsha256で固定し、fontToolsの保存時刻更新を止め、generated manifestの再生成一致へ乗せる。OFL本文は生成物ではないためstatic側の `license-text` として分ける。TTF出力bytesは現行productionと一致し、字形やUI表示を変えない。

## 完了条件

- 同一入力から2回生成した `body/faded/cipher` がbyte一致する
- generated manifestへfont entryを登録し、verify-regenerationへ乗せる
- static manifestのOFL本文をlicense-textへ分け、coverageとoverlap 0件を保つ
- fontToolsをhash pinする
- 監査・risk受入・fast/standard gate・PR/CI/merge/Issue #513 closeが完了する

## 完了証跡

- 実施中。完了時に記録する。
