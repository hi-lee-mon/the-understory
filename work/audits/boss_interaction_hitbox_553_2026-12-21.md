# 監査: boss遭遇entityのinteraction hitbox (Issue #553)

## 対象
- `mod/src/main/java/com/understory/foreign/UnderstoryEntities.java`（sealed_letter/senderless_letter/unread_ship_coreのsized変更）
- `mod/src/main/java/com/understory/verify/Vs56UnreadShipBossVerification.java`（寸法assertion追加）

## 実装レビュー記録（内部往復・最大3回）
- 第1回指摘: hitbox拡大でattack経路の誤射が増えないか → 3entityとも `setInvulnerable(true)` で物理衝突もないdisplay entity。attack対象にならず影響なし。解決
- 第2回指摘: 複数の手紙が近接着弾したときhitbox同士が重なり、片方のpickingを遮らないか → wave供給は甲板へ分散して着弾し、重なっても近い側が選ばれるだけで開封行為自体は阻害されない。LetterProjectile（敵性の飛行中）は対話対象でないため変更しない。解決
- 第3回指摘: 核心のhitboxはentity位置（足元相当）から上へ伸びるが、ItemDisplayの視覚中心はentity位置そのもので下半分がbox外では → 位置+0.35・hitbox1.75で視覚中心と上半身は確実に覆われ、照準は自然に中心〜上部へ向くため実害なし。1.25→1.75で厳密に改善。解決

## 検証
- compile PASS
- VS-56へ寸法assertion追加（sealed/senderless=1.0×0.5、core=1.75×1.75）
- 全件通常回帰・再起動回帰の結果をPR本文へ記載（runtime変更のため実施）
- fast/standard gateの結果をPR本文へ記載

## 残リスク
- 低: 実機での照準改善確認はtesting agent未実施。hitbox定義の一致はVS-56で固定したが、実プレイでの体感は次回playtestで確認する
- 低: ShipArmorLetterEntity（非pickableの船腹装飾）は対象外のまま。将来的に対話化する場合は同じ揃えが要る

## リスク受入
docs/42 §3.2 P1-P5: 新規リスクなし（entity hitbox変更のみ・save schema/registry意味に触れない）。受入票 RV-2026-12-21-01 を追加
