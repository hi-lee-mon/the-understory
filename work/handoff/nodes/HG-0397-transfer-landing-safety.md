---
{
  "id": "HG-0397",
  "title": "転移着地後の窒息死への防御的強化",
  "type": "implementation",
  "status": "completed",
  "canonicality": "operational",
  "truth": "github",
  "updated": "2026-12-21",
  "summary": "転移着地後に頭部が窒息材へ埋まっていたら近傍の安全な空きへ再配置するpost-transfer検査を全転移経路へ入れ、初見窒息死の症状クラスを潰す",
  "priority": 3,
  "issues": [581],
  "refs": [
    "mod/src/main/java/com/understory/transfer/TransferSafetyService.java",
    "mod/src/main/java/com/understory/transfer/TransferService.java",
    "mod/src/main/java/com/understory/verify/Vs03ReturnMouthVerification.java",
    "work/audits/transfer_landing_safety_581_2026-12-21.md"
  ],
  "links": [],
  "prs": [583]
}
---

# 転移着地後の窒息死への防御的強化

## 現在有効な前提

- 窒息死の発生機序は未確定（再現せず）。最有力はvanillaの未生成チャンクtp事故で正規転移経路は無関係の可能性。heap materialize等のmod側窒息機序はコード監査で全て消去済み
- 防御的強化としてpost-transfer検査（5/20/60tick）を往路・復路・村共同箱へ接線。頭部埋没時のみ再配置し正規着地は不変更
- 検査は一過性で永続化しない——ワールド再読込で保留検査は落ちるが実害なし

## 残リスク

- 検査の間隙（60tick以降の遅い実体化）を突く機序は残る
- respawn先の矛盾（overworld森林）は未説明——再現時に別Issueへ

## 次の行動

- 実機で再配置warnの発生を観測したら発生機序の特定へ進む
