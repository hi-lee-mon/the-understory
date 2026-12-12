package com.understory.salvage;

import com.understory.TheUnderstory;
import com.understory.content.ContentDefinitions.PlacementAnchor;
import com.understory.content.ContentDefinitions.PlacementDefinition;
import com.understory.content.ReefLayoutDefinitions.LayoutAnchor;
import com.understory.content.ReefLayoutDefinitions.Position;
import com.understory.content.ReefLayoutDefinitions.ReefLayoutDefinition;
import com.understory.content.UnderstoryContentManager;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.entity.SignText;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.event.level.ChunkEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * VS-16：静的配置定義をチャンク読込時に冪等へ実体化する最小サービス。
 * 配置の正本は JSON、動的状態は ContentPlacementData、実体は SalvageObjectEntity に分ける。
 */
public final class ContentPlacementService {
    public static final int PLACEMENT_SCHEMA_VERSION = 2;

    private ContentPlacementService() {
    }

    public static ContentPlacementData placementData(MinecraftServer server) {
        return server.overworld().getDataStorage()
                .computeIfAbsent(ContentPlacementData.factory(), ContentPlacementData.DATA_NAME);
    }

    public static void onChunkLoad(ChunkEvent.Load event) {
        if (!(event.getLevel() instanceof ServerLevel level) || level.isClientSide) {
            return;
        }
        ChunkPos chunkPos = event.getChunk().getPos();
        for (Map.Entry<ResourceLocation, PlacementDefinition> entry : UnderstoryContentManager.placements().entrySet()) {
            PlacementDefinition placement = entry.getValue();
            if (!shouldHandle(level, placement)) {
                continue;
            }
            Optional<Position> resolved = resolvePosition(placement);
            if (resolved.isEmpty()) {
                TheUnderstory.LOGGER.warn("[VS-16] 配置座標を解決できません: {}", entry.getKey());
                continue;
            }
            Position pos = resolved.get();
            if ((pos.x() >> 4) == chunkPos.x && (pos.z() >> 4) == chunkPos.z) {
                queueMaterialization(level, entry.getKey().toString(), chunkPos);
            }
        }
    }

    /**
     * チャンク読込イベント直後は、そのチャンクへ保存済み実体がまだ visible になっていない。
     * 1 tick 後へ実体化を遅らせ、永続化済み実体を二重生成しないようにする。
     */
    private static void queueMaterialization(ServerLevel level, String placementId, ChunkPos chunkPos) {
        PendingKey key = new PendingKey(level.getServer(), level.dimension().location().toString(), chunkPos.x, chunkPos.z);
        synchronized (PENDING) {
            PENDING.computeIfAbsent(key, unused -> new java.util.HashSet<>()).add(placementId);
        }
    }

    public static void onServerTick(net.neoforged.neoforge.event.tick.ServerTickEvent.Post event) {
        processPending(event.getServer());
    }

    public static void onServerStopping(net.neoforged.neoforge.event.server.ServerStoppingEvent event) {
        synchronized (PENDING) {
            PENDING.clear();
        }
        com.understory.village.VillageNpcService.clearRuntimeState(event.getServer());
    }

    public static void processPending(MinecraftServer server) {
        Map<PendingKey, Set<String>> batch;
        synchronized (PENDING) {
            if (PENDING.isEmpty()) {
                return;
            }
            batch = new java.util.HashMap<>();
            PENDING.entrySet().removeIf(entry -> {
                if (entry.getKey().server() == server) {
                    batch.put(entry.getKey(), new java.util.HashSet<>(entry.getValue()));
                    return true;
                }
                return false;
            });
        }
        if (batch.isEmpty()) {
            return;
        }
        for (Map.Entry<PendingKey, Set<String>> entry : batch.entrySet()) {
            PendingKey key = entry.getKey();
            ServerLevel level = server.getLevel(net.minecraft.resources.ResourceKey.create(
                    net.minecraft.core.registries.Registries.DIMENSION,
                    ResourceLocation.parse(key.dimension())));
            if (level == null) {
                continue;
            }
            for (String placementId : entry.getValue()) {
                PlacementDefinition placement = UnderstoryContentManager.placements().get(ResourceLocation.parse(placementId));
                if (placement == null || !shouldHandle(level, placement)) {
                    continue;
                }
                Optional<Position> resolved = resolvePosition(placement);
                if (resolved.isEmpty()) {
                    continue;
                }
                Position pos = resolved.get();
                materialize(level, placementId, placement, pos);
            }
        }
    }

    private static boolean shouldHandle(ServerLevel level, PlacementDefinition placement) {
        if (!Set.of("salvage_object", "environment_text", "structure", "npc", "loot_chest",
                "moonlight_streak", "molder_root", "waiting_beast").contains(placement.type())) {
            return false;
        }
        if (placement.verificationOnly() && !verificationPlacementsActive()) {
            return false;
        }
        return placement.dimension().equals(level.dimension().location().toString());
    }

    /** 実機確認では vs16verify の自動検証を止めつつ、検証配置だけを有効化できる。 */
    private static boolean verificationPlacementsActive() {
        return Boolean.parseBoolean(System.getProperty("understory.vs16verify", "false"))
                || Boolean.parseBoolean(System.getProperty("understory.vs16placements", "false"));
    }

    private record PendingKey(MinecraftServer server, String dimension, int x, int z) {
    }

    private static final Map<PendingKey, Set<String>> PENDING = new java.util.HashMap<>();

    /** 検証・後続の動的生成からも使える実体化処理。戻り値は新規実体化または既存再利用があったか。 */
    public static boolean materialize(ServerLevel level, String placementId, PlacementDefinition placement, Position pos) {
        ContentPlacementData state = placementData(level.getServer());
        if ("environment_text".equals(placement.type())) {
            return materializeEnvironmentText(level, placementId, placement, pos, state);
        }
        if ("structure".equals(placement.type())) {
            return materializeStructure(level, placementId, placement, pos, state);
        }
        if ("npc".equals(placement.type())) {
            return materializeNpc(level, placementId, placement, pos, state);
        }
        if ("loot_chest".equals(placement.type())) {
            return materializeLootChest(level, placementId, pos, state);
        }
        if ("moonlight_streak".equals(placement.type())) {
            return com.understory.moonlight.MoonlightEnvironmentService.materializeStreak(level, placementId, pos, state);
        }
        if ("molder_root".equals(placement.type())) {
            return com.understory.moonlight.MoonlightEnvironmentService.materializeRoot(level, placementId, placement, pos, state);
        }
        if ("waiting_beast".equals(placement.type())) {
            return com.understory.moonlight.MoonlightEnvironmentService.materializeBeast(level, placementId, pos, state);
        }
        if ((SalvageObjectData.WORLD_UNIQUE.equals(placement.layer()) || SalvageObjectData.SHARED_ORIGIN.equals(placement.layer()))
                && state.isTaken(placementId)) {
            return false;
        }
        if (SalvageObjectData.INDIVIDUAL.equals(placement.layer())) {
            if (placement.targetUuid().isEmpty()) {
                TheUnderstory.LOGGER.warn("[VS-16] individual 配置には target_uuid が必要です: {}", placementId);
                return false;
            }
            if (state.hasAcquired(placementId, placement.targetUuid().orElseThrow())) {
                return false;
            }
        }

        AABB chunkBox = chunkBox(level, pos);
        List<SalvageObjectEntity> matches = new ArrayList<>(level.getEntitiesOfClass(
                SalvageObjectEntity.class,
                chunkBox,
                entity -> !entity.isRemoved()
                        && placementId.equals(entity.placementId())
                        && entity.targetUuid().equals(placement.targetUuid())));
        SalvageObjectEntity kept = matches.isEmpty() ? null : matches.getFirst();
        for (int i = 1; i < matches.size(); i++) {
            matches.get(i).discard();
        }
        if (kept == null) {
            var lorePage = placement.lorePageId()
                    .map(ResourceLocation::parse)
                    .map(UnderstoryContentManager::lorePage)
                    .orElse(null);
            var stack = SalvageObjectFactory.createStack(placementId, placement, lorePage);
            kept = new SalvageObjectEntity(com.understory.foreign.UnderstoryEntities.SALVAGE_OBJECT.get(), level);
            kept.configure(placementId, placement.layer(), placement.lorePageId(), placement.targetUuid(), stack);
            kept.setPos(pos.x() + 0.5D, pos.y(), pos.z() + 0.5D);
            if (!level.addFreshEntity(kept)) {
                return false;
            }
        }
        state.markMaterialized(placementId, PLACEMENT_SCHEMA_VERSION);
        return true;
    }

    /** VS-22：固定構造物は一度だけ骨格配置し、以後の再起動では重複生成しない。 */
    private static boolean materializeStructure(
            ServerLevel level,
            String placementId,
            PlacementDefinition placement,
            Position pos,
            ContentPlacementData state) {
        if (placement.subject().isEmpty()) {
            return false;
        }
        if (state.isMaterialized(placementId)) {
            return true;
        }
        String kind = placement.subject().orElseThrow();
        BlockPos built = kind.startsWith("moon_")
                ? com.understory.village.MoonForestStructureBuilder.build(level, blockPos(pos), kind)
                : com.understory.village.VillageStructureBuilder.build(level, blockPos(pos), kind);
        state.markMaterializedAt(placementId, PLACEMENT_SCHEMA_VERSION, built.asLong());
        return true;
    }


    /** VS-23：個別層抽選へ接続する宝箱。中身はブロックへ置かず、開封者ごとに都度生成する。 */
    private static boolean materializeLootChest(ServerLevel level, String placementId, Position pos, ContentPlacementData state) {
        if (state.isMaterialized(placementId)) {
            return true;
        }
        BlockPos chestPos = seatLootChestPosition(level, new BlockPos(pos.x(), pos.y() + 1, pos.z()));
        level.setBlock(chestPos, net.minecraft.world.level.block.Blocks.CHEST.defaultBlockState(), 3);
        state.markMaterializedAt(placementId, PLACEMENT_SCHEMA_VERSION, chestPos.asLong());
        return true;
    }

    /** 宝箱は設計アンカー高さより実地表を優先する。浅瀬や祠縁で空中へ浮くと、発見物でなく生成ミスに見えるため。 */
    private static BlockPos seatLootChestPosition(ServerLevel level, BlockPos intended) {
        if (canSeatLootChest(level, intended)) {
            return intended;
        }
        for (int distance = 1; distance <= 6; distance++) {
            BlockPos down = intended.below(distance);
            if (canSeatLootChest(level, down)) {
                return down;
            }
            BlockPos up = intended.above(distance);
            if (canSeatLootChest(level, up)) {
                return up;
            }
        }
        return intended;
    }

    private static boolean canSeatLootChest(ServerLevel level, BlockPos pos) {
        var state = level.getBlockState(pos);
        if (!state.isAir() && !state.canBeReplaced() && !state.is(Blocks.WATER)) {
            return false;
        }
        var below = level.getBlockState(pos.below());
        return !below.isAir() && !below.canBeReplaced() && !below.is(Blocks.WATER) && !below.is(Blocks.LAVA);
    }

    /** VS-22：固定NPCは常に実体を探索し、欠損時だけ再構成・重複時は1体へ畳む。 */
    private static boolean materializeNpc(
            ServerLevel level,
            String placementId,
            PlacementDefinition placement,
            Position pos,
            ContentPlacementData state) {
        if (placement.subject().isEmpty()) {
            return false;
        }
        if ("moon_viewing_elder".equals(placement.subject().orElseThrow())
                && com.understory.chapter.ChapterProgressData.get(level.getServer())
                        .chapter(com.understory.chapter.ChapterEndingService.CHAPTER01).elderRescued) {
            // 救出後の翁は村側の共有状態が正本。林の配置アンカーへ二度目の身体を戻さない。
            return false;
        }
        boolean present = com.understory.village.VillageNpcService.materialize(
                level, placementId, placement.subject().orElseThrow(), displayNameForRole(placement.subject().orElseThrow()), blockPos(pos));
        state.markMaterializedAt(placementId, PLACEMENT_SCHEMA_VERSION, blockPos(pos).asLong());
        return present;
    }

    private static java.util.Optional<String> displayNameForRole(String role) {
        return switch (role) {
            case "village_elder" -> java.util.Optional.of("拾い人の翁");
            case "scrap_child" -> java.util.Optional.of("拾い子");
            case "moon_viewing_elder" -> java.util.Optional.of("月見翁");
            case "reef_resident_flee" -> java.util.Optional.of("逃げる住人");
            case "reef_resident_watch" -> java.util.Optional.of("眺める住人");
            case "reef_resident_pick" -> java.util.Optional.of("拾う住人");
            default -> java.util.Optional.empty();
        };
    }

    /** VS-20：前任落書きを看板の表面→裏面へ実文順で置く。 */
    private static boolean materializeEnvironmentText(
            ServerLevel level,
            String placementId,
            PlacementDefinition placement,
            Position pos,
            ContentPlacementData state) {
        if (placement.text().isEmpty() || placement.text().orElseThrow().isEmpty()) {
            return false;
        }
        if (state.isMaterialized(placementId)) {
            return true;
        }
        BlockPos signPos = environmentTextPosition(level, pos);
        if (!level.getBlockState(signPos).is(Blocks.OAK_SIGN)) {
            if (!level.isEmptyBlock(signPos) && !level.getBlockState(signPos).canBeReplaced()) {
                return false;
            }
            level.setBlock(signPos, Blocks.OAK_SIGN.defaultBlockState(), 3);
        }
        writeSignText(level, signPos, placement.text().orElseThrow(), placementId.contains("_grf"));
        state.markMaterializedAt(placementId, PLACEMENT_SCHEMA_VERSION, signPos.asLong());
        return true;
    }

    private static BlockPos environmentTextPosition(ServerLevel level, Position pos) {
        // 環境文字は配置アンカー高さを正本にする。Heightmap を使うと、先に建つ骨格の床や梁を
        // 地表と誤認し、台帳喪失後の再配置で看板が構造物の上へ乗り上がる。
        BlockPos candidate = new BlockPos(pos.x(), pos.y() + 1, pos.z());
        for (int i = 0; i < 8 && !level.isEmptyBlock(candidate) && !level.getBlockState(candidate).canBeReplaced(); i++) {
            candidate = candidate.above();
        }
        return candidate;
    }


    /** VS-27：前任の書き入れだけをかすれ文字へ分ける。検証からも同じ分岐を見る。 */
    public static Component environmentTextComponent(String text, boolean faded) {
        return faded ? com.understory.font.UnderstoryFonts.faded(text) : Component.literal(text);
    }

    private static void writeSignText(ServerLevel level, BlockPos pos, String fullText, boolean faded) {
        if (!(level.getBlockEntity(pos) instanceof SignBlockEntity sign)) {
            return;
        }
        List<String> lines = wrapSignText(fullText, 10);
        SignText front = sign.getFrontText();
        SignText back = sign.getBackText();
        for (int i = 0; i < 4; i++) {
            String frontLine = i < lines.size() ? lines.get(i) : "";
            String backLine = i + 4 < lines.size() ? lines.get(i + 4) : "";
            front = front.setMessage(i, environmentTextComponent(frontLine, faded));
            back = back.setMessage(i, environmentTextComponent(backLine, faded));
        }
        sign.setText(front, true);
        sign.setText(back, false);
        sign.setChanged();
    }

    private static List<String> wrapSignText(String text, int width) {
        List<String> lines = new ArrayList<>();
        for (int start = 0; start < text.length(); start += width) {
            lines.add(text.substring(start, Math.min(text.length(), start + width)));
            if (lines.size() == 8) {
                break;
            }
        }
        return lines;
    }

    public static Optional<Position> resolvePosition(PlacementDefinition placement) {
        if (placement.position().isPresent() == placement.anchor().isPresent()) {
            return Optional.empty();
        }
        if (placement.position().isPresent()) {
            return placement.position();
        }
        PlacementAnchor anchorRef = placement.anchor().orElseThrow();
        ReefLayoutDefinition reef = UnderstoryContentManager.reefLayout(ResourceLocation.parse(anchorRef.reef()));
        if (reef == null) {
            return Optional.empty();
        }
        LayoutAnchor anchor = reef.anchor(anchorRef.name());
        if (anchor == null) {
            return Optional.empty();
        }
        Position base = anchor.position();
        Position offset = anchorRef.offset();
        return Optional.of(new Position(base.x() + offset.x(), base.y() + offset.y(), base.z() + offset.z()));
    }

    private static AABB chunkBox(ServerLevel level, Position pos) {
        int minX = (pos.x() >> 4) << 4;
        int minZ = (pos.z() >> 4) << 4;
        return new AABB(minX, level.getMinBuildHeight(), minZ, minX + 16.0D, level.getMaxBuildHeight(), minZ + 16.0D);
    }

    public static BlockPos blockPos(Position pos) {
        return new BlockPos(pos.x(), pos.y(), pos.z());
    }
}
