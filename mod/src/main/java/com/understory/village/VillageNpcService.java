package com.understory.village;

import com.understory.content.PlacementIdMigration;
import com.understory.content.PlacementIndex;
import com.understory.persistence.PersistentEntityLifecycleService;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.npc.Villager;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** VS-22：村の固定NPCを配置IDで冪等に再構成する。 */
public final class VillageNpcService {
    public static final String PLACEMENT_TAG = "understory_npc_placement";
    public static final String ROLE_TAG = "understory_npc_role";

    private static final Set<String> BODY_POSITION_ROLES = Set.of(
            "village_elder", "scrap_child", "moon_viewing_elder", EdgeResidentVisitService.ROLE, "nameless_resident", LighthouseKeeperService.ROLE);
    private static final Map<net.minecraft.server.MinecraftServer, Map<String, Villager>> RECENTLY_SEATED = new java.util.WeakHashMap<>();

    private VillageNpcService() {
    }

    public static void clearRuntimeState(net.minecraft.server.MinecraftServer server) {
        RECENTLY_SEATED.remove(server);
    }

    /** 配置IDの現在の解決位置。datapack再読込後の座標もここで正本へ合わせる。 */
    public static Optional<com.understory.content.ReefLayoutDefinitions.Position> placementPosition(String placementId) {
        placementId = canonicalPlacementId(placementId);
        if (placementId.isEmpty()) {
            return Optional.empty();
        }
        net.minecraft.resources.ResourceLocation placementKey = net.minecraft.resources.ResourceLocation.tryParse(placementId);
        if (placementKey == null) {
            return Optional.empty();
        }
        com.understory.content.ContentDefinitions.PlacementDefinition placement =
                com.understory.content.UnderstoryContentManager.placements().get(placementKey);
        if (placement == null) {
            return Optional.empty();
        }
        return com.understory.salvage.ContentPlacementService.resolvePosition(placement);
    }

    /** 配置を正本にしたmobile NPCの水平移動可否。外へ出る動きは止め、内側へ戻る動きは許す。 */
    public static boolean canMoveWithinPlacementArea(
            net.minecraft.world.entity.Entity entity,
            net.minecraft.world.phys.Vec3 next,
            double horizontalRadius) {
        String placementId = entity.getPersistentData().getString(PLACEMENT_TAG);
        return placementPosition(placementId)
                .map(home -> {
                    double homeX = home.x() + 0.5D;
                    double homeZ = home.z() + 0.5D;
                    double currentDx = entity.getX() - homeX;
                    double currentDz = entity.getZ() - homeZ;
                    double nextDx = next.x - homeX;
                    double nextDz = next.z - homeZ;
                    double currentDistanceSqr = currentDx * currentDx + currentDz * currentDz;
                    double nextDistanceSqr = nextDx * nextDx + nextDz * nextDz;
                    double radiusSqr = horizontalRadius * horizontalRadius;
                    return nextDistanceSqr <= radiusSqr || nextDistanceSqr < currentDistanceSqr;
                })
                .orElse(false);
    }

    /** 固定NPCの活動域。mobileな村NPCは村区域、月見翁と気配級住人は月の林へ限定する。 */
    public static PersistentEntityLifecycleService.SearchArea searchAreaFor(String role, BlockPos pos) {
        if ("village_elder".equals(role) || "scrap_child".equals(role)
                || EdgeResidentVisitService.ROLE.equals(role) || "nameless_resident".equals(role)) {
            return villageLifecycleArea();
        }
        if ("moon_viewing_elder".equals(role)) {
            // 月狼イベント中は小屋から採取の丘の縁まで進む。半径だけでは端まで届かず、
            // 全域走査にもしたくないので、小屋から arena までの巡回線へ沿って絞る。
            return moonElderForestArea(pos);
        }
        if (LighthouseKeeperService.ROLE.equals(role)) {
            // 灯台守は船尾で救出され、村の手紙屋へ移る。posだけを見ると移転元/先のどちらかを見落とす。
            return LighthouseKeeperService.lifecycleSearchArea();
        }
        if (role.startsWith("reef_resident_")) {
            // 移動leashは10mだが、攻撃ノックバックや保存/読込の端数を含めても漏らさないよう監査は16m。
            return PersistentEntityLifecycleService.SearchArea.aroundBlock(pos, 16);
        }
        return PersistentEntityLifecycleService.SearchArea.aroundBlock(pos, 10);
    }


    /** 村側のlifecycle監査域。境界での接触押し出しを拾うため、歩行区域より水平8mだけ広く読む。 */
    private static PersistentEntityLifecycleService.SearchArea villageLifecycleArea() {
        return PersistentEntityLifecycleService.SearchArea.aroundBox(
                VillageDailyLifeService.villageBox().inflate(8.0D, 0.0D, 8.0D));
    }

    /** 月見翁が小屋と採取の丘の間を往復する線分だけを、重複のないchunk集合へ変換する。 */
    private static PersistentEntityLifecycleService.SearchArea moonElderForestArea(BlockPos hutPos) {
        BlockPos arena = com.understory.encounter.MoonWolfService.arenaCenter();
        PersistentEntityLifecycleService.SearchArea area =
                PersistentEntityLifecycleService.SearchArea.aroundBlock(hutPos, 16);
        double dx = arena.getX() - hutPos.getX();
        double dz = arena.getZ() - hutPos.getZ();
        int steps = Math.max(1, (int) Math.ceil(Math.sqrt(dx * dx + dz * dz) / 16.0D));
        for (int i = 1; i <= steps; i++) {
            int x = (int) Math.round(hutPos.getX() + dx * i / steps);
            int z = (int) Math.round(hutPos.getZ() + dz * i / steps);
            int y = (int) Math.round(hutPos.getY() + (arena.getY() - hutPos.getY()) * (double) i / steps);
            area = PersistentEntityLifecycleService.SearchArea.union(area,
                    PersistentEntityLifecycleService.SearchArea.aroundBlock(new BlockPos(x, y, z), 16));
        }
        return area;
    }

    public static PersistentEntityLifecycleService.SearchArea searchAreaAcrossPositions(
            String role, BlockPos pos, BlockPos legacyPos) {
        PersistentEntityLifecycleService.SearchArea area = searchAreaFor(role, pos);
        if (!pos.equals(legacyPos)) {
            area = PersistentEntityLifecycleService.SearchArea.union(area, searchAreaFor(role, legacyPos));
        }
        return area;
    }

    public static String lifecycleKey(String placementId, String role) {
        return "npc:" + canonicalIdentityKey(placementId, role);
    }

    private static String canonicalIdentityKey(String placementId, String role) {
        if (usesRoleIdentity(role)) {
            return "role:" + role;
        }
        return "placement:" + canonicalPlacementId(placementId);
    }

    /** 配置IDを跨ぐ役割、または共有縁の地へ1人だけ出る内部roleは、配置ではなくrole自体を一意性の正本にする。 */
    private static boolean usesRoleIdentity(String role) {
        return "moon_viewing_elder".equals(role) || EdgeDumpKeeperService.ROLE.equals(role) || LighthouseKeeperService.ROLE.equals(role);
    }

    /**
     * mobile NPCは初期postへ戻さず、活動域内の現在の身体を採用する。
     * 返したResolutionのentityが入ったときだけ、呼び出し側が配置台帳をmaterializedへ進めること。
     */
    public static PersistentEntityLifecycleService.Resolution<Villager> materialize(
            ServerLevel level,
            String placementId,
            String role,
            Optional<String> displayName,
            BlockPos pos,
            boolean deferWhenUnloaded,
            PersistentEntityLifecycleService.SearchArea area) {
        boolean bodyPositionAuthoritative = isBodyPositionAuthoritative(role);
        PersistentEntityLifecycleService.Resolution<Villager> resolution = PersistentEntityLifecycleService.reconcile(
                level,
                Villager.class,
                area,
                villager -> matchesIdentity(villager, placementId, role),
                true,
                deferWhenUnloaded,
                () -> new Villager(EntityType.VILLAGER, level),
                villager -> {
                    applyIdentity(villager, placementId, role, displayName);
                    if (EdgeResidentVisitService.ROLE.equals(role)) {
                        EdgeResidentVisitService.markVisitCycle(villager, level.getGameTime());
                    }
                    villager.setPos(pos.getX() + 0.5D, pos.getY() + 1.0D, pos.getZ() + 0.5D);
                    if (bodyPositionAuthoritative) {
                        villager.addTag("understory_npc_manual_position");
                    }
                });
        if (resolution.action() == PersistentEntityLifecycleService.LifecycleAction.DEDUPED) {
            for (int i = 1; i < resolution.scan().matches().size(); i++) {
                VillageDailyLifeService.clearPath(resolution.scan().matches().get(i).entity().getUUID());
            }
        }
        resolution.entity().ifPresent(villager -> {
            configureExisting(villager, placementId, role, displayName, pos, bodyPositionAuthoritative);
            RECENTLY_SEATED.computeIfAbsent(level.getServer(), unused -> new HashMap<>()).put(canonicalPlacementId(placementId), villager);
        });
        return resolution;
    }

    private static boolean isBodyPositionAuthoritative(String role) {
        // 気配級住人も警戒・敵対では移動する。WAITING中の仕草が静かでも、
        // 身体が動きうる役割はすべて初期postではなく現在位置を正本にする。
        return BODY_POSITION_ROLES.contains(role) || role.startsWith("reef_resident_");
    }

    private static void configureExisting(
            Villager villager,
            String placementId,
            String role,
            Optional<String> displayName,
            BlockPos pos,
            boolean bodyPositionAuthoritative) {
        boolean manualPosition = villager.getTags().contains("understory_npc_manual_position");
        applyIdentity(villager, placementId, role, displayName);
        if (bodyPositionAuthoritative) {
            // 日常巡回・逃走などで動くNPCは、chunk再読込や配置冪等化で初期postへ引き戻さない。
            villager.addTag("understory_npc_manual_position");
        }
        if (!manualPosition && !bodyPositionAuthoritative) {
            villager.setPos(pos.getX() + 0.5D, pos.getY() + 1.0D, pos.getZ() + 0.5D);
        }
    }

    private static void applyIdentity(Villager villager, String placementId, String role, Optional<String> displayName) {
        // 旧tagが残ったまま再着座するとroleOf/uniqueKeyOfが配置と食い違う。
        // 役割tagは一意の索引なので、付け替え前に古いものを落として正本へ揃える。
        for (String tag : List.copyOf(villager.getTags())) {
            if (tag.startsWith("understory_npc_role_") || tag.startsWith("understory_npc_place_")) {
                villager.removeTag(tag);
            }
        }
        villager.getPersistentData().putString(PLACEMENT_TAG, canonicalPlacementId(placementId));
        villager.getPersistentData().putString(ROLE_TAG, role);
        villager.addTag("understory_npc");
        villager.addTag(roleTag(role));
        villager.addTag(placementTag(placementId));
        displayName.ifPresent(name -> villager.setCustomName(Component.literal(name)));
        villager.setCustomNameVisible(true);
        villager.setPersistenceRequired();
        villager.setInvulnerable(true);
        villager.setNoAi(true);
    }

    private static boolean matchesIdentity(Villager villager, String placementId, String role) {
        String uniqueKey = uniqueKeyOf(villager);
        if (canonicalIdentityKey(placementId, role).equals(uniqueKey)) {
            return true;
        }
        // 古い村NPCは配置タグを持たず役割だけで保存されていた。現在の村役割は1人ずつなので、
        // legacy role-onlyの身体は採用して配置IDを補写する。複数配置を持つ気配級住人へは使わない。
        return ("village_elder".equals(role) || "scrap_child".equals(role))
                && ("role:" + role).equals(uniqueKey);
    }

    /**
     * 固定NPCの重複は、配置アンカーのチャンク読込だけでは畳めない。
     * visibleな既存身体があるjoinだけを止め、hiddenだけの一致は後続のbounded監査へ残す。
     */
    public static void onEntityJoinLevel(EntityJoinLevelEvent event) {
        if (!(event.getEntity() instanceof Villager joining)
                || event.getLevel().isClientSide()
                || !(event.getLevel() instanceof ServerLevel level)) {
            return;
        }
        String key = uniqueKeyOf(joining);
        if (key.isEmpty()) {
            return;
        }
        String role = roleOf(joining);
        PersistentEntityLifecycleService.SearchArea area = joinSearchArea(level, joining, role);
        PersistentEntityLifecycleService.ScanResult<Villager> scan = PersistentEntityLifecycleService.scan(
                level,
                Villager.class,
                area,
                villager -> villager != joining && key.equals(uniqueKeyOf(villager)));
        if (!scan.hasMatches() || scan.matches().stream().noneMatch(PersistentEntityLifecycleService.EntityMatch::visible)) {
            // hidden一致があるうちはlast-seenを後着bodyへ上書きしない。join前後の両位置を抱えた
            // bounded監査で1体へ畳み、残した正本の位置だけを台帳へ進める。
            placementIdForJoin(level, joining, role).ifPresent(placementId -> {
                java.util.function.Consumer<Villager> ledgerPreferred = preferred -> {
                    if (tracksPlacementLedger(role)) {
                        com.understory.salvage.ContentPlacementService.placementData(level.getServer()).markMaterializedAt(
                                placementId,
                                com.understory.salvage.ContentPlacementService.PLACEMENT_SCHEMA_VERSION,
                                preferred.blockPosition().asLong());
                    }
                };
                Map<java.util.UUID, Long> knownCandidateChunks = scan.matches().stream()
                        .collect(java.util.stream.Collectors.toMap(
                                match -> match.entity().getUUID(),
                                match -> new net.minecraft.world.level.ChunkPos(match.entity().blockPosition()).toLong()));
                if (scan.hasMatches()) {
                    PersistentEntityLifecycleService.deferDuplicateResolution(
                            level,
                            "npc-join:" + placementId,
                            area,
                            joining.blockPosition(),
                            Villager.class,
                            villager -> key.equals(uniqueKeyOf(villager)),
                            joining.getUUID(),
                            knownCandidateChunks,
                            ledgerPreferred);
                } else {
                    if (tracksPlacementLedger(role)) {
                        com.understory.salvage.ContentPlacementService.placementData(level.getServer()).markMaterializedAt(
                                placementId,
                                com.understory.salvage.ContentPlacementService.PLACEMENT_SCHEMA_VERSION,
                                joining.blockPosition().asLong());
                    }
                    if (!scan.sectionsLoaded()) {
                        PersistentEntityLifecycleService.deferDuplicateResolution(
                                level,
                                "npc-join:" + placementId,
                                area,
                                joining.blockPosition(),
                                Villager.class,
                                villager -> key.equals(uniqueKeyOf(villager)),
                                joining.getUUID(),
                                Map.of(),
                                ledgerPreferred);
                    }
                }
            });
            return;
        }
        // joinイベントは実体がLevelへ入る前に発火する。visibleな身体を正として、
        // 後から来た同キーの身体は入場させない。既存側に複数残っている場合もここで畳む。
        event.setCanceled(true);
        for (int i = 1; i < scan.matches().size(); i++) {
            discardFixedNpc(scan.matches().get(i).entity());
        }
    }


    /** joinしたNPCに対応する現在の配置ID。救出経路の古い月見翁だけは役割keyから配置を引く。 */
    private static Optional<String> placementIdForJoin(ServerLevel level, Villager joining, String role) {
        String placementId = canonicalPlacementId(joining.getPersistentData().getString(PLACEMENT_TAG));
        if (!placementId.isEmpty()) {
            return Optional.of(placementId);
        }
        if (!"moon_viewing_elder".equals(role)) {
            return Optional.empty();
        }
        String dimension = level.dimension().location().toString();
        for (PlacementIndex.IndexedPlacement indexed : com.understory.content.UnderstoryContentManager.placementIndex()
                .ofTypeAndSubject(dimension, "npc", role)) {
            if (com.understory.salvage.ContentPlacementService.isPlacementActive(level, indexed.definition())) {
                return Optional.of(indexed.id().toString());
            }
        }
        return Optional.empty();
    }

    /** 救出時の月見翁を、林側の巡回線と村側の移行先へ限定して探すための公開境界。 */
    public static PersistentEntityLifecycleService.SearchArea moonElderRescueArea(ServerLevel level, BlockPos fallbackHutPos) {
        String role = "moon_viewing_elder";
        PersistentEntityLifecycleService.SearchArea area = searchAreaFor(role, fallbackHutPos);
        String dimension = level.dimension().location().toString();
        for (PlacementIndex.IndexedPlacement indexed : com.understory.content.UnderstoryContentManager.placementIndex()
                .ofTypeAndSubject(dimension, "npc", role)) {
            if (!com.understory.salvage.ContentPlacementService.isPlacementActive(level, indexed.definition())) {
                continue;
            }
            area = PersistentEntityLifecycleService.SearchArea.union(area,
                    searchAreaFor(role, com.understory.salvage.ContentPlacementService.blockPos(indexed.position())));
        }
        return includePostRescueVillage(role, area);
    }

    /** 月見翁は救出後に村へ移るため、join畳み込みでも林側と村側の両方を見る。 */
    private static PersistentEntityLifecycleService.SearchArea includePostRescueVillage(
            String role,
            PersistentEntityLifecycleService.SearchArea area) {
        if (!"moon_viewing_elder".equals(role)) {
            return area;
        }
        return PersistentEntityLifecycleService.SearchArea.union(area, villageLifecycleArea());
    }

    /** join畳み込みは配置アンカー由来の活動域に、joinした身体とlast-seen位置の周辺だけを足す。 */
    private static PersistentEntityLifecycleService.SearchArea joinSearchArea(ServerLevel level, Villager joining, String role) {
        PersistentEntityLifecycleService.SearchArea joiningArea =
                PersistentEntityLifecycleService.SearchArea.aroundBlock(joining.blockPosition(), 12);
        Optional<String> placementId = placementIdForJoin(level, joining, role);
        PersistentEntityLifecycleService.SearchArea placementArea = null;
        if (placementId.isPresent()) {
            net.minecraft.resources.ResourceLocation placementKey = net.minecraft.resources.ResourceLocation.tryParse(placementId.orElseThrow());
            com.understory.content.ContentDefinitions.PlacementDefinition placement = placementKey == null
                    ? null
                    : com.understory.content.UnderstoryContentManager.placements().get(placementKey);
            if (placement != null && placement.dimension().equals(level.dimension().location().toString())) {
                Optional<com.understory.content.ReefLayoutDefinitions.Position> resolved =
                        com.understory.salvage.ContentPlacementService.resolvePosition(placement);
                if (resolved.isPresent()) {
                    placementArea = includePostRescueVillage(role,
                            searchAreaFor(role, com.understory.salvage.ContentPlacementService.blockPos(resolved.orElseThrow())));
                }
            }
        }
        if (placementArea == null) {
            placementArea = includePostRescueVillage(role, searchAreaFor(role, joining.blockPosition()));
        }
        PersistentEntityLifecycleService.SearchArea area = PersistentEntityLifecycleService.SearchArea.union(
                placementArea, joiningArea);
        if (placementId.isPresent()) {
            Optional<Long> materializedPos = com.understory.salvage.ContentPlacementService.placementData(level.getServer())
                    .materializedPosition(placementId.orElseThrow());
            if (materializedPos.isPresent()) {
                area = PersistentEntityLifecycleService.SearchArea.union(area,
                        searchAreaFor(role, BlockPos.of(materializedPos.orElseThrow())));
            }
        }
        return area;
    }

    /** 配置された固定NPCの活動域だけを、hidden既読sectionも含めて1体ずつへ畳む。 */
    public static int dedupeLoadedFixedNpcs(ServerLevel level) {
        PersistentEntityLifecycleService.SearchArea scanArea = fixedNpcAuditArea(level);
        if (scanArea.chunkKeys().isEmpty()) {
            return 0;
        }
        PersistentEntityLifecycleService.ScanResult<Villager> scan = PersistentEntityLifecycleService.scan(
                level,
                Villager.class,
                scanArea,
                villager -> !uniqueKeyOf(villager).isEmpty());
        Map<String, Villager> kept = new HashMap<>();
        int discarded = 0;
        for (PersistentEntityLifecycleService.EntityMatch<Villager> match : scan.matches()) {
            Villager villager = match.entity();
            String key = uniqueKeyOf(villager);
            if (kept.putIfAbsent(key, villager) == null) {
                continue;
            }
            discardFixedNpc(villager);
            discarded++;
        }
        return discarded;
    }


    /** 定期監査は全worldや月の林全域へ広げず、現在のNPC配置アンカーから導いた活動域だけを合成する。 */
    private static PersistentEntityLifecycleService.SearchArea fixedNpcAuditArea(ServerLevel level) {
        java.util.ArrayList<Long> keys = new java.util.ArrayList<>();
        String dimension = level.dimension().location().toString();
        for (PlacementIndex.IndexedPlacement indexed : com.understory.content.UnderstoryContentManager.placementIndex()
                .ofType(dimension, "npc")) {
            com.understory.content.ContentDefinitions.PlacementDefinition placement = indexed.definition();
            if (!com.understory.salvage.ContentPlacementService.isPlacementActive(level, placement)
                    || placement.subject().isEmpty()) {
                continue;
            }
            String role = placement.subject().orElseThrow();
            PersistentEntityLifecycleService.SearchArea area = searchAreaFor(
                    role,
                    com.understory.salvage.ContentPlacementService.blockPos(indexed.position()));
            // 救出後は村側へ移る。移行中に林と村へ分かれた重複も、boundedな定期監査で畳む。
            area = includePostRescueVillage(role, area);
            for (long key : area.chunkKeys()) {
                if (!keys.contains(key)) {
                    keys.add(key);
                }
            }
        }
        return new PersistentEntityLifecycleService.SearchArea(keys);
    }

    private static void discardFixedNpc(Villager villager) {
        VillageDailyLifeService.clearPath(villager.getUUID());
        villager.discard();
    }

    /** 固定NPCの一意性を表すキー。role正本の役割は配置IDや内部postの違いで分身させない。 */
    public static String uniqueKeyOf(Villager villager) {
        String role = roleOf(villager);
        if (usesRoleIdentity(role)) {
            return "role:" + role;
        }
        String placement = canonicalPlacementId(villager.getPersistentData().getString(PLACEMENT_TAG));
        if (!placement.isEmpty()) {
            return "placement:" + placement;
        }
        String dimension = villager.level().dimension().location().toString();
        for (PlacementIndex.IndexedPlacement indexed : com.understory.content.UnderstoryContentManager.placementIndex()
                .ofType(dimension, "npc")) {
            if (matchesPlacement(villager, indexed.id().toString())) {
                return "placement:" + indexed.id();
            }
        }
        for (String tag : villager.getTags()) {
            Optional<String> placementFromTag = placementIdFromTag(tag);
            if (placementFromTag.isPresent()) {
                return "placement:" + placementFromTag.orElseThrow();
            }
        }
        if ("village_elder".equals(role) || "scrap_child".equals(role)) {
            return "role:" + role;
        }
        return "";
    }

    /** 静的NPC配置を持たない役割は、join畳み込みの探索鍵を配置台帳へ書かない。 */
    private static boolean tracksPlacementLedger(String role) {
        // 灯台守のtagは手紙屋のstructure配置を借りている。NPC body位置でstructure台帳を埋めると、
        // 村未訪問経路で手紙屋そのものの生成がskipされる。
        return !EdgeDumpKeeperService.ROLE.equals(role) && !LighthouseKeeperService.ROLE.equals(role);
    }

    private static boolean matchesPlacement(Villager villager, String placementId) {
        String canonicalTarget = canonicalPlacementId(placementId);
        if (canonicalTarget.equals(canonicalPlacementId(villager.getPersistentData().getString(PLACEMENT_TAG)))) {
            return true;
        }
        for (String tag : villager.getTags()) {
            if (placementIdFromTag(tag).map(canonicalTarget::equals).orElse(false)) {
                return true;
            }
        }
        return false;
    }

    /** 直近に同じサーバー内で実体化したNPCを返す。チャンクの可視化前でも検証が実体そのものを追えるようにする。 */
    public static Optional<Villager> recentlySeated(net.minecraft.server.MinecraftServer server, String placementId) {
        Villager villager = RECENTLY_SEATED.getOrDefault(server, Map.of()).get(canonicalPlacementId(placementId));
        return villager == null || villager.isRemoved() ? Optional.empty() : Optional.of(villager);
    }

    public static String roleOf(Villager villager) {
        for (String tag : villager.getTags()) {
            if (tag.startsWith("understory_npc_role_")) {
                return tag.substring("understory_npc_role_".length());
            }
        }
        String persisted = villager.getPersistentData().getString(ROLE_TAG);
        if (!persisted.isEmpty()) {
            return persisted;
        }
        if (villager.getCustomName() != null) {
            if ("拾い人の翁".equals(villager.getCustomName().getString())) {
                return "village_elder";
            }
            if ("拾い子".equals(villager.getCustomName().getString())) {
                return "scrap_child";
            }
        }
        return "";
    }

    private static String roleTag(String role) {
        return "understory_npc_role_" + role;
    }

    private static String placementTag(String placementId) {
        return "understory_npc_place_" + escapePlacementTagValue(canonicalPlacementId(placementId));
    }

    /** slashを含むcanonical IDでも一意なtag encoding。`:`/`/`/`~`など安全でない文字だけを `~` + 2桁hexへ落とす。 */
    private static String escapePlacementTagValue(String placementId) {
        StringBuilder escaped = new StringBuilder();
        for (int i = 0; i < placementId.length(); i++) {
            char c = placementId.charAt(i);
            if ((c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '_' || c == '-') {
                escaped.append(c);
            } else {
                escaped.append('~').append(String.format(java.util.Locale.ROOT, "%02x", (int) c));
            }
        }
        return escaped.toString();
    }

    private static Optional<String> placementIdFromTag(String tag) {
        if (!tag.startsWith("understory_npc_place_")) {
            return Optional.empty();
        }
        String encoded = tag.substring("understory_npc_place_".length());
        if (encoded.indexOf('~') < 0) {
            // HG-0105c以前は `understory:<flat>` を `understory_<flat>` へ潰していた。
            // 旧IDはcolonを1つだけ持つため、この形だけは安全に復元できる。
            if (encoded.startsWith("understory_")) {
                return Optional.of(PlacementIdMigration.canonicalize("understory:" + encoded.substring("understory_".length())));
            }
            return Optional.of(encoded);
        }
        StringBuilder decoded = new StringBuilder();
        for (int i = 0; i < encoded.length(); i++) {
            char c = encoded.charAt(i);
            if (c != '~') {
                decoded.append(c);
                continue;
            }
            if (i + 2 >= encoded.length()) {
                return Optional.empty();
            }
            try {
                decoded.append((char) Integer.parseInt(encoded.substring(i + 1, i + 3), 16));
            } catch (NumberFormatException e) {
                return Optional.empty();
            }
            i += 2;
        }
        return Optional.of(PlacementIdMigration.canonicalize(decoded.toString()));
    }

    private static String canonicalPlacementId(String placementId) {
        return placementId == null ? "" : PlacementIdMigration.canonicalize(placementId);
    }

    public static boolean isVillageNpc(Villager villager, String role) {
        return role.equals(roleOf(villager));
    }
}
