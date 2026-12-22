package com.understory.nomi;

import com.understory.TheUnderstory;
import com.understory.attachment.PlayerNomiState;
import com.understory.attachment.UnderstoryAttachments;
import com.understory.content.ReefLayoutDefinitions;
import com.understory.content.UnderstoryContentManager;
import com.understory.item.OriginData;
import com.understory.item.UnderstoryItems;
import com.understory.measurement.MeasurementGameplayService;
import com.understory.worldgen.UnderstoryLevelStems;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.TridentItem;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;



/** ノミ個体の生成と発見。NomiServiceからの責務分割（Issue #614）。 */
final class NomiEntityLifecycle {
    private NomiEntityLifecycle() {
    }


    static NomiEntity ensureNomi(ServerLevel level, ServerPlayer player, PlayerNomiState.Editor state, Vec3 spawnPosition, boolean pullToPlayer) {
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
            state.setEntityUuid(nomi.getUUID().toString());
        }
        if (nomi.getOwnerUUID() == null || !nomi.getOwnerUUID().equals(player.getUUID())) {
            nomi.discard();
            state.setEntityUuid("");
            return null;
        }
        nomi.setNoAi(!state.met());
        // 命名は個人層を正本にする。旧実体が残っていても、再構成した新しいノミへ同じ名を戻す。
        String storedName = state.customName();
        if (!storedName.isEmpty()) {
            nomi.setCustomName(Component.literal(storedName));
        } else if (nomi.getCustomName() != null) {
            state.setCustomName(nomi.getCustomName().getString());
        }
        if (pullToPlayer && nomi.distanceToSqr(player) > 32.0 * 32.0) {
            nomi.teleportTo(player.getX() + 1.0, player.getY(), player.getZ() + 1.0);
        }
        return nomi;
    }

    static NomiEntity findNomi(ServerLevel level, ServerPlayer player, PlayerNomiState.Editor state) {
        if (!state.entityUuid().isEmpty()) {
            try {
                Entity entity = level.getEntity(UUID.fromString(state.entityUuid()));
                if (entity instanceof NomiEntity nomi && !nomi.isRemoved() && player.getUUID().equals(nomi.getOwnerUUID())) {
                    return nomi;
                }
            } catch (IllegalArgumentException ignored) {
                state.setEntityUuid("");
            }
        }
        List<NomiEntity> nearby = level.getEntitiesOfClass(
                NomiEntity.class,
                AABB.ofSize(player.position(), 96.0, 32.0, 96.0),
                nomi -> !nomi.isRemoved() && player.getUUID().equals(nomi.getOwnerUUID()));
        if (!nearby.isEmpty()) {
            NomiEntity first = nearby.get(0);
            state.setEntityUuid(first.getUUID().toString());
            for (int i = 1; i < nearby.size(); i++) {
                nearby.get(i).discard();
            }
            return first;
        }
        return null;
    }

}
