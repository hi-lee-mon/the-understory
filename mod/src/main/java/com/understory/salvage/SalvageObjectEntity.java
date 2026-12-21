package com.understory.salvage;

import com.understory.content.PlacementIdMigration;
import com.understory.content.UnderstoryContentManager;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.joml.Vector3f;

import java.util.Optional;
import java.util.UUID;

/**
 * VS-16：拾得物の表示・接触拾得を担う永続表示実体。
 * ItemDisplay 系なので自然消滅・アイテム吸収合併・ホッパー回収の対象にならない。
 */
public class SalvageObjectEntity extends Display.ItemDisplay {
    private static final DustParticleOptions VERMILION_DUST = new DustParticleOptions(new Vector3f(0.710F, 0.267F, 0.173F), 0.65F);
    public static final float BASE_WIDTH = 0.65F;
    public static final float BASE_HEIGHT = 0.65F;
    public static final float MOONLIT_TRIAL_CORE_SCALE = 1.65F;
    /** 発見補助の発光輪郭を有効にする距離。月の林だけで39件が同時に光る密度を、探索中の近傍だけへ絞る（#561）。 */
    public static final double GLOW_RADIUS = 24.0D;
    /** 境界での発光のちらつきを抑えるヒステリシス。光っている実体は半径+この分まで光り続ける。 */
    public static final double GLOW_HYSTERESIS = 6.0D;

    private String placementId = "";
    private String layer = SalvageObjectData.WORLD_UNIQUE;
    private String lorePageId = "";
    private UUID targetUuid;

    public SalvageObjectEntity(EntityType<? extends SalvageObjectEntity> type, Level level) {
        super(type, level);
        setNoGravity(true);
        setInvulnerable(true);
        setGlowingTag(true);
    }

    public void configure(String placementId, String layer, Optional<String> lorePageId, Optional<UUID> targetUuid, ItemStack displayStack) {
        this.placementId = placementId;
        this.layer = layer;
        this.lorePageId = lorePageId.orElse("");
        this.targetUuid = targetUuid.orElse(null);
        ItemStack stack = displayStack.copy();
        // 表示品が旧layerのcomponentを持っていても、実体へ渡された配置metadataを正本へ揃える。
        stack.set(com.understory.item.UnderstoryDataComponents.SALVAGE_OBJECT.get(),
                new SalvageObjectData(placementId, layer, lorePageId, targetUuid));
        getSlot(0).set(stack);
        refreshDimensions();
    }

    public String placementId() {
        return placementId;
    }

    public String layer() {
        return layer;
    }

    public Optional<String> lorePageId() {
        return lorePageId.isEmpty() ? Optional.empty() : Optional.of(lorePageId);
    }

    public Optional<UUID> targetUuid() {
        return Optional.ofNullable(targetUuid);
    }

    public ItemStack carriedItem() {
        return getSlot(0).get().copy();
    }

    public boolean isMoonlitTrialCore() {
        if (ContentPlacementIds.MOONLIT_TRIAL_CORE_PLACEMENT_ID.equals(placementId)) {
            return true;
        }
        SalvageObjectData data = carriedItem().get(com.understory.item.UnderstoryDataComponents.SALVAGE_OBJECT.get());
        return data != null && ContentPlacementIds.MOONLIT_TRIAL_CORE_PLACEMENT_ID.equals(data.placementId());
    }

    @Override
    public EntityDimensions getDimensions(Pose pose) {
        EntityDimensions dimensions = super.getDimensions(pose);
        return isMoonlitTrialCore()
                ? dimensions.scale(MOONLIT_TRIAL_CORE_SCALE)
                : dimensions;
    }

    @Override
    public void onSyncedDataUpdated(EntityDataAccessor<?> key) {
        super.onSyncedDataUpdated(key);
        if (level().isClientSide && isMoonlitTrialCore()) {
            refreshDimensions();
        }
    }

    @Override
    public int getTeamColor() {
        return 0xB5442C;
    }

    @Override
    public boolean isPickable() {
        return true;
    }

    /** 配置layer変更直後の既存実体が古いNBT layerを持っていても、現在のdatapack定義を正本にする。 */
    public String authoritativeLayer() {
        ResourceLocation placementKey = ResourceLocation.tryParse(placementId);
        var placement = placementKey == null ? null : UnderstoryContentManager.placements().get(placementKey);
        return placement != null && "salvage_object".equals(placement.type()) ? placement.layer() : layer;
    }

    @Override
    public boolean broadcastToPlayer(ServerPlayer player) {
        String effectiveLayer = authoritativeLayer();
        if (SalvageObjectData.INDIVIDUAL.equals(effectiveLayer)) {
            return targetUuid != null && targetUuid.equals(player.getUUID());
        }
        if (SalvageObjectData.PERSONAL_INSTANCE.equals(effectiveLayer)) {
            return !ContentPlacementService.hasPersonalInstanceAcquired(player.server, placementId, player.getUUID());
        }
        return true;
    }

    /**
     * 発光輪郭は「近くまで来た探索者へ届く発見補助」として距離で絞る。
     * 拾得トークン（発光＋微粒子）の正典仕様は呈示の定義であり描画距離を定めない——
     * 無制限の壁透過輪郭は月の林39件が同時に滲み、補助として機能しなかった（#561の実機観測）。
     */
    /** tickから周期的に呼ばれる。検証が距離分岐を決定的に確認できるようpublicへ開ける。 */
    public void updateGlowByPlayerDistance() {
        boolean glowing = isCurrentlyGlowing();
        double radius = glowing ? GLOW_RADIUS + GLOW_HYSTERESIS : GLOW_RADIUS;
        Player nearest = level().getNearestPlayer(this, radius + GLOW_HYSTERESIS);
        boolean shouldGlow = nearest != null && shouldGlow(glowing, nearest.distanceTo(this));
        if (shouldGlow != glowing) {
            setGlowingTag(shouldGlow);
        }
    }

    /** 距離と現在の発光状態だけで次の発光を決める純粋判定。ヒステリシス帯（24〜30）では現状態を維持する。 */
    public static boolean shouldGlow(boolean currentlyGlowing, double distance) {
        double radius = currentlyGlowing ? GLOW_RADIUS + GLOW_HYSTERESIS : GLOW_RADIUS;
        return distance <= radius;
    }

    @Override
    public void playerTouch(Player player) {
        if (!level().isClientSide && player instanceof ServerPlayer serverPlayer
                && !ContentPlacementIds.isDecor(placementId)) {
            SalvagePickupService.tryPickup(serverPlayer, this);
        }
    }

    @Override
    public void tick() {
        super.tick();
        if (!level().isClientSide && (tickCount % 20 == 0 || tickCount == 1)) {
            updateGlowByPlayerDistance();
        }
        if (!level().isClientSide
                && tickCount % 20 == 0
                && ContentPlacementIds.isDiscardObject(placementId)
                && level() instanceof net.minecraft.server.level.ServerLevel serverLevel
                && ContentPlacementService.placementData(serverLevel.getServer()).isSuperseded(placementId)) {
            discard();
            return;
        }
        if (level().isClientSide && tickCount % 7 == 0) {
            double angle = (tickCount % 40) / 40.0D * Math.PI * 2.0D;
            double radius = 0.24D;
            level().addParticle(
                    VERMILION_DUST,
                    getX() + Math.cos(angle) * radius,
                    getY() + 0.28D + (tickCount % 3) * 0.025D,
                    getZ() + Math.sin(angle) * radius,
                    0.0D, 0.012D, 0.0D);
        }
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        placementId = PlacementIdMigration.canonicalize(tag.getString("understory_placement_id"));
        layer = tag.getString("understory_layer");
        if (layer.isEmpty()) {
            layer = SalvageObjectData.WORLD_UNIQUE;
        }
        lorePageId = tag.getString("understory_lore_page_id");
        targetUuid = tag.hasUUID("understory_target_uuid") ? tag.getUUID("understory_target_uuid") : null;
        refreshDimensions();
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putString("understory_placement_id", placementId);
        tag.putString("understory_layer", layer);
        tag.putString("understory_lore_page_id", lorePageId);
        if (targetUuid != null) {
            tag.putUUID("understory_target_uuid", targetUuid);
        }
    }
}
