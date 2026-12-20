---
{
  "id": "HG-0331",
  "title": "レビューchecklist同期guard",
  "type": "verification",
  "status": "completed",
  "canonicality": "operational",
  "truth": "github",
  "updated": "2026-12-19",
  "summary": "checkbox本文と更新記録のIDを双方向lintで同期し、review_context抽出の静かな欠落を防ぐ",
  "priority": 5,
  "issues": [406],
  "prs": [408],
  "refs": [
    "work/scrum/review_checklist.md",
    "work/audits/2026-12-19_review_checklist_restore_inventory_406.md",
    "scripts/review_checklist_ids.py",
    "scripts/check_review_checklist_sync.py",
    "scripts/review_context.py",
    "scripts/run-verification-gate.sh",
    "work/scrum/README.md"
  ],
  "links": [
    {
      "rel": "references",
      "target": "HG-0301"
    },
    {
      "rel": "references",
      "target": "HG-0303"
    },
    {
      "rel": "references",
      "target": "HG-0306"
    }
  ]
}
---

# レビューchecklist同期guard

## 現在有効な前提

- 新規IDはcheckbox本文と更新記録へ同時に入れる。fast gateがC/D/E/Uの双方向一致を検査する。
- `review_context.py` は共有parserでcheckbox本文だけを読み、D192/D226/D233など代表項目の抽出をselftestで固定する。

## 残リスク

- trigger rulesはpath heuristicで、レビュー担当は最後にchecklist本体を通す責任を残す。
- 更新記録の歴史的行を将来削除する場合は、例外リストかlint設計の見直しが必要である。

## 次の行動

- 完了済み。参照のみ。新しい指摘型は本文と更新記録へ同じIDで登録し、lint失敗時は例外へ逃がさず構造を直す。

## 要点

Issue #406では、更新記録だけに残っていた79件をcheckbox本文へ復元し、復元しない例外を0件へ揃えた。本文化では更新記録の詳細文を保ち、題名へ機械的に「防ぐべき型」を付けただけで、各項目の意味は改訂していない。棚卸し表は `work/audits/2026-12-19_review_checklist_restore_inventory_406.md` にある。

再発防止は `scripts/check_review_checklist_sync.py` が担う。checkbox本文と更新記録のID集合を双方向で比較し、例外リストは空である。更新記録の項目名は単独IDだけでなく、範囲・slash・comma・日本語接尾辞を含む複合記述から展開する。更新記録sectionの後へ置かれたcheckbox項目、prefix不一致・逆順範囲、IDなし行、列数ずれも止める。

`review_context.py` は同じparserを使い、D192/D226/D233がmissing扱いにならないことをselftestで固定する。復元したIDは少なくとも1つのtrigger groupへ入れた。ただしtrigger rulesはレビュー範囲を絞るheuristicであり、全項目の意味分類を完全に表すものではない。

この欠落自体はD236としてchecklistへ登録した。今後は新しい指摘型を更新記録だけへ足す形も、本文だけへ足して履歴を残さない形も、fast gateで失敗する。

## 完了証跡

- 棚卸し時点: 本文242件、更新記録展開321件、本文欠落79件、復元しない例外0件
- 最終状態: 本文322件、更新記録展開322件、双方向差分0件
- `python3 scripts/check_review_checklist_sync.py check` / `selftest` PASS
- `python3 scripts/review_context.py --selftest` PASS。D192・D226・D233がcompact reportでmissing扱いにならないことを確認
- fast gate PASS、standard gate PASS
