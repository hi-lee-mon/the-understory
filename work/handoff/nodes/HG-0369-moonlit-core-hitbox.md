---
{
  "id": "HG-0369",
  "title": "小島の大きな結晶の接触判定",
  "type": "implementation",
  "status": "completed",
  "canonicality": "operational",
  "truth": "github",
  "updated": "2026-12-20",
  "summary": "小島の核だけrenderer倍率と同じentity hitboxへ揃え、clientも同期済み表示品componentから追随する",
  "priority": 2,
  "issues": [503],
  "prs": [504],
  "refs": [
    "mod/src/main/java/com/understory/salvage/SalvageObjectEntity.java",
    "mod/src/main/java/com/understory/client/UnderstoryClient.java",
    "mod/src/main/java/com/understory/verify/Vs32MoonlitIsletVerification.java",
    "work/audits/moonlit_core_hitbox_503_2026-12-20.md"
  ],
  "links": [
    {
      "rel": "references",
      "target": "HG-0205"
    }
  ]
}
---

# 小島の大きな結晶の接触判定

## 現在有効な前提

- `moonlit_trial_core` だけ、renderer拡縮と同じ `MOONLIT_TRIAL_CORE_SCALE` 倍のentity hitboxを持つ。
- 通常の拾得物は従来どおり `BASE_WIDTH` / `BASE_HEIGHT` の0.65四方。entity type登録と検証期待はこのconstantを使う。
- Display entityの `width/height` はculling boxであり、接触hitboxには使わない。
- client側はcustom fieldの `placementId` へ依存せず、同期済みの表示品component内の配置IDから核を識別する。

## 残リスク

- hitbox倍率はrenderer倍率と同じで、item textureの透明端まで厳密に一致させたものではない。実clientで拾えすぎる感覚が出たら表示側の余白を調整する。

## 次の行動

- 完了済み。参照のみ。rendererだけで実体を拡大/縮小するときはD260を確認し、server/clientの接触hitboxと検証まで同じ倍率へ揃える。

## 要点

小島の核は最初の「大もの」なので、大きく見えるのに触れない状態だと試練の解放条件が壊れて見える。全拾得物のhitboxを広げず、核だけ見た目と同じ倍率へした。client spawnへ乗らないcustom fieldへ依存せず、既に同期される表示品componentを識別根拠へ使う。

## 完了条件

- 核のhitboxが表示倍率と同じ倍率になる
- 通常の拾得物のhitboxが変わらない
- configureとNBT復元後の寸法がVS-32で固定される
- client-like実体がcomponent内の配置IDから核を識別できる
- VS-32/16/28とfast/standard gateがPASSする
- PR/CI/merge/Issue #503 close/risk受入が完了する

## 完了証跡

- VS-32 `pass=42 fail=0`、VS-16 `pass=36 fail=0`、VS-28 `pass=69 fail=0`。
- review checklist sync/selftest、review_context selftest PASS。
- fast gate PASS（`/tmp/gate_fast_corehit.log`）、standard gate PASS（`/tmp/gate_standard_corehit_final.log`）。
- 詳細レビューは `work/audits/moonlit_core_hitbox_503_2026-12-20.md`。
