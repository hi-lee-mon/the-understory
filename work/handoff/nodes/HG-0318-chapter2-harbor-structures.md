---
{
  "id": "HG-0318",
  "title": "第2章港構造生成",
  "type": "implementation",
  "status": "completed",
  "canonicality": "operational",
  "truth": "github",
  "updated": "2026-12-18",
  "summary": "C2-02の港・灯台・座礁船構造とgate foundationを実装。VS-53/全件回帰まで完了し、worldgen移行はR-58で監視",
  "priority": 2,
  "issues": [379, 356],
  "prs": [384],
  "refs": [
    "mod/src/main/java/com/understory/village/HarborStructureBuilder.java",
    "mod/src/main/java/com/understory/chapter/ChapterGateService.java",
    "mod/src/main/java/com/understory/verify/Vs53UnreadHarborStructureVerification.java",
    "scripts/generate_structure_templates.py",
    "mod/src/main/resources/data/understory/understory_content/reef_layouts/unread_harbor.json",
    "docs/79_chapter02_slice_implementation_plan.md",
    "docs/16_structures_dungeons.md"
  ],
  "links": [
    {
      "rel": "part_of",
      "target": "HG-0209"
    },
    {
      "rel": "implements",
      "target": "HG-0315"
    },
    {
      "rel": "references",
      "target": "HG-0317"
    }
  ]
}
---

# 第2章港構造生成

## 現在有効な前提
- 港構造は真のworldgen構造ではなく、配置台帳つきchunk-load materializeの静的地理として生成する。
- 大型構造はpiece分割し、配置前に交差chunkを読む。座標はlayout anchorとplacement offsetを正本にする。
- 座礁船pieceはbboxが重なっても斜め船軸の所有境界で実blockを分け、配置順へ依存しない。
- 構造物自体はgateで生成可否を変えない。gate判定は共有`ChapterProgressData`だけを見る。

## 残リスク
- R-58の初到達pop-in/tick負荷は残る。VS-53のp95は11.01msだが、実clientの見え方は未確認。
- 正式worldgen structure移行と既存world migrationは未実施。必要なら将来のrefactor Issueへ分ける。
- 将来の密集構造も、piece重なり・route clearance・deterministic NBT一致の静的検査を通す必要がある。

## 次の行動
- 完了済み。C2-03は既存anchorと`gate_content_suppression`を使い、このIssueへgameplay rewardを後付けで混ぜない。

## 要点

- 霧の関門、貨物山、集配所、港町、守の家、灯台への階、灯台、座礁船4piece、倉庫を追加した。
- NBTは`generate_structure_templates.py`から標準ライブラリだけでdeterministic生成し、commit済みNBTとの一致をfast gateで検査する。
- 非route構造はnavigation corridorの歩行帯を配置前状態へ戻す。ship/stairs/lighthouseは構造自体が通行面なので対象外。
- 地形着座は接地している柱・壁・床の下だけを補正し、矩形全面を均さない。
- `gate_observation`と`gate_content_suppression`をlayout regionへ追加し、`ChapterGateService`が`free_order`と`unlock_after_free`を共有結末recordだけで判定する。
- C2-02では開封・拾得・mob・bossのactivation抑制を接続しない。対象contentが生まれるC2-03以降でregion判定へ接続する。

## 検証

- VS-53は通常回帰で`pass=116 fail=0`。構造piece materialize p95は11.01ms（目標50ms以内）。
- 全件通常回帰43件ALL PASS。VS-52はbase-layer専用として`pass=50 fail=0`、VS-22も`pass=107 fail=0`。
- 全件再起動回帰4件ALL PASS。VS-53はfirst/restartとも`pass=116 fail=0`で、exit=0と全dimension保存ログを確認。
- VS-53のmaterialize計測はtemplate交差chunkを先に読み、chunk利用後の配置負荷を測る。寒冷なworldgenそのものの計測ではない。
- 実装レビューでrouteによる構造切断、複数立面の単一surface化、piece重なり、冪等性の点サンプル化、斜め船軸の前後反転、到達性の存在確認化、状態snapshot部分復元などを修正し、D153〜D172へ再発防止を追加した。

## 詳細

Issue #356の保存停止hangがC2-02の再起動回帰を塞いだため、先にPR #383で`VerificationShutdownService`をmainへ入れて統合した。R-59はclosed、R-58はchunk-load materialize方式の残存リスクとしてwatchingを継続する。C2-03以降は、構造物の存在をgateで消さず、lore/loot/END/開封/mob/bossなどのactivationだけを`gate_content_suppression`と共有結末recordで制御すること。
