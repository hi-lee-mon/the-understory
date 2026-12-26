---
{
  "id": "HG-0403",
  "title": "小遭遇fallback coreの重複収束と進行softlock防止",
  "type": "implementation",
  "status": "completed",
  "canonicality": "operational",
  "truth": "github",
  "updated": "2026-12-21",
  "summary": "チャンク読込窄みでfallback coreが毎tick重複生成され、重複個体の拾得で遭遇完了が発火せずworldが永続softlockへ落ちる連鎖を、重複収束＋isLoadedガードで構造的に防ぐ",
  "priority": 2,
  "issues": [600],
  "prs": [602],
  "refs": [
    "work/audits/fallback_core_duplicate_600_2026-12-21.md",
    "mod/src/main/java/com/understory/encounter/MolderMassService.java",
    "mod/src/main/java/com/understory/verify/Vs21SmallEncounterVerification.java"
  ],
  "depends_on": [],
  "canonical_refs": []
}
---

# 小遭遇fallback coreの重複収束と進行softlock防止

## 現在有効な前提

- fallback coreは常に1個だけ存在する構造保証が入った。重複が紛れ込んでも次のsyncで露出個体優先で1個へ収束する
- 生成は`level.isLoaded`済みのときだけ——未読込チャンクでの代替生成は行わない
- 露出componentの意味論は据え置き（拾得完了はexposed個体のみ）。実体1個の構造保証で意味論の破れを防ぐ設計
- 既にsoftlockへ落ちたworldは救済されない（使い捨てworldでは実害なし）

## 残リスク

- 露出coreが検索box（anchor±10）外へ出るworst-caseは未対処。massの行動範囲は窪地内なので実害は未確認——顕在化したら別Issueへ

## 次の行動

- 全件回帰・gate通過後にPR/merge/closeout
- マージ後、testing agentで小遭遇完了までの実機確認（E2E再検証）
