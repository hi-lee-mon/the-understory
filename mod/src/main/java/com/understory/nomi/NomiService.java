package com.understory.nomi;

import com.understory.TheUnderstory;
import com.understory.attachment.UnderstoryAttachments;
import com.understory.content.ReefLayoutDefinitions;
import com.understory.content.UnderstoryContentManager;
import com.understory.item.OriginData;
import com.understory.worldgen.UnderstoryLevelStems;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** VS-19：ノミの出会い・随伴・嗅ぎ分け・迷子リカバリのサーバー権威サービス。 */
public final class NomiService {
    private static final ResourceLocation DRIFT_BEACH = ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, "drift_beach");
    private static final int STATIONARY_LOST_TICKS = 90 * 20;
    private static final int EXPLICIT_LOST_TICKS = 270 * 20;
    private static final int STAGE_INTERVAL_TICKS = 10 * 20;

    private NomiService() {
    }

    public static void onPlayerTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || player.level().isClientSide()) {
            return;
        }
        if (!player.serverLevel().dimension().equals(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL)) {
            return;
        }
        if (player.tickCount % 20 != 0) {
            return;
        }
        evaluatePlayer(player, player.serverLevel().getGameTime());
    }

    /** 検証ハーネスから時刻を進めて呼べるように、本体を tick イベントへ閉じ込めない。 */
    public static void evaluatePlayer(ServerPlayer player, long gameTime) {
        ServerLevel level = player.serverLevel();
        CompoundTag state = state(player);
        state.putInt("schema_version", 1);
        initializeMotionState(player, state, gameTime);

        BlockPos seatRock = anchor("nomi_seat_rock");
        if (!state.getBoolean("met")) {
            if (seatRock != null
                    && player.distanceToSqr(Vec3.atCenterOf(seatRock)) <= 48.0 * 48.0
                    && level.isPositionEntityTicking(seatRock)) {
                // 座り岩が実体処理範囲へ入ってからだけ待たせる。未ロードの旧実体を見落として重ね湧きさせない。
                NomiEntity nomi = ensureNomi(level, player, state, surfacePosition(level, seatRock).add(personalOffset(player.getUUID())), false);
                if (nomi != null && player.distanceToSqr(Vec3.atCenterOf(seatRock)) <= 100.0) {
                    state.putBoolean("met", true);
                    resetMotionWindow(player, state, gameTime);
                    say(player, state, "meeting", "ノミ「来たか。待っていた」");
                }
            }
        } else {
            ensureNomi(level, player, state, player.position().add(1.2, 0.0, 1.2), true);
        }

        if (state.getBoolean("met")) {
            emitPlaceAndProgressLines(player, state);
            evaluateLostState(player, state, gameTime);
        }
    }

    private static CompoundTag state(ServerPlayer player) {
        return player.getData(UnderstoryAttachments.PLAYER_NOMI.get());
    }

    private static void initializeMotionState(ServerPlayer player, CompoundTag state, long gameTime) {
        if (state.contains("motion_initialized")) {
            return;
        }
        state.putBoolean("motion_initialized", true);
        state.putDouble("anchor_x", player.getX());
        state.putDouble("anchor_z", player.getZ());
        state.putLong("still_since", gameTime);
        state.putString("last_cell", cellKey(player));
        state.putString("visited_cells", cellKey(player));
        state.putLong("trail_started", gameTime);
    }

    private static void resetMotionWindow(ServerPlayer player, CompoundTag state, long gameTime) {
        state.putDouble("anchor_x", player.getX());
        state.putDouble("anchor_z", player.getZ());
        state.putLong("still_since", gameTime);
        state.putString("last_cell", cellKey(player));
        state.putString("visited_cells", cellKey(player));
        state.putLong("trail_started", gameTime);
    }

    private static void emitPlaceAndProgressLines(ServerPlayer player, CompoundTag state) {
        BlockPos stagnation = anchor("stagnant_hollow");
        if (stagnation != null && !state.getBoolean("said_stagnation")
                && player.distanceToSqr(Vec3.atCenterOf(stagnation)) <= 100.0) {
            state.putBoolean("said_stagnation", true);
            say(player, state, "stagnation", "ノミ「ここは淀みだ。無理に近づくなよ」");
        }
        if (!state.getBoolean("said_discard_site")
                && player.getData(UnderstoryAttachments.PLAYER_DISCARDS.get()).discardSiteGenerated()) {
            state.putBoolean("said_discard_site", true);
            say(player, state, "discard_site", "ノミ「あんたの捨て方が、あそこに形になっている」");
        }
    }

    private static void evaluateLostState(ServerPlayer player, CompoundTag state, long gameTime) {
        boolean movedAway = horizontalDistanceSqr(player, state.getDouble("anchor_x"), state.getDouble("anchor_z")) > 16.0;
        if (movedAway) {
            state.putDouble("anchor_x", player.getX());
            state.putDouble("anchor_z", player.getZ());
            state.putLong("still_since", gameTime);
        }

        updateLoopTrail(player, state, gameTime);
        boolean stationaryLost = gameTime - state.getLong("still_since") >= STATIONARY_LOST_TICKS;
        boolean circlingLost = state.getInt("loop_reentries") >= 1;
        if ((stationaryLost || circlingLost) && state.getLong("lost_since") == 0L) {
            state.putLong("lost_since", gameTime);
            state.putInt("recovery_stage", 0);
            state.putDouble("lost_x", player.getX());
            state.putDouble("lost_z", player.getZ());
        }
        if (state.getLong("lost_since") == 0L) {
            return;
        }
        if (horizontalDistanceSqr(player, state.getDouble("lost_x"), state.getDouble("lost_z")) > 24.0 * 24.0) {
            resetLostState(player, state, gameTime);
            return;
        }

        long lostTicks = gameTime - state.getLong("lost_since");
        if (state.getInt("recovery_stage") < 1) {
            state.putInt("recovery_stage", 1);
            say(player, state, "recover_environment", "月の筋と岬の灯りが、来た方角をもう一度示す");
            showDirectionCue(player, 3.0);
        }
        if (lostTicks >= STAGE_INTERVAL_TICKS && state.getInt("recovery_stage") < 2) {
            state.putInt("recovery_stage", 2);
            say(player, state, "recover_compass", "没腐コンパスが淀みの方角だけを指した");
            showDirectionCue(player, 7.0);
        }
        if (lostTicks >= STAGE_INTERVAL_TICKS * 2L && state.getInt("recovery_stage") < 3) {
            state.putInt("recovery_stage", 3);
            say(player, state, "recover_nomi", "ノミ「迷ったな。淀みはこっちだ」");
            showDirectionCue(player, 9.0);
        }
        boolean explicitAllowed = lostTicks >= EXPLICIT_LOST_TICKS || state.getInt("loop_reentries") >= 2;
        if (explicitAllowed && state.getInt("recovery_stage") >= 3 && state.getInt("recovery_stage") < 4) {
            state.putInt("recovery_stage", 4);
            say(player, state, "recover_explicit", explicitDirectionLine(player));
            showDirectionCue(player, 12.0);
        }
    }

    private static void resetLostState(ServerPlayer player, CompoundTag state, long gameTime) {
        state.putLong("lost_since", 0L);
        state.putInt("recovery_stage", 0);
        state.putInt("loop_reentries", 0);
        resetMotionWindow(player, state, gameTime);
    }

    private static void updateLoopTrail(ServerPlayer player, CompoundTag state, long gameTime) {
        if (gameTime - state.getLong("trail_started") > STATIONARY_LOST_TICKS) {
            state.putLong("trail_started", gameTime);
            state.putString("visited_cells", cellKey(player));
            state.putInt("loop_reentries", 0);
        }
        String cell = cellKey(player);
        if (cell.equals(state.getString("last_cell"))) {
            return;
        }
        List<String> visited = new ArrayList<>(List.of(state.getString("visited_cells").split(",")));
        if (visited.contains(cell)) {
            state.putInt("loop_reentries", state.getInt("loop_reentries") + 1);
        } else {
            visited.add(cell);
            while (visited.size() > 24) {
                visited.remove(0);
            }
            state.putString("visited_cells", String.join(",", visited));
        }
        state.putString("last_cell", cell);
    }

    private static String cellKey(ServerPlayer player) {
        return (int)Math.floor(player.getX() / 16.0) + ":" + (int)Math.floor(player.getZ() / 16.0);
    }

    private static double horizontalDistanceSqr(ServerPlayer player, double x, double z) {
        double dx = player.getX() - x;
        double dz = player.getZ() - z;
        return dx * dx + dz * dz;
    }

    private static void showDirectionCue(ServerPlayer player, double length) {
        BlockPos stagnation = anchor("stagnant_hollow");
        if (stagnation == null) {
            return;
        }
        Vec3 start = player.position().add(0.0, 1.0, 0.0);
        Vec3 direction = Vec3.atCenterOf(stagnation).subtract(player.position());
        direction = new Vec3(direction.x, 0.0, direction.z);
        if (direction.lengthSqr() < 1.0E-4) {
            return;
        }
        direction = direction.normalize();
        for (int i = 1; i <= 6; i++) {
            Vec3 point = start.add(direction.scale(length * i / 6.0));
            player.serverLevel().sendParticles(player, ParticleTypes.END_ROD, false, point.x, point.y, point.z, 2, 0.05, 0.05, 0.05, 0.0);
        }
    }

    private static String explicitDirectionLine(ServerPlayer player) {
        BlockPos stagnation = anchor("stagnant_hollow");
        if (stagnation == null) {
            return "ノミ「淀みへ向かえ。まっすぐだ」";
        }
        double dx = stagnation.getX() - player.getX();
        double dz = stagnation.getZ() - player.getZ();
        String eastWest = dx >= 0 ? "東" : "西";
        String northSouth = dz >= 0 ? "南" : "北";
        String dominant = Math.abs(dx) >= Math.abs(dz) ? eastWest : northSouth;
        return "ノミ「淀みは" + dominant + "だ。灯りを背にして進め」";
    }

    private static NomiEntity ensureNomi(ServerLevel level, ServerPlayer player, CompoundTag state, Vec3 spawnPosition, boolean pullToPlayer) {
        NomiEntity nomi = findNomi(level, player, state);
        if (nomi == null) {
            nomi = new NomiEntity(com.understory.foreign.UnderstoryEntities.NOMI.get(), level);
            nomi.moveTo(spawnPosition.x, spawnPosition.y, spawnPosition.z, player.getYRot(), 0.0F);
            // 演出NPCとして初期所有するだけなので、バニラの調教実績を誤発火させない。
            nomi.setTame(true, false);
            nomi.setOwnerUUID(player.getUUID());
            nomi.setOrderedToSit(false);
            nomi.setPersistenceRequired();
            if (!level.addFreshEntity(nomi)) {
                return null;
            }
            state.putString("entity_uuid", nomi.getUUID().toString());
        }
        if (nomi.getOwnerUUID() == null || !nomi.getOwnerUUID().equals(player.getUUID())) {
            nomi.discard();
            state.remove("entity_uuid");
            return null;
        }
        nomi.setNoAi(!state.getBoolean("met"));
        // 命名は個人層を正本にする。旧実体が残っていても、再構成した新しいノミへ同じ名を戻す。
        String storedName = state.getString("custom_name");
        if (!storedName.isEmpty()) {
            nomi.setCustomName(Component.literal(storedName));
        } else if (nomi.getCustomName() != null) {
            state.putString("custom_name", nomi.getCustomName().getString());
        }
        if (pullToPlayer && nomi.distanceToSqr(player) > 32.0 * 32.0) {
            nomi.teleportTo(player.getX() + 1.0, player.getY(), player.getZ() + 1.0);
        }
        return nomi;
    }

    private static NomiEntity findNomi(ServerLevel level, ServerPlayer player, CompoundTag state) {
        if (!state.getString("entity_uuid").isEmpty()) {
            try {
                Entity entity = level.getEntity(UUID.fromString(state.getString("entity_uuid")));
                if (entity instanceof NomiEntity nomi && !nomi.isRemoved() && player.getUUID().equals(nomi.getOwnerUUID())) {
                    return nomi;
                }
            } catch (IllegalArgumentException ignored) {
                state.remove("entity_uuid");
            }
        }
        List<NomiEntity> nearby = level.getEntitiesOfClass(
                NomiEntity.class,
                AABB.ofSize(player.position(), 96.0, 32.0, 96.0),
                nomi -> !nomi.isRemoved() && player.getUUID().equals(nomi.getOwnerUUID()));
        if (!nearby.isEmpty()) {
            NomiEntity first = nearby.get(0);
            state.putString("entity_uuid", first.getUUID().toString());
            for (int i = 1; i < nearby.size(); i++) {
                nearby.get(i).discard();
            }
            return first;
        }
        return null;
    }

    /** 拾得確定後の記録開始と由来の嗅ぎ分け。冊子の器自体は VS-22 へ残す。 */
    public static void onSalvagePicked(ServerPlayer player, ItemStack stack, OriginData origin) {
        CompoundTag state = state(player);
        state.putInt("schema_version", 1);
        recordSalvage(player, state, stack, origin);
        if (!state.getBoolean("salvage_log_started")) {
            state.putBoolean("salvage_log_started", true);
        }
        if (state.getBoolean("met") && !state.getBoolean("said_salvage_log")) {
            say(player, state, "salvage_log", "ノミ「拾った物は、おれが覚えておく」");
        }
        if (origin == null || !state.getBoolean("met")) {
            return;
        }
        boolean own = origin.ownerUuid().map(owner -> owner.equals(player.getUUID())).orElse(false);
        long gameTime = player.serverLevel().getGameTime();
        boolean firstOfKind = own ? !state.getBoolean("sniffed_own") : !state.getBoolean("sniffed_other");
        boolean throttled = gameTime - state.getLong("last_sniff_game_time") < 100L;
        if (!firstOfKind && throttled) {
            return;
        }
        if (own) {
            state.putBoolean("sniffed_own", true);
            state.putLong("last_sniff_game_time", gameTime);
            say(player, state, "sniff_own", "ノミ「これは……あんたの物だ」");
        } else {
            state.putBoolean("sniffed_other", true);
            state.putLong("last_sniff_game_time", gameTime);
            say(player, state, "sniff_other", "ノミ「これは誰かの宝物だ。大事に扱えよ」");
        }
    }

    private static void recordSalvage(ServerPlayer player, CompoundTag state, ItemStack stack, OriginData origin) {
        if (stack.isEmpty()) {
            return;
        }
        String itemId = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
        CompoundTag records = state.getCompound("salvage_records");
        if (!state.contains("salvage_records")) {
            state.put("salvage_records", records);
        }
        CompoundTag entry = records.getCompound(itemId);
        long gameTime = player.serverLevel().getGameTime();
        if (!records.contains(itemId)) {
            entry.putLong("first_game_time", gameTime);
            records.put(itemId, entry);
        }
        long nextCount = (long)entry.getInt("count") + stack.getCount();
        entry.putInt("count", (int)Math.min(Integer.MAX_VALUE, nextCount));
        entry.putLong("last_game_time", gameTime);
        if (origin != null) {
            boolean own = origin.ownerUuid().map(owner -> owner.equals(player.getUUID())).orElse(false);
            entry.putString("last_origin_kind", own ? "own" : "other");
        }
    }

    private static void say(ServerPlayer player, CompoundTag state, String key, String line) {
        player.sendSystemMessage(Component.literal(line));
        state.putString("last_message_key", key);
        state.putString("last_message", line);
        state.putBoolean("said_" + key, true);
    }

    private static Vec3 personalOffset(UUID owner) {
        double angle = Integer.toUnsignedLong(owner.hashCode()) % 256L / 256.0 * Math.PI * 2.0;
        return new Vec3(Math.cos(angle) * 0.9, 0.0, Math.sin(angle) * 0.9);
    }

    private static Vec3 surfacePosition(ServerLevel level, BlockPos column) {
        int surfaceY = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, column.getX(), column.getZ());
        return new Vec3(column.getX() + 0.5, Math.max(column.getY(), surfaceY) + 0.1, column.getZ() + 0.5);
    }

    public static BlockPos anchor(String name) {
        ReefLayoutDefinitions.ReefLayoutDefinition beach = UnderstoryContentManager.reefLayout(DRIFT_BEACH);
        if (beach == null) {
            return null;
        }
        ReefLayoutDefinitions.LayoutAnchor anchor = beach.anchor(name);
        if (anchor == null) {
            return null;
        }
        return new BlockPos(anchor.position().x(), anchor.position().y(), anchor.position().z());
    }

    /** 検証用に現在のノミを返す。実装の一般経路は ensureNomi 側で再構成する。 */
    public static NomiEntity currentNomi(ServerPlayer player) {
        return findNomi(player.serverLevel(), player, state(player));
    }
}
