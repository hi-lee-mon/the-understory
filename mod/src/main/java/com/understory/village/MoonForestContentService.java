package com.understory.village;

import com.understory.content.ContentDefinitions.PlacementDefinition;
import com.understory.content.ReefLayoutDefinitions.Position;
import com.understory.content.PlacementIndex;
import com.understory.content.UnderstoryContentManager;
import com.understory.salvage.ContentPlacementService;
import com.understory.worldgen.UnderstoryLevelStems;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/** VS-23：月の林の宝箱・二度棄て・固定NPC接触点の最小結線。 */
public final class MoonForestContentService {
    private MoonForestContentService() {
    }

    public static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || !(event.getLevel() instanceof ServerLevel level)) {
            return;
        }
        if (level.dimension() != UnderstoryLevelStems.THE_UNDERSTORY_LEVEL) {
            return;
        }
        String chestId = lootChestAt(level, event.getPos());
        if (!chestId.isEmpty()) {
            event.setCanceled(true);
            openLootChest(player, chestId);
            return;
        }
        if (isTwiceStorageBarrel(level, event.getPos())) {
            event.setCanceled(true);
            if (player.getItemInHand(event.getHand()).isEmpty()) {
                player.sendSystemMessage(Component.literal("物置に品を持たせて差し出すと、二度棄てを預けられる。"));
            } else {
                acceptTwiceDiscarded(player, event.getHand());
            }
        }
    }

    /**
     * 翁へ話しかけたときの返事。「もうすぐですよ」は待ちの台詞——救出前は実が熟れるのを待つ未定の約束で、
     * 救出後はTX-VIL-SER03のとおり同じ言葉が農園の実りへ転位する。正典に根拠のない文章は作らない。
     * 救出後の行プールは村住人セリフ機構（VillagerDialogueService）が正本——物語反応の解禁もそこで扱う。
     */
    public static Optional<Component> elderInteractionLine(net.minecraft.server.level.ServerPlayer player,
                                                           net.minecraft.util.RandomSource random) {
        boolean rescued = com.understory.encounter.MoonWolfService.data(player.getServer()).state()
                == com.understory.encounter.MoonWolfData.CombatState.COMPLETED;
        if (rescued) {
            return VillagerDialogueService.rotationLine("moon_viewing_elder", player, random)
                    .map(Component::literal);
        }
        return Optional.of(Component.literal("月見翁「摘みに来る人へ　もうすぐですよ」"));
    }

    public static void onEntityInteract(PlayerInteractEvent.EntityInteract event) {
        if (!(event.getTarget() instanceof Villager villager) || !(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        String role = VillageNpcService.roleOf(villager);
        if ("moon_viewing_elder".equals(role)) {
            event.setCanceled(true);
            com.understory.measurement.MeasurementGameplayService.recordMoonViewingElderInteracted(player);
            elderInteractionLine(player, villager.getRandom()).ifPresent(player::sendSystemMessage);
            return;
        }
        if (role.startsWith("reef_resident_")) {
            event.setCanceled(true);
        }
    }

    /** 気配級住人は会話を持たず、逃げる・眺める・拾う仕草だけを行う。 */
    public static void onPlayerTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || player.level().isClientSide()) {
            return;
        }
        if (player.level().dimension() != UnderstoryLevelStems.THE_UNDERSTORY_LEVEL || player.tickCount % 8 != 0) {
            return;
        }
        applyResidentGestures(player);
    }

    /** 検証・実機双方で同じ仕草判定を通す。 */
    public static void applyResidentGestures(ServerPlayer player) {
        ServerLevel level = player.serverLevel();
        List<Villager> residents = level.getEntitiesOfClass(Villager.class, player.getBoundingBox().inflate(20.0D),
                villager -> VillageNpcService.roleOf(villager).startsWith("reef_resident_"));
        for (Villager resident : residents) {
            if (com.understory.molder.ResidentMolderService.phaseOf(player.server, resident)
                    != com.understory.encounter.EncounterStateMachine.Phase.WAITING) {
                continue;
            }
            String role = VillageNpcService.roleOf(resident);
            if ("reef_resident_flee".equals(role) && resident.distanceToSqr(player) < 36.0D) {
                Vec3 away = resident.position().subtract(player.position());
                if (away.lengthSqr() > 1.0E-4) {
                    away = away.normalize().scale(0.16D);
                    // 逃げる住人は移動するが、固定NPCのlifecycle監査が追える配置周辺からは出ない。
                    // 外へ出る成分だけを止め、内側へ戻る動きは許す。
                    Vec3 next = resident.position().add(away);
                    boolean canMove = VillageNpcService.canMoveWithinPlacementArea(resident, next, 10.0D);
                    if (canMove) {
                        resident.move(net.minecraft.world.entity.MoverType.SELF, away);
                    }
                    resident.getPersistentData().putLong("understory_last_flee_tick", resident.tickCount);
                }
            } else if ("reef_resident_watch".equals(role) && resident.distanceToSqr(player) < 100.0D) {
                double dx = player.getX() - resident.getX();
                double dz = player.getZ() - resident.getZ();
                float yaw = (float) (Math.atan2(dz, dx) * 180.0D / Math.PI) - 90.0F;
                resident.setYRot(yaw);
                resident.setYHeadRot(yaw);
                resident.getPersistentData().putLong("understory_last_watch_tick", resident.tickCount);
            } else if ("reef_resident_pick".equals(role)) {
                long lastPick = resident.getPersistentData().getLong("understory_last_pick_tick");
                if (!resident.getPersistentData().contains("understory_last_pick_tick")
                        || level.getGameTime() - lastPick >= 64) {
                    resident.swing(InteractionHand.MAIN_HAND);
                    resident.getPersistentData().putLong("understory_last_pick_tick", level.getGameTime());
                }
            }
        }
    }

    /** 宝箱は章によらず汎用serviceへ委譲する——Javaへ章素材名を書かない。 */
    public static void openLootChest(ServerPlayer player, String chestId) {
        LootChestService.openLootChest(player, chestId);
    }


    public static void acceptTwiceDiscarded(ServerPlayer player, InteractionHand hand) {
        ItemStack held = player.getItemInHand(hand);
        ItemStack recorded = held.copyWithCount(1);
        String sourceKind = recorded.has(com.understory.item.UnderstoryDataComponents.MISDELIVERED_LETTER.get())
                ? "misdelivered_letter"
                : TwiceDiscardedData.KIND_TWICE_DISCARDED;
        TwiceDiscardedData.get(player.server).record(recorded, player, player.server.overworld().getGameTime(), sourceKind);
        if (!player.isCreative()) {
            held.shrink(1);
        }
        player.sendSystemMessage(Component.literal("物置はそれを預かった。まだ座へは届かない。"));
    }

    private static boolean isTwiceStorageBarrel(ServerLevel level, BlockPos pos) {
        if (!level.getBlockState(pos).is(Blocks.BARREL)) {
            return false;
        }
        Optional<Position> storage = placementPosition("understory:chapter01/moon_forest/moon_twice_storage");
        return storage.filter(base -> Math.abs(pos.getX() - base.x()) <= 2
                && Math.abs(pos.getY() - (base.y() + 1)) <= 1
                && Math.abs(pos.getZ() - base.z()) <= 2).isPresent();
    }

    public static String lootChestAt(ServerLevel level, BlockPos pos) {
        if (!level.getBlockState(pos).is(Blocks.CHEST)) {
            return "";
        }
        var placementData = ContentPlacementService.placementData(level.getServer());
        for (String placementId : placementData.materializedPlacementIdsAt(pos.asLong())) {
            ResourceLocation placementKey = ResourceLocation.tryParse(placementId);
            PlacementDefinition definition = placementKey == null ? null : UnderstoryContentManager.placements().get(placementKey);
            if (definition != null
                    && "loot_chest".equals(definition.type())
                    && ContentPlacementService.isPlacementActive(level, definition)) {
                return placementId;
            }
        }
        String dimension = level.dimension().location().toString();
        for (PlacementIndex.IndexedPlacement indexed : UnderstoryContentManager.placementIndex()
                .nearHorizontally(dimension, pos.getX(), pos.getZ(), 0)) {
            if (!"loot_chest".equals(indexed.definition().type())
                    || !ContentPlacementService.isPlacementActive(level, indexed.definition())) {
                continue;
            }
            String placementId = indexed.id().toString();
            Optional<Long> materialized = placementData.materializedPosition(placementId);
            if (materialized.isPresent() && BlockPos.of(materialized.get()).equals(pos)) {
                return placementId;
            }
            Position base = indexed.position();
            BlockPos chestPos = new BlockPos(base.x(), base.y() + 1, base.z());
            if (chestPos.equals(pos)) {
                return placementId;
            }
        }
        return "";
    }

    private static Optional<Position> placementPosition(String placementId) {
        PlacementDefinition placement = UnderstoryContentManager.placements().get(ResourceLocation.parse(placementId));
        return placement == null ? Optional.empty() : ContentPlacementService.resolvePosition(placement);
    }

    /** 検証用——座行き記録へ直接アクセスする。 */
    public static TwiceDiscardedData twiceDiscardedData(net.minecraft.server.MinecraftServer server) {
        return TwiceDiscardedData.get(server);
    }
}
