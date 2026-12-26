package com.understory.verify;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.understory.TheUnderstory;
import com.understory.encounter.MolderMassEntity;
import com.understory.encounter.MoonWolfEntity;
import com.understory.item.UnderstoryItems;
import com.understory.moonlight.WaitingBeastEntity;
import com.understory.nomi.NomiEntity;
import com.understory.sound.AmbientAudioService;
import com.understory.sound.UnderstorySoundEvents;
import com.understory.worldgen.UnderstoryLevelStems;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import software.bernie.geckolib.animatable.GeoEntity;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** S2-05/VS-34 自動検証——音・字幕・本格モデル・UI/FX仕上げ。実行：-Dunderstory.vs34verify=true */
public final class Vs34PresentationPolishVerification {
    private static final List<String> REQUIRED_SOUND_IDS = List.of(
            "music_disc_harvest_song",
            "ui.page.turn", "ui.page.open", "ui.page.close", "ui.page.bind", "ui.notify.pickup",
            "world.bin.insert", "world.bin.lid", "world.bin.arrive", "world.invite.pop", "world.reforge.pickup",
            "world.foreign.noise", "world.foreign.echo", "world.remnant.warp", "world.moon.phase",
            "world.moonroot.open", "world.moonroot.close", "world.bell.kyoukai",
            "event.transit.close", "event.transit.break", "event.transit.land", "event.transit.open",
            "event.curtain.fall", "event.bell.great", "event.bell.final", "event.forge.final",
            "event.rescue.return", "event.silence.dome",
            "ambient.wave_raspy.bed", "ambient.forest_moon.bed", "ambient.beat.bed", "ambient.forge.bed",
            "mob.nomi.talk", "mob.beast.growl", "mob.wolf.howl", "mob.songstress.attack",
            "music.amb.00", "music.theme.01", "music.village",
            "music.boss.01.intro", "music.boss.01.loop", "music.boss.01.outro");
    private static boolean tickStarted;

    private Vs34PresentationPolishVerification() {
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        if (!Boolean.parseBoolean(System.getProperty("understory.vs34verify", "false")) || tickStarted) {
            return;
        }
        if (event.getServer().getTickCount() < 45) {
            return;
        }
        tickStarted = true;
        run(event.getServer());
    }

    private static void run(MinecraftServer server) {
        VerificationChecker check = new VerificationChecker("VS-34", VerificationChecker.Style.STATUS_THEN_LABEL_ERROR);
        ServerLevel level = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        try {
            verifySoundRegistryAndJson(check);
            verifyAudioAssets(check);
            verifyLicenseLedger(check);
            verifyAmbientController(check, level);
            verifyModelAssetsAndEntities(check, level);
            verifyUiAndFxContract(check);
        } catch (Exception e) {
            check.expect(false, "検証で例外が発生しない");
            TheUnderstory.LOGGER.error("[VS-34] verification exception", e);
        } finally {
            AmbientAudioService.clearVerificationReservations();
            com.understory.music.MusicDirectionService.clearVerificationState();
        }
        check.finish("vs34");
    }

    private static void verifySoundRegistryAndJson(VerificationChecker check) throws Exception {
        JsonObject sounds = resourceJson("/assets/understory/sounds.json");
        JsonObject lang = resourceJson("/assets/understory/lang/ja_jp.json");
        boolean registry = true;
        boolean json = true;
        boolean subtitles = true;
        boolean files = true;
        for (String id : REQUIRED_SOUND_IDS) {
            ResourceLocation location = ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, id);
            registry &= BuiltInRegistries.SOUND_EVENT.containsKey(location);
            if (!sounds.has(id)) {
                json = false;
                continue;
            }
            JsonObject entry = sounds.getAsJsonObject(id);
            if (!entry.has("sounds") || entry.getAsJsonArray("sounds").isEmpty()) {
                json = false;
                continue;
            }
            String name = entry.getAsJsonArray("sounds").get(0).getAsJsonObject().get("name").getAsString();
            String path = name.substring("understory:".length()) + ".ogg";
            files &= resourceBytes("/assets/understory/sounds/" + path).length > 100;
            if (entry.has("subtitle")) {
                subtitles &= lang.has(entry.get("subtitle").getAsString());
            }
        }
        check.expect(registry, "docs/19へ接続する39種のSoundEventが登録される");
        check.expect(json, "sounds.jsonが全SoundEventへ実音ファイルを割り当てる");
        check.expect(files, "sounds.jsonが指すoggがすべて同梱される");
        check.expect(subtitles, "意味を持つ音に日本語字幕キーがある");
        check.expect(sounds.getAsJsonObject("music_disc_harvest_song").get("category").getAsString().equals("record")
                        && sounds.getAsJsonObject("music.amb.00").get("category").getAsString().equals("music")
                        && sounds.getAsJsonObject("event.curtain.fall").get("category").getAsString().equals("ambient"),
                "レコード・楽曲・共有演出が正しい音量カテゴリへ分かれる");
        check.expect(sounds.getAsJsonObject("ui.page.turn").get("category").getAsString().equals("player")
                        && !sounds.getAsJsonObject("ui.page.turn").get("category").getAsString().equals("record"),
                "必須SEはRECORDカテゴリへ逃がさない");
    }

    private static void verifyAudioAssets(VerificationChecker check) throws Exception {
        Path root = repoRoot();
        check.expect(root != null, "検証がリポジトリ内の音素材を直接読める");
        if (root == null) {
            return;
        }
        Path script = root.resolve("scripts/generate_audio_assets.py");
        check.expect(Files.isRegularFile(script), "音素材の再現手続きがscripts/generate_audio_assets.pyへ残る");
        if (!Files.isRegularFile(script)) {
            return;
        }
        String source = Files.readString(script, StandardCharsets.UTF_8);
        Pattern assetPattern = Pattern.compile("\\(\"([^\"]+\\.ogg)\",\\s*(mono_asset|stereo_asset)");
        Matcher matcher = assetPattern.matcher(source);
        Map<String, String> wrappers = new HashMap<>();
        while (matcher.find()) {
            wrappers.put(matcher.group(1), matcher.group(2));
        }
        check.expect(wrappers.size() >= 39, "39種以上の音素材が決定的生成対象として宣言される");
        boolean exists = true;
        boolean channels = true;
        boolean durations = true;
        boolean nonSilent = true;
        int checked = 0;
        for (Map.Entry<String, String> asset : wrappers.entrySet()) {
            Path file = root.resolve("mod/src/main/resources/assets/understory/sounds").resolve(asset.getKey());
            if (!Files.isRegularFile(file)) {
                exists = false;
                continue;
            }
            AudioProbe probe = probeAudio(file);
            checked++;
            int expectedChannels = "mono_asset".equals(asset.getValue()) ? 1 : 2;
            channels &= probe.channels() == expectedChannels;
            durations &= probe.durationSeconds() > 0.08D;
            if (asset.getKey().startsWith("ambient/")) {
                durations &= probe.durationSeconds() >= 10.0D;
            }
            if (asset.getKey().startsWith("music/") || asset.getKey().startsWith("music_disc/")) {
                // intro/outro stemは接続用の短い素材が正義（docs/80 §7.1）——40秒縛りはloop・全曲へ限定する
                boolean stem = asset.getKey().endsWith("_intro.ogg") || asset.getKey().endsWith("_outro.ogg");
                // reading loopは書物を読む短い時間へ寄せた24-40秒が正義（docs/80 §12）——40秒縛りは探索/boss楽曲へ限定する
                boolean reading = asset.getKey().startsWith("music/reading_");
                durations &= probe.durationSeconds() >= (stem ? 2.0D : reading ? 24.0D : 40.0D);
            }
            nonSilent &= probe.rmsDb() > -60.0D;
        }
        check.expect(exists, "生成対象のoggがすべて実ファイルとして存在する");
        check.expect(channels, "定位SEはmono、UI/楽曲/環境床は指定どおりmono/stereoになる");
        check.expect(durations, "SE・環境床・楽曲が無音に近い長さへ潰れない");
        check.expect(nonSilent, "生成音はすべて実際に波形を持つ");
        check.expect(checked == wrappers.size(), "生成対象のすべてをffprobe/ffmpegで検査できる");
    }

    private static void verifyLicenseLedger(VerificationChecker check) throws Exception {
        Path root = repoRoot();
        if (root == null) {
            check.expect(false, "音素材権利台帳を検証できる");
            return;
        }
        String ledger = Files.readString(root.resolve("LICENSES-AUDIO.md"), StandardCharsets.UTF_8);
        String[] lines = ledger.split("\\R");
        boolean firstRowsConfirmed = true;
        int confirmed = 0;
        for (String line : lines) {
            if (!line.startsWith("| ") || line.contains("素材（仮称")) {
                continue;
            }
            String[] cells = line.split("\\|");
            if (cells.length < 6) {
                continue;
            }
            String number = cells[1].trim();
            if (!number.matches("\\d+")) {
                continue;
            }
            confirmed++;
            if (Integer.parseInt(number) <= 34 && line.contains("未制作")) {
                firstRowsConfirmed = false;
            }
        }
        check.expect(firstRowsConfirmed, "P0を含む実装済み34件が権利台帳で未制作のまま残らない");
        check.expect(confirmed >= 34, "P0 17件と第1章接続音17件が権利台帳へ行化される");
        check.expect(ledger.contains("scripts/generate_audio_assets.py") && ledger.contains("外部素材なし"),
                "音素材の出所がプロジェクト内手続き合成として追跡できる");
    }

    private static void verifyAmbientController(VerificationChecker check, ServerLevel level) {
        if (level == null) {
            check.expect(false, "環境床検証のため国次元が存在する");
            return;
        }
        ServerPlayer player = VerificationPlayers.realPlayer(level, "vs34_audio");
        try {
            player.setPos(0.0D, 64.0D, 0.0D);
            AmbientAudioService.tickPlayerForVerification(player, level, 1_000L);
            net.minecraft.sounds.SoundEvent first = packets(player).lastSoundEvent();
            check.expect(first == UnderstorySoundEvents.AMBIENT_WAVE_RASPY_BED.get(),
                    "漂着浜では波の環境床がサーバー主導で鳴る");
            com.understory.music.MusicDirectionService.clearVerificationState();
            com.understory.music.MusicDirectionService.bringForwardExplorationCandidateForVerification(player.getUUID(), 1_000L);
            com.understory.music.MusicDirectionService.tickPlayerForVerification(player, level, 1_200L);
            com.understory.network.MusicDirectionSyncPayload direction = packets(player).lastMusicDirection();
            ResourceLocation amb00 = ResourceLocation.fromNamespaceAndPath("understory", "amb00");
            check.expect(direction != null && direction.trackId().isPresent() && direction.trackId().get().equals(amb00),
                    "初回の間欠楽曲episodeがdirection payloadでMU-AMB-00へ進む");
            check.expect(direction != null && direction.sceneOrdinal() == com.understory.music.MusicDirectionService.Scene.EXPLORATION.ordinal(),
                    "探索episodeのsceneがEXPLORATIONで送られる");
            player.setPos(300.0D, 66.0D, 20.0D);
            AmbientAudioService.clearVerificationReservations();
            AmbientAudioService.tickPlayerForVerification(player, level, 2_000L);
            check.expect(packets(player).lastSoundEvent() == UnderstorySoundEvents.AMBIENT_FOREST_MOON_BED.get(),
                    "月の林では森の環境床へ切り替わる");
            check.expect(AmbientAudioService.hasMusicReservation(player.getUUID()),
                    "環境床の予約がプレイヤー単位で保持される");
        } finally {
            player.discard();
            AmbientAudioService.clearVerificationReservations();
            com.understory.music.MusicDirectionService.clearVerificationState();
        }
    }

    private static void verifyModelAssetsAndEntities(VerificationChecker check, ServerLevel level) throws Exception {
        boolean geoEntity = GeoEntity.class.isAssignableFrom(NomiEntity.class)
                && GeoEntity.class.isAssignableFrom(WaitingBeastEntity.class)
                && GeoEntity.class.isAssignableFrom(MoonWolfEntity.class)
                && GeoEntity.class.isAssignableFrom(MolderMassEntity.class);
        check.expect(geoEntity, "ノミ・待ち伏せる獣・月欠狼・没腐塊がGeoEntityへ統一される");
        for (String name : List.of("nomi", "waiting_beast", "moon_wolf", "molder_mass")) {
            JsonObject geo = resourceJson("/assets/understory/geo/entity/" + name + ".geo.json");
            JsonObject animation = resourceJson("/assets/understory/animations/entity/" + name + ".animation.json");
            byte[] texture = resourceBytes("/assets/understory/textures/entity/" + name + ".png");
            check.expect(geo.toString().contains("\"bones\"") && animation.toString().contains("\"animations\""),
                    name + "のGeoモデルとアニメーションJSONが読める");
            check.expect(texture.length > 100, name + "の専用テクスチャが同梱される");
            BufferedImage image = ImageIO.read(new java.io.ByteArrayInputStream(texture));
            Set<Integer> colors = new HashSet<>();
            for (int y = 0; y < image.getHeight(); y += 2) {
                for (int x = 0; x < image.getWidth(); x += 2) {
                    colors.add(image.getRGB(x, y));
                }
            }
            check.expect(image.getWidth() == 128 && image.getHeight() == 128 && colors.size() > 24,
                    name + "のテクスチャが128x128で単色仮置きへ戻らない");
            check.expect(!hasUvOverlap(geo), name + "のcube UV占有域が重ならない");
        }
        String nomiGeo = resourceText("/assets/understory/geo/entity/nomi.geo.json");
        String wolfGeo = resourceText("/assets/understory/geo/entity/moon_wolf.geo.json");
        String beastAnim = resourceText("/assets/understory/animations/entity/waiting_beast.animation.json");
        String massGeo = resourceText("/assets/understory/geo/entity/molder_mass.geo.json");
        check.expect(nomiGeo.contains("scrap_a") && nomiGeo.contains("thread_tail"),
                "ノミが紙片・糸尻尾を持つ独自形状になる");
        check.expect(wolfGeo.contains("moon_shards") && wolfGeo.contains("mane"),
                "月欠狼が背の月欠片と鬣を持つ独自形状になる");
        check.expect(beastAnim.contains("animation.waiting_beast.windup") && beastAnim.contains("animation.waiting_beast.attack"),
                "待ち伏せる獣に予備・攻撃の状態アニメーションがある");
        check.expect(massGeo.contains("paper_shard_a") && massGeo.contains("paper_fold_c")
                        && massGeo.contains("plank_c") && massGeo.contains("lost_red_thread")
                        && massGeo.contains("lip_left") && massGeo.contains("lip_right"),
                "没腐塊が紙片・糸・板材の混ざった塊へ強化される");
        check.expect(headIsForward(resourceJson("/assets/understory/geo/entity/waiting_beast.geo.json"))
                        && headIsForward(resourceJson("/assets/understory/geo/entity/moon_wolf.geo.json")),
                "四足獣の頭がモデル前方-Z側へあり後ろ向き歩行へならない");

        if (level != null) {
            NomiEntity nomi = new NomiEntity(com.understory.foreign.UnderstoryEntities.NOMI.get(), level);
            WaitingBeastEntity beast = new WaitingBeastEntity(com.understory.foreign.UnderstoryEntities.WAITING_BEAST.get(), level);
            MoonWolfEntity wolf = new MoonWolfEntity(com.understory.foreign.UnderstoryEntities.MOON_WOLF.get(), level);
            MolderMassEntity mass = new MolderMassEntity(com.understory.foreign.UnderstoryEntities.MOLDER_MASS.get(), level);
            check.expect(nomi.getAnimatableInstanceCache() != null && beast.getAnimatableInstanceCache() != null
                            && wolf.getAnimatableInstanceCache() != null && mass.getAnimatableInstanceCache() != null,
                    "4種のGeckoLibアニメーションキャッシュが実体生成時に作られる");
            check.expect(beast.clientState() == 0 && wolf.clientPresentationState() == 0,
                    "獣・狼のアニメーション状態がEntityData初期値で同期可能になる");
            nomi.discard();
            beast.discard();
            wolf.discard();
            mass.discard();
        }
    }

    private static void verifyUiAndFxContract(VerificationChecker check) throws Exception {
        byte[] forgeTexture = resourceBytes("/assets/understory/textures/gui/container/salvage_forge.png");
        byte[] namingTexture = resourceBytes("/assets/understory/textures/gui/container/naming_stand.png");
        check.expect(forgeTexture.length > 500 && namingTexture.length > 500,
                "拾得鍛錬台・命名台がvanillaUI借りでなく専用テクスチャを持つ");
        BufferedImage forge = ImageIO.read(new java.io.ByteArrayInputStream(forgeTexture));
        // vanillaのblitはtexture canvasを256x256と仮定するため、container textureは
        // 176x166の内容を256x256 canvasの左上へ載せる（Issue #584）。canvas sizeをここで固定する。
        check.expect(forge.getWidth() == 256 && forge.getHeight() == 256,
                "容器UIテクスチャがvanilla blit前提の256x256 canvasへ収まる");
        check.expect((forge.getRGB(200, 200) >>> 24) == 0,
                "176x166の描画内容はcanvas左上へ載り右下は透明のまま");
        int paper = forge.getRGB(90, 20) & 0xFFFFFF;
        int gilt = forge.getRGB(4, 4) & 0xFFFFFF;
        check.expect(paper == 0xE6E1D3 && gilt == 0x8F7B4F,
                "容器UIがdocs/18のui_paper/ui_giltトークンを使う");
        byte[] recordTexture = resourceBytes("/assets/understory/textures/item/scratched_record_harvest.png");
        String recordModel = resourceText("/assets/understory/models/item/scratched_record_harvest.json");
        check.expect(recordTexture.length > 100 && recordModel.contains("understory:item/scratched_record_harvest")
                        && !recordModel.contains("minecraft:item/music_disc_11"),
                "かすれたレコードがvanilla disc 11借用でなく専用テクスチャを持つ");
        String namingModel = resourceText("/assets/understory/models/block/naming_stand.json");
        check.expect(!namingModel.contains("minecraft:block/anvil")
                        && namingModel.contains("understory:block/naming_stand_top")
                        && namingModel.contains("understory:block/naming_paper")
                        && namingModel.contains("\"uv\": [0, 0, 16, 16]"),
                "名付けの台がvanilla anvil parentでなく低い祭壇の専用モデルを持つ");
        String[] carryItems = {"picking_basket", "salvage_pouch", "salvage_pouch_large", "salvage_pouch_expanded"};
        byte[][] carryTextures = new byte[carryItems.length][];
        boolean carryModelsAreDedicated = true;
        for (int i = 0; i < carryItems.length; i++) {
            String itemModel = resourceText("/assets/understory/models/item/" + carryItems[i] + ".json");
            carryModelsAreDedicated &= itemModel.contains("understory:item/" + carryItems[i])
                    && !itemModel.contains("minecraft:item/bundle");
            carryTextures[i] = resourceBytes("/assets/understory/textures/item/" + carryItems[i] + ".png");
        }
        check.expect(carryModelsAreDedicated
                        && carryTextures[0].length > 100 && carryTextures[1].length > 100
                        && carryTextures[2].length > 100 && carryTextures[3].length > 100,
                "携行品4種がvanilla bundle借りでなく専用textureを持つ");
        check.expect(!java.util.Arrays.equals(carryTextures[0], carryTextures[1])
                        && !java.util.Arrays.equals(carryTextures[1], carryTextures[2])
                        && !java.util.Arrays.equals(carryTextures[1], carryTextures[3])
                        && !java.util.Arrays.equals(carryTextures[2], carryTextures[3]),
                "携行品4種が色違いだけでなく形の異なるtextureになる");

        Path root = repoRoot();
        if (root == null) {
            check.expect(false, "UI/FXソース契約を検証できる");
            return;
        }
        String book = readSource(root, "mod/src/main/java/com/understory/client/UnderstoryBookScreen.java");
        String ending = readSource(root, "mod/src/main/java/com/understory/client/EndingScreen.java");
        String transfer = readSource(root, "mod/src/main/java/com/understory/client/TransferFxClient.java");
        String hooks = readSource(root, "mod/src/main/java/com/understory/client/UnderstoryAudioClientHooks.java");
        String screens = readSource(root, "mod/src/main/java/com/understory/client/screens/NamingStandScreen.java")
                + readSource(root, "mod/src/main/java/com/understory/client/screens/SalvageForgeScreen.java");
        check.expect(book.contains("UnderstoryFonts.body") && book.contains("UI_PAGE_TURN") && book.contains("drawBinding"),
                "書物fallback画面が本文フォント・頁音・綴じ目を一体で持つ");
        check.expect(ending.contains("drawIncompleteCircle") && ending.contains("drawSeal") && ending.contains("UnderstoryFonts.body"),
                "結末画面が不完全な円・朱印・本文フォントで読める");
        check.expect(transfer.contains("fragmentColor") && transfer.contains("tearHalf") && transfer.contains("EVENT_TRANSIT_CLOSE"),
                "転移FXが向き差・紙片・4連転移音を持つ");
        check.expect(hooks.contains("SelectMusicEvent") && hooks.contains("event.setMusic(null)")
                        && hooks.contains("onSelectMusic"),
                "国次元内でバニラ音楽を選択段階で抑制しSEを潰さない（MUS-01でSelectMusicEventへ移行）");
        check.expect(screens.contains("salvage_forge.png") && screens.contains("naming_stand.png")
                        && !screens.contains("textures/gui/container/smithing.png")
                        && !screens.contains("textures/gui/container/anvil.png"),
                "鍛錬・命名UIがvanilla smithing/anvilテクスチャへ戻らない");
        check.expect(readSource(root, "mod/src/main/java/com/understory/client/EndingClientHooks.java").contains("blackoutStartedAt"),
                "結末暗転が全面黒でなく閉じる幕として進行する");
    }

    private static boolean headIsForward(JsonObject geo) {
        Double headZ = null;
        Double bodyZ = null;
        for (var geometry : geo.getAsJsonArray("minecraft:geometry")) {
            for (var boneElement : geometry.getAsJsonObject().getAsJsonArray("bones")) {
                JsonObject bone = boneElement.getAsJsonObject();
                if (!bone.has("cubes")) {
                    continue;
                }
                for (var cubeElement : bone.getAsJsonArray("cubes")) {
                    JsonObject cube = cubeElement.getAsJsonObject();
                    double z = cube.getAsJsonArray("origin").get(2).getAsDouble()
                            + cube.getAsJsonArray("size").get(2).getAsDouble() * 0.5D;
                    if ("head".equals(bone.get("name").getAsString())) {
                        headZ = headZ == null ? z : Math.min(headZ, z);
                    }
                    if ("body".equals(bone.get("name").getAsString())) {
                        bodyZ = bodyZ == null ? z : Math.max(bodyZ, z);
                    }
                }
            }
        }
        return headZ != null && bodyZ != null && headZ < bodyZ;
    }

    private static boolean hasUvOverlap(JsonObject geo) {
        java.util.List<double[]> regions = new java.util.ArrayList<>();
        for (var geometry : geo.getAsJsonArray("minecraft:geometry")) {
            for (var boneElement : geometry.getAsJsonObject().getAsJsonArray("bones")) {
                JsonObject bone = boneElement.getAsJsonObject();
                if (!bone.has("cubes")) {
                    continue;
                }
                for (var cubeElement : bone.getAsJsonArray("cubes")) {
                    JsonObject cube = cubeElement.getAsJsonObject();
                    var uv = cube.getAsJsonArray("uv");
                    var size = cube.getAsJsonArray("size");
                    double sx = size.get(0).getAsDouble();
                    double sy = size.get(1).getAsDouble();
                    double sz = size.get(2).getAsDouble();
                    double u = uv.get(0).getAsDouble();
                    double v = uv.get(1).getAsDouble();
                    regions.add(new double[]{u, v, u + 2.0D * (sx + sz), v + sy + sz});
                }
            }
        }
        for (int i = 0; i < regions.size(); i++) {
            for (int j = i + 1; j < regions.size(); j++) {
                double[] a = regions.get(i);
                double[] b = regions.get(j);
                if (Math.max(a[0], b[0]) < Math.min(a[2], b[2])
                        && Math.max(a[1], b[1]) < Math.min(a[3], b[3])) {
                    return true;
                }
            }
        }
        return false;
    }

    private static VerificationPlayers.CapturingPackets packets(ServerPlayer player) {
        return (VerificationPlayers.CapturingPackets) player.connection;
    }

    private record AudioProbe(int channels, double durationSeconds, double rmsDb) {
    }

    private static AudioProbe probeAudio(Path file) throws Exception {
        String probe = run(List.of("ffprobe", "-v", "error", "-show_entries", "stream=channels:format=duration",
                "-of", "csv=p=0", file.toString()), false);
        int channels = -1;
        double duration = -1.0D;
        for (String line : probe.split("\\R")) {
            if (channels < 0 && line.trim().matches("\\d+")) {
                channels = Integer.parseInt(line.trim());
            } else if (duration < 0.0D && line.trim().matches("\\d+(\\.\\d+)?")) {
                duration = Double.parseDouble(line.trim());
            }
        }
        String ffmpeg = run(List.of("ffmpeg", "-hide_banner", "-i", file.toString(), "-af",
                "astats=measure_overall=RMS_level:measure_perchannel=none", "-f", "null", "-"), true);
        Matcher rms = Pattern.compile("RMS level dB:\\s*(-?\\d+(?:\\.\\d+)?)").matcher(ffmpeg);
        double rmsDb = rms.find() ? Double.parseDouble(rms.group(1)) : -999.0D;
        return new AudioProbe(channels, duration, rmsDb);
    }

    private static String run(List<String> command, boolean useStderr) throws Exception {
        Process process = new ProcessBuilder(command).start();
        byte[] out = process.getInputStream().readAllBytes();
        byte[] err = process.getErrorStream().readAllBytes();
        process.waitFor();
        return new String(useStderr ? err : out, StandardCharsets.UTF_8);
    }

    private static Path repoRoot() {
        Path current = Path.of(System.getProperty("user.dir")).toAbsolutePath();
        for (int i = 0; i < 8 && current != null; i++) {
            if (Files.isDirectory(current.resolve("mod/src/main/resources")) && Files.isRegularFile(current.resolve("LICENSES-AUDIO.md"))) {
                return current;
            }
            current = current.getParent();
        }
        return null;
    }

    private static String readSource(Path root, String relative) throws Exception {
        return Files.readString(root.resolve(relative), StandardCharsets.UTF_8);
    }

    private static JsonObject resourceJson(String path) throws Exception {
        return JsonParser.parseString(resourceText(path)).getAsJsonObject();
    }

    private static String resourceText(String path) throws Exception {
        return new String(resourceBytes(path), StandardCharsets.UTF_8);
    }

    private static byte[] resourceBytes(String path) throws Exception {
        try (InputStream stream = Vs34PresentationPolishVerification.class.getResourceAsStream(path)) {
            if (stream == null) {
                return new byte[0];
            }
            return stream.readAllBytes();
        }
    }
}
