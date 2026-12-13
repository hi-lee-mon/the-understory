package com.understory.village;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.npc.Villager;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;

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
            discardFixedNpc(matches.get(i));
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

    /**
     * 固定NPCの重複は、配置アンカーのチャンク読込だけでは畳めない。
     * 巡回中の身体が別チャンクへ保存されていると、アンカー側だけ先に読まれた tick では
     * 旧身体が見えず新しい身体が立つ。後から旧身体のチャンクが読まれた時点で、
     * joinイベント側でも同じ固定キーを1体へ畳む。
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
        List<Villager> matches = new java.util.ArrayList<>();
        for (net.minecraft.world.entity.Entity entity : level.getAllEntities()) {
            if (entity instanceof Villager loaded
                    && loaded != joining
                    && !loaded.isRemoved()
                    && key.equals(uniqueKeyOf(loaded))) {
                matches.add(loaded);
            }
        }
        if (matches.isEmpty()) {
            return;
        }
        // joinイベントは実体がLevelへ入る前に発火する。既に読み込まれた身体を正として、
        // 後から来た同キーの身体は入場させない。既存側に複数残っている場合もここで畳む。
        event.setCanceled(true);
        matches.sort(java.util.Comparator.comparing(villager -> villager.getUUID().toString()));
        for (int i = 1; i < matches.size(); i++) {
            discardFixedNpc(matches.get(i));
        }
    }

    /** hidden chunkからvisibleへ変わった実体にも効くよう、現在visibleな固定NPCを定期監視用に1体ずつへ畳む。 */
    public static int dedupeLoadedFixedNpcs(ServerLevel level) {
        List<Villager> fixed = new java.util.ArrayList<>();
        for (net.minecraft.world.entity.Entity entity : level.getAllEntities()) {
            if (entity instanceof Villager villager && !villager.isRemoved() && !uniqueKeyOf(villager).isEmpty()) {
                fixed.add(villager);
            }
        }
        fixed.sort(java.util.Comparator.comparing(villager -> villager.getUUID().toString()));
        java.util.Map<String, Villager> kept = new java.util.HashMap<>();
        int discarded = 0;
        for (Villager villager : fixed) {
            String key = uniqueKeyOf(villager);
            if (kept.putIfAbsent(key, villager) == null) {
                continue;
            }
            discardFixedNpc(villager);
            discarded++;
        }
        return discarded;
    }

    private static void discardFixedNpc(Villager villager) {
        VillageDailyLifeService.clearPath(villager.getUUID());
        villager.discard();
    }

    /** 固定NPCの一意性を表すキー。月見翁は救出前後で配置IDを跨ぐため役割自体を正本にする。 */
    public static String uniqueKeyOf(Villager villager) {
        String role = roleOf(villager);
        if ("moon_viewing_elder".equals(role)) {
            return "role:" + role;
        }
        String placement = villager.getPersistentData().getString(PLACEMENT_TAG);
        if (!placement.isEmpty()) {
            return "placement:" + placement;
        }
        for (net.minecraft.resources.ResourceLocation placementId : com.understory.content.UnderstoryContentManager.placements().keySet()) {
            if (matchesPlacement(villager, placementId.toString())) {
                return "placement:" + placementId;
            }
        }
        for (String tag : villager.getTags()) {
            if (tag.startsWith("understory_npc_place_")) {
                return "tag:" + tag;
            }
        }
        if ("village_elder".equals(role) || "scrap_child".equals(role)) {
            return "role:" + role;
        }
        return "";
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
