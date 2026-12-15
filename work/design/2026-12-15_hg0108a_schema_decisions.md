# HG-0108a schema v2 実装判断メモ（2026-12-15）

## 目的

Issue #282 の schema v2 を、単なる現行JSONの形合わせではなく、HG-0108b〜g がそのまま consumer を作れる宣言層へ引き上げた記録。正典の意味は変えず、正典で未定の数値だけは実装初期値として明示する。

## 確定した内部設計

- `rescuer` は playable 章で `role` / `behavior` / `source_placement` / `destination_anchor` を必須にする。planned 章では未確定値を空にでき、仮の構造名・anchor・behaviorを捏造しない。終章の救出先が結末依存のため、final_seatのbehaviorはaでは宣言しない。
- `ending` は欠片lore ID列と blackout 長を持つ。`fragment_count` は派生確認用で、実体参照は `fragment_lore_ids` を正とする。
- effect は `target_choices` を持ち、choice側 `effects` と双方向一致をlintする。片方だけの宣言漏れを、consumer実装前に止める。
- 村報は TX-VIL-NP01 の固定枠（紙名・発行所・定型導入・定番欄・定型結び）と TX-VIL-NP02 の号別見出しを分ける。固定枠を号別templateへ複写しない。
- 村報の発行先は `publish_targets`（`bulletin_board` / `guidebook`）で宣言する。templateは静的な器であり、発火は `village_report` effect側が担う。
- 予告頁は target章ごとの定義に、canonical text ID・色・一場面・挿絵asset・cueを置く。source chapterへ文言や見た目を複写しない。
- cueの `particle=minecraft:end_rod` / `duration_ticks=200` は正典確定値ではなく、現行演出を一般形へ移すための実装初期値。正典側の確定要素は「朧な光・気配強度」であり、particle種別と持続tickは HG-0108e の実装検証で調整してよい。
- 第5章予告の条件差分で参照する第4章lore IDは、現時点では前向きの仮ID。target章がplannedの間は存在不要求、playable化時点で実在を必須にするlintとする。
- `verification` は主suite1件だけでなく、関連suite・fixture・measurement trigger fileを列挙する。consumer実装Issueが「どこで壊れを検出するか」を辿れるようにする。

## 120点確認

- 序章/ダミーを正式章から除外しただけでなく、planned章がplayable扱いされる経路も schema/runtime/lint の3層で止める。
- canonical prose は runtime JSON の正本ではなく docs/52 の写しcontractと照合する。今後の文言修正はcontractとruntimeの両方を同時に変えない限りfast gateで落ちる。
- test-only配置・test scope機構が本番rootや本番Java registryへ混入する経路をlintする。
- 悪例selftestは37件あり、schema未知field・enum・参照・循環・test境界・canonical drift・effect整合・村報frame・cueを個別に確認する。
