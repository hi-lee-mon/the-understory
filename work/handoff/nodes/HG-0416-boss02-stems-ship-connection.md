---
{
  "id": "HG-0416",
  "title": "MUS-03 boss02 stemsと座礁船接続",
  "type": "implementation",
  "status": "completed",
  "canonicality": "operational",
  "truth": "github",
  "updated": "2026-12-26",
  "summary": "boss02のintro/loop/outro stem化と座礁船への正式track接続——空track移行形の削除とoutro runtime有効化",
  "priority": 2,
  "issues": [640],
  "prs": [647],
  "refs": [
    "docs/80_music_infrastructure_design.md",
    "work/audits/mus03_boss02_stems_640_2026-12-26.md",
    "mod/src/main/java/com/understory/music/MusicDirectionService.java",
    "mod/src/main/java/com/understory/verify/Vs60Chapter2FinalPolishVerification.java"
  ],
  "depends_on": ["HG-0415"],
  "canonical_refs": ["docs/19_audio_direction.md"]
}
---

# MUS-03 boss02 stemsと座礁船接続

## 現在有効な前提

- boss02は`music.boss.02.intro/.loop/.outro`の3 SoundEvent。catalog `boss02.json`——intro 80tick・loop 1440tick・outro 200tick
- restart後のmid-engagement初回観測はepoch開始を抑止する（intermission跨ぎcombat復帰がrising edgeへ化けintroが鳴り直る事故の防止——`everCompleted`をmid-engagement観測で立てる）
- 空track移行形は削除済み——座礁船combat/outroは正式track_id `understory:boss02`を送る。UNSCORED_BOSSは03/05のような正典上の無BGM boss専用
- 座礁船outro runtimeはcombat active/intermission→COMPLETEDの遷移で開始し200tick維持。船の心臓が止まり群れが散って水へ沈む10秒
- restart baseline（初回観測past-complete）は検証ハーネスで迂回される設計——restart回帰が担保する

## 残リスク

- 実際の聞こえ方は実client手動確認——ユーザー依頼形式
- 検証用playerをarenaへ残すとparticipant倍率で後続検証が壊れる——シナリオはplayerを始末する責任を持つ

## 次の行動

- MUS-04（#641）——wave cue群の接続。boss02 loop上へwave開始/終了のcueを重ねる構造はMUS-03のserial不変検証が前提
