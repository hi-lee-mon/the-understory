package com.understory.verify;

import com.understory.TheUnderstory;
import com.understory.attachment.UnderstoryAttachments;
import com.understory.attachment.PlayerChapterStates;
import com.understory.content.ContentDefinitions.PlacementDefinition;
import com.understory.content.ReefLayoutDefinitions.Position;
import com.understory.content.UnderstoryContentManager;
import com.understory.discard.OriginDeliveryData;
import com.understory.discard.OriginDeliveryService;
import com.understory.item.UnderstoryDataComponents;
import com.understory.item.UnderstoryItems;
import com.understory.salvage.ContentPlacementData;
import com.understory.salvage.ContentPlacementService;
import com.understory.salvage.SalvageObjectEntity;
import com.understory.salvage.SalvagePickupService;
import com.understory.transfer.CarryInteractionGuard;
import com.understory.transfer.CarrySchema;
import com.understory.village.MoonForestContentService;
import com.understory.village.TwiceDiscardedData;
import com.understory.village.VillageNpcService;
import com.understory.worldgen.UnderstoryLevelStems;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.inventory.ClickAction;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.WrittenBookContent;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.UUID;
import java.util.Map;
import java.util.Optional;

/** VS-23 自動検証——月の林探索骨格。実行：-Dunderstory.vs23verify=true */
public final class Vs23MoonForestVerification {
    private static boolean tickStarted = false;
    // radius 0のregion ticketはFullChunkStatus.FULLまで引き上げる。entity tickingへは上げず、
    // 検証実体をvisible storageへ載せるTRACKEDだけを確保して余計なmob/random tickを避ける。
    private static final int VISIBLE_CHUNK_TICKET_RADIUS = 0;
    private static final TicketType<ChunkPos> VISIBILITY_TICKET = TicketType.create(
            "understory_vs23_visibility",
            java.util.Comparator.comparingLong(ChunkPos::toLong));
    private static final List<ChunkPos> VISIBLE_CHUNKS = new ArrayList<>();

    private static final List<String> EXPECTED_SEQUENCE = List.of(
            "letter_path_entrance", "approach_path", "unwritten_orchard",
            "moon_view_hut", "moon_reading_hill", "picking_hill");

    private static final List<String> STRUCTURES = List.of(
            "chapter01/moon_forest/moon_letter_entrance", "chapter01/moon_forest/moon_approach_path", "chapter01/moon_forest/moon_orchard",
            "chapter01/moon_forest/moon_view_hut", "chapter01/moon_forest/moon_twice_storage", "chapter01/moon_forest/moon_predecessor_camp",
            "chapter01/moon_forest/moon_reading_hill_stone", "chapter01/moon_forest/moon_arena_pedestal");

    private static final Map<String, String> WRITTEN_FRAGMENTS = new LinkedHashMap<>();
    static {
        WRITTEN_FRAGMENTS.put("chapter01/moon_forest/page1", "満月の夜にだけ実る実の木");
        WRITTEN_FRAGMENTS.put("chapter01/moon_forest/page2", "摘みに来る人だ");
        WRITTEN_FRAGMENTS.put("chapter01/moon_forest/page3", "何百枚も、同じ文です");
        WRITTEN_FRAGMENTS.put("chapter01/moon_forest/page4", "今日も書いています");
        WRITTEN_FRAGMENTS.put("chapter01/moon_forest/page5", "頁はそこで終わっています");
        WRITTEN_FRAGMENTS.put("chapter01/moon_forest/drafts", "結末は");
        WRITTEN_FRAGMENTS.put("chapter01/moon_forest/newest_letter", "まだ書かれていない");
        WRITTEN_FRAGMENTS.put("chapter01/moon_forest/oldest_letter", "樹皮に食い込みかけ");
        WRITTEN_FRAGMENTS.put("chapter01/moon_forest/calendar", "次の日の欄だけが真白いまま");
        WRITTEN_FRAGMENTS.put("chapter01/moon_forest/end1", "実は、摘まれて終わるのか");
        WRITTEN_FRAGMENTS.put("chapter01/moon_forest/end2", "手紙は、届いて終わるのか");
        WRITTEN_FRAGMENTS.put("chapter01/moon_forest/end3", "月は、満ちて終わるのか");
        WRITTEN_FRAGMENTS.put("chapter01/moon_forest/end4", "欠けたまま、終われるのか");
    }

    private static final Map<String, String> ENVIRONMENT_TEXTS = new LinkedHashMap<>();
    static {
        ENVIRONMENT_TEXTS.put("chapter01/moon_forest/tx01_grf01a", "見回りの径");
        ENVIRONMENT_TEXTS.put("chapter01/moon_forest/tx01_grf01b", "実はまだ実っていません");
        ENVIRONMENT_TEXTS.put("chapter01/moon_forest/tx01_grf01c", "見回り中　間もなく戻ります");
        ENVIRONMENT_TEXTS.put("chapter01/moon_forest/tx01_grf01d", "帰り道　→");
        ENVIRONMENT_TEXTS.put("chapter01/moon_forest/tx01_grf02", "何百年も月を見てる");
        ENVIRONMENT_TEXTS.put("chapter01/moon_forest/tx01_grf03", "狼は翁の見回りをしてる");
        ENVIRONMENT_TEXTS.put("chapter01/moon_forest/tx01_grf04", "全部集めれば、月は直る");
        ENVIRONMENT_TEXTS.put("chapter01/moon_forest/tx01_grf05", "実を守る番犬らしい");
    }

    private Vs23MoonForestVerification() {
    }

    public static void onServerStarted(ServerStartedEvent event) {
        if (!Boolean.parseBoolean(System.getProperty("understory.vs23verify", "false"))) {
            return;
        }
        ServerLevel level = event.getServer().getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        if (level == null) {
            return;
        }
        tickStarted = false;
        VISIBLE_CHUNKS.clear();
        for (Map.Entry<ResourceLocation, PlacementDefinition> entry : UnderstoryContentManager.placements().entrySet()) {
            if (!entry.getKey().getPath().startsWith("chapter01/moon_forest/")) {
                continue;
            }
            Optional<Position> position = ContentPlacementService.resolvePosition(entry.getValue());
            position.ifPresent(pos -> {
                level.getChunkSource().getChunk(pos.x() >> 4, pos.z() >> 4, true);
                addVisibilityTicket(level, new ChunkPos(pos.x() >> 4, pos.z() >> 4));
                if ("npc".equals(entry.getValue().type()) && entry.getValue().subject().isPresent()) {
                    // strictなmobile NPC lifecycleは活動域のentity sectionが読めるまで生成を遅らせる。
                    // 検証ではプレイヤー滞在相当として、活動域全体をvisibleへ引き上げる。
                    var area = VillageNpcService.searchAreaFor(entry.getValue().subject().orElseThrow(),
                            ContentPlacementService.blockPos(pos));
                    for (long chunkKey : area.chunkKeys()) {
                        addVisibilityTicket(level, new ChunkPos(chunkKey));
                    }
                }
            });
        }
    }


    private static void addVisibilityTicket(ServerLevel level, ChunkPos chunkPos) {
        if (!VISIBLE_CHUNKS.contains(chunkPos)) {
            // 生成だけ済んだhidden chunkへ置いた表示実体は、player ticketが無いと
            // visible entity storageへ入らない。検証専用ticketで、その間だけ実体を可視化する。
            level.getChunkSource().addRegionTicket(VISIBILITY_TICKET, chunkPos, VISIBLE_CHUNK_TICKET_RADIUS, chunkPos);
            VISIBLE_CHUNKS.add(chunkPos);
        }
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        if (!Boolean.parseBoolean(System.getProperty("understory.vs23verify", "false")) || tickStarted) {
            return;
        }
        if (event.getServer().getTickCount() < 60) {
            return;
        }
        tickStarted = true;
        runVerification(event.getServer());
    }

    private static void runVerification(MinecraftServer server) {
        VerificationChecker check = new VerificationChecker("VS-23", VerificationChecker.Style.STATUS_THEN_LABEL_ERROR);
        ServerLevel level = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        if (level == null) {
            check.expect(false, "国次元が存在する");
            check.finish("vs23");
            return;
        }
        ContentPlacementData placements = ContentPlacementService.placementData(server);
        OriginDeliveryData deliveries = OriginDeliveryService.deliveryData(server);
        TwiceDiscardedData twice = TwiceDiscardedData.get(server);
        CompoundTag placementsBefore = placements.save(new CompoundTag(), server.overworld().registryAccess());
        CompoundTag deliveriesBefore = deliveries.save(new CompoundTag(), server.overworld().registryAccess());
        CompoundTag twiceBefore = twice.save(new CompoundTag(), server.overworld().registryAccess());
        List<ServerPlayer> players = new ArrayList<>();
        try {
            // 手動確認で拾われた世界一意品が残っていても、検証入力はVS-23配置単位で隔離する。
            // 終了時は全体スナップショットへ戻すため、本番側の取得済み状態は失われない。
            for (ResourceLocation id : UnderstoryContentManager.placements().keySet()) {
                if (id.getPath().startsWith("chapter01/moon_forest/")) {
                    placements.clearPlacement(id.toString());
                }
            }
            verifyDefinitions(check);
            materializeAll(level);
            verifySalvageVisibility(check, level);
            verifyStructures(check, level);
            verifyFragmentsAndTexts(check, level, players);
            verifyPickingBasket(check, players);
            verifyLootChests(check, level, players);
            verifyNpcsAndGestures(check, level, players);
            verifyOriginAffinity(check, server, level, players);
            verifyTwiceDiscarding(check, server, players);
            verifyNomiPlaceLines(check, level, players);
        } catch (Exception e) {
            check.expect(false, "検証で例外が発生しない");
            TheUnderstory.LOGGER.error("[VS-23] verification exception", e);
        } finally {
            try {
                for (ServerPlayer player : players) {
                    player.discard();
                }
                placements.restoreFrom(placementsBefore, server.overworld().registryAccess());
                deliveries.restoreFrom(deliveriesBefore, server.overworld().registryAccess());
                twice.restoreFrom(twiceBefore, server.overworld().registryAccess());
                materializeAll(level);
                for (ChunkPos chunkPos : VISIBLE_CHUNKS) {
                    level.getChunkSource().removeRegionTicket(VISIBILITY_TICKET, chunkPos, VISIBLE_CHUNK_TICKET_RADIUS, chunkPos);
                }
                VISIBLE_CHUNKS.clear();
            } catch (Exception e) {
                check.expect(false, "検証状態を復元できる");
                TheUnderstory.LOGGER.error("[VS-23] restore exception", e);
            }
        }
        check.finish("vs23");
    }

    private static void verifyDefinitions(VerificationChecker check) {
        var chapter = UnderstoryContentManager.chapter(ResourceLocation.fromNamespaceAndPath("understory", "chapter01_moon_forest"));
        check.expect(chapter != null && EXPECTED_SEQUENCE.equals(chapter.placeSequence()),
                "chapter01の場所列が径口→参道→果樹園→小屋→月読みの丘→摘み丘の正典順");
        var reef = UnderstoryContentManager.reefLayout(ResourceLocation.fromNamespaceAndPath("understory", "moon_forest"));
        boolean anchors = reef != null;
        if (reef != null) {
            for (String name : List.of("letter_path_entrance", "approach_path", "unwritten_orchard", "moon_view_hut",
                    "twice_discarded_storage", "predecessor_camp", "moon_reading_hill", "picking_hill")) {
                anchors &= reef.anchor(name) != null;
            }
        }
        check.expect(anchors, "月の林の探索アンカーがVS-09地形配置表へ揃っている");
        long placements = UnderstoryContentManager.placements().keySet().stream()
                .filter(id -> id.getPath().startsWith("chapter01/moon_forest/")).count();
        check.expect(placements >= 45, "VS-23の構造物・断片・宝箱・環境文字配置が定義されている");
    }

    private static void materializeAll(ServerLevel level) {
        VerificationWorld.materializePlacements(level, "chapter01/moon_forest/");
    }

    private static void verifySalvageVisibility(VerificationChecker check, ServerLevel level) {
        List<String> obstructed = new ArrayList<>();
        for (Map.Entry<ResourceLocation, PlacementDefinition> entry : UnderstoryContentManager.placements().entrySet()) {
            if (!entry.getKey().getPath().startsWith("chapter01/moon_forest/") || !"salvage_object".equals(entry.getValue().type())) {
                continue;
            }
            SalvageObjectEntity entity = salvageEntity(level, entry.getKey().getPath());
            if (entity == null) {
                obstructed.add(entry.getKey().getPath() + ":missing");
                continue;
            }
            BlockPos pos = entity.blockPosition();
            if (!VerificationWorld.isVisiblyExposed(level, pos)) {
                obstructed.add(entry.getKey().getPath() + "@" + pos.toShortString() + ":" + level.getBlockState(pos).getBlock());
            }
        }
        if (!obstructed.isEmpty()) {
            TheUnderstory.LOGGER.warn("[VS-23] salvage visibility obstructions: {}", obstructed);
        }
        check.expect(obstructed.isEmpty(), "林入口から月読みの丘までの拾得物が地形・幹・崖・根・月光へ食い込まない");
    }

    private static void verifyStructures(VerificationChecker check, ServerLevel level) {
        checkFeatureAt(check, level, "chapter01/moon_forest/moon_letter_entrance", 0, 4, 0, Blocks.SPRUCE_LOG, "手紙の径口の門がある");
        checkFeatureAt(check, level, "chapter01/moon_forest/moon_letter_entrance", 3, 1, -2, Blocks.OAK_LOG, "手紙の葉を載せる木がある");
        checkFeatureAt(check, level, "chapter01/moon_forest/moon_letter_entrance", 4, 3, -2, Blocks.OAK_LEAVES, "径口の葉の塊が視認できる");
        checkFeatureAt(check, level, "chapter01/moon_forest/moon_approach_path", -3, 1, -2, Blocks.STONE_BRICK_WALL, "参道の石標がある");
        checkFeatureAt(check, level, "chapter01/moon_forest/moon_orchard", -4, 1, -3, Blocks.OAK_LOG, "果樹園の木列がある");
        checkFeatureAt(check, level, "chapter01/moon_forest/moon_orchard", 4, 1, 3, Blocks.OAK_LOG, "宝箱や立て札が果樹園の木を食い替えない");
        checkFeatureAt(check, level, "chapter01/moon_forest/moon_orchard", 1, 1, 5, Blocks.OAK_FENCE, "果樹園の囲いがある");
        checkFeatureAt(check, level, "chapter01/moon_forest/moon_view_hut", 1, 1, -1, Blocks.CARTOGRAPHY_TABLE, "月見翁の書き机がある");
        checkFeatureAt(check, level, "chapter01/moon_forest/moon_view_hut", -1, 1, -1, Blocks.BOOKSHELF, "小屋の書架がある");
        checkFeatureAt(check, level, "chapter01/moon_forest/moon_twice_storage", 0, 1, 0, Blocks.BARREL, "二度棄ての物置がある");
        checkFeatureAt(check, level, "chapter01/moon_forest/moon_predecessor_camp", 0, 1, 0, Blocks.CAMPFIRE, "前任の露営がある");
        checkFeatureAt(check, level, "chapter01/moon_forest/moon_reading_hill_stone", 0, 1, 0, Blocks.STONE_BRICK_SLAB, "月読みの丘の石座がある");
        checkFeatureAt(check, level, "chapter01/moon_forest/moon_arena_pedestal", 0, 2, 0, Blocks.CHISELED_STONE_BRICKS, "アリーナ台座がある");
        for (String chest : List.of("chapter01/moon_forest/loot_chest_entrance", "chapter01/moon_forest/loot_chest_orchard", "chapter01/moon_forest/loot_chest_camp", "chapter01/moon_forest/loot_chest_hill")) {
            checkFeatureAt(check, level, chest, 0, 0, 0, Blocks.CHEST, chest + " が宝箱として置かれる");
        }
    }

    private static void checkFeatureAt(VerificationChecker check, ServerLevel level, String placementId, int dx, int dy, int dz, Block block, String label) {
        String fullId = "understory:" + placementId;
        Optional<Long> floor = ContentPlacementService.placementData(level.getServer()).materializedPosition(fullId);
        boolean present = floor.isPresent() && level.getBlockState(BlockPos.of(floor.orElseThrow()).offset(dx, dy, dz)).is(block);
        check.expect(present, label);
    }

    private static void verifyFragmentsAndTexts(VerificationChecker check, ServerLevel level, List<ServerPlayer> players) {
        ServerPlayer player = VerificationPlayers.realPlayer(level, "vs23_pick");
        players.add(player);
        player.getInventory().clearContent();
        int visibleScraps = 0;
        for (String scrapId : List.of("chapter01/moon_forest/letter_scrap_entrance_1", "chapter01/moon_forest/letter_scrap_entrance_2", "chapter01/moon_forest/letter_scrap_approach")) {
            SalvageObjectEntity scrap = salvageEntity(level, scrapId);
            if (scrap != null && scrap.carriedItem().is(Items.PAPER)
                    && scrap.carriedItem().getDisplayName().getString().contains("摘みに来る人へ　もうすぐですよ")) {
                visibleScraps++;
            }
        }
        check.expect(visibleScraps == 3, "手紙の葉の最低表現として同文の紙片が視認できる");
        int pickedWritten = 0;
        for (String id : WRITTEN_FRAGMENTS.keySet()) {
            SalvageObjectEntity entity = salvageEntity(level, id);
            check.expect(entity != null, id + " が拾い物として配置される");
            if (entity != null && SalvagePickupService.tryPickup(player, entity)) {
                pickedWritten++;
            }
        }
        check.expect(pickedWritten == WRITTEN_FRAGMENTS.size(), "頁1〜5・草稿・手紙・暦・結末の欠片4個を拾える");
        StringBuilder allPages = new StringBuilder();
        int writtenBooks = 0;
        for (ItemStack stack : player.getInventory().items) {
            if (!stack.is(Items.WRITTEN_BOOK)) {
                continue;
            }
            writtenBooks++;
            WrittenBookContent content = stack.get(DataComponents.WRITTEN_BOOK_CONTENT);
            if (content != null) {
                content.getPages(false).forEach(page -> allPages.append(page.getString()).append('\n'));
            }
        }
        check.expect(writtenBooks == WRITTEN_FRAGMENTS.size(), "拾った断片が読める書物になる");
        for (Map.Entry<String, String> fragment : WRITTEN_FRAGMENTS.entrySet()) {
            check.expect(allPages.toString().contains(fragment.getValue()), fragment.getKey() + " の実文を読める");
        }

        for (Map.Entry<String, String> sign : ENVIRONMENT_TEXTS.entrySet()) {
            String fullId = "understory:" + sign.getKey();
            Optional<Long> pos = ContentPlacementService.placementData(level.getServer()).materializedPosition(fullId);
            boolean readable = false;
            StringBuilder text = new StringBuilder();
            if (pos.isPresent() && level.getBlockEntity(BlockPos.of(pos.orElseThrow())) instanceof SignBlockEntity signEntity) {
                for (int i = 0; i < 4; i++) {
                    text.append(signEntity.getFrontText().getMessage(i, false).getString());
                    text.append(signEntity.getBackText().getMessage(i, false).getString());
                }
                readable = text.toString().contains(sign.getValue());
            }
            if (!readable) {
                TheUnderstory.LOGGER.warn("[VS-23] sign unreadable id={} pos={} block={} text={}",
                        sign.getKey(), pos.map(BlockPos::of).map(BlockPos::toShortString).orElse("missing"),
                        pos.map(BlockPos::of).map(blockPos -> level.getBlockState(blockPos).toString()).orElse("none"), text);
            }
            check.expect(readable, sign.getKey() + " を看板/落書きとして世界内で読める");
            SalvageObjectEntity pickup = salvageEntity(level, sign.getKey());
            check.expect(pickup == null, sign.getKey() + " は拾い物ではない");
        }
    }

    private static SalvageObjectEntity salvageEntity(ServerLevel level, String shortId) {
        String fullId = "understory:" + shortId;
        List<SalvageObjectEntity> matches = level.getEntitiesOfClass(SalvageObjectEntity.class,
                new AABB(220, 50, -45, 395, 105, 105),
                entity -> fullId.equals(entity.placementId()) && !entity.isRemoved());
        return matches.isEmpty() ? null : matches.getFirst();
    }

    private static void verifyPickingBasket(VerificationChecker check, List<ServerPlayer> players) {
        ServerPlayer player = players.stream().filter(p -> "vs23_pick".equals(p.getGameProfile().getName())).findFirst().orElseThrow();
        ItemStack basket = player.getInventory().items.stream()
                .filter(stack -> stack.is(UnderstoryItems.PICKING_BASKET.get())).findFirst().orElse(ItemStack.EMPTY);
        if (basket.isEmpty()) {
            SalvageObjectEntity entity = salvageEntity((ServerLevel) player.level(), "chapter01/moon_forest/picking_basket");
            if (entity != null) {
                SalvagePickupService.tryPickup(player, entity);
                basket = player.getInventory().items.stream()
                        .filter(stack -> stack.is(UnderstoryItems.PICKING_BASKET.get())).findFirst().orElse(ItemStack.EMPTY);
            }
        }
        check.expect(!basket.isEmpty() && CarrySchema.portableContainerCapacity(basket) == 4,
                "摘み籠が容量4の携行品として拾える");
        if (!basket.isEmpty()) {
            check.expect(CarryInteractionGuard.shouldBlockPortableContainerInsertion(
                    new ItemStack(Items.DIRT), basket, ClickAction.SECONDARY),
                    "摘み籠へ通常アイテムを入れられない");
            ItemStack salvageBook = player.getInventory().items.stream()
                    .filter(stack -> stack.is(Items.WRITTEN_BOOK) && stack.has(UnderstoryDataComponents.SALVAGE_OBJECT.get()))
                    .findFirst().orElse(ItemStack.EMPTY);
            check.expect(!salvageBook.isEmpty() && !CarryInteractionGuard.shouldBlockPortableContainerInsertion(
                    salvageBook.copyWithCount(1), basket, ClickAction.SECONDARY),
                    "摘み籠へ拾得物は入れられる");
            ItemStack unprocessed = new ItemStack(com.understory.item.UnderstoryItems.MOLDER_PLANK.get(), 1);
            ItemStack fullBasket = basket.copy();
            fullBasket.set(DataComponents.BUNDLE_CONTENTS, new net.minecraft.world.item.component.BundleContents(List.of(
                    unprocessed.copy(), unprocessed.copy(), unprocessed.copy(), unprocessed.copy())));
            check.expect(CarryInteractionGuard.shouldBlockPortableContainerInsertion(
                    unprocessed.copy(), fullBasket, ClickAction.SECONDARY),
                    "摘み籠は未加工の拾得物4個を超えて入らない");
        }
    }

    private static void verifyLootChests(VerificationChecker check, ServerLevel level, List<ServerPlayer> players) {
        ServerPlayer first = VerificationPlayers.realPlayer(level, "vs23_chesta");
        ServerPlayer second = VerificationPlayers.realPlayer(level, "vs23_chestb");
        players.add(first);
        players.add(second);
        first.getInventory().clearContent();
        second.getInventory().clearContent();
        String chestId = "understory:chapter01/moon_forest/loot_chest_entrance";
        MoonForestContentService.openLootChest(first, chestId);
        int firstCount = first.getInventory().items.stream().mapToInt(ItemStack::getCount).sum();
        MoonForestContentService.openLootChest(first, chestId);
        int firstAgain = first.getInventory().items.stream().mapToInt(ItemStack::getCount).sum();
        PlayerChapterStates firstState = PlayerChapterStates.get(first);
        PlayerChapterStates secondState = PlayerChapterStates.get(second);
        check.expect(firstCount > 0 && firstCount == firstAgain, "宝箱は開封ごとに材料/フレーバー品を返し再開封で増えない");
        check.expect(firstState.interactionOpened(chestId) && !secondState.interactionOpened(chestId),
                "宝箱開封は開けた者ごとの個別層へ記録される");
        MoonForestContentService.openLootChest(second, chestId);
        int secondCount = second.getInventory().items.stream().mapToInt(ItemStack::getCount).sum();
        check.expect(secondCount > 0 && PlayerChapterStates.get(second).interactionOpened(chestId),
                "先に開けた者がいても後の者へ全員分の宝箱が用意される");
        boolean noEndFragments = first.getInventory().items.stream().noneMatch(stack -> stack.is(Items.WRITTEN_BOOK))
                && second.getInventory().items.stream().noneMatch(stack -> stack.is(Items.WRITTEN_BOOK));
        check.expect(noEndFragments, "結末の欠片は宝箱から出ない");
        verifyLootTableStructure(check);
    }

    /** HG-0108f：loot tableの構造・決定論・レア率を fixture から確認する。 */
    private static void verifyLootTableStructure(VerificationChecker check) {
        boolean allChestsHaveTable = UnderstoryContentManager.placements().values().stream()
                .filter(placement -> "loot_chest".equals(placement.type()))
                .allMatch(placement -> placement.lootTable().isPresent());
        check.expect(allChestsHaveTable, "全loot_chest配置がloot table参照を持つ");

        var standard = UnderstoryContentManager.lootTable(ResourceLocation.parse("understory:chapter01/standard"));
        var detour = UnderstoryContentManager.lootTable(ResourceLocation.parse("understory:chapter01/detour"));
        check.expect(standard != null && detour != null
                        && standard.rareSlot().chance() == 0.15D && detour.rareSlot().chance() == 0.30D,
                "本線15%・寄り道30%のloot tableが載る");

        if (standard == null) {
            return;
        }
        // 決定論：同じプレイヤー・同じ箱は常に同じ結果
        UUID probe = UUID.fromString("5f65f6bd-0000-4a00-a000-000000000471");
        List<ItemStack> first = com.understory.village.LootChestService.generateLoot(standard, "understory:chapter01/moon_forest/loot_chest_entrance", probe);
        List<ItemStack> second = com.understory.village.LootChestService.generateLoot(standard, "understory:chapter01/moon_forest/loot_chest_entrance", probe);
        check.expect(sameLoot(first, second), "同じプレイヤーの同じ箱は常に同じ内容（検証とマルチ再現性）");

        // 構造：固定枠の章素材は必ず出る・ガラクタ枠は1〜2スロット・結末の欠片は出ない
        boolean fixedPresent = first.stream().anyMatch(stack -> stack.getItem().toString().contains("moon_dew"))
                && first.stream().anyMatch(stack -> stack.getItem().toString().contains("molder_plank"))
                && first.stream().anyMatch(stack -> stack.getItem().toString().contains("eve_fruit"));
        boolean noFragment = first.stream().noneMatch(stack -> stack.getItem().toString().contains("moon_fragment"));
        check.expect(fixedPresent && noFragment, "固定枠の章素材が確定で出て結末の欠片は混ざらない");

        // seed mixing：別プレイヤーへ同一内容の複製を配らない（系列が分かれる）
        long seedA = com.understory.village.LootChestService.mixSeed("understory:chapter01/moon_forest/loot_chest_entrance", probe);
        long seedB = com.understory.village.LootChestService.mixSeed("understory:chapter01/moon_forest/loot_chest_entrance",
                UUID.fromString("5f65f6bd-0000-4a00-a000-000000000472"));
        check.expect(seedA != seedB, "プレイヤーごとにloot seedが分かれる");

        // レア率：多数の独立seedで15%/30%へ収束する
        int standardRare = 0;
        int detourRare = 0;
        int trials = 2000;
        for (int i = 0; i < trials; i++) {
            UUID uuid = new UUID(0x5f65f6bd00000000L + i, i * 31L);
            List<ItemStack> standardLoot = com.understory.village.LootChestService.generateLoot(standard, "understory:probe/standard", uuid);
            List<ItemStack> detourLoot = com.understory.village.LootChestService.generateLoot(detour, "understory:probe/detour", uuid);
            if (standardLoot.stream().anyMatch(stack -> isRareItem(stack))) {
                standardRare++;
            }
            if (detourLoot.stream().anyMatch(stack -> isRareItem(stack))) {
                detourRare++;
            }
        }
        double standardRate = standardRare * 1.0D / trials;
        double detourRate = detourRare * 1.0D / trials;
        check.expect(Math.abs(standardRate - 0.15D) < 0.04D, "本線のレア率は15%へ収束する rate=" + standardRate);
        check.expect(Math.abs(detourRate - 0.30D) < 0.05D, "寄り道のレア率は30%へ収束する rate=" + detourRate);
    }

    private static boolean isRareItem(ItemStack stack) {
        String key = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
        return key.equals("understory:picking_basket") || key.equals("understory:moon_crystal_shard") || key.equals("understory:scratched_record_harvest");
    }

    private static boolean sameLoot(List<ItemStack> a, List<ItemStack> b) {
        if (a.size() != b.size()) {
            return false;
        }
        for (int i = 0; i < a.size(); i++) {
            if (!ItemStack.isSameItemSameComponents(a.get(i), b.get(i)) || a.get(i).getCount() != b.get(i).getCount()) {
                return false;
            }
        }
        return true;
    }

    private static void verifyNpcsAndGestures(VerificationChecker check, ServerLevel level, List<ServerPlayer> players) {
        checkNpc(check, level, "moon_viewing_elder", "月見翁");
        checkNpc(check, level, "reef_resident_flee", "逃げる住人");
        checkNpc(check, level, "reef_resident_watch", "眺める住人");
        checkNpc(check, level, "reef_resident_pick", "拾う住人");
        ServerPlayer player = VerificationPlayers.realPlayer(level, "vs23_npc");
        players.add(player);
        for (String role : List.of("reef_resident_flee", "reef_resident_watch", "reef_resident_pick")) {
            Villager resident = findRole(level, role);
            if (resident == null) {
                continue;
            }
            player.setPos(resident.getX() + 2.0D, resident.getY(), resident.getZ() + 2.0D);
            MoonForestContentService.applyResidentGestures(player);
        }
        Villager flee = findRole(level, "reef_resident_flee");
        Villager watch = findRole(level, "reef_resident_watch");
        Villager pick = findRole(level, "reef_resident_pick");
        check.expect(flee != null && flee.getPersistentData().contains("understory_last_flee_tick"), "逃げる住人が逃げる仕草だけを行う");
        if (flee != null) {
            String placementId = flee.getPersistentData().getString(VillageNpcService.PLACEMENT_TAG);
            for (int i = 0; i < 90; i++) {
                player.setPos(flee.getX() + 1.0D, flee.getY(), flee.getZ());
                MoonForestContentService.applyResidentGestures(player);
            }
            double fleeDrift = VillageNpcService.placementPosition(placementId)
                    .map(home -> Math.hypot(flee.getX() - (home.x() + 0.5D), flee.getZ() - (home.z() + 0.5D)))
                    .orElse(Double.MAX_VALUE);
            check.expect(fleeDrift <= 12.0D,
                    "逃げる住人はlifecycle監査域から外れない drift=" + fleeDrift);
            ResourceLocation fleePlacementKey = ResourceLocation.tryParse(placementId);
            PlacementDefinition fleePlacement = fleePlacementKey == null
                    ? null
                    : UnderstoryContentManager.placements().get(fleePlacementKey);
            if (fleePlacement == null) {
                check.expect(false, "逃げる住人の配置定義を現在の正本から解決できる");
            } else {
                Position fleePost = ContentPlacementService.resolvePosition(fleePlacement).orElseThrow();
                double bodyX = flee.getX();
                double bodyZ = flee.getZ();
                // 旧セーブには移動後でもmanual_positionタグのない身体が残りうる。
                // 役割がmobileなら、tag欠損を直す再着座でも身体位置を巻き戻さないことを確認する。
                flee.removeTag("understory_npc_manual_position");
                boolean rematerialized = ContentPlacementService.materialize(level, placementId, fleePlacement, fleePost);
                double bodyResetDrift = Math.hypot(flee.getX() - bodyX, flee.getZ() - bodyZ);
                check.expect(rematerialized && bodyResetDrift < 0.1D,
                        "逃げた住人の身体位置を初期postへ戻さない drift=" + bodyResetDrift);
            }
        }
        check.expect(watch != null && watch.getPersistentData().contains("understory_last_watch_tick"), "眺める住人が眺める仕草だけを行う");
        check.expect(pick != null && pick.getPersistentData().contains("understory_last_pick_tick"), "拾う住人が拾う仕草だけを行う");
    }

    private static void checkNpc(VerificationChecker check, ServerLevel level, String role, String name) {
        Villager resident = findRole(level, role);
        List<Villager> all = level.getEntitiesOfClass(Villager.class, new AABB(220, 50, -45, 395, 105, 105),
                villager -> role.equals(VillageNpcService.roleOf(villager)) && !villager.isRemoved());
        check.expect(all.size() == 1 && resident != null
                        && resident.getCustomName() != null && name.equals(resident.getCustomName().getString())
                        && !"拾い人の翁".equals(resident.getCustomName().getString()),
                name + " が最小実体として重複せず配置される");
        if (resident != null) {
            // 配置セルの水平4方向に家具が2面以上接すると、立ち姿が建具へ埋まって見える（#560の実機観測）。
            // 重要NPCの初期配置は周囲1blockのクリアランスを持つことを構造で固定する。
            BlockPos feet = resident.blockPosition();
            long solidNeighbors = java.util.stream.Stream.of(
                            feet.north(), feet.south(), feet.east(), feet.west())
                    .filter(pos -> level.getBlockState(pos).isSolidRender(level, pos))
                    .count();
            check.expect(solidNeighbors <= 1,
                    name + " の初期配置は周囲にクリアランスを持つ（家具の2面以上への密着なし——#560）");
        }
    }

    private static Villager findRole(ServerLevel level, String role) {
        List<Villager> matches = level.getEntitiesOfClass(Villager.class, new AABB(220, 50, -45, 395, 105, 105),
                villager -> role.equals(VillageNpcService.roleOf(villager)) && !villager.isRemoved());
        return matches.isEmpty() ? null : matches.getFirst();
    }

    private static void verifyOriginAffinity(VerificationChecker check, MinecraftServer server, ServerLevel level, List<ServerPlayer> players) {
        ServerPlayer owner = VerificationPlayers.realPlayer(level, "vs23_owner");
        players.add(owner);
        var seedResult = OriginDeliveryService.enqueue(owner, "vs23test|l1", "l1", false,
                new ItemStack(Items.WHEAT_SEEDS), false, level.getGameTime());
        var stoneResult = OriginDeliveryService.enqueue(owner, "vs23test|l1", "l1", false,
                new ItemStack(Items.COBBLESTONE), false, level.getGameTime());
        check.expect(seedResult.queued() && stoneResult.queued(), "検証用の由来物を未配達キューへ入れられる");
        int materialized = OriginDeliveryService.syncNow(server);
        check.expect(materialized >= 2, "由来物が月の林へ動的着地する");
        Optional<OriginDeliveryData.DeliveryRecord> seed = OriginDeliveryService.deliveryData(server).record(seedResult.deliveryId());
        Optional<OriginDeliveryData.DeliveryRecord> stone = OriginDeliveryService.deliveryData(server).record(stoneResult.deliveryId());
        check.expect(seed.isPresent() && OriginDeliveryService.DESTINATION_ORCHARD.equals(seed.orElseThrow().destination)
                        && stone.isPresent() && OriginDeliveryService.DESTINATION_PATH_CORNER.equals(stone.orElseThrow().destination),
                "由来物がアフィニティどおり果樹園/径の隅へ分かれる");
        check.expect(seed.isPresent() && OriginDeliveryData.STATUS_MATERIALIZED.equals(seed.orElseThrow().status)
                        && stone.isPresent() && OriginDeliveryData.STATUS_MATERIALIZED.equals(stone.orElseThrow().status)
                        && seed.orElseThrow().hasPosition && stone.orElseThrow().hasPosition,
                "由来物が配達台帳へ実体化済みの着地点を残す");
        boolean originKept = seed.isPresent() && stone.isPresent()
                && seed.orElseThrow().ownerUuid.equals(owner.getUUID())
                && stone.orElseThrow().ownerUuid.equals(owner.getUUID());
        check.expect(originKept, "由来札に所有者が残り表示分岐へ使える");
    }

    /** TX-01-NOMI03/04：物置と露営へ近づくと正典本文の場所語りが1度だけ出る。 */
    private static void verifyNomiPlaceLines(VerificationChecker check, ServerLevel level, List<ServerPlayer> players) {
        ServerPlayer player = VerificationPlayers.realPlayer(level, "vs23_nomi_lines");
        players.add(player);
        level.addNewPlayer(player);
        com.understory.attachment.PlayerNomiState.Editor editor =
                player.getData(UnderstoryAttachments.PLAYER_NOMI.get()).edit();
        editor.setMet(true);
        player.setData(UnderstoryAttachments.PLAYER_NOMI.get(), editor.build());

        // twice_discarded_storage anchor（318,64,4）——camp anchor（325,68,-8）とは約14m離れており、
        // 半径10m/12mでは相互に届かない配置になっている。
        player.moveTo(318.5, 65.0, 4.5, 0.0F, 0.0F);
        com.understory.nomi.NomiService.evaluatePlayer(player, 1000L);
        check.expect("ノミ「……ここ、奥に行くほど、深く流れるみたいだよ」".equals(
                player.getData(UnderstoryAttachments.PLAYER_NOMI.get()).lastMessage()),
                "二度棄ての物置でTX-01-NOMI03の正典本文が出る actual="
                        + player.getData(UnderstoryAttachments.PLAYER_NOMI.get()).lastMessage());

        player.moveTo(325.5, 69.0, -7.5, 0.0F, 0.0F);
        com.understory.nomi.NomiService.evaluatePlayer(player, 1100L);
        check.expect("ノミ「……ここ、誰かが泊まってたんだね」".equals(
                player.getData(UnderstoryAttachments.PLAYER_NOMI.get()).lastMessage()),
                "前任の露営でTX-01-NOMI04の正典本文が出る actual="
                        + player.getData(UnderstoryAttachments.PLAYER_NOMI.get()).lastMessage());
    }

    private static void verifyTwiceDiscarding(VerificationChecker check, MinecraftServer server, List<ServerPlayer> players) {
        ServerPlayer player = VerificationPlayers.realPlayer((ServerLevel) players.getFirst().level(), "vs23_twice");
        players.add(player);
        TwiceDiscardedData twice = TwiceDiscardedData.get(server);
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.DIRT, 3));
        int ordinaryBefore = twice.records().size();
        int dirtBefore = twice.aggregateCount(player.getUUID(), "minecraft:dirt");
        MoonForestContentService.acceptTwiceDiscarded(player, InteractionHand.MAIN_HAND);
        check.expect(twice.records().size() == ordinaryBefore
                        && twice.aggregateCount(player.getUUID(), "minecraft:dirt") == dirtBefore + 1
                        && player.getItemInHand(InteractionHand.MAIN_HAND).getCount() == 2,
                "普通のガラクタを二度棄てしてもfull snapshotを増やさず種類×量へ圧縮する");

        int canonicalBefore = twice.records().size();
        int snapshotsBefore = twice.deduplicatedSnapshotCount();
        ItemStack namedPaper = new ItemStack(Items.PAPER, 1);
        namedPaper.set(DataComponents.CUSTOM_NAME, net.minecraft.network.chat.Component.literal("vs23の再会紙"));
        twice.record(namedPaper, player, 41_000L);
        int firstCanonicalIndex = twice.records().size() - 1;
        String firstCanonicalHash = twice.records().get(firstCanonicalIndex).snapshotHash();
        twice.record(namedPaper.copy(), player, 41_020L);
        check.expect(twice.records().size() == canonicalBefore + 2
                        && twice.deduplicatedSnapshotCount() == snapshotsBefore + 1
                        && twice.snapshotStorageBytes() > 0,
                "canonical individual memoryは同一itemTagをdedupしつつ参照を残す");

        int warningsBefore = twice.warningEventCount();
        int recordsBeforeWarning = twice.records().size();
        System.setProperty("understory.twiceDiscardedSnapshotWarnBytes", "1");
        try {
            twice.record(namedPaper.copy(), player, 41_040L);
        } finally {
            System.clearProperty("understory.twiceDiscardedSnapshotWarnBytes");
        }
        check.expect(twice.warningEventCount() > warningsBefore
                        && twice.records().size() == recordsBeforeWarning + 1,
                "snapshot byte閾値超過は拒否やsilent truncationでなく警告しつつ正本を残す");

        ServerPlayer other = VerificationPlayers.realPlayer((ServerLevel) players.getFirst().level(), "vs23_twice_other");
        players.add(other);
        ItemStack otherMemory = new ItemStack(Items.PAPER, 1);
        otherMemory.set(DataComponents.CUSTOM_NAME, net.minecraft.network.chat.Component.literal("vs23他人の再会紙"));
        for (int i = 0; i < 130; i++) {
            twice.record(otherMemory, other, 42_000L + i);
        }
        String finalHash = firstCanonicalHash;
        check.expect(twice.records().stream().anyMatch(record -> player.getUUID().equals(record.playerId())
                        && finalHash.equals(record.snapshotHash())),
                "他ownerが大量投入しても自分のcanonical individual memoryをFIFOで落とさない");
        boolean noSeatDelivery = OriginDeliveryService.deliveryData(server).recordsView().values().stream()
                .noneMatch(record -> "draft_seat".equals(record.destination));
        check.expect(noSeatDelivery, "二度棄ての着点へ実体配達しない");
    }

}
