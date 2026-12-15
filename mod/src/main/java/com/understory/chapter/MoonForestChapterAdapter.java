package com.understory.chapter;

import com.understory.TheUnderstory;
import com.understory.attachment.PlayerChapterStates;
import com.understory.attachment.UnderstoryAttachments;
import com.understory.content.ContentDefinitions;
import com.understory.content.PlacementIndex;
import com.understory.content.ReefLayoutDefinitions.LayoutAnchor;
import com.understory.content.ReefLayoutDefinitions.Position;
import com.understory.content.ReefLayoutDefinitions.ReefLayoutDefinition;
import com.understory.content.UnderstoryContentManager;
import com.understory.encounter.MoonWolfData;
import com.understory.encounter.MoonWolfService;
import com.understory.item.UnderstoryItems;
import com.understory.measurement.MeasurementGameplayService;
import com.understory.moonlight.MoonlightCycleData;
import com.understory.persistence.PersistentEntityLifecycleService;
import com.understory.salvage.ContentPlacementService;
import com.understory.salvage.SalvageObjectData;
import com.understory.salvage.SalvageObjectEntity;
import com.understory.village.VillageNpcService;
import com.understory.worldgen.UnderstoryLevelStems;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * HG-0108c：第1章（月の林）のgameplay adapter。boss判定・参加者・アリーナはMoonWolfServiceへ委譲し、
 * 結末effect（月・農園・世界差分・救出・手紙・村報）の章固有実装をここへ閉じ込める。
 * effect本体はHG-0108dでtyped lifecycleへ移すため、ここの分岐はeffect id/typeを見る境界へ寄せる。
 */
public class MoonForestChapterAdapter implements GameplayAdapter {
    public static final String ID = "moon_wolf_chapter01";
    private static final ResourceLocation DRIFT_BEACH = ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, "drift_beach");
    private static final ResourceLocation MOON_FOREST = ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, "moon_forest");
    private static final String EFFECT_RESCUER_MOVE = "rescuer_move";
    private static final String EFFECT_LETTERS_MOVE = "letters_move";
    private static final String EFFECT_VILLAGE_REPORT_FIRST = "village_report_first";
    private static final String EFFECT_WORLD_DIFFERENCE_FULL = "world_difference_full";
    private static final String EFFECT_WORLD_DIFFERENCE_NEW = "world_difference_new";

    @Override
    public String id() {
        return ID;
    }

    @Override
    public boolean bossCompleted(MinecraftServer server) {
        return MoonWolfService.data(server).state() == MoonWolfData.CombatState.COMPLETED;
    }

    @Override
    public Set<UUID> participants(MinecraftServer server) {
        return MoonWolfService.data(server).participants();
    }

    @Override
    public boolean isParticipant(MinecraftServer server, UUID playerId) {
        return MoonWolfService.data(server).isParticipant(playerId);
    }

    @Override
    public Optional<BlockPos> arenaCenter(MinecraftServer server) {
        return Optional.of(MoonWolfService.arenaCenter());
    }

    /** 幕開け：月・収穫/星・翁・農園・灯り・村報の共有差分を一度だけ適用する。 */
    @Override
    public void applyEndingEffects(MinecraftServer server, ChapterProgressData progress,
                                   ContentDefinitions.ChapterDefinition chapter, ChapterProgressData.ChapterRecord record) {
        ServerLevel level = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        if (level == null) {
            return;
        }
        MoonlightCycleData cycle = MoonWolfService.cycleData(server);
        if (ChapterProgressData.ENDING_FULL_MOON.equals(record.ending)) {
            cycle.resumeForFullMoonEnding();
        } else {
            cycle.acceptNewMoonEnding();
        }
        buildFarm(level, record);
        placeEndingWorldDifference(level, record);
        rescueElder(level, record);
        com.understory.molder.ResidentMolderService.onChapterRescued(server);
        moveLettersToElderDesk(level, record);
        com.understory.village.VillageReportData.get(server).issue(
                "rescuer_arrival", chapter.canonicalId(), "rescuer_arrived",
                "むらだより 第1号",
                "月の林のおじいさんが村に来てくれました——畑を開きます",
                List.of(), server.overworld().getGameTime());
        record.setEffectFlag(EFFECT_VILLAGE_REPORT_FIRST, "issued", true);

        // 村側の復帰演出——音とパーティクルは第1章の幕開けの flavor。
        BlockPos village = driftAnchor("village_center").orElse(new BlockPos(-76, 66, 8));
        level.playSound(null, village, com.understory.sound.UnderstorySoundEvents.EVENT_RESCUE_RETURN.get(), SoundSource.AMBIENT, 0.85F, 1.0F);
        level.sendParticles(ParticleTypes.END_ROD, village.getX() + 0.5D, village.getY() + 3.0D, village.getZ() + 0.5D,
                80, 12.0D, 4.0D, 12.0D, 0.02D);
    }

    /** 救出は結末適用後も遅延reconcileが必要——entity dataの非同期読込を待つ一度きりの例外経路。 */
    @Override
    public void tickChapter(MinecraftServer server, ChapterProgressData progress,
                            ContentDefinitions.ChapterDefinition chapter, ChapterProgressData.ChapterRecord record) {
        if (!record.worldEffectsApplied) {
            return;
        }
        if (server.getTickCount() % (record.effectFlag(EFFECT_RESCUER_MOVE, "completed") ? 100 : 20) != 0) {
            return;
        }
        ServerLevel level = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        if (level == null) {
            return;
        }
        boolean rescuerCompletedBefore = record.effectFlag(EFFECT_RESCUER_MOVE, "completed");
        rescueElder(level, record);
        if (!rescuerCompletedBefore && record.effectFlag(EFFECT_RESCUER_MOVE, "completed")) {
            progress.markDirty();
        }
    }

    /** 既存ワールドの farmBuilt 済み記録を、worldEffects再実行なしで現在schemaへ寄せる。 */
    @Override
    public void ensureLegacyMigrations(MinecraftServer server, ChapterProgressData progress, ChapterProgressData.ChapterRecord record) {
        ensureLegacyFarmMigrated(server, progress, record);
    }

    public boolean ensureLegacyFarmMigrated(MinecraftServer server, ChapterProgressData progress, ChapterProgressData.ChapterRecord record) {
        if (!record.worldEffectsApplied || !farmBuilt(record) || farmSchemaVersion(record) >= 2) {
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

    /** 初回到着：農園の揭示と翁の配置moment。schema post_clearのarrival_visualへ沿う。 */
    @Override
    public void evaluatePlayer(ServerPlayer player, ChapterProgressData.ChapterRecord record) {
        Optional<BlockPos> center = driftAnchor("village_center");
        if (center.isEmpty() || player.distanceToSqr(net.minecraft.world.phys.Vec3.atCenterOf(center.get())) > 18.0D * 18.0D) {
            return;
        }
        PlayerChapterStates states = PlayerChapterStates.get(player);
        String chapterId = ChapterProgressData.CHAPTER01_CANONICAL;
        if (record.effectFlag(EFFECT_RESCUER_MOVE, "completed")) {
            MeasurementGameplayService.fireMomentsForHook(player, hookForChapter("farm_assignment", "village_elder_farm_assignment"));
        }
        if (states.chapter(chapterId).hookFlag("farm_reveal_seen")) {
            return;
        }
        player.setData(UnderstoryAttachments.PLAYER_CHAPTER_STATES.get(),
                states.updateChapter(chapterId, chapter -> chapter.withHookFlag("farm_reveal_seen", true)));
        player.sendSystemMessage(Component.literal(arrivalMessage()));
        BlockPos farm = driftAnchor("village_farm_expansion_plot").orElse(center.get());
        player.serverLevel().sendParticles(player, ParticleTypes.HAPPY_VILLAGER, false,
                farm.getX() + 0.5D, farm.getY() + 2.0D, farm.getZ() + 0.5D, 30, 4.0D, 1.0D, 3.0D, 0.0D);
    }

    /** post_clear.measurement_hooks のschema値を読み、欠けたときだけ第1章の現行値へ落ちる。 */
    private static String hookForChapter(String key, String fallback) {
        var chapter = UnderstoryContentManager.chapter(
                ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, ChapterProgressData.CHAPTER01_CANONICAL));
        if (chapter != null && chapter.postClear().isPresent()
                && chapter.postClear().get().measurementHooks().isJsonObject()
                && chapter.postClear().get().measurementHooks().getAsJsonObject().has(key)) {
            return chapter.postClear().get().measurementHooks().getAsJsonObject().get(key).getAsString();
        }
        return fallback;
    }

    private static String arrivalMessage() {
        var chapter = UnderstoryContentManager.chapter(
                ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, ChapterProgressData.CHAPTER01_CANONICAL));
        if (chapter != null && chapter.postClear().isPresent()
                && chapter.postClear().get().arrivalVisual().isJsonObject()
                && chapter.postClear().get().arrivalVisual().getAsJsonObject().has("message")) {
            return chapter.postClear().get().arrivalVisual().getAsJsonObject().get("message").getAsString();
        }
        return "月見翁が連れた種で、村の農園はもう植え終わっている。";
    }

    private static void buildFarm(ServerLevel level, ChapterProgressData.ChapterRecord record) {
        BlockPos center = driftAnchor("village_farm_expansion_plot").orElse(new BlockPos(-89, 64, 33));
        level.getChunk(center.getX() >> 4, center.getZ() >> 4);
        if (farmBuilt(record)) {
            if (farmSchemaVersion(record) < 2) {
                upgradeLegacyFarm(level, center, record);
                record.setEffectInt(farmEffectId(record), "farm_schema_version", 2);
            }
            return;
        }
        com.understory.village.ModularStructureAssembler.placeCentered(
                level,
                center,
                net.minecraft.resources.ResourceLocation.parse("understory:village/farm_core"),
                (target, direction, depth) -> switch (target) {
                    case "understory:farm_row" -> net.minecraft.resources.ResourceLocation.parse(
                            ChapterProgressData.ENDING_FULL_MOON.equals(record.ending)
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
        record.setEffectFlag(farmEffectId(record), "village_light_added", true);
        record.setEffectFlag(farmEffectId(record), "built", true);
        record.setEffectInt(farmEffectId(record), "farm_schema_version", 2);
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
        var cropState = ChapterProgressData.ENDING_FULL_MOON.equals(record.ending)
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
        if (ChapterProgressData.ENDING_FULL_MOON.equals(record.ending)) {
            if (!record.effectFlag(EFFECT_WORLD_DIFFERENCE_FULL, "harvest_spawned")) {
                spawnDisplayItem(level, "chapter01_full_moon_harvest", orchard.offset(2, 1, 1),
                        new ItemStack(UnderstoryItems.FULL_MOON_FRUIT.get(), 3));
                for (int i = -2; i <= 2; i++) {
                    level.setBlock(new BlockPos(orchard.getX() + i, orchard.getY() + 1, orchard.getZ() - 4),
                            com.understory.block.UnderstoryBlocks.MOONLIGHT_STREAK.get().defaultBlockState(), 3);
                }
                record.setEffectFlag(EFFECT_WORLD_DIFFERENCE_FULL, "harvest_spawned", true);
            }
        } else if (!record.effectFlag(EFFECT_WORLD_DIFFERENCE_NEW, "starlights_placed")) {
            for (int i = 0; i < 6; i++) {
                level.setBlock(new BlockPos(orchard.getX() - 5 + i * 2, orchard.getY() + 8 + (i % 3), orchard.getZ() - 3 + i),
                        Blocks.END_ROD.defaultBlockState(), 3);
            }
            level.setBlock(new BlockPos(orchard.getX() - 5, orchard.getY() + 1, orchard.getZ() + 4), Blocks.OCHRE_FROGLIGHT.defaultBlockState(), 3);
            level.setBlock(new BlockPos(hut.getX() + 1, hut.getY() + 2, hut.getZ() - 2), Blocks.OCHRE_FROGLIGHT.defaultBlockState(), 3);
            record.setEffectFlag(EFFECT_WORLD_DIFFERENCE_NEW, "starlights_placed", true);
            record.setEffectFlag(EFFECT_WORLD_DIFFERENCE_NEW, "forest_lights_placed", true);
        }
    }

    private static void rescueElder(ServerLevel level, ChapterProgressData.ChapterRecord record) {
        BlockPos farm = driftAnchor("village_farm_expansion_plot").orElse(new BlockPos(-89, 64, 33));
        BlockPos hut = moonAnchor("moon_view_hut").orElse(new BlockPos(314, 65, 16));
        PersistentEntityLifecycleService.SearchArea area = VillageNpcService.moonElderRescueArea(level, hut);
        if (!record.effectFlag(EFFECT_RESCUER_MOVE, "completed")) {
            // 救出は一度きりの例外経路だが、hiddenへ残った翁を見落として複製してはいけない。
            // 林側の巡回線と村側の移行先だけをboundedに読み、台帳上の身体があるときはentity dataの非同期読込を待つ。
            for (long chunkKey : area.chunkKeys()) {
                level.getChunk(net.minecraft.world.level.ChunkPos.getX(chunkKey), net.minecraft.world.level.ChunkPos.getZ(chunkKey));
            }
        }
        boolean existingBodyExpected = moonElderPlacementMaterialized(level);
        PersistentEntityLifecycleService.Resolution<Villager> resolution = PersistentEntityLifecycleService.reconcile(
                level,
                Villager.class,
                area,
                entity -> "moon_viewing_elder".equals(VillageNpcService.roleOf(entity)),
                true,
                existingBodyExpected,
                () -> new Villager(net.minecraft.world.entity.EntityType.VILLAGER, level),
                villager -> {
                    villager.getPersistentData().putString(VillageNpcService.ROLE_TAG, "moon_viewing_elder");
                    villager.addTag("understory_npc");
                    villager.addTag("understory_npc_role_moon_viewing_elder");
                    villager.setCustomName(Component.literal("月見翁"));
                    villager.setCustomNameVisible(true);
                    villager.setPersistenceRequired();
                    villager.setInvulnerable(true);
                });
        if (resolution.action() == PersistentEntityLifecycleService.LifecycleAction.DEFERRED_UNLOADED) {
            // 配置台帳上は既に身体があるのに、保存実体の読込だけが終わっていない。
            // ここで新規生成すると再起動・次元往復後のhidden重複へ戻るため、次の短い再試行へ任せる。
            return;
        }
        if (resolution.entity().isEmpty()) {
            return;
        }
        Villager elder = resolution.entity().orElseThrow();
        elder.addTag("understory_npc_manual_position");
        // S2-06以降の動きは村日常巡回サービスが正本。vanilla AIと二重運転すると、
        // 農園から勝手に離れて施設手入れの演技が読めない。
        elder.setNoAi(true);
        if (elder.distanceToSqr(farm.getX() + 2.5D, farm.getY() + 1.0D, farm.getZ() + 1.5D) > 20.0D * 20.0D) {
            elder.teleportTo(farm.getX() + 2.5D, farm.getY() + 1.0D, farm.getZ() + 1.5D);
        }
        boolean firstRescue = !record.effectFlag(EFFECT_RESCUER_MOVE, "completed");
        record.setEffectFlag(EFFECT_RESCUER_MOVE, "completed", true);
        if (firstRescue) {
            MeasurementGameplayService.recordSequenceStep(level.getServer(), playersInUnderstory(level.getServer()), "rescue");
        }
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

    private static boolean moonElderPlacementMaterialized(ServerLevel level) {
        String dimension = level.dimension().location().toString();
        for (PlacementIndex.IndexedPlacement indexed : UnderstoryContentManager.placementIndex()
                .ofTypeAndSubject(dimension, "npc", "moon_viewing_elder")) {
            if (ContentPlacementService.isPlacementActive(level, indexed.definition())
                    && ContentPlacementService.placementData(level.getServer()).isMaterialized(indexed.id().toString())) {
                return true;
            }
        }
        return false;
    }

    private static void moveLettersToElderDesk(ServerLevel level, ChapterProgressData.ChapterRecord record) {
        if (record.effectFlag(EFFECT_LETTERS_MOVE, "completed")) {
            return;
        }
        BlockPos farm = driftAnchor("village_farm_expansion_plot").orElse(new BlockPos(-89, 64, 33));
        BlockPos desk = new BlockPos(farm.getX() + 3, farm.getY() + 1, farm.getZ() + 3);
        level.setBlock(desk, Blocks.SPRUCE_PLANKS.defaultBlockState(), 3);
        level.setBlock(desk.above(), Blocks.LECTERN.defaultBlockState(), 3);
        ItemStack letters = new ItemStack(Items.WRITTEN_BOOK);
        letters.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME, Component.literal("月見翁の手紙の束"));
        spawnDisplayItem(level, com.understory.salvage.ContentPlacementIds.decor("chapter01_elder_letter_bundle"), desk.above().north(), letters);
        record.setEffectFlag(EFFECT_LETTERS_MOVE, "completed", true);
    }

    private static String farmEffectId(ChapterProgressData.ChapterRecord record) {
        return ChapterProgressData.ENDING_NEW_MOON.equals(record.ending) ? "farm_new" : "farm_full";
    }

    private static boolean farmBuilt(ChapterProgressData.ChapterRecord record) {
        return record.effectFlag(farmEffectId(record), "built");
    }

    private static int farmSchemaVersion(ChapterProgressData.ChapterRecord record) {
        return record.effectInt(farmEffectId(record), "farm_schema_version");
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
