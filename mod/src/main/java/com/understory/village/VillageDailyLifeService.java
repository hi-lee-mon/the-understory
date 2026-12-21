package com.understory.village;

import com.understory.content.ReefLayoutDefinitions.LayoutAnchor;
import com.understory.content.ReefLayoutDefinitions.LayoutRegion;
import com.understory.content.ReefLayoutDefinitions.Position;
import com.understory.content.ReefLayoutDefinitions.ReefLayoutDefinition;
import com.understory.content.UnderstoryContentManager;
import com.understory.worldgen.UnderstoryLevelStems;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * S2-06：村役割NPCの小さな日常巡回と施設手入れ。
 * 職業・取引・繁殖のバニラ村経済へは接続せず、施設へ意味を与える身体動作だけを持つ。
 */
public final class VillageDailyLifeService {
    private static final Map<String, List<String>> ROLE_ROUTES = Map.of(
            "village_elder", List.of("village_listening_plot", "village_board_plot", "village_common_bin", "village_forge_plot", "village_naming_plot"),
            "scrap_child", List.of("village_archive_plot", "village_newspaper_plot", "village_visitor_plot"),
            "moon_viewing_elder", List.of("village_farm_expansion_plot", "village_resident_home_plot", "village_listening_plot"),
            LighthouseKeeperService.ROLE, List.of("village_letter_office_plot", "village_board_plot", "village_archive_plot", "village_common_bin"),
            EdgeResidentVisitService.ROLE, List.of("village_visitor_plot", "village_resident_home_plot"),
            "nameless_resident", List.of("village_listening_plot", "village_archive_plot"));

    private static final Map<String, String> STRUCTURE_KIND_BY_ANCHOR = Map.ofEntries(
            Map.entry("village_listening_plot", "listening_place"),
            Map.entry("village_board_plot", "bulletin_board"),
            Map.entry("village_common_bin", "common_bin_shelter"),
            Map.entry("village_forge_plot", "training_hall"),
            Map.entry("village_naming_plot", "naming_stand"),
            Map.entry("village_archive_plot", "archive"),
            Map.entry("village_newspaper_plot", "newspaper_office"),
            Map.entry("village_letter_office_plot", "letter_office"),
            Map.entry("village_visitor_plot", "visitor_lodging"),
            Map.entry("village_farm_expansion_plot", "farm"),
            Map.entry("village_resident_home_plot", "edge_resident_home"));

    private record PlannedPath(String key, List<BlockPos> nodes, int cursor, long recalculatedAt) {
        private PlannedPath advance() {
            return new PlannedPath(key, nodes, cursor + 1, recalculatedAt);
        }

        private PlannedPath withNodes(List<BlockPos> newNodes, long now) {
            return new PlannedPath(key, newNodes, 0, now);
        }
    }

    private record PathNode(int x, int y, int z, Long parentKey) {
    }

    private static final Map<UUID, PlannedPath> PATHS = new HashMap<>();
    private static final int PATH_RECALCULATE_TICKS = 80;
    private static final int PATH_SEARCH_LIMIT = 14000;

    private VillageDailyLifeService() {
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        ServerLevel country = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        if (country == null) {
            return;
        }
        tickVillage(server, country);
    }

    /** 検証から同じサービス本体を直接進められるようにする。 */
    public static void tickVillage(MinecraftServer server, ServerLevel country) {
        tickVillage(server, country, country.getGameTime());
    }

    public static void tickVillage(MinecraftServer server, ServerLevel country, long now) {
        AABB villageBox = villageBox();
        List<Villager> villagers = country.getEntitiesOfClass(Villager.class, villageBox,
                villager -> ROLE_ROUTES.containsKey(VillageNpcService.roleOf(villager)));
        villagers = collapseDuplicateVillagers(villagers);
        for (Villager villager : villagers) {
            tickResident(country, villager, now);
        }
        if (server.getTickCount() % 20 == 0) {
            // hiddenな保存チャンクが後からvisibleになるとjoinイベント以外で重複が見える。
            // 1秒ごとのbounded監査を保険にし、既読hidden sectionへ残った巡回身体も畳む。
            VillageNpcService.dedupeLoadedFixedNpcs(country);
        }
        if (server.getTickCount() % 40 == 0) {
            enforceVillageSafety(country);
        }
    }

    static void clearPath(UUID villagerUuid) {
        PATHS.remove(villagerUuid);
    }

    /** 同じ固定役割の複製が同時にvisibleな間は、日常動作を片側へだけ実行させる。 */
    private static List<Villager> collapseDuplicateVillagers(List<Villager> villagers) {
        List<Villager> sorted = new ArrayList<>(villagers);
        sorted.sort(java.util.Comparator.comparing(villager -> villager.getUUID().toString()));
        Map<String, Villager> kept = new HashMap<>();
        List<Villager> result = new ArrayList<>();
        for (Villager villager : sorted) {
            String key = VillageNpcService.uniqueKeyOf(villager);
            if (key.isEmpty()) {
                result.add(villager);
                continue;
            }
            if (kept.putIfAbsent(key, villager) == null) {
                result.add(villager);
            } else {
                PATHS.remove(villager.getUUID());
                villager.discard();
            }
        }
        return result;
    }

    public static void enforceVillageSafety(ServerLevel country) {
        for (Monster monster : country.getEntitiesOfClass(Monster.class, villageBox(),
                monster -> !monster.getTags().contains("understory_verification"))) {
            monster.discard();
        }
    }

    public static void onEntityJoinLevel(EntityJoinLevelEvent event) {
        if (!(event.getEntity() instanceof Monster monster)
                || monster.getTags().contains("understory_verification")
                || event.getLevel().isClientSide()
                || !(event.getLevel() instanceof ServerLevel level)
                || !level.dimension().equals(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL)) {
            return;
        }
        if (villageBox().contains(monster.position())) {
            event.setCanceled(true);
        }
    }

    /** 検証が巡回網そのものを確認できるよう、役割別ルートを読み取り専用で返す。 */
    public static Map<String, List<String>> roleRoutes() {
        return ROLE_ROUTES;
    }

    private static void tickResident(ServerLevel level, Villager villager, long now) {
        String role = VillageNpcService.roleOf(villager);
        List<String> route = ROLE_ROUTES.get(role);
        if (LighthouseKeeperService.ROLE.equals(role) && !LighthouseKeeperService.openingCeremonyDone(level.getServer())) {
            // SER02は灯台守本人の初回開放セリフ。最初の来客が来る前に巡回へ出すと、
            // 本人不在の店へ台詞だけが発生する。開放セレモニーまでは店へ留める。
            route = List.of("village_letter_office_plot");
        }
        if (route == null || route.isEmpty()) {
            return;
        }
        var data = villager.getPersistentData();
        int index = data.getInt("understory_daily_index");
        if (index < 0 || index >= route.size()) {
            index = 0;
        }
        String anchorName = route.get(index);
        BlockPos target = anchor(anchorName);
        if (target == null) {
            return;
        }
        BlockPos interactionPos = interactionPos(anchorName, target);
        Vec3 targetCenter = Vec3.atCenterOf(interactionPos);
        double dx = targetCenter.x - villager.getX();
        double dz = targetCenter.z - villager.getZ();
        double horizontalSqr = dx * dx + dz * dz;
        if (horizontalSqr > 0.64D) {
            moveAlongVillagePath(level, villager, anchorName, interactionPos, targetCenter, now);
            data.putBoolean("understory_daily_operated", false);
            return;
        }
        long until = data.getLong("understory_daily_until");
        if (!data.getBoolean("understory_daily_operated")) {
            data.putBoolean("understory_daily_operated", true);
            data.putLong("understory_daily_until", now + 110L);
            // 到着判定は水平0.8ブロックの余裕があるため、屋内から近づいた村人は
            // 目標の手前で歩行を止めてドア開口の内側へ残る（Issue #601 Devin Review指摘——
            // 来客宿へ初期配置された訪問客が最初の巡回で軒下へ残る型）。
            // 手入れの開始時に水平だけ立ち位置の中心へ揃える。歩行方向への0.8ブロック以内の
            // 移動なので目立たず、構造物の形状へ到着余裕の幾何を結合させずに済む。
            if (Math.abs(villager.getX() - targetCenter.x) > 1.0E-4D
                    || Math.abs(villager.getZ() - targetCenter.z) > 1.0E-4D) {
                villager.setPos(targetCenter.x, villager.getY(), targetCenter.z);
            }
            operateFacility(level, villager, anchorName, target, now);
            return;
        }
        if (now >= until) {
            data.putInt("understory_daily_index", (index + 1) % route.size());
            data.remove("understory_daily_until");
            data.putBoolean("understory_daily_operated", false);
            PATHS.remove(villager.getUUID());
        }
    }

    /** 施設の中心にある機能ブロックへ乗らず、手入れ動作が読める隣接位置へ立つ。 */
    public static BlockPos interactionPos(String anchorName, BlockPos anchor) {
        return switch (anchorName) {
            case "village_board_plot" -> anchor.offset(0, 1, 2);
            // 小屋系（halfZ=2・南向きドア）は屋内中央へ立つと壁と屋根の影へ入り、
            // 巡回中の村人が村の外から見えない。手入れの演技はanchor基準で屋内へ発生するので、
            // 立ち位置は南ドアの屋外へ寄せて、救助した翁や住人を村の通りから見つけられるようにする。
            // z+3 だとドア開口の縁と軒（halfZ+1まで張り出す）の下へ収まり、身体が枠へ隠れて
            // 視認が向き依存になる（Issue #601実機検証）。z+4 で軒の外へ完全に出す。
            case "village_archive_plot", "village_newspaper_plot", "village_visitor_plot",
                    "village_resident_home_plot", "village_forge_plot" -> anchor.offset(0, 1, 4);
            case "village_common_bin", "village_naming_plot" -> anchor.offset(0, 1, 1);
            case "village_listening_plot" -> anchor.offset(1, 1, 0);
            case "village_farm_expansion_plot" -> anchor.offset(0, 1, -1);
            // 手紙屋の中央には書見台がある。店主は台へ重ならず、カウンター内側へ立つ。
            case "village_letter_office_plot" -> anchor.offset(0, 1, -1);
            default -> anchor.above();
        };
    }

    /** 村内の小さな格子経路探索。職業AIを使わずに壁を避け、歩行芯に近い自然な回り方をさせる。 */
    private static void moveAlongVillagePath(
            ServerLevel level,
            Villager villager,
            String anchorName,
            BlockPos interactionPos,
            Vec3 targetCenter,
            long now) {
        UUID id = villager.getUUID();
        String key = anchorName + ":" + interactionPos.asLong();
        PlannedPath path = PATHS.get(id);
        if (path == null || !path.key().equals(key) || now - path.recalculatedAt() > PATH_RECALCULATE_TICKS) {
            List<BlockPos> nodes = findPath(level, villager.blockPosition(), interactionPos);
            path = new PlannedPath(key, nodes, 0, now);
            PATHS.put(id, path);
        }
        Vec3 directionTarget = targetCenter;
        if (!path.nodes().isEmpty() && path.cursor() < path.nodes().size()) {
            BlockPos waypoint = path.nodes().get(path.cursor());
            Vec3 waypointCenter = Vec3.atCenterOf(waypoint);
            double wdx = waypointCenter.x - villager.getX();
            double wdz = waypointCenter.z - villager.getZ();
            double horizontalWaypointSqr = wdx * wdx + wdz * wdz;
            if (horizontalWaypointSqr < 0.30D && waypoint.getY() <= villager.getY() + 0.25D) {
                path = path.advance();
                PATHS.put(id, path);
                if (path.cursor() < path.nodes().size()) {
                    waypointCenter = Vec3.atCenterOf(path.nodes().get(path.cursor()));
                } else {
                    waypointCenter = targetCenter;
                }
            }
            directionTarget = waypointCenter;
        }
        double dx = directionTarget.x - villager.getX();
        double dz = directionTarget.z - villager.getZ();
        double length = Math.sqrt(dx * dx + dz * dz);
        if (length < 1.0E-4D) {
            return;
        }
        double targetY = directionTarget.y - 0.5D;
        double yDifference = targetY - villager.getY();
        // 1段の地形はバニラstepHeight(0.6)を超えるため、小さい正の速度で数tick掛けて乗る。
        // 0.02前後の微速度だと接地判定だけを壊して進めないが、0.18なら数tickで段差頭を越える。
        // 瞬間移動より腰の上下が滑らかに見え、水平移動は経路の密なwaypointへ限定される。
        double vertical = yDifference < 0.0D
                ? Math.max(-0.025D, yDifference * 0.18D)
                : Math.min(0.18D, yDifference * 0.35D);
        Vec3 movement = new Vec3(dx / length * 0.055D, vertical, dz / length * 0.055D);
        // 地形接触の丸め誤差で 64.999999… に張り付くと、見た目上は同じ高さの
        // 草ブロック側面へ永久に当たり続ける。数mm未満の沈みだけ先に整数高さへ戻す。
        double yFraction = villager.getY() - Math.floor(villager.getY());
        if (yFraction > 0.98D) {
            villager.setPos(villager.getX(), Math.ceil(villager.getY()), villager.getZ());
        }
        // 手動移動は重力パイプを通らないため、地形へ接している巡回者だけは
        // 明示的に接地扱いへ戻し、vanillaの段差踏み越えを使える状態にする。
        double groundedFraction = villager.getY() - Math.floor(villager.getY());
        if (!villager.onGround()
                && (groundedFraction < 0.08D || groundedFraction > 0.92D)
                && !level.noCollision(villager, villager.getBoundingBox().move(0.0D, -0.08D, 0.0D))) {
            villager.setOnGround(true);
        }
        villager.move(MoverType.SELF, movement);
        float yaw = (float) (Math.atan2(dz, dx) * 180.0D / Math.PI) - 90.0F;
        villager.setYRot(yaw);
        villager.setYHeadRot(yaw);
    }

    public static List<BlockPos> findPath(ServerLevel level, BlockPos start, BlockPos goal) {
        BlockPos startCell = nearestWalkable(level, start, 2);
        BlockPos goalCell = nearestWalkable(level, goal, 2);
        if (startCell == null || goalCell == null) {
            return List.of();
        }
        if (startCell.equals(goalCell)) {
            return List.of(goalCell);
        }
        AABB bounds = villageBox().inflate(2.0D, 0.0D, 2.0D);
        Deque<PathNode> queue = new ArrayDeque<>();
        Map<Long, PathNode> nodes = new HashMap<>();
        Set<Long> visited = new HashSet<>();
        PathNode first = new PathNode(startCell.getX(), startCell.getY(), startCell.getZ(), null);
        queue.add(first);
        nodes.put(BlockPos.asLong(first.x(), first.y(), first.z()), first);
        visited.add(BlockPos.asLong(first.x(), first.y(), first.z()));
        PathNode found = null;
        int searched = 0;
        while (!queue.isEmpty() && searched < PATH_SEARCH_LIMIT) {
            PathNode current = queue.removeFirst();
            searched++;
            if (current.x() == goalCell.getX() && current.y() == goalCell.getY() && current.z() == goalCell.getZ()) {
                found = current;
                break;
            }
            for (int[] direction : new int[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                int nx = current.x() + direction[0];
                int nz = current.z() + direction[1];
                if (!bounds.contains(nx, current.y(), nz)) {
                    continue;
                }
                Integer ny = walkableYNear(level, nx, nz, current.y());
                if (ny == null) {
                    continue;
                }
                long key = BlockPos.asLong(nx, ny, nz);
                if (visited.contains(key)) {
                    continue;
                }
                visited.add(key);
                PathNode next = new PathNode(nx, ny, nz, BlockPos.asLong(current.x(), current.y(), current.z()));
                nodes.put(key, next);
                queue.addLast(next);
            }
        }
        if (found == null) {
            return List.of();
        }
        List<BlockPos> reversed = new ArrayList<>();
        PathNode current = found;
        while (current != null) {
            reversed.add(new BlockPos(current.x(), current.y(), current.z()));
            Long parentKey = current.parentKey();
            current = parentKey == null ? null : nodes.get(parentKey);
        }
        Collections.reverse(reversed);
        return reversed;
    }

    private static BlockPos nearestWalkable(ServerLevel level, BlockPos pos, int radius) {
        BlockPos best = null;
        double bestDistance = Double.MAX_VALUE;
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                Integer y = walkableYNear(level, pos.getX() + dx, pos.getZ() + dz, pos.getY());
                if (y == null) {
                    continue;
                }
                BlockPos candidate = new BlockPos(pos.getX() + dx, y, pos.getZ() + dz);
                double distance = candidate.distSqr(pos);
                if (distance < bestDistance) {
                    best = candidate;
                    bestDistance = distance;
                }
            }
        }
        return best;
    }

    private static Integer walkableYNear(ServerLevel level, int x, int z, int referenceY) {
        for (int dy : new int[]{0, 1, -1}) {
            int y = referenceY + dy;
            BlockPos feet = new BlockPos(x, y, z);
            if (isOpen(level, feet) && isOpen(level, feet.above()) && hasSupport(level, feet.below())) {
                return y;
            }
        }
        return null;
    }

    private static boolean isOpen(ServerLevel level, BlockPos pos) {
        var state = level.getBlockState(pos);
        if (state.isAir() || state.canBeReplaced()) {
            return true;
        }
        var collision = state.getCollisionShape(level, pos);
        // カーペット程度の薄い床面は歩行面として扱う。看板や家具の本体は従来どおり閉塞とみなす。
        return collision.isEmpty() || collision.max(Direction.Axis.Y) <= 0.125D;
    }

    private static boolean hasSupport(ServerLevel level, BlockPos pos) {
        var state = level.getBlockState(pos);
        return !state.getCollisionShape(level, pos).isEmpty() && state.getFluidState().isEmpty();
    }

    private static String facilityFor(String anchorName) {
        if ("village_farm_expansion_plot".equals(anchorName)) {
            return "farm";
        }
        String kind = STRUCTURE_KIND_BY_ANCHOR.get(anchorName);
        if (kind == null) {
            return anchorName;
        }
        var definition = UnderstoryContentManager.structureTemplateForKind(kind);
        return definition != null && !definition.operationSite().isBlank() ? definition.operationSite() : kind;
    }

    private static void operateFacility(ServerLevel level, Villager villager, String anchorName, BlockPos target, long now) {
        String facility = facilityFor(anchorName);
        villager.swing(InteractionHand.MAIN_HAND);
        VillageOperationData.get(level.getServer()).recordOperation(facility, now);
        switch (facility) {
            case "archive" -> {
                level.sendParticles(ParticleTypes.ENCHANT, target.getX() + 0.5D, target.getY() + 1.7D, target.getZ() + 0.5D,
                        10, 0.35D, 0.35D, 0.35D, 0.4D);
                level.playSound(null, target, SoundEvents.BOOK_PAGE_TURN, SoundSource.BLOCKS, 0.35F, 1.0F);
            }
            case "farm" -> {
                level.sendParticles(ParticleTypes.HAPPY_VILLAGER, target.getX() + 0.5D, target.getY() + 1.4D, target.getZ() + 0.5D,
                        8, 1.2D, 0.35D, 1.0D, 0.0D);
                level.playSound(null, target, SoundEvents.CROP_BREAK, SoundSource.BLOCKS, 0.25F, 1.15F);
            }
            case "bulletin_board", "newspaper_office" -> {
                level.sendParticles(ParticleTypes.END_ROD, target.getX() + 0.5D, target.getY() + 1.6D, target.getZ() + 0.5D,
                        4, 0.25D, 0.25D, 0.25D, 0.01D);
                level.playSound(null, target, SoundEvents.BOOK_PAGE_TURN, SoundSource.BLOCKS, 0.30F, 0.9F);
            }
            case "letter_office" -> {
                level.sendParticles(ParticleTypes.END_ROD, target.getX() + 0.5D, target.getY() + 1.55D, target.getZ() + 0.5D,
                        5, 0.32D, 0.22D, 0.32D, 0.008D);
                level.playSound(null, target, SoundEvents.BOOK_PAGE_TURN, SoundSource.BLOCKS, 0.32F, 1.08F);
            }
            case "common_bin" -> level.playSound(null, target,
                    com.understory.sound.UnderstorySoundEvents.WORLD_BIN_LID.get(), SoundSource.BLOCKS, 0.28F, 1.0F);
            case "listening_place" -> level.playSound(null, target,
                    com.understory.sound.UnderstorySoundEvents.UI_PAGE_BIND.get(), SoundSource.BLOCKS, 0.24F, 1.0F);
            default -> level.sendParticles(ParticleTypes.HAPPY_VILLAGER, target.getX() + 0.5D, target.getY() + 1.4D, target.getZ() + 0.5D,
                    3, 0.25D, 0.25D, 0.25D, 0.0D);
        }
    }

    private static BlockPos anchor(String name) {
        ReefLayoutDefinition layout = UnderstoryContentManager.reefLayout(net.minecraft.resources.ResourceLocation.parse("understory:drift_beach"));
        if (layout == null) {
            return null;
        }
        LayoutAnchor anchor = layout.anchor(name);
        if (anchor == null) {
            return null;
        }
        Position position = anchor.position();
        return new BlockPos(position.x(), position.y(), position.z());
    }

    public static AABB villageBox() {
        ReefLayoutDefinition layout = UnderstoryContentManager.reefLayout(net.minecraft.resources.ResourceLocation.parse("understory:drift_beach"));
        if (layout != null) {
            for (LayoutRegion region : layout.regions()) {
                if ("village_district".equals(region.name())) {
                    Position origin = region.origin();
                    Position size = region.size();
                    return new AABB(origin.x(), origin.y(), origin.z(),
                            origin.x() + size.x(), origin.y() + size.y(), origin.z() + size.z());
                }
            }
        }
        return new AABB(-105, 62, -25, -50, 84, 40);
    }
}
