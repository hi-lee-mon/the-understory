package com.understory.village;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.npc.Villager;

import java.util.List;
import java.util.Optional;

/** VS-22：村の固定NPCを配置IDで冪等に再構成する。 */
public final class VillageNpcService {
    public static final String PLACEMENT_TAG = "understory_npc_placement";
    public static final String ROLE_TAG = "understory_npc_role";

    private static final java.util.Map<net.minecraft.server.MinecraftServer, java.util.Map<String, Villager>> RECENTLY_SEATED = new java.util.WeakHashMap<>();

    private VillageNpcService() {
    }

    public static void clearRuntimeState(net.minecraft.server.MinecraftServer server) {
        RECENTLY_SEATED.remove(server);
    }

    public static boolean materialize(ServerLevel level, String placementId, String role, Optional<String> displayName, BlockPos pos) {
        List<Villager> matches = new java.util.ArrayList<>();
        boolean dailyLifeRole = java.util.Set.of("village_elder", "scrap_child", "moon_viewing_elder").contains(role);
        Villager recent = RECENTLY_SEATED.computeIfAbsent(level.getServer(), unused -> new java.util.HashMap<>()).get(placementId);
        if (recent != null && !recent.isRemoved() && recent.level() == level) {
            matches.add(recent);
        }
        for (net.minecraft.world.entity.Entity entity : level.getAllEntities()) {
            if (entity instanceof Villager villager
                    && !villager.isRemoved()
                    && matchesPlacement(villager, placementId)
                    && (dailyLifeRole
                            || villager.distanceToSqr(pos.getX() + 0.5D, pos.getY() + 1.0D, pos.getZ() + 0.5D) <= 100.0D)) {
                if (!matches.contains(villager)) {
                    matches.add(villager);
                }
            }
        }
        Villager kept = matches.isEmpty() ? null : matches.getFirst();
        for (int i = 1; i < matches.size(); i++) {
            matches.get(i).discard();
        }
        if (dailyLifeRole) {
            // S2-06の日常巡回NPCは、chunk再読込や配置冪等化で初期postへ引き戻さない。
            // 位置の正本は台帳アンカーでなく現在の巡回身体へ移す。
            if (kept != null) {
                kept.addTag("understory_npc_manual_position");
            }
        }
        if (kept == null) {
            kept = new Villager(EntityType.VILLAGER, level);
            kept.getPersistentData().putString(PLACEMENT_TAG, placementId);
            kept.getPersistentData().putString(ROLE_TAG, role);
            kept.addTag("understory_npc");
            kept.addTag(roleTag(role));
            kept.addTag(placementTag(placementId));
            kept.setPos(pos.getX() + 0.5D, pos.getY() + 1.0D, pos.getZ() + 0.5D);
            Villager spawned = kept;
            displayName.ifPresent(name -> spawned.setCustomName(Component.literal(name)));
            kept.setCustomNameVisible(true);
            kept.setPersistenceRequired();
            kept.setInvulnerable(true);
            kept.setNoAi(true);
            if (dailyLifeRole) {
                kept.addTag("understory_npc_manual_position");
            }
            if (!level.addFreshEntity(kept)) {
                return false;
            }
            RECENTLY_SEATED.computeIfAbsent(level.getServer(), unused -> new java.util.HashMap<>()).put(placementId, kept);
        } else {
            kept.getPersistentData().putString(PLACEMENT_TAG, placementId);
            kept.getPersistentData().putString(ROLE_TAG, role);
            kept.addTag("understory_npc");
            kept.addTag(roleTag(role));
            kept.addTag(placementTag(placementId));
            if (!kept.getTags().contains("understory_npc_manual_position")) {
                kept.setPos(pos.getX() + 0.5D, pos.getY() + 1.0D, pos.getZ() + 0.5D);
            }
            RECENTLY_SEATED.computeIfAbsent(level.getServer(), unused -> new java.util.HashMap<>()).put(placementId, kept);
        }
        return true;
    }

    private static boolean matchesPlacement(Villager villager, String placementId) {
        if (placementId.equals(villager.getPersistentData().getString(PLACEMENT_TAG))
                || villager.getTags().contains(placementTag(placementId))) {
            return true;
        }
        return false;
    }

    /** 直近に同じサーバー内で実体化したNPCを返す。チャンクの可視化前でも検証が実体そのものを追えるようにする。 */
    public static Optional<Villager> recentlySeated(net.minecraft.server.MinecraftServer server, String placementId) {
        Villager villager = RECENTLY_SEATED.getOrDefault(server, java.util.Map.of()).get(placementId);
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
        return "understory_npc_place_" + placementId.replace(':', '_');
    }

    public static boolean isVillageNpc(Villager villager, String role) {
        return role.equals(roleOf(villager));
    }
}
