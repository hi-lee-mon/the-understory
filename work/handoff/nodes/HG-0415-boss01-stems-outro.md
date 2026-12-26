---
{
  "id": "HG-0415",
  "title": "MUS-02 boss01 stemsとoutro runtime",
  "type": "implementation",
  "status": "active",
  "canonicality": "operational",
  "truth": "github",
  "updated": "2026-12-26",
  "summary": "boss01のintro/loop/outro stem化とserver outro runtime——開戦intro・復帰loop・完了outroの物語構造",
  "priority": 2,
  "issues": [639],
  "prs": [],
  "refs": [
    "docs/80_music_infrastructure_design.md",
    "work/audits/mus02_boss01_stems_639_2026-12-26.md",
    "mod/src/main/java/com/understory/music/MusicDirectionService.java",
    "mod/src/main/java/com/understory/client/MusicDirector.java",
    "mod/src/main/java/com/understory/verify/Vs61MusicDirectionVerification.java"
  ],
  "depends_on": ["HG-0414"],
  "canonical_refs": ["docs/19_audio_direction.md"]
}
---

# MUS-02 boss01 stemsとoutro runtime

## 現在有効な前提

- boss01は`music.boss.01.intro/.loop/.outro`の3 SoundEvent。base `music.boss.01`はaliasとして残さない（docs/80 §5）——表中の`understory.music.boss.NN`は楽曲familyの論理名（docs/19 §6.3）
- outroはserver runtime——`RETURNING_LIGHT`遷移（Ch1）またはcombat/intermission→`COMPLETED`遷移（Ch2）で開始し、catalog長さだけ維持。saveしない・restart初回観測は発生済みbaseline
- suppressionで中断されたoutroはserver側でも終了扱い——player単位の`outroInterruptedAt`で解除後に提示しない。blackoutのaudienceだけがoutroを失う
- clientはloopを10tickでfadeしつつoutroを2tickで立ち上げ、有限episodeの冪等・開始猶予（elapsed<=10）規則に載せる
- intro再生中の再start guardと縫合予約破棄——combatを離れたら`introFollowupSerial`は残さない

## 残リスク

- 実際の聞こえ方（縫い目・音量balance）は実client手動確認——ユーザー依頼形式
- procedural仮素材の作曲品質はIssue #26の本筋（R-61を完全には解消しない）
- 座礁船（boss02）はoutro観測済みだがcatalog非保持でruntime非生成——MUS-03以降

## 次の行動

- MUS-03（#640）——theme01/theme02のepisode接続または次の設計項目へ
