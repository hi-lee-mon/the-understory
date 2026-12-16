package com.understory.verify;

import com.understory.TheUnderstory;
import com.understory.attachment.PlayerDiscards;
import com.understory.attachment.PlayerNomiState;
import com.understory.attachment.UnderstoryAttachments;
import com.understory.attachment.PlayerPrologueState;
import com.understory.block.UnderstoryBlocks;
import com.understory.content.ContentDefinitions.PlacementDefinition;
import com.understory.content.ReefLayoutDefinitions.LayoutAnchor;
import com.understory.content.ReefLayoutDefinitions.Position;
import com.understory.content.ReefLayoutDefinitions.ReefLayoutDefinition;
import com.understory.content.UnderstoryContentManager;
import com.understory.item.OriginData;
import com.understory.item.UnderstoryDataComponents;
import com.understory.item.UnderstoryItems;
import com.understory.nomi.NomiService;
import com.understory.prologue.PrologueService;
import com.understory.salvage.ContentPlacementData;
import com.understory.salvage.ContentPlacementService;
import com.understory.salvage.SalvageObjectData;
import com.understory.salvage.SalvageObjectEntity;
import com.understory.salvage.SalvagePickupService;
import com.understory.transfer.BinBindingsData;
import com.understory.transfer.TransferService;
import com.understory.transfer.VillageCommonBinService;
import com.understory.trashbin.L2TrashBinBlockEntity;
import com.understory.worldgen.UnderstoryLevelStems;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.WrittenBookContent;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** VS-20 自動検証——序章体験骨格。実行：-Dunderstory.vs20verify=true */
public final class Vs20PrologueVerification {
    private static final List<String> ROUTE = List.of(
            "landing_point", "nomi_seat_rock", "tidepool_scatter", "communal_heap",
            "predecessor_shore", "stagnant_hollow", "scenic_cape");
    private static final List<String> BOOKS = List.of(
            "chapter01/drift_beach/tx00_f01_moon_picture", "chapter01/drift_beach/tx00_f02_unaddressed_letter", "chapter01/drift_beach/tx00_f03_festival_ticket",
            "chapter01/drift_beach/tx00_f04_work_log", "chapter01/drift_beach/tx00_f05_song_verse", "chapter01/drift_beach/tx00_f06_design_note");
    private static final List<String> GRAFFITI = List.of(
            "chapter01/drift_beach/tx00_grf01_return_note", "chapter01/drift_beach/tx00_grf02_do_not_lose_bin", "chapter01/drift_beach/tx00_grf03_same_discard_gather",
            "chapter01/drift_beach/tx00_grf04_toward_lights", "chapter01/drift_beach/tx00_grf05_hollow_warning");
    private static final Map<String, List<String>> EXPECTED_PAGES = Map.of(
            "understory:prologue_f01_moon_picture", List.of(
                    "むかし、木に、ひとつだけ実がなりました。",
                    "「まんまるの月の夜に、摘みに来る人が来るよ。」　木は、そう言われました。",
                    "けれど、月は、その夜を、ずっと忘れたまま。　実は今日も、かたいままです。"),
            "understory:prologue_f02_unaddressed_letter", List.of(
                    "宛名：——（ここだけ、紙がすり切れて読めない）　拝啓　誰に書こうとしたのかを、今は思い出せません。それでも、書くことはやめませんでした。",
                    "読んでくださった方へ。　どなたかが読むなら、この手紙は届いています。どなたも読まなければ——まだ、届いていません。どちらか、教えてください。"),
            "understory:prologue_f03_festival_ticket", List.of(
                    "〔半券〕祭りの入場券——半券。　（裏に小さく）ご案内：本公演は延期となりました。",
                    "（台本の一部——上角が欠けている）　歌い手「客席は、まだ？」　合図係「空っぽ、だね。」　歌い手「じゃあ、もう一度。——『せーの』」",
                    "（ト書き：開幕の合図だけが、くり返し鳴る）"),
            "understory:prologue_f04_work_log", List.of(
                    "—月—日　晴　坑道、深部を測る。筋は細いが、まだ続いている。　公の棚の発注は、また棚上げ。——来週に持ち越し。",
                    "—月—日　公の発注：本日も入らず。　私的な打ち物は一件仕上げた。誰のものでもない、小さな金具。　（次頁以降、紙が失われている）"),
            "understory:prologue_f05_song_verse", List.of(
                    "——聞こえますか。　届かなかった鐘の音を、ひとつぶん、　ここに置いてゆきます。　——聞こえますか。　あなたの隣に、歌を置いてゆきます。　返事のかわりに、目覚めてください。"),
            "understory:prologue_f06_design_note", List.of(
                    "案：入口の箱　・箱は両側に口を持つものとする。　・入る者は、自分の箱から入ること。　・返礼は、届きしだい箱に入れて返すものとする。",
                    "案：淀みの窪地　・届かなかったものは、窪地へ置く。　・窪地は増やさない。——滲むことは、止められない。　（補遺：本件は——）［以下かすれて読めない］"));
    // TX-00-FLV01：淀みの窪地の「届かなかった物」7品——説明文はdocs/52の正典一字一句どおり。
    private static final Map<String, String[]> EXPECTED_HOLLOW_FLAVOR = Map.of(
            "chapter01/drift_beach/hollow_unaddressed_parcel", new String[]{"understory:unaddressed_parcel", "宛名の書かれていない包み。結び目は、一度も解かれていない。"},
            "chapter01/drift_beach/hollow_named_hoe", new String[]{"understory:named_hoe", "柄に『たねまき』と刻まれた鍬。畑には届かなかった。"},
            "chapter01/drift_beach/hollow_letter_bundle", new String[]{"understory:letter_bundle", "何通かを糸で綴じた手紙の束。いちばん上の宛名は、滲んで読めない。"},
            "chapter01/drift_beach/hollow_single_shoe", new String[]{"understory:single_shoe", "片方だけ打ち上げられた靴。もう片方は、まだどこかを流れている。"},
            "chapter01/drift_beach/hollow_small_keepsake_box", new String[]{"understory:small_keepsake_box", "『大切なもの』とだけ書かれた小箱。中身は、まだ誰にも開けられていない。"},
            "chapter01/drift_beach/hollow_worn_farm_tool", new String[]{"understory:worn_farm_tool", "柄の握りだけが、誰かの形に減っている。畑仕事をしていた人の道具。"},
            "chapter01/drift_beach/hollow_stagnant_dregs", new String[]{"understory:stagnant_dregs", "沈んで固まった滓。届かなかったものたちの、底の色。"});

    private static final Map<String, String> EXPECTED_GRAFFITI = Map.of(
            "chapter01/drift_beach/tx00_grf01_return_note", "次の者へ——　帰りは、自分の箱の口からだ。　口は浜に残る。持ち去ると、閉まる。",
            "chapter01/drift_beach/tx00_grf02_do_not_lose_bin", "箱を見失うな。　見える箱は、帰りの口だ。　分からなくなったら、打ち上がった浜に戻れ。",
            "chapter01/drift_beach/tx00_grf03_same_discard_gather", "気づいたことを書く。　紙は紙のほうへ、鉄は鉄のほうへ集まる。　同じ捨て方の物は、同じ場所に集まる——理由は分からない。",
            "chapter01/drift_beach/tx00_grf04_toward_lights", "迷ったら、灯りのある方へ。　その先に、人の集う場所がある。　おれは、そこへ向かう。",
            "chapter01/drift_beach/tx00_grf05_hollow_warning", "気をつけろ——窪地の物は淀んでいる。　長く淀んだものは、動き出す。　おれも、ひとつ置いていった。");
    private static final BlockPos TEST_BIN = new BlockPos(6200, 80, 6200);
    private static final BlockPos TEST_MOUTH = new BlockPos(6204, 65, 6200);

    private static boolean tickStarted = false;
    private static Map<Long, Boolean> forcedBefore = new HashMap<>();

    private Vs20PrologueVerification() {
    }

    public static void onServerStarted(ServerStartedEvent event) {
        if (!Boolean.parseBoolean(System.getProperty("understory.vs20verify", "false"))) {
            return;
        }
        ServerLevel level = event.getServer().getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        if (level != null) {
            forcedBefore = forceBeachChunks(level);
        }
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        if (!Boolean.parseBoolean(System.getProperty("understory.vs20verify", "false")) || tickStarted) {
            return;
        }
        if (event.getServer().getTickCount() < 20) {
            return;
        }
        tickStarted = true;
        runVerification(event.getServer());
    }

    private static void runVerification(MinecraftServer server) {
        VerificationChecker check = new VerificationChecker("VS-20", VerificationChecker.Style.LABEL_THEN_STATUS_INFO);
        ServerLevel country = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        ServerLevel overworld = server.overworld();
        if (country == null) {
            check.expect(false, "国次元が存在する");
            finish(server, check);
            return;
        }
        ContentPlacementData placementData = ContentPlacementService.placementData(server);
        CompoundTag placementsBefore = placementData.save(new CompoundTag(), overworld.registryAccess());
        BinBindingsData bindings = overworld.getDataStorage().computeIfAbsent(BinBindingsData.factory(), "understory_bin_bindings");
        CompoundTag bindingsBefore = bindings.save(new CompoundTag(), overworld.registryAccess());
        Map<BlockPos, BlockState> binBlocksBefore = snapshotBinArea(overworld);
        List<ServerPlayer> players = new ArrayList<>();
        try {
            TestPlacementIsolation.expectVs35ProbesInactive(check, country);
            prepareIsolatedPlacements(country, placementData);
            verifyDefinitions(check);
            materializeAll(check, country);
            verifyRoute(check, country);
            verifyObjectsAndTexts(check, server, country, players);
            verifySmallChoiceAndVillageReturn(check, server, country, players);
            verifyOwnMouthReturn(check, server, country, overworld, bindings, players);
            verifyBoxLossFallbackGuidance(check, server, country, overworld, bindings, players);
            verifyNomiQuestionResponse(check, server, country, players);
        } catch (Exception e) {
            check.expect(false, "検証で例外が発生しない");
            TheUnderstory.LOGGER.error("[VS-20] verification exception", e);
        } finally {
            try {
                for (ServerPlayer player : players) {
                    player.discard();
                }
                removePrologueEntities(country);
                placementData.restoreFrom(placementsBefore, overworld.registryAccess());
                bindings.restoreFrom(bindingsBefore, overworld.registryAccess());
                restoreBinArea(overworld, binBlocksBefore);
                restoreForcedChunks(country, forcedBefore);
            } catch (Exception e) {
                check.expect(false, "検証状態を復元できる");
                TheUnderstory.LOGGER.error("[VS-20] restore exception", e);
            }
        }
        finish(server, check);
    }

    private static void verifyDefinitions(VerificationChecker check) {
        int molder = 0;
        int improvised = 0;
        int books = 0;
        int graffiti = 0;
        int rune = 0;
        for (Map.Entry<ResourceLocation, PlacementDefinition> entry : UnderstoryContentManager.placements().entrySet()) {
            String path = entry.getKey().getPath();
            if (!path.startsWith("chapter01/drift_beach/")) {
                continue;
            }
            if (path.startsWith("chapter01/drift_beach/molder_material_")) {
                molder++;
            } else if (path.startsWith("chapter01/drift_beach/improvised_")) {
                improvised++;
            } else if (BOOKS.contains(path)) {
                books++;
            } else if (GRAFFITI.contains(path)) {
                graffiti++;
            } else if ("chapter01/drift_beach/tx00_cip01_rune_fragment".equals(path)) {
                rune++;
            }
        }
        check.expect(molder == 6, "没素材が5〜8個の範囲で6個配置される");
        check.expect(improvised == 3, "即興武装素材が3〜4点の範囲で3点配置される");
        check.expect(books == 6 && graffiti == 5 && rune == 1, "漂着文書6篇・落書き5点・幻想文字かけら1が配置定義される");
        for (Map.Entry<String, List<String>> entry : EXPECTED_PAGES.entrySet()) {
            var lore = UnderstoryContentManager.lorePage(ResourceLocation.parse(entry.getKey()));
            check.expect(lore != null && lore.pageData().pages().equals(entry.getValue()),
                    "docs/52実文: " + entry.getKey() + " が頁構成どおり保持される");
        }
    }

    private static void materializeAll(VerificationChecker check, ServerLevel country) {
        VerificationWorld.MaterializeResult result = VerificationWorld.materializePlacements(country, "chapter01/drift_beach/");
        check.expect(result.total() == 28 && result.materialized() == result.total(), "VS-20配置28件が冪等に実体化される");
    }

    private static void verifyRoute(VerificationChecker check, ServerLevel country) {
        ReefLayoutDefinition beach = UnderstoryContentManager.reefLayout(ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, "drift_beach"));
        check.expect(beach != null, "漂着浜の配置表を読める");
        if (beach == null) {
            return;
        }
        List<Position> positions = new ArrayList<>();
        for (String name : ROUTE) {
            LayoutAnchor anchor = beach.anchor(name);
            if (anchor != null) {
                positions.add(anchor.position());
            }
        }
        int samples = 0;
        int walkable = 0;
        int maxUp = 0;
        int maxDrop = 0;
        Integer previous = null;
        for (int i = 0; i + 1 < positions.size(); i++) {
            Position a = positions.get(i);
            Position b = positions.get(i + 1);
            int steps = Math.max(1, (int)Math.ceil(Math.hypot(b.x() - a.x(), b.z() - a.z()) / 2.0));
            for (int step = i == 0 ? 0 : 1; step <= steps; step++) {
                double t = step / (double)steps;
                int x = (int)Math.round(a.x() + (b.x() - a.x()) * t);
                int z = (int)Math.round(a.z() + (b.z() - a.z()) * t);
                country.getChunkSource().getChunk(x >> 4, z >> 4, true);
                Integer ground = groundAt(country, x, z);
                samples++;
                if (ground != null && ground >= 61) {
                    walkable++;
                }
                if (ground != null && previous != null) {
                    int diff = ground - previous;
                    maxUp = Math.max(maxUp, diff);
                    maxDrop = Math.max(maxDrop, -diff);
                }
                if (ground != null) {
                    previous = ground;
                }
            }
        }
        check.expect(samples >= 100 && walkable == samples, "場所1→7の主線を2m間隔の全試料で歩ける");
        check.expect(maxUp <= 1 && maxDrop <= 3, "場所1→7の主線は通常の徒歩で越えられる");
    }

    private static void verifyObjectsAndTexts(VerificationChecker check, MinecraftServer server, ServerLevel country, List<ServerPlayer> players) {
        int salvageObjects = countPrologueSalvageObjects(country);
        check.expect(salvageObjects == 23, "漂着文書・素材・幻想文字かけら・窪地の届かなかった物が拾得実体として見える");
        for (String id : GRAFFITI) {
            BlockPos pos = signPos(server, id);
            check.expect(pos != null && signText(country, pos).equals(EXPECTED_GRAFFITI.get(id)),
                    "docs/52実文: 落書き " + id + " が表面→裏面連結で一致する");
        }

        ServerPlayer player = VerificationPlayers.realPlayer(country, "vs20_pickup");
        players.add(player);
        country.addNewPlayer(player);
        BlockPos seat = anchorPos("nomi_seat_rock");
        player.moveTo(seat.getX() + 4.5, seat.getY() + 1.0, seat.getZ() + 0.5, 0.0F, 0.0F);
        NomiService.evaluatePlayer(player, 100L);
        PlayerNomiState nomi = player.getData(UnderstoryAttachments.PLAYER_NOMI.get());
        check.expect(nomi.met() && "ノミ「来たか。待っていた」".equals(nomi.lastMessage()),
                "座り岩でノミの確定文による出会いが始まる");

        // TX-00-NOMI01②：異物経由の出会いでは正典本文「もう来てたか。ならこれが要るだろ。」が出る。
        // 場所語りの届かない洋上へ置いて、foreign_recipeだけが発火する状況で本文を固定する。
        ServerPlayer foreigner = VerificationPlayers.realPlayer(country, "vs20_foreign_line");
        players.add(foreigner);
        country.addNewPlayer(foreigner);
        PlayerNomiState.Editor foreignState = foreigner.getData(UnderstoryAttachments.PLAYER_NOMI.get()).edit();
        foreignState.setMet(true);
        foreignState.setForeignRoute(true);
        foreignState.setForeignRecipePending(true);
        foreigner.setData(UnderstoryAttachments.PLAYER_NOMI.get(), foreignState.build());
        foreigner.moveTo(60.5, 65.0, -10.5, 0.0F, 0.0F);
        NomiService.evaluatePlayer(foreigner, 200L);
        check.expect("ノミ「もう来てたか。ならこれが要るだろ。」".equals(
                foreigner.getData(UnderstoryAttachments.PLAYER_NOMI.get()).lastMessage()),
                "異物経由の出会いでTX-00-NOMI01②の正典本文が出る actual="
                        + foreigner.getData(UnderstoryAttachments.PLAYER_NOMI.get()).lastMessage());

        SalvageObjectEntity firstBook = findObject(country, "understory:chapter01/drift_beach/tx00_f01_moon_picture");
        check.expect(firstBook != null, "潮溜まりに拾得トークンの漂着文書がある");
        if (firstBook == null) {
            return;
        }
        boolean picked = SalvagePickupService.tryPickup(player, firstBook);
        ItemStack book = findInventoryStack(player, Items.WRITTEN_BOOK);
        WrittenBookContent content = book.get(DataComponents.WRITTEN_BOOK_CONTENT);
        boolean exact = content != null && content.getPages(false).size() == 3;
        if (exact) {
            List<String> expected = EXPECTED_PAGES.get("understory:prologue_f01_moon_picture");
            for (int i = 0; i < 3; i++) {
                exact &= content.getPages(false).get(i).getString().equals(expected.get(i));
            }
        }
        PlayerDiscards discards = player.getData(UnderstoryAttachments.PLAYER_DISCARDS.get());
        check.expect(picked && discards.acquiredLoreIds().contains("understory:prologue_f01_moon_picture"),
                "潮溜まりで拾得トークンを拾うとロア取得記録が始まる");
        check.expect(exact, "拾った漂着文書をdocs/52の実文のまま読み返せる");
        check.expect(player.getData(UnderstoryAttachments.PLAYER_NOMI.get()).salvageLogStarted(),
                "拾得後にノミの記録が始まる");
        verifyHollowFlavorItems(check, country, player);
    }

    // TX-00-FLV01：窪地に届かなかった物が正典の説明文を持って沈んでおり、
    // 拾った物のツールチップ末尾にフレーバーが滲む（docs/18 §5行順仕様——FromSoft式末尾）。
    private static void verifyHollowFlavorItems(VerificationChecker check, ServerLevel country, ServerPlayer player) {
        boolean allPresent = true;
        boolean allFlavorExact = true;
        ItemStack flavorSample = ItemStack.EMPTY;
        for (Map.Entry<String, String[]> entry : EXPECTED_HOLLOW_FLAVOR.entrySet()) {
            SalvageObjectEntity object = findObject(country, "understory:" + entry.getKey());
            if (object == null) {
                allPresent = false;
                continue;
            }
            ItemStack stack = object.carriedItem();
            OriginData origin = stack.get(UnderstoryDataComponents.ORIGIN.get());
            boolean itemMatches = stack.getItem().builtInRegistryHolder().key().location().toString().equals(entry.getValue()[0]);
            boolean flavorMatches = origin != null && entry.getValue()[1].equals(origin.flavor());
            if (!itemMatches || !flavorMatches) {
                allFlavorExact = false;
            }
            if (flavorSample.isEmpty() && flavorMatches) {
                flavorSample = stack.copy();
            }
        }
        check.expect(allPresent, "窪地に届かなかった物7品すべてが配置される");
        check.expect(allFlavorExact, "7品が正しい品種と正典一字一句どおりの説明文を持つ");

        if (!flavorSample.isEmpty()) {
            List<Component> tooltip = new ArrayList<>();
            com.understory.client.OriginTooltipHandler.onItemTooltip(new net.neoforged.neoforge.event.entity.player.ItemTooltipEvent(
                    flavorSample, player, tooltip, net.minecraft.world.item.TooltipFlag.NORMAL,
                    net.minecraft.world.item.Item.TooltipContext.of(country)));
            OriginData sampleOrigin = flavorSample.get(UnderstoryDataComponents.ORIGIN.get());
            boolean flavorAtEnd = sampleOrigin != null
                    && !tooltip.isEmpty()
                    && tooltip.getLast().getString().equals(sampleOrigin.flavor())
                    && tooltip.stream().anyMatch(line -> line.getString().startsWith("誰かの物"));
            check.expect(flavorAtEnd, "主なき届かなかった物のツールチップ末尾にフレーバーが滲む");
        }
    }

    private static void verifySmallChoiceAndVillageReturn(VerificationChecker check, MinecraftServer server, ServerLevel country, List<ServerPlayer> players) {
        ServerPlayer player = VerificationPlayers.realPlayer(country, "vs20_return_village");
        players.add(player);
        PlayerDiscards data = player.getData(UnderstoryAttachments.PLAYER_DISCARDS.get())
                .withDiscard(new PlayerDiscards.DiscardRecord("understory:molder_plank", 1, 0L, "molder_material", ""))
                .withDiscard(new PlayerDiscards.DiscardRecord("understory:unclassifiable_object", 1, 0L, "unclassifiable", ""));
        player.setData(UnderstoryAttachments.PLAYER_DISCARDS.get(), data);
        PlayerNomiState.Editor nomiState = player.getData(UnderstoryAttachments.PLAYER_NOMI.get()).edit();
        nomiState.setMet(true);
        player.setData(UnderstoryAttachments.PLAYER_NOMI.get(), nomiState.build());

        String placementId = "discard_object:" + player.getUUID() + ":molder_material:understory:molder_plank:1";
        ItemStack stack = new ItemStack(UnderstoryItems.MOLDER_PLANK.get(), 1);
        stack.set(UnderstoryDataComponents.ORIGIN.get(), OriginData.of(player.getUUID(), "vs20_return_village", "現実", "molder_material", "自分の区画に届いた物"));
        SalvageObjectEntity object = new SalvageObjectEntity(com.understory.foreign.UnderstoryEntities.SALVAGE_OBJECT.get(), country);
        object.configure(placementId, SalvageObjectData.WORLD_UNIQUE, Optional.empty(), Optional.empty(), stack);
        object.setPos(player.getX() + 1.0, player.getY(), player.getZ());
        country.addFreshEntity(object);
        boolean picked = SalvagePickupService.tryPickup(player, object);
        object.discard();
        check.expect(picked && player.getData(UnderstoryAttachments.PLAYER_PROLOGUE.get()).reclaimedTypes().contains("molder_material"),
                "自分の没素材を拾い直すと個人層へ選択が残る");
        check.expect(picked && player.getData(UnderstoryAttachments.PLAYER_NOMI.get()).sniffed("own"),
                "自分の物を拾い直すとノミが自分の捨て物として反応する");

        boolean returned = TransferService.enterVillageCommonBin(player, server, VillageCommonBinService.anchorPos());
        PlayerPrologueState prologue = player.getData(UnderstoryAttachments.PLAYER_PROLOGUE.get());
        check.expect(returned && player.level().dimension().equals(Level.OVERWORLD), "村共同箱から現実へ帰還できる");
        ServerLevel arrivalLevel = server.overworld();
        BlockPos arrival = player.blockPosition();
        boolean safeArrival = arrivalLevel.isEmptyBlock(arrival)
                && arrivalLevel.isEmptyBlock(arrival.above())
                && !arrivalLevel.getBlockState(arrival.below()).getCollisionShape(arrivalLevel, arrival.below()).isEmpty();
        check.expect(returned && safeArrival, "村共同箱の現実側着地点が地表の立てる空間になる");
        check.expect(prologue.completed()
                        && "village_common_bin".equals(prologue.firstReturnRoute())
                        && prologue.leftTypes().contains("unclassifiable")
                        && !prologue.nameTagAvailableAtCompletion(),
                "名札がなくても村共同箱の初回帰還で序章完了と置いていった種別が記録される");
    }

    private static void verifyOwnMouthReturn(
            VerificationChecker check,
            MinecraftServer server,
            ServerLevel country,
            ServerLevel overworld,
            BinBindingsData bindings,
            List<ServerPlayer> players) {
        ServerPlayer player = VerificationPlayers.realPlayer(country, "vs20_return_mouth");
        players.add(player);
        prepareBinSite(overworld);
        overworld.setBlock(TEST_BIN, UnderstoryBlocks.L2_TRASH_BIN.get().defaultBlockState(), 3);
        if (overworld.getBlockEntity(TEST_BIN) instanceof L2TrashBinBlockEntity bin) {
            bin.setOwner(player.getUUID(), "vs20_return_mouth");
        }
        var opened = bindings.openOrReuseMouth(player.getUUID(), TEST_BIN.asLong(), TEST_MOUTH.asLong());
        player.getInventory().add(new ItemStack(Items.NAME_TAG, 1));
        PrologueService.evaluatePlayer(player);
        boolean returned = TransferService.enterMouth(player, opened.id(), server);
        PlayerPrologueState prologue = player.getData(UnderstoryAttachments.PLAYER_PROLOGUE.get());
        check.expect(returned && player.level().dimension().equals(Level.OVERWORLD), "浜の箱の口から現実へ帰還できる");
        check.expect(prologue.completed()
                        && "own_mouth".equals(prologue.firstReturnRoute())
                        && prologue.nameTagOpportunity()
                        && prologue.nameTagAvailableAtCompletion(),
                "名札所持機会が浜の箱ルートの序章完了へ記録される");
    }

    // TX-00-NOMI01⑦：稼働する個人帰還路が無いプレイヤーへ、ノミが共同ゴミ箱帰還を1度だけ教える。
    // 異物経由（紐付なし）と箱喪失（口または現実側の箱の消失）の両方が正典の対象。
    private static void verifyBoxLossFallbackGuidance(
            VerificationChecker check,
            MinecraftServer server,
            ServerLevel country,
            ServerLevel overworld,
            BinBindingsData bindings,
            List<ServerPlayer> players) {
        // 異物経由のプレイヤー——紐付なしでは村で⑦が発火する。⑤村の導線が先に出るため2回評価する。
        ServerPlayer stranded = VerificationPlayers.realPlayer(country, "vs20_box_loss_stranded");
        players.add(stranded);
        country.addNewPlayer(stranded);
        PlayerNomiState.Editor strandedState = stranded.getData(UnderstoryAttachments.PLAYER_NOMI.get()).edit();
        strandedState.setMet(true);
        stranded.setData(UnderstoryAttachments.PLAYER_NOMI.get(), strandedState.build());
        BlockPos village = anchorPos("village_center");
        stranded.moveTo(village.getX() + 0.5, village.getY() + 1.0, village.getZ() + 0.5, 0.0F, 0.0F);
        NomiService.evaluatePlayer(stranded, 100L);
        NomiService.evaluatePlayer(stranded, 200L);
        check.expect("ノミ「箱が無くても、村の共同ゴミ箱から帰れる。——大丈夫だよ。」".equals(
                        stranded.getData(UnderstoryAttachments.PLAYER_NOMI.get()).lastMessage()),
                "帰還路の無いプレイヤーが村でTX-00-NOMI01⑦のフォールバック誘導を受ける actual="
                        + stranded.getData(UnderstoryAttachments.PLAYER_NOMI.get()).lastMessage());

        // 稼働する帰還路があるプレイヤー——村へ置いても⑦は発火しない。
        ServerPlayer settled = VerificationPlayers.realPlayer(country, "vs20_box_loss_settled");
        players.add(settled);
        country.addNewPlayer(settled);
        prepareBinSite(overworld);
        overworld.setBlock(TEST_BIN, UnderstoryBlocks.L2_TRASH_BIN.get().defaultBlockState(), 3);
        if (overworld.getBlockEntity(TEST_BIN) instanceof L2TrashBinBlockEntity bin) {
            bin.setOwner(settled.getUUID(), "vs20_box_loss_settled");
        }
        bindings.openOrReuseMouth(settled.getUUID(), TEST_BIN.asLong(), TEST_MOUTH.asLong());
        country.setBlock(TEST_MOUTH, UnderstoryBlocks.RETURN_MOUTH.get().defaultBlockState(), 3);
        PlayerNomiState.Editor settledState = settled.getData(UnderstoryAttachments.PLAYER_NOMI.get()).edit();
        settledState.setMet(true);
        settled.setData(UnderstoryAttachments.PLAYER_NOMI.get(), settledState.build());
        settled.moveTo(village.getX() + 0.5, village.getY() + 1.0, village.getZ() + 0.5, 0.0F, 0.0F);
        NomiService.evaluatePlayer(settled, 300L);
        NomiService.evaluatePlayer(settled, 400L);
        check.expect(!"ノミ「箱が無くても、村の共同ゴミ箱から帰れる。——大丈夫だよ。」".equals(
                        settled.getData(UnderstoryAttachments.PLAYER_NOMI.get()).lastMessage())
                        && !settled.getData(UnderstoryAttachments.PLAYER_NOMI.get()).said("box_loss_fallback"),
                "稼働する帰還路があるプレイヤーへは⑦が発火しない");

        // 口を失ったプレイヤー——閉じた口の近くで⑦が発火し、⑥「口が開いてる」とは言わない。
        ServerPlayer broken = VerificationPlayers.realPlayer(country, "vs20_box_loss_broken");
        players.add(broken);
        country.addNewPlayer(broken);
        if (overworld.getBlockEntity(TEST_BIN) instanceof L2TrashBinBlockEntity bin) {
            bin.setOwner(broken.getUUID(), "vs20_box_loss_broken");
        }
        bindings.openOrReuseMouth(broken.getUUID(), TEST_BIN.asLong(), TEST_MOUTH.asLong());
        // 口は置かない——喪失状態。現実側の箱だけが残る。
        country.setBlock(TEST_MOUTH, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), 3);
        PlayerNomiState.Editor brokenState = broken.getData(UnderstoryAttachments.PLAYER_NOMI.get()).edit();
        brokenState.setMet(true);
        broken.setData(UnderstoryAttachments.PLAYER_NOMI.get(), brokenState.build());
        BlockPos returnPoint = anchorPos("return_point");
        broken.moveTo(returnPoint.getX() + 0.5, returnPoint.getY() + 1.0, returnPoint.getZ() + 0.5, 0.0F, 0.0F);
        NomiService.evaluatePlayer(broken, 500L);
        PlayerNomiState brokenNomi = broken.getData(UnderstoryAttachments.PLAYER_NOMI.get());
        check.expect("ノミ「箱が無くても、村の共同ゴミ箱から帰れる。——大丈夫だよ。」".equals(brokenNomi.lastMessage())
                        && !brokenNomi.said("return_mouth"),
                "口を失ったプレイヤーが口の近くで⑦を受け、⑥は発火しない actual=" + brokenNomi.lastMessage());
    }

    // TX-00-NOMI01⑪：ノミへ手を伸ばす（話しかける）と、何を待っていたかの核心を濁した応答が1度だけ返る。
    private static void verifyNomiQuestionResponse(
            VerificationChecker check,
            MinecraftServer server,
            ServerLevel country,
            List<ServerPlayer> players) {
        String line = "ノミ「待ってたのは……まあ、あんたみたいな、誰かだよ。」";
        ServerPlayer asker = VerificationPlayers.realPlayer(country, "vs20_nomi_asker");
        players.add(asker);
        country.addNewPlayer(asker);
        PlayerNomiState.Editor askerState = asker.getData(UnderstoryAttachments.PLAYER_NOMI.get()).edit();
        askerState.setMet(true);
        asker.setData(UnderstoryAttachments.PLAYER_NOMI.get(), askerState.build());
        BlockPos village = anchorPos("village_center");
        asker.moveTo(village.getX() + 0.5, village.getY() + 1.0, village.getZ() + 0.5, 0.0F, 0.0F);
        NomiService.evaluatePlayer(asker, 100L);
        com.understory.nomi.NomiEntity nomi = NomiService.currentNomi(asker);
        check.expect(nomi != null, "問いかけ検証のためにノミが実体化される");

        // 所有者が素手でインタラクト——⑪が返り、1度だけの語りキーへ記録される。
        if (nomi != null) {
            nomi.mobInteract(asker, net.minecraft.world.InteractionHand.MAIN_HAND);
            PlayerNomiState after = asker.getData(UnderstoryAttachments.PLAYER_NOMI.get());
            check.expect(line.equals(after.lastMessage()) && after.said("waiting_core"),
                    "所有者がノミへ手を伸ばすとTX-00-NOMI01⑪の応答が1度だけ返る actual=" + after.lastMessage());
        }

        // 他人のノミへインタラクトしても応答は返らない——ノミは個人層の存在。
        ServerPlayer bystander = VerificationPlayers.realPlayer(country, "vs20_nomi_bystander");
        players.add(bystander);
        country.addNewPlayer(bystander);
        PlayerNomiState.Editor bystanderState = bystander.getData(UnderstoryAttachments.PLAYER_NOMI.get()).edit();
        bystanderState.setMet(true);
        bystander.setData(UnderstoryAttachments.PLAYER_NOMI.get(), bystanderState.build());
        if (nomi != null) {
            nomi.mobInteract(bystander, net.minecraft.world.InteractionHand.MAIN_HAND);
            check.expect(!line.equals(bystander.getData(UnderstoryAttachments.PLAYER_NOMI.get()).lastMessage())
                            && !bystander.getData(UnderstoryAttachments.PLAYER_NOMI.get()).said("waiting_core"),
                    "他人のノミへ手を伸ばしても⑪は返らない");
        }

        // 出会い前の状態ではサービス側の門でも発火しない——実体化とmetが同時でも防御を重ねる。
        ServerPlayer unmet = VerificationPlayers.realPlayer(country, "vs20_nomi_unmet");
        players.add(unmet);
        country.addNewPlayer(unmet);
        NomiService.noteSpokenTo(unmet);
        check.expect(!unmet.getData(UnderstoryAttachments.PLAYER_NOMI.get()).said("waiting_core"),
                "出会い前のプレイヤーへは⑪が発火しない");

        // 名付きの名札は命名が優先され、問いかけへ落ちない——相互作用の優先順位。
        // 未だ⑪を受けていない新しい所有者で検証する——命名へ流れたなら語りキーは立たない。
        ServerPlayer namer = VerificationPlayers.realPlayer(country, "vs20_nomi_namer");
        players.add(namer);
        country.addNewPlayer(namer);
        PlayerNomiState.Editor namerState = namer.getData(UnderstoryAttachments.PLAYER_NOMI.get()).edit();
        namerState.setMet(true);
        namer.setData(UnderstoryAttachments.PLAYER_NOMI.get(), namerState.build());
        namer.moveTo(village.getX() + 2.5, village.getY() + 1.0, village.getZ() + 2.5, 0.0F, 0.0F);
        NomiService.evaluatePlayer(namer, 200L);
        com.understory.nomi.NomiEntity namerNomi = NomiService.currentNomi(namer);
        check.expect(namerNomi != null, "命名検証のためにノミが実体化される");
        if (namerNomi != null) {
            net.minecraft.world.item.ItemStack tag = new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.NAME_TAG);
            tag.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME, net.minecraft.network.chat.Component.literal("テストの名"));
            namer.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, tag);
            namerNomi.mobInteract(namer, net.minecraft.world.InteractionHand.MAIN_HAND);
            namer.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, net.minecraft.world.item.ItemStack.EMPTY);
            check.expect(namerNomi.hasCustomName()
                            && "テストの名".equals(namerNomi.getCustomName().getString())
                            && !namer.getData(UnderstoryAttachments.PLAYER_NOMI.get()).said("waiting_core"),
                    "名札の命名は従来どおり動き問いかけへ落ちない");
        }
    }

    private static void prepareIsolatedPlacements(ServerLevel country, ContentPlacementData placementData) {
        for (String key : placementData.takenView().keySet().stream().filter(key -> key.startsWith("understory:chapter01/drift_beach/")).toList()) {
            placementData.clearPlacement(key);
        }
        removePrologueEntities(country);
    }

    private static void removePrologueEntities(ServerLevel country) {
        List<SalvageObjectEntity> entities = country.getEntitiesOfClass(
                SalvageObjectEntity.class,
                new AABB(-160.0, 0.0, -180.0, 180.0, 160.0, 180.0),
                entity -> entity.placementId().startsWith("understory:chapter01/drift_beach/"));
        entities.forEach(entity -> entity.discard());
    }

    private static int countPrologueSalvageObjects(ServerLevel country) {
        return country.getEntitiesOfClass(
                SalvageObjectEntity.class,
                new AABB(-160.0, 0.0, -180.0, 180.0, 160.0, 180.0),
                entity -> entity.placementId().startsWith("understory:chapter01/drift_beach/")).size();
    }

    private static SalvageObjectEntity findObject(ServerLevel country, String placementId) {
        for (SalvageObjectEntity entity : country.getEntitiesOfClass(
                SalvageObjectEntity.class,
                new AABB(-160.0, 0.0, -180.0, 180.0, 160.0, 180.0),
                entity -> placementId.equals(entity.placementId()))) {
            return entity;
        }
        return null;
    }

    private static BlockPos signPos(MinecraftServer server, String path) {
        return ContentPlacementService.placementData(server)
                .materializedPosition("understory:" + path)
                .map(BlockPos::of)
                .orElse(null);
    }

    private static String signText(ServerLevel level, BlockPos pos) {
        if (!(level.getBlockEntity(pos) instanceof SignBlockEntity sign)) {
            return "";
        }
        StringBuilder result = new StringBuilder();
        for (int i = 0; i < 4; i++) {
            result.append(sign.getFrontText().getMessage(i, false).getString());
        }
        for (int i = 0; i < 4; i++) {
            result.append(sign.getBackText().getMessage(i, false).getString());
        }
        return result.toString();
    }

    private static ItemStack findInventoryStack(ServerPlayer player, net.minecraft.world.item.Item item) {
        for (ItemStack stack : player.getInventory().items) {
            if (stack.is(item)) {
                return stack;
            }
        }
        return ItemStack.EMPTY;
    }

    private static BlockPos anchorPos(String name) {
        ReefLayoutDefinition beach = UnderstoryContentManager.reefLayout(ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, "drift_beach"));
        LayoutAnchor anchor = beach == null ? null : beach.anchor(name);
        Position p = anchor == null ? null : anchor.position();
        return p == null ? BlockPos.ZERO : new BlockPos(p.x(), p.y(), p.z());
    }

    private static Integer groundAt(ServerLevel level, int x, int z) {
        for (int y = 95; y >= 35; y--) {
            BlockState state = level.getBlockState(new BlockPos(x, y, z));
            if (!state.isAir() && state.getFluidState().isEmpty()) {
                return y;
            }
        }
        return null;
    }

    private static Map<Long, Boolean> forceBeachChunks(ServerLevel level) {
        Map<Long, Boolean> forced = new HashMap<>();
        // 浜の主線と配置帯を覆う最小限だけを強制読み込みする。
        // 広く間引いて強制すると、性能検証の未生成帯まで汚して空振りさせる。
        for (int x = -8; x <= 8; x++) {
            for (int z = -8; z <= 8; z++) {
                long key = ChunkPos.asLong(x, z);
                forced.putIfAbsent(key, level.getForcedChunks().contains(key));
                level.setChunkForced(x, z, true);
            }
        }
        return forced;
    }

    private static void restoreForcedChunks(ServerLevel level, Map<Long, Boolean> forced) {
        for (Map.Entry<Long, Boolean> entry : forced.entrySet()) {
            level.setChunkForced(ChunkPos.getX(entry.getKey()), ChunkPos.getZ(entry.getKey()), entry.getValue());
        }
    }

    private static Map<BlockPos, BlockState> snapshotBinArea(ServerLevel level) {
        Map<BlockPos, BlockState> result = new HashMap<>();
        for (int dx = -3; dx <= 3; dx++) {
            for (int dz = -3; dz <= 3; dz++) {
                for (int dy = -1; dy <= 2; dy++) {
                    BlockPos pos = TEST_BIN.offset(dx, dy, dz);
                    level.getChunkSource().getChunk(pos.getX() >> 4, pos.getZ() >> 4, true);
                    result.put(pos, level.getBlockState(pos));
                }
            }
        }
        return result;
    }

    private static void restoreBinArea(ServerLevel level, Map<BlockPos, BlockState> snapshot) {
        snapshot.forEach((pos, state) -> level.setBlock(pos, state, 3));
    }

    private static void prepareBinSite(ServerLevel level) {
        for (int dx = -3; dx <= 3; dx++) {
            for (int dz = -3; dz <= 3; dz++) {
                level.setBlock(TEST_BIN.offset(dx, -1, dz), Blocks.COARSE_DIRT.defaultBlockState(), 3);
                for (int dy = 0; dy <= 2; dy++) {
                    level.setBlock(TEST_BIN.offset(dx, dy, dz), Blocks.AIR.defaultBlockState(), 3);
                }
            }
        }
    }

    private static void finish(MinecraftServer server, VerificationChecker check) {
        TheUnderstory.LOGGER.info("[VS-20] verification end: pass={} fail={}", check.pass, check.fail);
        if (Boolean.parseBoolean(System.getProperty("understory.vs20halt", "true"))) {
            VerificationChecker.haltServerIfGloballyEnabled(server);
        }
    }

}
