---
{
  "id": "HG-0338",
  "title": "第2章初期霧gate clear修正",
  "type": "implementation",
  "status": "completed",
  "canonicality": "operational",
  "truth": "github",
  "updated": "2026-12-19",
  "summary": "Chapter 2初期霧のgate clearがcell中心へ0件だった問題を、gate実幅データ・active cell検証・中心ヒットlintで修正した",
  "priority": 2,
  "issues": [428],
  "prs": [429],
  "refs": [
    "mod/src/main/resources/data/understory/understory_content/chapter_fog_rules.json",
    "mod/src/main/java/com/understory/letter/UnreadHarborFogMath.java",
    "mod/src/main/java/com/understory/letter/UnreadHarborFogService.java",
    "mod/src/main/java/com/understory/verify/Vs55LetterFogVerification.java",
    "mod/src/test/java/com/understory/letter/UnreadHarborFogMathTest.java",
    "scripts/check_content_definitions.py",
    "work/audits/fog_initial_clear_428_2026-12-19.md"
  ],
  "links": [
    {
      "rel": "references",
      "target": "HG-0320"
    },
    {
      "rel": "part_of",
      "target": "HG-0209"
    }
  ]
}
---

# 第2章初期霧gate clear修正

## 現在有効な前提

- 初期clearはcell overlapではなく、16B cell中心が`initial_clear_regions`へ入るかで決まる。
- `gate_north_threshold`はgate anchorの実幅 `z=-105..-91` に合わせた `z=-105,length=15`。cell `(25,-7)` の中心 `(408,-104)` がactiveな初期clear cellである。
- 初期clear矩形がcell中心を1件も含まない場合は、Python content lintとJava runtime validationの両方でfailする。
- VS-55はactive外cell `(25,-6)` を見ない。locked同期では `(25,-7)` のdensity正・clearedを見て、Chapter 1綴じ後は同cellの保存bitを見る。
- 旧saveで初期bitがなくても`visualCleared`はdynamic initial clearを見るため、今回のデータ修正にsave migrationは不要である。

## 残リスク

- 実clientでの霧密度・pop-in・見え方調整はR-58/C2-09系の監視へ残る。今回は初期clearの論理座標と検証空振りを直しただけで、視覚調整は変えていない。
- Python/Java validationは既存構造どおり二重である。cell意味自体はpure unit testで固定し、Python側はselftestで悪例を確認する。

## 次の行動

- 完了済み。Chapter 2の次の設計・実装へ進むとき、霧矩形を変える場合はcenter基準を保つか正典解釈として明示し、active cell中心へ効くことをlintで確認する。
- 新しいcell/矩形検証ではactive外やdensity 0のcellを合格証拠にしない。E45を使う。

## 要点

旧データは`z=-101,length=11`で、16B cell中心が矩形へ1件も入らず、初期clearは実効0件だった。VS-55もactive region外cellのdensity 0を`cleared`と読んでいたため、この欠陥を通さなかった。

修正はoverlap基準への意味変更ではなく、gate anchor実幅へ矩形を合わせる最小データ修正である。`cellRangeForRect`は広めの走査範囲を返し、実際にclearへ入れるかは`initialClearCell`がcell中心で再判定する。コメントと戻り値から未使用の中心座標を外し、この分担を明示した。

## 完了証跡

- JUnit 37件PASS
- content definitions check/selftest PASS（selftest 51件）
- review checklist sync PASS
- VS-55 `pass=42 fail=0`
- VS-55 restart first `pass=42 fail=0` / restart `pass=7 fail=0`
- 全件通常回帰50件ALL PASS
- 全件再起動回帰11件ALL PASS
- fast gate PASS
- standard gate PASS（asset再生成一致・build・公開package artifact・公開build gate・本番smoke・built jar smoke・controlled-flat/C1 startup smoke・VS-37再起動・OSV audit）
