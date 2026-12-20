---
{
  "id": "HG-0340",
  "title": "村宛配達x-high設計TODO",
  "type": "workstream",
  "status": "active",
  "canonicality": "operational",
  "truth": "node",
  "updated": "2026-12-19",
  "summary": "TX-VIL-LET04の村宛48h配達をx-highが設計できるよう自己完結TODOを整備した",
  "priority": 141,
  "issues": [
    362,
    432
  ],
  "prs": [
    433
  ],
  "refs": [
    "work/todo/xhigh_village_delivery_362.md",
    "work/todo/xhigh_design_delegation.md",
    "docs/23_discard_grammar.md",
    "docs/38_numeric_tables/04_mobs_economy.md",
    "docs/51_chapter_boards/village.md",
    "docs/52_lore_fragments.md"
  ],
  "links": [
    {
      "rel": "part_of",
      "target": "HG-0205"
    },
    {
      "rel": "references",
      "target": "HG-0310"
    },
    {
      "rel": "references",
      "target": "HG-0309"
    },
    {
      "rel": "references",
      "target": "HG-0323"
    }
  ]
}
---

# 村宛配達x-high設計TODO

## 現在有効な前提

- Issue #362はmultiplayer共有層・save schema・正典解釈・音/Toast/SER10を跨ぐ新規システムなのでx-high設計対象である。
- `work/todo/xhigh_village_delivery_362.md` がx-highへの自己完結TODOである。
- TODOは設計完成と最初の実装Issue起票までを対象にし、村宛配達の実装を禁止している。

## 残リスク

- TODOはまだ `XHIGH_DESIGN_STATUS: INCOMPLETE` であり、Issue #362の実装へ進めない。
- `world.mailboat.creak` は正典にあるが現行音台帳へ未登録である。設計では生成・字幕・ライセンス・provenanceまで扱う必要がある。
- 共同箱はcontainerではなく、素手帰還とアイテム投入を兼ねる。開封UIの設計を誤ると帰還fallbackや共同の捨て場投入を壊す。

## 次の行動

- x-highへTODOのpathを渡し、設計完了まで待つ。
- main/通常エージェントは設計と衝突しない技術backlogを進める。

## 要点

TODOには現行正典と実装の読む順番、確定前提、36件の未決論点、禁止事項、検証コマンド、成果物、完了ゲートを入れた。特に48時間の時間意味、offline進行、共有1件の受取一意性、開封器、村発展度昇格、音/蓋/Toast/SER10の連鎖、measurement/privacyをx-highで詰める。

C2-07の返信配達は個別層のepoch配達、村宛配達は共有層の48h配送である。保存構造を安易に共通化せず、個別/共有の意味差を設計へ残す。

## 完了条件

- x-highがTODOを `COMPLETE` にし、Issue #362へ設計完了コメントを残す
- 発火条件・保存schema・受取一意性・開封器・演出連鎖・検証・実装分割を含む設計正本がdocsへ着地する
- 最初の実装Issueがチケットレビュー済みで起票される
- handoff generate/check/selftestとfast gateが通る
