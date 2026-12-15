package com.understory.chapter.effect.handlers;

import com.understory.chapter.ChapterProgressData;
import com.understory.chapter.effect.EndingEffectHandler;
import com.understory.chapter.effect.EndingEffectWorld;
import com.understory.content.PlacementIndex;
import com.understory.content.UnderstoryContentManager;
import com.understory.measurement.MeasurementGameplayService;
import com.understory.persistence.PersistentEntityLifecycleService;
import com.understory.salvage.ContentPlacementService;
import com.understory.village.VillageNpcService;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.npc.Villager;

/**
 * 救出者の村移動effect。月見翁を林から村の農園へ移し、farm behaviorを始める。
 * entity dataの非同期読込でdeferredされうるため、完了まではreconcileを繰り返す。
 * 完了後の位置enforceは章adapterの常駐挙動として同じreconcile本体を再利用する。
 */
public class RescuerMoveEffectHandler implements EndingEffectHandler {
    public static final String TYPE = "rescuer_move";
    private static final String EFFECT_ID = "rescuer_move";

    @Override
    public String type() {
        return TYPE;
    }

    @Override
    public boolean reconcile(Context context) {
        boolean completed = reconcileElder(context.level(), context.record());
        if (completed) {
        }
        return completed;
    }

    /**
     * 翁のdesired-state reconcile。台帳上の身体があるのにentity dataが未読込ならdeferし、
     * 見つかった身体は農園へ座らせる。初回完了時だけmeasurementのrescue段階を記録する。
     */
    public static boolean reconcileElder(ServerLevel level, ChapterProgressData.ChapterRecord record) {
        BlockPos farm = EndingEffectWorld.driftAnchor("village_farm_expansion_plot").orElse(new BlockPos(-89, 64, 33));
        BlockPos hut = EndingEffectWorld.moonAnchor("moon_view_hut").orElse(new BlockPos(314, 65, 16));
        PersistentEntityLifecycleService.SearchArea area = VillageNpcService.moonElderRescueArea(level, hut);
        if (!record.effectFlag(EFFECT_ID, "completed")) {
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
            return false;
        }
        if (resolution.entity().isEmpty()) {
            return false;
        }
        Villager elder = resolution.entity().orElseThrow();
        elder.addTag("understory_npc_manual_position");
        // S2-06以降の動きは村日常巡回サービスが正本。vanilla AIと二重運転すると、
        // 農園から勝手に離れて施設手入れの演技が読めない。
        elder.setNoAi(true);
        if (elder.distanceToSqr(farm.getX() + 2.5D, farm.getY() + 1.0D, farm.getZ() + 1.5D) > 20.0D * 20.0D) {
            elder.teleportTo(farm.getX() + 2.5D, farm.getY() + 1.0D, farm.getZ() + 1.5D);
        }
        boolean firstRescue = !record.effectFlag(EFFECT_ID, "completed");
        record.setEffectFlag(EFFECT_ID, "completed", true);
        if (firstRescue) {
            MeasurementGameplayService.recordSequenceStep(level.getServer(), EndingEffectWorld.playersInUnderstory(level.getServer()), "rescue");
            // 村側の復帰演出——音とパーティクルは第1章の幕開けのflavor。翁の到着が確定した瞬間に出す。
            BlockPos village = EndingEffectWorld.driftAnchor("village_center").orElse(new BlockPos(-76, 66, 8));
            level.playSound(null, village, com.understory.sound.UnderstorySoundEvents.EVENT_RESCUE_RETURN.get(), net.minecraft.sounds.SoundSource.AMBIENT, 0.85F, 1.0F);
            level.sendParticles(net.minecraft.core.particles.ParticleTypes.END_ROD, village.getX() + 0.5D, village.getY() + 3.0D, village.getZ() + 0.5D,
                    80, 12.0D, 4.0D, 12.0D, 0.02D);
        }
        return true;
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
}
