---
{
  "id": "HG-0325",
  "title": "第2章の音・演出・measurement・性能最終polish完了",
  "type": "implementation",
  "status": "completed",
  "canonicality": "operational",
  "truth": "github",
  "updated": "2026-12-19",
  "summary": "C2-09完了。Chapter2 canonical音と港ambient、measurement trigger/scene、VS-60統合検証を実装し、第2章垂直スライス実装列を完了した",
  "priority": 2,
  "issues": [
    400
  ],
  "prs": [
    401
  ],
  "refs": [
    "docs/79_chapter02_slice_implementation_plan.md#c2-09の実装境界2026-12-19確定",
    "scripts/check_audio_assets.py",
    "mod/src/main/java/com/understory/sound/AmbientAudioService.java",
    "mod/src/main/java/com/understory/sound/UnreadHarborAmbienceService.java",
    "mod/src/main/java/com/understory/verify/Vs60Chapter2FinalPolishVerification.java",
    "scripts/run-vs60-final-polish-measurement.sh",
    "scripts/check_vs60_measurement_rows.py",
    "LICENSES-AUDIO.md",
    "docs/78_client_performance_measurement.md",
    "docs/19_audio_direction.md"
  ],
  "links": [
    {
      "rel": "part_of",
      "target": "HG-0209"
    },
    {
      "rel": "references",
      "target": "HG-0324"
    },
    {
      "rel": "implements",
      "target": "HG-0315"
    }
  ]
}
---

# 第2章の音・演出・measurement・性能最終polish完了

## 現在有効な前提

- Chapter2の正典最低音9種は全てmono/stereo・category・字幕・権利台帳を正典どおりへ揃え、`scripts/check_audio_assets.py`がregistry/sounds.json/素材/台帳/docs/19正典をfast gateで照合する。
- 港の環境床は`ambient.wave_harbor.bed`、主題曲`music.theme.02`は床と交代する間欠型。正式なstem boss曲ができるまで、座礁船戦ではChapter1 boss曲を流用せず港/環境楽曲の次回予約を止める。これは暫定措置で、正式基盤はIssue #399。
- 遠い汽笛`world.whistle.far`は港内player全員へ同じ発火機会で届き、救出後も同じSEで音量/pitchだけ近づける。5箇所の紙の吹き溜まりでは定位`world.paper.drift`が50〜80秒cooldownで鳴り、休眠chunkを読まない。
- 直接再生されるbed/汽笛/theme02は`se.server_fired`へ残り、定位paper.driftは位置ベースhookへ残る。M-02-18は`sorting_return_mail_section`半径8B・20tick滞留の個別trigger。
- 港performance sceneは`chapter02_ship`→`chapter02_fog_max`→`chapter02_cargo_mountain`の優先順で、boss/endingのexplicit sceneを上書きしない。
- VS-60は音/字幕、multiplayer共有、measurement、mixed clear gate、視覚多重化、restartを統合する。client性能matrixには3 sceneをsupplemental/unmeasuredで登録したが、実client計測はHG-0111どおりユーザー手動。

## 残リスク

- R-61として、手続き生成の主題曲と無音寄りboss戦が感情山場を薄くするリスクをwatchingで残す。正式なstem基盤とboss曲はIssue #399。
- R-16/R-58/R-60はwatching。実client performance/GUI/物理音声とshader/Distant Horizonsの最終証明はHG-0111の手動計測待ち。
- audio生成環境のnumpy/scipy/ffmpeg provisioningはHG-0206/HG-0113側の残件で、C2-09ではlint自体は外部依存なしで動く。

## 次の行動

- Issue #399の章横断音楽stem基盤を熟考し、Chapter1/2共通のboss曲・cue・読み上げBGM設計へ進む。
- HG-0111の実client計測はユーザー実施を待つ。自動起動しない。

## 完了証跡

- VS-60通常: pass=49 fail=0
- VS-60 restart: first/restart PASS（詳細はPR本文）
- VS-60 measurement: pass=66 fail=0、privacy lint PASS、contract validation PASS、3 scene/M-02-18/4 sound PASS
- 全件通常回帰: 50件ALL PASS
- 全件再起動回帰: 11件ALL PASS
- fast/standard gate: PASS
