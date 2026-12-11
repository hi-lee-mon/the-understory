package com.understory.verify;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.understory.TheUnderstory;
import com.understory.content.UnderstoryContentManager;
import com.understory.font.UnderstoryFonts;
import com.understory.network.TransferFxPayload;
import com.understory.salvage.ContentPlacementService;
import com.understory.transfer.BinBindingsData;
import com.understory.transfer.TransferFxTimeline;
import com.understory.transfer.TransferService;
import com.understory.worldgen.UnderstoryLevelStems;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.awt.Font;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** VS-27 自動検証——和文フォント3系統と転調FX骨格。実行：-Dunderstory.vs27verify=true */
public final class Vs27FontTransferFxVerification {
    private static boolean tickStarted = false;
    private static final String HIRAGANA_46 = "あいうえおかきくけこさしすせそたちつてとなにぬねのはひふへほまみむめもやゆよらりるれろわをん";
    private static final String IMPORTANT_TEXT = "白紙の最終頁結末欠片由来札拾得図鑑村報予告頁幻想文字漂着浜月見翁読港手記";

    private Vs27FontTransferFxVerification() {
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        if (!Boolean.parseBoolean(System.getProperty("understory.vs27verify", "false")) || tickStarted) {
            return;
        }
        if (event.getServer().getTickCount() < 60) {
            return;
        }
        tickStarted = true;
        runVerification(event.getServer());
    }

    private static void runVerification(MinecraftServer server) {
        Checker check = new Checker();
        try {
            verifyFontAssets(check);
            verifyFontUse(check);
            verifyTransferTimeline(check);
            verifyTransferIntegration(check, server);
        } catch (Exception e) {
            check.expect(false, "検証で例外が発生しない");
            TheUnderstory.LOGGER.error("[VS-27] verification exception", e);
        }
        check.finish("vs27");
    }

    private static void verifyFontAssets(Checker check) throws Exception {
        byte[] bodyTtf = resourceBytes("/assets/understory/font/body.ttf");
        byte[] fadedTtf = resourceBytes("/assets/understory/font/faded.ttf");
        byte[] cipherTtf = resourceBytes("/assets/understory/font/cipher.ttf");
        String license = resourceText("/assets/understory/font/ofl.txt");
        String mixinConfig = resourceText("/understory.mixins.json");
        check.expect(bodyTtf.length > 1_000_000 && fadedTtf.length > 1_000_000 && cipherTtf.length > 1_000,
                "本文・かすれ文字・幻想文字のTTFが同梱される");
        check.expect(license.contains("SIL OPEN FONT LICENSE Version 1.1")
                        && license.contains("Copyright 2016 The Rounded M+ Project Authors"),
                "Rounded Mplus 1c 由来のSIL OFL 1.1ライセンスと著作権表示が同梱される");
        check.expect(mixinConfig.contains("TrueTypeGlyphProviderMixin"),
                "複数TTF fontの並列検証を直列化するMixin設定が同梱される");
        check.expect(isTrueType(bodyTtf) && isTrueType(fadedTtf) && isTrueType(cipherTtf),
                "3系統ともFreeTypeがTrueTypeとして読めるsfnt形式");

        JsonObject defaultJson = resourceJson("/assets/minecraft/font/default.json");
        JsonObject uniformJson = resourceJson("/assets/minecraft/font/uniform.json");
        JsonObject bodyJson = resourceJson("/assets/understory/font/body.json");
        JsonObject fadedJson = resourceJson("/assets/understory/font/faded.json");
        JsonObject cipherJson = resourceJson("/assets/understory/font/cipher.json");
        check.expect(defaultJson.toString().contains("understory:body")
                        && uniformJson.toString().contains("understory:body"),
                "バニラ既定/Unicode強制fontはunderstory:bodyを参照して主要UIへ本文フォントを通す");
        check.expect(bodyJson.toString().contains("understory:body.ttf")
                        && bodyJson.toString().contains("minecraft:include/default"),
                "本文fontはTTFを先に読みバニラ既定字形へフォールバックする");
        check.expect(fadedJson.toString().contains("understory:faded.ttf")
                        && cipherJson.toString().contains("understory:cipher.ttf"),
                "かすれ文字・幻想文字のfontプロバイダが登録される");
        check.expect(ttfSize(bodyJson) > 0.0 && ttfSize(bodyJson) <= 9.0
                        && ttfSize(fadedJson) > 0.0 && ttfSize(fadedJson) <= 9.0
                        && ttfSize(cipherJson) > 0.0 && ttfSize(cipherJson) <= 9.0,
                "TTF表示サイズは書物・看板の固定行高9へ収まる");

        Font body = loadFont(bodyTtf);
        Font faded = loadFont(fadedTtf);
        Font cipher = loadFont(cipherTtf);
        check.expect(canDisplayAll(body, IMPORTANT_TEXT), "本文フォントが主要な頁・手記・由来札の日本語字形を持つ");
        check.expect(canDisplayAll(faded, IMPORTANT_TEXT), "かすれ文字フォントが主要な頁・手記・由来札の日本語字形を持つ");
        check.expect(!body.getFontName().equals(faded.getFontName()) && !java.util.Arrays.equals(bodyTtf, fadedTtf),
                "本文とかすれ文字は同じ字体へ落ちず区別できる");

        String contentText = collectDisplayedJapaneseText();
        String bodyMissing = missingDisplayChars(body, contentText);
        String fadedMissing = missingDisplayChars(faded, contentText);
        check.expect(contentText.length() > 1000, "実コンテンツの頁・環境文字を欠損字形検査へ入力できる");
        check.expect(bodyMissing.isEmpty(), "本文フォントが実在する書物・頁の全文字を表示できる"
                + (bodyMissing.isEmpty() ? "" : " missing=" + bodyMissing));
        check.expect(fadedMissing.isEmpty(), "かすれ文字フォントが実在する環境文字の全文字を表示できる"
                + (fadedMissing.isEmpty() ? "" : " missing=" + fadedMissing));
        check.expect(cipher.canDisplay('あ') && cipher.canDisplay('か'),
                "幻想文字かけらの表示文字がTTF内で欠損しない");

        boolean hiraganaCovered = true;
        for (int i = 0; i < HIRAGANA_46.length(); i++) {
            hiraganaCovered &= cipher.canDisplay(HIRAGANA_46.charAt(i));
        }
        check.expect(hiraganaCovered, "幻想文字フォントが清音46字の直マップを持つ");
        boolean puaCovered = true;
        for (int code = 0xE000; code <= 0xE00B; code++) {
            puaCovered &= cipher.canDisplay(code);
        }
        check.expect(puaCovered, "幻想文字フォントが部品6・記号6のPUA割当を持つ");
    }

    private static void verifyFontUse(Checker check) {
        check.expect(UnderstoryFonts.BODY.equals(UnderstoryFonts.body("本文").getStyle().getFont())
                        && UnderstoryFonts.FADED.equals(UnderstoryFonts.faded("かすれ").getStyle().getFont())
                        && UnderstoryFonts.CIPHER.equals(UnderstoryFonts.cipher("あいう").getStyle().getFont()),
                "本文・かすれ文字・幻想文字のComponent font分岐が正しい");
        check.expect(UnderstoryFonts.FADED.equals(ContentPlacementService.environmentTextComponent("前任の書き入れ", true).getStyle().getFont())
                        && !UnderstoryFonts.FADED.equals(ContentPlacementService.environmentTextComponent("通常の案内", false).getStyle().getFont()),
                "前任落書きだけがかすれ文字へ分かれ通常環境文字と混ざらない");
    }

    private static void verifyTransferTimeline(Checker check) {
        check.expect(TransferFxTimeline.validDirection(TransferFxTimeline.ENTER_UNDERSTORY)
                        && TransferFxTimeline.validDirection(TransferFxTimeline.RETURN_OVERWORLD)
                        && !TransferFxTimeline.validDirection("invalid"),
                "転調FXの方向が往路・復路の2系統へ限定される");
        int enterDuration = TransferFxTimeline.durationFor(TransferFxTimeline.ENTER_UNDERSTORY);
        int returnDuration = TransferFxTimeline.durationFor(TransferFxTimeline.RETURN_OVERWORLD);
        check.expect(enterDuration >= 60 && returnDuration >= 45,
                "転調FXは黒画面の瞬間切替でなく読める長さを持つ");
        check.expect(TransferFxTimeline.intensity(0, enterDuration) == 0.0F
                        && TransferFxTimeline.intensity(enterDuration / 2, enterDuration) == 1.0F
                        && TransferFxTimeline.intensity(enterDuration, enterDuration) == 0.0F,
                "転調FX強度が0→1→0の時間軸を持つ");
        check.expect(TransferFxTimeline.fovScale(TransferFxTimeline.ENTER_UNDERSTORY, 1.0F) < 1.0D
                        && TransferFxTimeline.fovScale(TransferFxTimeline.RETURN_OVERWORLD, 1.0F) > 1.0D,
                "FOV差が往路の落下感と復路の開放感を分ける");
        check.expect(TransferFxTimeline.fogFarScale(1.0F) < 0.15F,
                "フォグがシェーダーOFFでも転調の一次手掛かりになる");
        check.expect(TransferFxTimeline.particleVelocityY(TransferFxTimeline.ENTER_UNDERSTORY) < 0.0F
                        && TransferFxTimeline.particleVelocityY(TransferFxTimeline.RETURN_OVERWORLD) > 0.0F,
                "粒子の上下方向で転移方向が分かる");
        check.expect(TransferFxTimeline.soundPitch(TransferFxTimeline.ENTER_UNDERSTORY)
                        != TransferFxTimeline.soundPitch(TransferFxTimeline.RETURN_OVERWORLD),
                "音高差で往路と復路を聞き分けられる");
        int overlay = TransferFxTimeline.overlayColor(TransferFxTimeline.ENTER_UNDERSTORY, 1.0F);
        check.expect((overlay >>> 24) > 0xA0,
                "転調オーバーレイが黒だけでなくノイズ幕を支える十分な強度を持つ");
    }

    private static void verifyTransferIntegration(Checker check, MinecraftServer server) {
        ServerLevel overworld = server.overworld();
        ServerLevel country = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        if (country == null) {
            check.expect(false, "国次元が存在する");
            return;
        }
        BinBindingsData bindings = overworld.getDataStorage().computeIfAbsent(BinBindingsData.factory(), "understory_bin_bindings");
        CompoundTag bindingsBefore = bindings.save(new CompoundTag(), overworld.registryAccess());
        ServerPlayer player = VerificationPlayers.realPlayer(overworld, "vs27_transfer");
        VerificationPlayers.CapturingPackets packets = VerificationPlayers.CapturingPackets.install(server, player);
        overworld.addNewPlayer(player);
        List<Path> temporaryPlayerFiles = List.of(
                server.getWorldPath(net.minecraft.world.level.storage.LevelResource.PLAYER_DATA_DIR).resolve(player.getUUID() + ".dat"),
                server.getWorldPath(net.minecraft.world.level.storage.LevelResource.PLAYER_STATS_DIR).resolve(player.getUUID() + ".json"),
                server.getWorldPath(net.minecraft.world.level.storage.LevelResource.PLAYER_ADVANCEMENTS_DIR).resolve(player.getUUID() + ".json"));
        List<BlockSnapshot> blocks = new ArrayList<>();
        BlockPos testBin = new BlockPos(3, overworld.getSeaLevel() + 2, 3);
        try {
            Optional<BinBindingsData.Binding> existing = bindings.findByBin(player.getUUID(), testBin.asLong());
            existing.ifPresent(binding -> snapshotBlock(country, blocks, BlockPos.of(binding.mouthPos())));

            var mouth = TransferService.enterBin(player, player.getUUID(), testBin, server);
            TransferFxPayload enterPayload = packets.lastTransferFx();
            check.expect(mouth.isPresent() && player.level().dimension().equals(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL),
                    "VS-03の往路転移が成立する");
            check.expect(enterPayload != null
                            && TransferFxTimeline.ENTER_UNDERSTORY.equals(enterPayload.direction())
                            && enterPayload.durationTicks() == TransferFxTimeline.ENTER_DURATION_TICKS,
                    "往路転移へenter_understoryの転調FXが接続される");
            mouth.flatMap(bindings::find).ifPresent(binding -> snapshotBlock(country, blocks, BlockPos.of(binding.mouthPos())));

            boolean returned = TransferService.enterVillageCommonBin(player, server, new BlockPos(0, 64, 0));
            TransferFxPayload returnPayload = packets.lastTransferFx();
            check.expect(returned && player.level().dimension().equals(Level.OVERWORLD),
                    "VS-03の復路転移が成立する");
            check.expect(returnPayload != null
                            && TransferFxTimeline.RETURN_OVERWORLD.equals(returnPayload.direction())
                            && returnPayload.durationTicks() == TransferFxTimeline.RETURN_DURATION_TICKS,
                    "復路転移へreturn_overworldの転調FXが接続される");
        } catch (Exception e) {
            check.expect(false, "転移FX接続検証が例外なく実行できる");
            TheUnderstory.LOGGER.warn("[VS-27] transfer integration verification failed", e);
        } finally {
            player.discard();
            for (Path file : temporaryPlayerFiles) {
                try {
                    Files.deleteIfExists(file);
                } catch (IOException ignored) {
                    // 検証後始末の失敗だけで本検証を落とさない。次回実行はUUIDランダムで隔離される。
                }
            }
            for (BlockSnapshot snapshot : blocks) {
                country.setBlock(snapshot.pos(), snapshot.state(), 3);
            }
            bindings.restoreFrom(bindingsBefore, overworld.registryAccess());
        }
    }

    private record BlockSnapshot(BlockPos pos, BlockState state) {
    }

    private static void snapshotBlock(ServerLevel level, List<BlockSnapshot> blocks, BlockPos pos) {
        if (blocks.stream().noneMatch(snapshot -> snapshot.pos().equals(pos))) {
            blocks.add(new BlockSnapshot(pos.immutable(), level.getBlockState(pos)));
        }
    }

    private static byte[] resourceBytes(String path) throws IOException {
        try (InputStream input = Vs27FontTransferFxVerification.class.getResourceAsStream(path)) {
            if (input == null) {
                return new byte[0];
            }
            return input.readAllBytes();
        }
    }

    private static String resourceText(String path) throws IOException {
        return new String(resourceBytes(path), StandardCharsets.UTF_8);
    }

    private static JsonObject resourceJson(String path) throws IOException {
        return JsonParser.parseString(resourceText(path)).getAsJsonObject();
    }

    private static double ttfSize(JsonObject fontJson) {
        for (var provider : fontJson.getAsJsonArray("providers")) {
            JsonObject object = provider.getAsJsonObject();
            if ("ttf".equals(object.get("type").getAsString())) {
                return object.get("size").getAsDouble();
            }
        }
        return 0.0;
    }

    private static boolean isTrueType(byte[] bytes) {
        return bytes.length > 4 && bytes[0] == 0x00 && bytes[1] == 0x01 && bytes[2] == 0x00 && bytes[3] == 0x00;
    }

    private static Font loadFont(byte[] bytes) throws Exception {
        return Font.createFont(Font.TRUETYPE_FONT, new ByteArrayInputStream(bytes));
    }

    private static boolean canDisplayAll(Font font, String text) {
        for (int i = 0; i < text.length(); i++) {
            if (!font.canDisplay(text.charAt(i))) {
                return false;
            }
        }
        return true;
    }


    private static String collectDisplayedJapaneseText() {
        StringBuilder text = new StringBuilder(IMPORTANT_TEXT);
        text.append('あ').append('か');
        for (var lore : UnderstoryContentManager.lorePages().values()) {
            text.append(lore.pageData().title()).append(lore.pageData().body());
            lore.pageData().pages().forEach(text::append);
        }
        for (var placement : UnderstoryContentManager.placements().values()) {
            if ("environment_text".equals(placement.type())) {
                placement.text().ifPresent(text::append);
            }
        }
        return text.toString();
    }

    private static String missingDisplayChars(Font font, String text) {
        StringBuilder missing = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (Character.isWhitespace(ch) || Character.isISOControl(ch)) {
                continue;
            }
            if (!font.canDisplay(ch) && missing.indexOf(String.valueOf(ch)) < 0) {
                missing.append(ch);
                if (missing.length() >= 24) {
                    break;
                }
            }
        }
        return missing.toString();
    }

    private static final class Checker {
        private int pass = 0;
        private int fail = 0;

        void expect(boolean condition, String label) {
            if (condition) {
                pass++;
                TheUnderstory.LOGGER.info("[VS-27] PASS: {}", label);
            } else {
                fail++;
                TheUnderstory.LOGGER.error("[VS-27] FAIL: {}", label);
            }
        }

        void finish(String name) {
            TheUnderstory.LOGGER.info("[UnderstoryVerify] {} verification end pass={} fail={}", name, pass, fail);
        }
    }
}
