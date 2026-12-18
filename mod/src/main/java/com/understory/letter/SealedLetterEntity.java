package com.understory.letter;

import com.understory.content.ContentDefinitions.PlacementDefinition;
import com.understory.content.UnderstoryContentManager;
import com.understory.item.OriginData;
import com.understory.item.UnderstoryDataComponents;
import com.understory.item.UnderstoryItems;
import com.understory.salvage.ContentPlacementService;
import com.understory.salvage.SalvageObjectData;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.joml.Vector3f;

/** C2-04：開封可能な静止手紙。authored探索手紙とmob由来の共有一点物をmodeで分ける。 */
public class SealedLetterEntity extends Display.ItemDisplay {
    public static final String MODE_AUTHORED_PERSONAL = "authored_personal";
    public static final String MODE_MOB_SHARED = "mob_shared";
    public static final String MODE_BOSS_SUPPLY = "boss_supply";
    private static final DustParticleOptions AMBER_DUST = new DustParticleOptions(new Vector3f(0.95F, 0.66F, 0.25F), 0.55F);

    private String mode = MODE_AUTHORED_PERSONAL;
    private String placementId = "";
    private String sourceZoneId = "";
    private boolean opened;
    private int bossWaveIndex;

    public SealedLetterEntity(EntityType<? extends SealedLetterEntity> type, Level level) {
        super(type, level);
        setNoGravity(true);
        setInvulnerable(true);
        setGlowingTag(true);
    }

    public void configureAuthored(String placementId) {
        this.mode = MODE_AUTHORED_PERSONAL;
        this.placementId = placementId;
        this.sourceZoneId = "";
        this.opened = false;
        setDisplayStack(createDisplayStack());
    }

    public void configureMobShared(String sourceZoneId) {
        this.mode = MODE_MOB_SHARED;
        this.placementId = "";
        this.sourceZoneId = sourceZoneId;
        this.opened = false;
        setDisplayStack(createDisplayStack());
    }


    /** C2-05：boss波から着地した開封資源。霧cellや通常素材dropへ混ぜない。 */
    public void configureBossSupply(int waveIndex) {
        this.mode = MODE_BOSS_SUPPLY;
        this.placementId = "";
        this.sourceZoneId = "";
        this.opened = false;
        this.bossWaveIndex = waveIndex;
        setDisplayStack(createDisplayStack());
    }

    private void setDisplayStack(ItemStack stack) {
        getSlot(0).set(stack);
    }

    private static ItemStack createDisplayStack() {
        ItemStack stack = new ItemStack(UnderstoryItems.UNREAD_LETTER.get());
        stack.set(UnderstoryDataComponents.ORIGIN.get(), OriginData.unknown(
                "読まれなかった港",
                "origin_object",
                "封は切られていない。紙の裏側まで、灰色の霧が滲み込んでいる。"));
        return stack;
    }

    public String mode() {
        return mode;
    }

    public String placementId() {
        return placementId;
    }

    public String sourceZoneId() {
        return sourceZoneId;
    }

    public boolean isAuthoredPersonal() {
        return MODE_AUTHORED_PERSONAL.equals(mode) && !placementId.isEmpty();
    }

    public boolean isMobShared() {
        return MODE_MOB_SHARED.equals(mode);
    }

    public boolean isBossSupply() {
        return MODE_BOSS_SUPPLY.equals(mode);
    }

    public int bossWaveIndex() {
        return bossWaveIndex;
    }

    public boolean markOpened() {
        if (opened) {
            return false;
        }
        opened = true;
        return true;
    }

    public boolean opened() {
        return opened;
    }

    public String authoritativeLayer() {
        if (!isAuthoredPersonal()) {
            return SalvageObjectData.SHARED_ORIGIN;
        }
        ResourceLocation placementKey = ResourceLocation.tryParse(placementId);
        PlacementDefinition placement = placementKey == null ? null : UnderstoryContentManager.placements().get(placementKey);
        return placement != null && "sealed_letter".equals(placement.type()) ? placement.layer() : SalvageObjectData.PERSONAL_INSTANCE;
    }

    @Override
    public boolean broadcastToPlayer(ServerPlayer player) {
        if (isAuthoredPersonal() && SalvageObjectData.PERSONAL_INSTANCE.equals(authoritativeLayer())) {
            return !ContentPlacementService.hasPersonalInstanceAcquired(player.server, placementId, player.getUUID());
        }
        return true;
    }

    @Override
    public void remove(RemovalReason reason) {
        if (reason.shouldDestroy() && isMobShared() && level() instanceof ServerLevel serverLevel) {
            UnreadHarborFogService.data(serverLevel.getServer()).decrementMobLetterCount(sourceZoneId);
        }
        if (reason.shouldDestroy() && isBossSupply() && level() instanceof ServerLevel serverLevel) {
            com.understory.encounter.UnreadShipEncounterService.removeSupplyLedger(serverLevel.getServer(), getUUID());
        }
        super.remove(reason);
    }

    @Override
    public boolean isPickable() {
        return true;
    }

    @Override
    public int getTeamColor() {
        return 0xD8A23A;
    }

    @Override
    public InteractionResult interact(Player player, InteractionHand hand) {
        if (!(player instanceof ServerPlayer serverPlayer)) {
            return InteractionResult.SUCCESS;
        }
        return LetterOpeningService.tryStart(serverPlayer, this) ? InteractionResult.SUCCESS : InteractionResult.FAIL;
    }

    @Override
    public void tick() {
        super.tick();
        if (level().isClientSide && tickCount % 9 == 0) {
            double angle = (tickCount % 36) / 36.0D * Math.PI * 2.0D;
            level().addParticle(
                    AMBER_DUST,
                    getX() + Math.cos(angle) * 0.20D,
                    getY() + 0.12D,
                    getZ() + Math.sin(angle) * 0.20D,
                    0.0D, 0.008D, 0.0D);
        }
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        mode = tag.getString("understory_sealed_mode");
        if (mode.isEmpty()) {
            mode = MODE_AUTHORED_PERSONAL;
        }
        placementId = tag.getString("understory_placement_id");
        sourceZoneId = tag.getString("understory_source_zone");
        opened = tag.getBoolean("understory_opened");
        bossWaveIndex = tag.getInt("understory_boss_wave");
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putString("understory_sealed_mode", mode);
        tag.putString("understory_placement_id", placementId);
        tag.putString("understory_source_zone", sourceZoneId);
        tag.putBoolean("understory_opened", opened);
        tag.putInt("understory_boss_wave", bossWaveIndex);
    }
}
