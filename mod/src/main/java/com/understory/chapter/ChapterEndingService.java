package com.understory.chapter;

import com.understory.TheUnderstory;
import com.understory.attachment.UnderstoryAttachments;
import com.understory.content.ReefLayoutDefinitions.LayoutAnchor;
import com.understory.content.ReefLayoutDefinitions.Position;
import com.understory.content.ReefLayoutDefinitions.ReefLayoutDefinition;
import com.understory.content.UnderstoryContentManager;
import com.understory.encounter.MoonWolfData;
import com.understory.encounter.MoonWolfService;
import com.understory.item.UnderstoryItems;
import com.understory.moonlight.MoonlightCycleData;
import com.understory.network.EndingBlackoutPayload;
import com.understory.network.EndingVisualPayload;
import com.understory.network.OpenEndingScreenPayload;
import com.understory.salvage.SalvageObjectData;
import com.understory.salvage.SalvageObjectEntity;
import com.understory.village.VillageNpcService;
import com.understory.village.VillageProgressData;
import com.understory.world.SharedChronicleData;
import com.understory.worldgen.UnderstoryLevelStems;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** VS-26：結末綴じ・幕切れ・救出・村変化のサーバー権威骨格。 */
public final class ChapterEndingService {
    public static final String CHAPTER01 = "chapter01";
    public static final int BLACKOUT_TICKS = 200;
    public static final int ENDING_FRAGMENT_TOTAL = 4;
    private static final ResourceLocation DRIFT_BEACH = ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, "drift_beach");
    private static final ResourceLocation MOON_FOREST = ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, "moon_forest");

    private ChapterEndingService() {
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        tick(event.getServer());
    }

    public static void tick(MinecraftServer server) {
        ChapterProgressData progress = ChapterProgressData.get(server);
        ChapterProgressData.ChapterRecord record = progress.chapter(CHAPTER01);
        long now = server.overworld().getGameTime();
        if (server.getTickCount() % 20 == 0) {
            ensureFinalPageAfterDefeat(server, progress, record);
        }
        if (record.worldEffectsApplied && server.getTickCount() % 100 == 0) {
            ServerLevel level = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
            if (level != null) {
                rescueElder(level, record);
            }
        }
        if (server.getTickCount() % 20 == 0) {
            ensureLegacyFarmMigrated(server);
        }
        if (record.isBound() && !record.worldEffectsApplied) {
            if (record.blackoutTicksRemaining > 0) {
                if (record.blackoutTicksRemaining % 40 == 0) {
                    playBindingSound(server, 0.4F);
                }
                record.blackoutTicksRemaining--;
                progress.markDirty();
            }
            if (record.blackoutTicksRemaining <= 0 || now >= record.blackoutEndsAt) {
                applyWorldEffects(server, progress, record);
            }
        }
    }

    public static void onPlayerTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || player.level().isClientSide()) {
            return;
        }
        if (player.level().dimension() != UnderstoryLevelStems.THE_UNDERSTORY_LEVEL || player.tickCount % 20 != 0) {
            return;
        }
        evaluatePlayer(player);
    }

    public static void evaluatePlayer(ServerPlayer player) {
        ChapterProgressData progress = ChapterProgressData.get(player.server);
        ChapterProgressData.ChapterRecord record = progress.chapter(CHAPTER01);
        if (!record.worldEffectsApplied) {
            return;
        }
        updatePersonalRegistry(player, progress, record);
        ensureForecastPage(player, record);
        revealFarmAtFirstArrival(player, record);
    }

    /** 撃破後：参加者へ白紙の最終頁を渡し、最初の1回だけ画面を開く。 */
    private static void ensureFinalPageAfterDefeat(MinecraftServer server, ChapterProgressData progress, ChapterProgressData.ChapterRecord record) {
        MoonWolfData wolf = MoonWolfService.data(server);
        if (wolf.state() != MoonWolfData.CombatState.COMPLETED) {
            return;
        }
        for (UUID participant : wolf.participants()) {
            ServerPlayer player = server.getPlayerList().getPlayer(participant);
            if (player == null || player.level().dimension() != UnderstoryLevelStems.THE_UNDERSTORY_LEVEL) {
                continue;
            }
            ensureFinalPage(player);
            CompoundTag state = player.getData(UnderstoryAttachments.PLAYER_CHAPTER01.get());
            if (!state.getBoolean("ending_screen_auto_opened")) {
                state.putBoolean("ending_screen_auto_opened", true);
                player.setData(UnderstoryAttachments.PLAYER_CHAPTER01.get(), state);
                openEndingScreen(player);
            }
        }
    }

    public static void ensureFinalPage(ServerPlayer player) {
        CompoundTag state = player.getData(UnderstoryAttachments.PLAYER_CHAPTER01.get());
        if (player.getInventory().countItem(UnderstoryItems.BLANK_FINAL_PAGE.get()) > 0) {
            state.putBoolean("blank_final_page_received", true);
        } else if (!state.getBoolean("blank_final_page_received")) {
            ItemStack page = new ItemStack(UnderstoryItems.BLANK_FINAL_PAGE.get());
            state.putBoolean("blank_final_page_received", true);
            if (!player.getInventory().add(page) && !state.getBoolean("blank_final_page_overflow_dropped")) {
                player.drop(page, false);
                state.putBoolean("blank_final_page_overflow_dropped", true);
            }
        }
        player.setData(UnderstoryAttachments.PLAYER_CHAPTER01.get(), state);
    }

    /** 最終頁の実体を失くしても、自分のノミへ話しかければ綴じ画面へ戻れるようにする。 */
    public static void onEntityInteract(net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.EntityInteract event) {
        if (!(event.getEntity() instanceof ServerPlayer player)
                || !(event.getTarget() instanceof com.understory.nomi.NomiEntity nomi)
                || !player.getUUID().equals(nomi.getOwnerUUID())
                || player.level().dimension() != UnderstoryLevelStems.THE_UNDERSTORY_LEVEL
                || MoonWolfService.data(player.server).state() != MoonWolfData.CombatState.COMPLETED) {
            return;
        }
        CompoundTag state = player.getData(UnderstoryAttachments.PLAYER_CHAPTER01.get());
        if (!state.getBoolean("blank_final_page_received")) {
            return;
        }
        openEndingScreen(player);
    }

    public static void openEndingScreen(ServerPlayer player) {
        ChapterProgressData progress = ChapterProgressData.get(player.server);
        ChapterProgressData.ChapterRecord record = progress.chapter(CHAPTER01);
        updatePersonalRegistry(player, progress, record);
        PacketDistributor.sendToPlayer(player, new OpenEndingScreenPayload(
                record.ending.id(),
                record.binderName,
                endingFragmentCount(player),
                ENDING_FRAGMENT_TOTAL,
                !record.isBound()));
    }

    public static void handleSelect(ServerPlayer player, String choiceId) {
        ChapterProgressData.EndingChoice choice = ChapterProgressData.EndingChoice.byName(choiceId);
        if (choice != ChapterProgressData.EndingChoice.FULL_MOON && choice != ChapterProgressData.EndingChoice.NEW_MOON) {
            return;
        }
        var chapterDefinition = UnderstoryContentManager.chapter(ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, "chapter01_moon_forest"));
        if (chapterDefinition == null || !chapterDefinition.endingChoices().contains(choiceId)) {
            return;
        }
        ChapterProgressData progress = ChapterProgressData.get(player.server);
        ChapterProgressData.ChapterRecord record = progress.chapter(CHAPTER01);
        CompoundTag state = player.getData(UnderstoryAttachments.PLAYER_CHAPTER01.get());
        if (player.level().dimension() != UnderstoryLevelStems.THE_UNDERSTORY_LEVEL
                || MoonWolfService.data(player.server).state() != MoonWolfData.CombatState.COMPLETED
                || !state.getBoolean("blank_final_page_received")) {
            return;
        }
        if (record.isBound()) {
            openEndingScreen(player);
            return;
        }
        long now = player.server.overworld().getGameTime();
        record.ending = choice;
        record.binderUuid = player.getUUID().toString();
        record.binderName = player.getGameProfile().getName();
        record.boundAt = now;
        record.blackoutEndsAt = now + BLACKOUT_TICKS;
        record.blackoutTicksRemaining = BLACKOUT_TICKS;
        progress.stagnationIndex(CHAPTER01, 0);
        progress.markDirty();

        VillageProgressData.get(player.server).markChapterCompleted(CHAPTER01, player);
        markPersonalRecord(player, progress, record, "binder");
        MoonWolfData wolf = MoonWolfService.data(player.server);
        BlockPos arena = MoonWolfService.arenaCenter();
        for (ServerPlayer online : playersInUnderstory(player.server)) {
            if (online.level().dimension() != UnderstoryLevelStems.THE_UNDERSTORY_LEVEL) {
                continue;
            }
            boolean witness = !online.getUUID().equals(player.getUUID())
                    && (wolf.isParticipant(online.getUUID())
                    || online.distanceToSqr(net.minecraft.world.phys.Vec3.atCenterOf(arena)) <= 48.0D * 48.0D);
            if (witness) {
                markPersonalRecord(online, progress, record, "witness");
                record.witnessNames.add(online.getGameProfile().getName());
                com.understory.molder.MolderEconomyService.applyChapterClearRecovery(online);
            }
            if (online.getUUID().equals(player.getUUID())) {
                com.understory.molder.MolderEconomyService.applyChapterClearRecovery(online);
            }
            if (witness || online.getUUID().equals(player.getUUID())) {
                PacketDistributor.sendToPlayer(online, new EndingBlackoutPayload(BLACKOUT_TICKS));
                online.playNotifySound(com.understory.sound.UnderstorySoundEvents.EVENT_CURTAIN_FALL.get(),
                        net.minecraft.sounds.SoundSource.AMBIENT, 0.85F, 1.0F);
                online.sendSystemMessage(Component.literal(record.binderName + "が結末を綴じた。"));
            }
        }
        progress.markDirty();
        playBindingSound(player.server, 0.9F);
    }


    private static List<ServerPlayer> playersInUnderstory(MinecraftServer server) {
        java.util.LinkedHashMap<UUID, ServerPlayer> players = new java.util.LinkedHashMap<>();
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (player.level().dimension() == UnderstoryLevelStems.THE_UNDERSTORY_LEVEL) {
                players.put(player.getUUID(), player);
            }
        }
        ServerLevel level = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        if (level != null) {
            for (ServerPlayer player : level.players()) {
                players.putIfAbsent(player.getUUID(), player);
            }
        }
        return List.copyOf(players.values());
    }

    private static void markPersonalRecord(ServerPlayer player, ChapterProgressData progress,
                                           ChapterProgressData.ChapterRecord record, String role) {
        CompoundTag state = player.getData(UnderstoryAttachments.PLAYER_CHAPTER01.get());
        state.putString("chapter01_ending_role", role);
        state.putString("chapter01_ending", record.ending.id());
        state.putBoolean("chapter01_record_written", true);
        updatePersonalRegistry(player, progress, record);
        player.setData(UnderstoryAttachments.PLAYER_CHAPTER01.get(), state);
    }

    /** 検証や後続イベントから個別の「見届けた」記録を補うための入口。 */
    public static void markWitnessForTest(ServerPlayer player) {
        ChapterProgressData progress = ChapterProgressData.get(player.server);
        markPersonalRecord(player, progress, progress.chapter(CHAPTER01), "witness");
    }

    /** 12-U2-Q2：淀み指標の参照入力は個別層派生。共有層の結末は読むだけで、個人側へ写す。 */
    public static void updatePersonalRegistry(ServerPlayer player, ChapterProgressData progress, ChapterProgressData.ChapterRecord record) {
        CompoundTag state = player.getData(UnderstoryAttachments.PLAYER_CHAPTER01.get());
        state.putString("chapter_registry_chapter01", record.worldEffectsApplied ? "rescued" : record.isBound() ? "bound" : "unbound");
        for (java.util.Map.Entry<String, Integer> entry : progress.stagnationIndexes().entrySet()) {
            state.putInt("stagnation_" + entry.getKey(), entry.getValue());
        }
        state.putString("forecast_target", progress.mostStagnantChapter());
        player.setData(UnderstoryAttachments.PLAYER_CHAPTER01.get(), state);
    }

    public static int endingFragmentCount(ServerPlayer player) {
        int count = 0;
        for (int i = 1; i <= ENDING_FRAGMENT_TOTAL; i++) {
            String id = "understory:chapter01_end0" + i;
            if (player.getData(UnderstoryAttachments.PLAYER_DISCARDS.get()).acquiredLoreIds().contains(id)
                    || player.getData(UnderstoryAttachments.PLAYER_DISCARDS.get()).acquiredLoreIds().contains("chapter01_end0" + i)) {
                count++;
            }
        }
        return count;
    }

    private static void playBindingSound(MinecraftServer server, float volume) {
        // 綴じ音は暗転演出そのもの。初回は決意の一拍、暗転中の間欠は volume 0.4 で細く繋ぐ。
        // アリーナ中心の位置音にすると、選択位置によって
        // 字幕だけ出て実音がほぼ無音になるため、国にいる各プレイヤーへ直接届ける。
        for (ServerPlayer player : playersInUnderstory(server)) {
            player.playNotifySound(com.understory.sound.UnderstorySoundEvents.UI_PAGE_BIND.get(), SoundSource.PLAYERS, volume, 1.0F);
        }
    }

    /** 幕開け：月・収穫/星・翁・農園・灯り・村報の共有差分を一度だけ適用する。 */
    private static void applyWorldEffects(MinecraftServer server, ChapterProgressData progress, ChapterProgressData.ChapterRecord record) {
        ServerLevel level = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        if (level == null) {
            return;
        }
        MoonlightCycleData cycle = MoonWolfService.cycleData(server);
        if (record.ending == ChapterProgressData.EndingChoice.FULL_MOON) {
            cycle.resumeForFullMoonEnding();
        } else {
            cycle.acceptNewMoonEnding();
        }
        buildFarm(level, record);
        placeEndingWorldDifference(level, record);
        rescueElder(level, record);
        com.understory.molder.ResidentMolderService.onChapterRescued(server);
        moveLettersToElderDesk(level, record);
        record.reportIssued = true;
        record.worldEffectsApplied = true;
        progress.markDirty();

        SharedChronicleData.get(server).addEntry(record.binderName + "が" + CHAPTER01 + "を" + record.ending.id() + "で綴じた");
        for (ServerPlayer online : playersInUnderstory(server)) {
            if (online.level().dimension() == UnderstoryLevelStems.THE_UNDERSTORY_LEVEL) {
                PacketDistributor.sendToPlayer(online, new EndingVisualPayload(record.ending.id(), 200));
                online.sendSystemMessage(Component.literal("幕が開いた。色と動きと音が、村へ戻ってくる。"));
            }
        }
        BlockPos village = driftAnchor("village_center").orElse(new BlockPos(-76, 66, 8));
        level.playSound(null, village, com.understory.sound.UnderstorySoundEvents.EVENT_RESCUE_RETURN.get(), SoundSource.AMBIENT, 0.85F, 1.0F);
        level.sendParticles(ParticleTypes.END_ROD, village.getX() + 0.5D, village.getY() + 3.0D, village.getZ() + 0.5D,
                80, 12.0D, 4.0D, 12.0D, 0.02D);
    }

    /** 既存ワールドの farmBuilt 済み記録を、worldEffects再実行なしで現在schemaへ寄せる。 */
    public static boolean ensureLegacyFarmMigrated(MinecraftServer server) {
        ChapterProgressData progress = ChapterProgressData.get(server);
        ChapterProgressData.ChapterRecord record = progress.chapter(CHAPTER01);
        if (!record.worldEffectsApplied || !record.farmBuilt || record.farmSchemaVersion >= 2) {
            return false;
        }
        ServerLevel level = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        if (level == null) {
            return false;
        }
        buildFarm(level, record);
        progress.markDirty();
        return true;
    }

    private static void buildFarm(ServerLevel level, ChapterProgressData.ChapterRecord record) {
        BlockPos center = driftAnchor("village_farm_expansion_plot").orElse(new BlockPos(-89, 64, 33));
        level.getChunk(center.getX() >> 4, center.getZ() >> 4);
        if (record.farmBuilt) {
            if (record.farmSchemaVersion < 2) {
                upgradeLegacyFarm(level, center, record);
                record.farmSchemaVersion = 2;
            }
            return;
        }
        com.understory.village.ModularStructureAssembler.placeCentered(
                level,
                center,
                net.minecraft.resources.ResourceLocation.parse("understory:village/farm_core"),
                (target, direction, depth) -> switch (target) {
                    case "understory:farm_row" -> net.minecraft.resources.ResourceLocation.parse(
                            record.ending == ChapterProgressData.EndingChoice.FULL_MOON
                                    ? "understory:village/farm_row_fullmoon"
                                    : "understory:village/farm_row_eve");
                    case "understory:farm_storage" -> net.minecraft.resources.ResourceLocation.parse("understory:village/farm_storage");
                    default -> null;
                },
                1);
        // 結末差分は作物モジュール側が持つ。ここでは農園が村の灯りとして読める灯りだけを保証する。
        BlockPos lightPost = new BlockPos(center.getX() + 4, center.getY() + 1, center.getZ() - 3);
        level.setBlock(lightPost, Blocks.OAK_FENCE.defaultBlockState(), 3);
        level.setBlock(lightPost.above(), Blocks.LANTERN.defaultBlockState(), 3);
        record.villageLightAdded = true;
        record.farmBuilt = true;
        record.farmSchemaVersion = 2;
    }

    /** 旧骨格の畑を壊さず、欠けた縁・灯り・物置と、空きへだけ作物列を補う既存ワールド移行。 */
    private static void upgradeLegacyFarm(ServerLevel level, BlockPos center, ChapterProgressData.ChapterRecord record) {
        for (int x = center.getX() - 5; x <= center.getX() + 5; x++) {
            for (int z = center.getZ() - 4; z <= center.getZ() + 4; z++) {
                boolean edge = x == center.getX() - 5 || x == center.getX() + 5
                        || z == center.getZ() - 4 || z == center.getZ() + 4;
                boolean gate = z == center.getZ() - 4 && x == center.getX();
                if (edge && !gate) {
                    placeIfReplaceable(level, new BlockPos(x, center.getY() + 1, z), Blocks.OAK_FENCE.defaultBlockState());
                }
            }
        }
        var cropState = record.ending == ChapterProgressData.EndingChoice.FULL_MOON
                ? com.understory.block.UnderstoryBlocks.FULL_MOON_CROP.get().defaultBlockState()
                : com.understory.block.UnderstoryBlocks.EVE_FRUIT_CROP.get().defaultBlockState();
        for (int x = center.getX() - 3; x <= center.getX() + 3; x++) {
            for (int z : new int[]{center.getZ() - 1, center.getZ() + 1}) {
                BlockPos cropPos = new BlockPos(x, center.getY() + 1, z);
                BlockPos soilPos = cropPos.below();
                var soil = level.getBlockState(soilPos);
                var currentCrop = level.getBlockState(cropPos);
                if ((currentCrop.isAir() || currentCrop.canBeReplaced())
                        && (soil.is(Blocks.FARMLAND) || soil.is(Blocks.GRASS_BLOCK) || soil.is(Blocks.DIRT))) {
                    if (!soil.is(Blocks.FARMLAND)) {
                        level.setBlock(soilPos, Blocks.FARMLAND.defaultBlockState(), 3);
                    }
                    placeIfReplaceable(level, cropPos, cropState);
                }
            }
        }
        placeIfReplaceable(level, center.offset(3, 1, 3), Blocks.COMPOSTER.defaultBlockState());
        placeIfReplaceable(level, center.offset(4, 1, 3), Blocks.BARREL.defaultBlockState());
        placeIfReplaceable(level, center.offset(-4, 1, 3), Blocks.CHEST.defaultBlockState());
        BlockPos lightPost = center.offset(4, 1, -3);
        placeIfReplaceable(level, lightPost, Blocks.OAK_FENCE.defaultBlockState());
        if (level.getBlockState(lightPost).is(Blocks.OAK_FENCE)) {
            placeIfReplaceable(level, lightPost.above(), Blocks.LANTERN.defaultBlockState());
        }
    }

    private static void placeIfReplaceable(ServerLevel level, BlockPos pos, net.minecraft.world.level.block.state.BlockState state) {
        var current = level.getBlockState(pos);
        if (current.isAir() || current.canBeReplaced()) {
            level.setBlock(pos, state, 3);
        }
    }

    private static void placeEndingWorldDifference(ServerLevel level, ChapterProgressData.ChapterRecord record) {
        BlockPos orchard = moonAnchor("unwritten_orchard").orElse(new BlockPos(286, 66, 33));
        BlockPos hut = moonAnchor("moon_view_hut").orElse(new BlockPos(314, 65, 16));
        level.getChunk(orchard.getX() >> 4, orchard.getZ() >> 4);
        level.getChunk(hut.getX() >> 4, hut.getZ() >> 4);
        if (record.ending == ChapterProgressData.EndingChoice.FULL_MOON) {
            if (!record.harvestSpawned) {
                spawnDisplayItem(level, "chapter01_full_moon_harvest", orchard.offset(2, 1, 1),
                        new ItemStack(UnderstoryItems.FULL_MOON_FRUIT.get(), 3));
                for (int i = -2; i <= 2; i++) {
                    level.setBlock(new BlockPos(orchard.getX() + i, orchard.getY() + 1, orchard.getZ() - 4),
                            com.understory.block.UnderstoryBlocks.MOONLIGHT_STREAK.get().defaultBlockState(), 3);
                }
                record.harvestSpawned = true;
            }
        } else if (!record.starlightsPlaced) {
            for (int i = 0; i < 6; i++) {
                level.setBlock(new BlockPos(orchard.getX() - 5 + i * 2, orchard.getY() + 8 + (i % 3), orchard.getZ() - 3 + i),
                        Blocks.END_ROD.defaultBlockState(), 3);
            }
            level.setBlock(new BlockPos(orchard.getX() - 5, orchard.getY() + 1, orchard.getZ() + 4), Blocks.OCHRE_FROGLIGHT.defaultBlockState(), 3);
            level.setBlock(new BlockPos(hut.getX() + 1, hut.getY() + 2, hut.getZ() - 2), Blocks.OCHRE_FROGLIGHT.defaultBlockState(), 3);
            record.starlightsPlaced = true;
            record.forestLightsPlaced = true;
        }
    }

    private static void rescueElder(ServerLevel level, ChapterProgressData.ChapterRecord record) {
        BlockPos farm = driftAnchor("village_farm_expansion_plot").orElse(new BlockPos(-89, 64, 33));
        // 戦闘終了時の丘と元の小屋を先に読み、保存済みの翁が未読込チャンクへ残ったまま複製されないようにする。
        if (!record.elderRescued) {
            BlockPos arena = MoonWolfService.arenaCenter();
            level.getChunk(arena.getX() >> 4, arena.getZ() >> 4);
            BlockPos hut = moonAnchor("moon_view_hut").orElse(new BlockPos(314, 65, 16));
            level.getChunk(hut.getX() >> 4, hut.getZ() >> 4);
        }
        List<Villager> elders = new ArrayList<>();
        for (Villager villager : level.getEntitiesOfClass(Villager.class,
                new net.minecraft.world.phys.AABB(-140, 30, -80, 430, 130, 130),
                entity -> "moon_viewing_elder".equals(VillageNpcService.roleOf(entity)))) {
            elders.add(villager);
        }
        Villager elder = elders.isEmpty() ? null : elders.getFirst();
        for (int i = 1; i < elders.size(); i++) {
            elders.get(i).discard();
        }
        if (elder == null) {
            elder = new Villager(net.minecraft.world.entity.EntityType.VILLAGER, level);
            elder.getPersistentData().putString(VillageNpcService.ROLE_TAG, "moon_viewing_elder");
            elder.addTag("understory_npc");
            elder.addTag("understory_npc_role_moon_viewing_elder");
            elder.setCustomName(Component.literal("月見翁"));
            elder.setCustomNameVisible(true);
            elder.setPersistenceRequired();
            elder.setInvulnerable(true);
            if (!level.addFreshEntity(elder)) {
                return;
            }
        }
        elder.addTag("understory_npc_manual_position");
        // S2-06以降の動きは村日常巡回サービスが正本。vanilla AIと二重運転すると、
        // 農園から勝手に離れて施設手入れの演技が読めない。
        elder.setNoAi(true);
        if (elder.distanceToSqr(farm.getX() + 2.5D, farm.getY() + 1.0D, farm.getZ() + 1.5D) > 20.0D * 20.0D) {
            elder.teleportTo(farm.getX() + 2.5D, farm.getY() + 1.0D, farm.getZ() + 1.5D);
        }
        record.elderRescued = true;
    }

    private static void moveLettersToElderDesk(ServerLevel level, ChapterProgressData.ChapterRecord record) {
        if (record.lettersMoved) {
            return;
        }
        BlockPos farm = driftAnchor("village_farm_expansion_plot").orElse(new BlockPos(-89, 64, 33));
        BlockPos desk = new BlockPos(farm.getX() + 3, farm.getY() + 1, farm.getZ() + 3);
        level.setBlock(desk, Blocks.SPRUCE_PLANKS.defaultBlockState(), 3);
        level.setBlock(desk.above(), Blocks.LECTERN.defaultBlockState(), 3);
        ItemStack letters = new ItemStack(Items.WRITTEN_BOOK);
        letters.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME, Component.literal("月見翁の手紙の束"));
        spawnDisplayItem(level, com.understory.salvage.ContentPlacementIds.decor("chapter01_elder_letter_bundle"), desk.above().north(), letters);
        record.lettersMoved = true;
    }

    private static void spawnDisplayItem(ServerLevel level, String placementId, BlockPos pos, ItemStack stack) {
        // 結末適用時にプレイヤーが村側へいていても、共有世界差分は林側チャンクへ確定させる。
        level.getChunk(pos.getX() >> 4, pos.getZ() >> 4);
        List<SalvageObjectEntity> existing = level.getEntitiesOfClass(SalvageObjectEntity.class,
                new net.minecraft.world.phys.AABB(pos).inflate(4.0D),
                entity -> placementId.equals(entity.placementId()) && !entity.isRemoved());
        if (!existing.isEmpty()) {
            return;
        }
        SalvageObjectEntity object = new SalvageObjectEntity(com.understory.foreign.UnderstoryEntities.SALVAGE_OBJECT.get(), level);
        object.configure(placementId, SalvageObjectData.WORLD_UNIQUE, Optional.empty(), Optional.empty(), stack);
        object.setPos(pos.getX() + 0.5D, pos.getY() + 0.2D, pos.getZ() + 0.5D);
        level.addFreshEntity(object);
    }

    private static void ensureForecastPage(ServerPlayer player, ChapterProgressData.ChapterRecord record) {
        CompoundTag state = player.getData(UnderstoryAttachments.PLAYER_CHAPTER01.get());
        if (state.getBoolean("forecast_harbor_written")) {
            return;
        }
        state.putBoolean("forecast_harbor_written", true);
        state.putString("forecast_harbor_line", "封を切られなかった手紙が積もる港へ");
        player.setData(UnderstoryAttachments.PLAYER_CHAPTER01.get(), state);
        player.sendSystemMessage(Component.literal("ノミ「……東だ。手紙の気配が、淀んでいる」"));
        com.understory.village.VillageBookService.openGuidebookAtForecastPage(player);
        showHarborCue(player);
    }

    private static void showHarborCue(ServerPlayer player) {
        net.minecraft.world.phys.Vec3 start = player.position().add(0.0D, 1.2D, 0.0D);
        net.minecraft.world.phys.Vec3 direction = new net.minecraft.world.phys.Vec3(0.9D, 0.0D, -0.45D).normalize();
        for (int i = 1; i <= 7; i++) {
            net.minecraft.world.phys.Vec3 point = start.add(direction.scale(i * 1.6D));
            player.serverLevel().sendParticles(player, ParticleTypes.END_ROD, false,
                    point.x, point.y, point.z, 2, 0.04D, 0.04D, 0.04D, 0.0D);
        }
    }

    private static void revealFarmAtFirstArrival(ServerPlayer player, ChapterProgressData.ChapterRecord record) {
        Optional<BlockPos> center = driftAnchor("village_center");
        if (center.isEmpty() || player.distanceToSqr(net.minecraft.world.phys.Vec3.atCenterOf(center.get())) > 18.0D * 18.0D) {
            return;
        }
        CompoundTag state = player.getData(UnderstoryAttachments.PLAYER_CHAPTER01.get());
        if (state.getBoolean("farm_reveal_seen")) {
            return;
        }
        state.putBoolean("farm_reveal_seen", true);
        player.setData(UnderstoryAttachments.PLAYER_CHAPTER01.get(), state);
        player.sendSystemMessage(Component.literal("月見翁が連れた種で、村の農園はもう植え終わっている。"));
        BlockPos farm = driftAnchor("village_farm_expansion_plot").orElse(center.get());
        player.serverLevel().sendParticles(player, ParticleTypes.HAPPY_VILLAGER, false,
                farm.getX() + 0.5D, farm.getY() + 2.0D, farm.getZ() + 0.5D, 30, 4.0D, 1.0D, 3.0D, 0.0D);
    }

    private static Optional<BlockPos> driftAnchor(String name) {
        return anchor(DRIFT_BEACH, name);
    }

    private static Optional<BlockPos> moonAnchor(String name) {
        return anchor(MOON_FOREST, name);
    }

    private static Optional<BlockPos> anchor(ResourceLocation reefId, String name) {
        ReefLayoutDefinition reef = UnderstoryContentManager.reefLayout(reefId);
        if (reef == null) {
            return Optional.empty();
        }
        LayoutAnchor anchor = reef.anchor(name);
        if (anchor == null) {
            return Optional.empty();
        }
        Position position = anchor.position();
        return Optional.of(new BlockPos(position.x(), position.y(), position.z()));
    }
}
