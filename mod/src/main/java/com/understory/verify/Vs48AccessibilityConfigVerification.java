package com.understory.verify;

import com.understory.TheUnderstory;
import com.understory.config.UnderstoryConfig;
import com.understory.encounter.MolderMassService;
import com.understory.encounter.MoonWolfEntity;
import com.understory.encounter.MoonWolfService;
import net.neoforged.neoforge.event.server.ServerStartedEvent;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * VS-48 自動検証——docs/63 アクセシビリティ・コンフィグ層（HG-0109b）の受入れ条件。
 * 実行：-Dunderstory.vs48verify=true
 *
 * 検証すること：
 * - SERVER specがloadされ、docs/63正本表の既定値が読める（telegraph 1.0・hp 1.0・damage 1.0・molder 1.0・lost standard=270s）
 * - CLIENT項目はserver側ではspec自体loadされないが、accessorが正本既定へ倒れる（既定で不利にならない）
 * - 既定値のままではボス風上・HP・迷子閾値が基礎値と一致する（コンフィグ導入で既定の体験が変わらない）
 * - configファイルが生成される（understory-client.toml / understory-server.toml）
 */
public final class Vs48AccessibilityConfigVerification {
    private Vs48AccessibilityConfigVerification() {
    }

    public static void onServerStarted(ServerStartedEvent event) {
        if (!Boolean.parseBoolean(System.getProperty("understory.vs48verify", "false"))) {
            return;
        }
        VerificationChecker check = new VerificationChecker("VS-48", VerificationChecker.Style.LABEL_THEN_STATUS_INFO);

        verifyServerDefaults(check);
        verifyDefaultNeutrality(check);
        verifyClientAccessorFallbacks(check);
        verifyConfigFilesGenerated(check, event);

        TheUnderstory.LOGGER.info("[VS-48] verification end: pass={} fail={}", check.pass, check.fail);
    }

    private static void verifyServerDefaults(VerificationChecker check) {
        boolean scaled = Boolean.parseBoolean(System.getProperty("understory.vs48scaled", "false"));
        check.expect(UnderstoryConfig.SERVER_SPEC.isLoaded(), "server: SERVER specがloadされる");
        if (!scaled) {
            check.expect(UnderstoryConfig.telegraphScale() == 1.0D, "server: telegraph_scale既定1.0（docs/63 S-1）");
            check.expect(UnderstoryConfig.bossHpScale() == 1.0D, "server: boss_hp_scale既定1.0（docs/63 S-2）");
            check.expect(UnderstoryConfig.bossDamageScale() == 1.0D, "server: boss_damage_scale既定1.0（docs/63 S-3）");
            check.expect(UnderstoryConfig.molderPersonalRate() == 1.0D, "server: personal_rate既定1.0（docs/63 S-4）");
            check.expect(UnderstoryConfig.lostFinalStageThresholdSeconds() == 270,
                    "server: lost_assist_level既定standardで最終段閾値270秒（docs/63 S-5・63-U2-Q1）");
            return;
        }
        // scaled fixture（runnerがconfigを書き換えて起動）：ファイルの値がaccessorへ届く端到端を見る。
        check.expect(UnderstoryConfig.telegraphScale() == 1.5D, "scaled: telegraph_scale 1.5が読める");
        check.expect(UnderstoryConfig.bossHpScale() == 1.5D, "scaled: boss_hp_scale 1.5が読める");
        check.expect(UnderstoryConfig.bossDamageScale() == 1.5D, "scaled: boss_damage_scale 1.5が読める");
        check.expect(UnderstoryConfig.molderPersonalRate() == 2.0D, "scaled: personal_rate 2.0が読める");
        check.expect(UnderstoryConfig.lostFinalStageThresholdSeconds() == 180,
                "scaled: lost_assist_level=enhancedで最終段閾値180秒（63-U2-Q1）");
    }

    private static void verifyDefaultNeutrality(VerificationChecker check) {
        boolean scaled = Boolean.parseBoolean(System.getProperty("understory.vs48scaled", "false"));
        if (!scaled) {
            check.expect(MoonWolfEntity.windupTicksFor(MoonWolfEntity.ATTACK_CLAW) == MoonWolfEntity.CLAW_WINDUP_TICKS,
                    "neutral: 既定で風上tickが基礎値のまま（コンフィグ導入で体験不変）");
            check.expect(MoonWolfService.scaledMaxHealth(1) == MoonWolfEntity.BASE_MAX_HEALTH,
                    "neutral: 既定でボスHPが基礎値のまま");
            check.expect(MolderMassService.scaledMaxHealth(1) == com.understory.encounter.MolderMassEntity.BASE_MAX_HEALTH,
                    "neutral: 既定で澱塊HPが基礎値のまま");
            return;
        }
        check.expect(MoonWolfEntity.windupTicksFor(MoonWolfEntity.ATTACK_CLAW) == (int) Math.round(MoonWolfEntity.CLAW_WINDUP_TICKS * 1.5),
                "scaled: 風上tickへtelegraph_scaleが乗る");
        check.expect(Math.abs(MoonWolfService.scaledMaxHealth(1) - MoonWolfEntity.BASE_MAX_HEALTH * 1.5F) < 0.001F,
                "scaled: ボスHPへ係数が乗る");
        check.expect(Math.abs(MolderMassService.scaledMaxHealth(1) - com.understory.encounter.MolderMassEntity.BASE_MAX_HEALTH * 1.5F) < 0.001F,
                "scaled: 澱塊HPへ係数が乗る");
    }

    private static void verifyClientAccessorFallbacks(VerificationChecker check) {
        // dedicated serverではCLIENT specはloadされない。accessorは正本既定へ倒れる必要がある（合格条件§1.3）。
        check.expect(UnderstoryConfig.subtitleNameScope() == UnderstoryConfig.SubtitleNameScope.MEANINGFUL_ONLY,
                "client fallback: 字幕粒度はmeaningful_onlyへ倒れる（docs/63 #1既定）");
        check.expect(UnderstoryConfig.subtitleScaleFactor() == 1.0f, "client fallback: 字幕サイズstandard（#2既定）");
        check.expect(!UnderstoryConfig.flashSuppressReduced(), "client fallback: 点滅抑制standard（#3既定）");
        check.expect(!UnderstoryConfig.contrastBoost(), "client fallback: コントラストoff（#4既定）");
        check.expect(UnderstoryConfig.responseWindowFactor() == 1.0f, "client fallback: 応答窓off（#5a既定）");
        check.expect(!UnderstoryConfig.hearingAssistEnhanced(), "client fallback: 聴覚補助standard（#6既定）");
        check.expect(UnderstoryConfig.blackoutCompressionFactor() == 1.0f, "client fallback: 配信モードnormal（#7既定）");
        check.expect(!UnderstoryConfig.molderStageNames(), "client fallback: 段階名off（#8既定）");
        check.expect(!UnderstoryConfig.originAlways(), "client fallback: 由来常時off（#9既定）");
        check.expect(UnderstoryConfig.readingPaceFactor() == 1.0f, "client fallback: テキスト速度standard（#10既定）");
    }

    private static void verifyConfigFilesGenerated(VerificationChecker check, ServerStartedEvent event) {
        Path configDir = net.neoforged.fml.loading.FMLPaths.CONFIGDIR.get();
        check.expect(Files.isRegularFile(configDir.resolve("understory-server.toml")),
                "files: understory-server.tomlが生成される");
    }
}
