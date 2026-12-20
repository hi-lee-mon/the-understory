---
{
  "id": "HG-0339",
  "title": "S2-07 x-high設計TODO",
  "type": "workstream",
  "status": "active",
  "canonicality": "operational",
  "truth": "node",
  "updated": "2026-12-19",
  "summary": "S2-07書物/図鑑器の保存設計をx-highが安全に再開・着地できるよう自己完結TODOを整備した",
  "priority": 140,
  "issues": [
    137,
    173,
    174,
    175,
    430
  ],
  "prs": [
    431
  ],
  "refs": [
    "work/todo/xhigh_book_ui_patchouli_137.md",
    "work/todo/xhigh_design_delegation.md",
    "branch:devin/1797134592-s207-design",
    "docs/75_vertical_slice_implementation_design.md"
  ],
  "links": [
    {
      "rel": "part_of",
      "target": "HG-0201"
    },
    {
      "rel": "references",
      "target": "HG-0003"
    },
    {
      "rel": "references",
      "target": "HG-0325"
    }
  ]
}
---

# S2-07 x-high設計TODO

## 現在有効な前提

- `work/todo/xhigh_book_ui_patchouli_137.md` がx-highへの自己完結TODOである。
- TODOは設計レビューとdocs着地までを対象にし、#173/#174/#175の実装を禁止している。
- 旧保存ブランチは参照用であり、そのままmerge/rebaseしない。

## 残リスク

- TODOはまだ `XHIGH_DESIGN_STATUS: INCOMPLETE` であり、#173/#174/#175へ実装着手できない。
- 第2章実装後の結末・返信・音演出との整合はx-high側で再検証が必要である。

## 次の行動

- x-highへTODOのpathを渡し、設計完了まで待つ。
- main/通常エージェントは設計と衝突しない技術backlogを進める。

## 要点

S2-07はPatchouli compat、fallback、実績ロック、個別/共有状態、multiplayer表示、save/schema、正典解釈を跨ぐためx-high設計対象である。TODOには保存ブランチ差分の抽出方法、現行正典/実装の読む順番、旧設計の要点、25件の再検証論点、禁止事項、検証コマンド、完了条件を入れた。

`docs/75` では `### 3.35` の次が `### 3.37` になっており、Issue #173が参照する§3.36がmainへ未着地である。x-highは旧設計を機械適用せず、現行mainへ再構成して着地する。

## 完了条件

- x-highがTODOを `COMPLETE` にし、Issue #137へ設計完了コメントを残す
- docs/75へS2-07設計本体が現行main基準で着地する
- Issue #173/#174/#175が最新設計へ更新される
- handoff generate/check/selftestとfast gateが通る
