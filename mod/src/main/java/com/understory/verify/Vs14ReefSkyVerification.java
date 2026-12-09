package com.understory.verify;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.understory.TheUnderstory;
import com.understory.content.ReefLayoutDefinitions.Position;
import com.understory.content.ReefLayoutDefinitions.ReefLayoutDefinition;
import com.understory.content.ReefSkyProfile;
import com.understory.content.UnderstoryContentManager;
import com.understory.worldgen.UnderstoryBiomes;
import com.understory.worldgen.UnderstoryLevelStems;
import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.TickTask;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.dimension.DimensionType;
import net.neoforged.neoforge.event.server.ServerStartedEvent;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

/**
 * VS-14 自動検証——国専用 effects 登録キー、環礁バイオーム所属、空光プロファイル資産を確認する。
 * 実行：-Dunderstory.vs14verify=true
 */
public final class Vs14ReefSkyVerification {
    private Vs14ReefSkyVerification() {
    }

    public static void onServerStarted(ServerStartedEvent event) {
        if (!Boolean.parseBoolean(System.getProperty("understory.vs14verify", "false"))) {
            return;
        }
        MinecraftServer server = event.getServer();
        server.tell(new TickTask(server.getTickCount() + 1, () -> verify(server)));
    }

    private static void verify(MinecraftServer server) {
        Checker check = new Checker();
        ServerLevel level = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        check.expect(level != null, "国次元が VS-14 検証用に登録される");
        if (level == null) {
            finish(server, check);
            return;
        }

        DimensionType type = level.dimensionType();
        check.expect(ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, "the_understory").equals(type.effectsLocation()),
                "dimension_type は国専用の effects キーを指す");
        check.expect(type.fixedTime().isPresent() && type.fixedTime().getAsLong() == 13000L,
                "環礁別表現はサーバー時刻を分けず、次元共通の固定時刻下地を保つ");
        check.expect(type.hasSkyLight() && !type.hasCeiling(), "共有の空を描く次元下地が有効");

        verifyBiomeMembership(level, check);
        verifyBiomeColors(server, check);
        verifyProfiles(check);
        finish(server, check);
    }

    private static void verifyBiomeMembership(ServerLevel level, Checker check) {
        ReefLayoutDefinition beach = UnderstoryContentManager.reefLayout(id("drift_beach"));
        ReefLayoutDefinition forest = UnderstoryContentManager.reefLayout(id("moon_forest"));
        check.expect(beach != null && forest != null, "浜と月の林の環礁配置表を読める");
        if (beach == null || forest == null) {
            return;
        }
        Holder<Biome> beachBiome = biomeAt(level, beach.center());
        Holder<Biome> forestBiome = biomeAt(level, forest.center());
        check.expect(isBiome(beachBiome, UnderstoryBiomes.DRIFT_BEACH.location()),
                "漂着浜アンカー所属は drift_beach バイオームへ写像される");
        check.expect(isBiome(forestBiome, UnderstoryBiomes.MOON_FOREST.location()),
                "月の林アンカー所属は moon_forest バイオームへ写像される");
    }

    private static Holder<Biome> biomeAt(ServerLevel level, Position position) {
        return level.getChunkSource().getGenerator().getBiomeSource().getNoiseBiome(
                QuartPos.fromBlock(position.x()),
                QuartPos.fromBlock(position.y()),
                QuartPos.fromBlock(position.z()),
                null);
    }

    private static boolean isBiome(Holder<Biome> holder, ResourceLocation expected) {
        return holder != null && holder.unwrapKey().map(key -> key.location().equals(expected)).orElse(false);
    }

    private static void verifyBiomeColors(MinecraftServer server, Checker check) {
        var registry = server.registryAccess().registryOrThrow(Registries.BIOME);
        Biome beach = registry.get(UnderstoryBiomes.DRIFT_BEACH);
        Biome forest = registry.get(UnderstoryBiomes.MOON_FOREST);
        check.expect(beach != null && forest != null, "浜と月の林のバイオーム定義が登録される");
        if (beach == null || forest == null) {
            return;
        }
        check.expect(beach.getFogColor() != forest.getFogColor(), "浜と林で霧色が分かれる");
        check.expect(beach.getSkyColor() != forest.getSkyColor(), "浜と林で空色が分かれる");
        check.expect(brightness(forest.getFogColor()) < brightness(beach.getFogColor()),
                "月の林の霧は浜より暗い");
    }

    private static int brightness(int color) {
        return ((color >> 16) & 0xff) + ((color >> 8) & 0xff) + (color & 0xff);
    }

    private static void verifyProfiles(Checker check) {
        ReefSkyProfile beach = loadProfile("drift_beach", check);
        ReefSkyProfile forest = loadProfile("moon_forest", check);
        ReefSkyProfile sea = loadProfile("understory_sea", check);
        check.expect(beach != null && forest != null && sea != null, "浜・林・海の空光プロファイル資産を読める");
        if (beach == null || forest == null || sea == null) {
            return;
        }
        check.expect(UnderstoryBiomes.DRIFT_BEACH.location().equals(beach.biome())
                && UnderstoryBiomes.MOON_FOREST.location().equals(forest.biome())
                && UnderstoryBiomes.UNDERSTORY_SEA.location().equals(sea.biome()),
                "プロファイルはバイオーム単位の環礁所属へ対応づく");
        check.expect(beach.customSky() && sea.customSky() && forest.customSky(),
                "浜・海・林の空は次元共通時刻へ引きずられず環礁別に描かれる");
        check.expect(forest.moonPhase() == 3 || forest.moonPhase() == 5,
                "月の林の停止月は欠けた月相を使う");
        check.expect(forest.starBrightness() > 0.3f,
                "常夜では星が読める明るさを持つ");
        check.expect(beach.starBrightness() == 0.0f && sea.starBrightness() == 0.0f,
                "浜・海は常夜の星を出さない");
        check.expect(brightness(beach.skyColor()) > brightness(forest.skyColor()),
                "浜の空は月の林より明るい");
        check.expect(beach.useWorldMoonPhase() && sea.useWorldMoonPhase() && !forest.useWorldMoonPhase(),
                "浜・海はワールドの共有月相を使い、月の林だけ停止月相を使う");
        check.expect(beach.moonAlpha() < forest.moonAlpha(),
                "浜の月は朝靄の中で林の停止月より淡い");
        check.expect(forest.skyRedScale() < beach.skyRedScale()
                && forest.skyGreenScale() < beach.skyGreenScale()
                && forest.skyBlueScale() < beach.skyBlueScale(),
                "月の林の環境光は浜より暗い");
        check.expect(forest.skyBlueScale() > forest.skyRedScale(),
                "月の林の環境光は暖色でなく青い");
    }

    private static ReefSkyProfile loadProfile(String name, Checker check) {
        String path = "assets/understory/sky_light_profiles/" + name + ".json";
        try (InputStream stream = TheUnderstory.class.getClassLoader().getResourceAsStream(path)) {
            if (stream == null) {
                check.expect(false, "空光プロファイル資産が存在する: " + name);
                return null;
            }
            JsonObject json = JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
            return ReefSkyProfile.fromJson(id(name), json);
        } catch (Exception e) {
            TheUnderstory.LOGGER.error("[VS-14] profile load failure: {}", name, e);
            check.expect(false, "空光プロファイル資産を正しく解析できる: " + name);
            return null;
        }
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, path);
    }

    private static void finish(MinecraftServer server, Checker check) {
        TheUnderstory.LOGGER.info("[VS-14] verification end: pass={} fail={}", check.pass, check.fail);
        if (Boolean.parseBoolean(System.getProperty("understory.vs14halt", "true"))) {
            server.halt(false);
        }
    }

    private static final class Checker {
        private int pass;
        private int fail;

        private void expect(boolean condition, String label) {
            if (condition) {
                pass++;
                TheUnderstory.LOGGER.info("[VS-14] {}: PASS", label);
            } else {
                fail++;
                TheUnderstory.LOGGER.error("[VS-14] {}: FAIL", label);
            }
        }
    }
}
