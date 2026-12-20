---
{
  "id": "HG-0327",
  "title": "VS-22の村entity section待機",
  "type": "verification",
  "status": "completed",
  "canonicality": "operational",
  "truth": "github",
  "updated": "2026-12-19",
  "summary": "VS-22は村lifecycle監査域をentity-tickingへ明示し、entity section準備完了まで検証開始を待つ",
  "priority": 3,
  "issues": [382],
  "prs": [402],
  "refs": [
    "mod/src/main/java/com/understory/verify/Vs22VillageCoreVerification.java",
    "work/scrum/review_checklist.md",
    "scripts/run-vs-regression.sh"
  ],
  "links": [
    {
      "rel": "references",
      "target": "HG-0308"
    },
    {
      "rel": "references",
      "target": "HG-0317"
    },
    {
      "rel": "references",
      "target": "HG-0004"
    }
  ]
}
---

# VS-22の村entity section待機

## 現在有効な前提

- VS-22は検証開始前に村lifecycle監査域をforced chunk化し、block読込とは別に`FullChunkStatus.ENTITY_TICKING`を`PersistentEntitySectionManager`へ通知する。
- tick20以降もentity sectionが揃わない場合はtick100まで検証開始を遅らせる。timeoutでは診断ログを残して検証し、失敗を隠さない。
- 本番lifecycleのdeferred仕様は変えていない。検証側が実player接近時のentity visibility通知を再現するだけである。

## 残リスク

- なし（VS-22単体2連続と全件通常回帰でfail=0を確認。同型の他suiteはD192の個別レビュー対象として扱う）。

## 次の行動

- 完了済み。参照のみ。

## 要点

VS-22は村NPCを冪等materializeした直後に実体検査するが、block chunkを読んだだけでは保存entityがentity sectionへ載らない。未読sectionがあるとNPC materializeは`DEFERRED_UNLOADED`へ入り、tick20の同期検査だけが落ちていた。修正後は検証開始自体をentity section readinessへ合わせる。HG-0326は音楽基盤設計ブランチで使われる予定のため、このノードはHG-0327を使う。

## 完了証跡

- VS-22単体: 2連続 `pass=111 fail=0`
- 全件通常回帰: 50件ALL PASS、VS-22 `pass=111 fail=0`
- fast/standard gate: PASS
