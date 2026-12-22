package com.understory.encounter;

import com.understory.attachment.PlayerDiscards;
import com.understory.attachment.UnderstoryAttachments;
import com.understory.chapter.ChapterGateService;
import com.understory.content.ReefLayoutDefinitions.LayoutAnchor;
import com.understory.content.ReefLayoutDefinitions.LayoutRegion;
import com.understory.content.ReefLayoutDefinitions.Position;
import com.understory.content.ReefLayoutDefinitions.ReefLayoutDefinition;
import com.understory.content.UnderstoryContentManager;
import com.understory.encounter.UnreadShipEncounterData.EncounterState;
import com.understory.encounter.UnreadShipEncounterData.P3LetterState;
import com.understory.item.UnderstoryItems;
import com.understory.letter.Chapter2LetterItems;
import com.understory.letter.SealedLetterEntity;
import com.understory.letter.UnreadCharacterEntity;
import com.understory.measurement.MeasurementGameplayService;
import com.understory.network.OpenBookPayload;
import com.understory.sound.UnderstorySoundEvents;
import com.understory.worldgen.UnderstoryLevelStems;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.BossEvent;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

/** C2-05 boss encounterの供給手紙——projectile変換・着陸anchor選定・開封完了で装甲を進める。 */
final class UnreadShipSupplyService {

    /** letter projectileは命中しても着地しても、boss供給手紙へ戻す。敵性だった飛行時間だけが危険な対象。 */
    public static void convertProjectileToSupply(ServerLevel level, LetterProjectileEntity projectile) {
        UnreadShipSupplyService.convertProjectileToSupply(level, projectile, false);
    }

    static void convertProjectileToSupply(ServerLevel level, LetterProjectileEntity projectile, boolean forceIntermissionConversion) {
        if (projectile.isRemoved()) {
            return;
        }
        UnreadShipEncounterData data = UnreadShipEncounterService.data(level.getServer());
        Vec3 current = projectile.position();
        projectile.discard();
        boolean supplyOpen = data.state().combatActive()
                && data.state() != EncounterState.P3_OPEN
                && data.state() != EncounterState.DELIVERABLE;
        if (!forceIntermissionConversion && !supplyOpen) {
            UnreadShipCargoService.spawnLight(level, current);
            return;
        }
        if (forceIntermissionConversion && data.state() != EncounterState.INTERMISSION && !supplyOpen) {
            UnreadShipCargoService.spawnLight(level, current);
            return;
        }
        // 既に供給手紙のあるanchorを避ける——同じ座標へ重なると開封しても見た目が変わらず、
        // プレイヤーには開封失敗に見える（boss戦実機検証で確認）。
        BlockPos targetPos = nearestWalkableLanding(level, BlockPos.containing(current), occupiedSupplyPositions(data))
                .orElse(BlockPos.containing(current));
        SealedLetterEntity letter = new SealedLetterEntity(com.understory.foreign.UnderstoryEntities.SEALED_LETTER.get(), level);
        letter.configureBossSupply(projectile.waveIndex());
        letter.moveTo(targetPos.getX() + 0.5D, targetPos.getY() + 0.02D, targetPos.getZ() + 0.5D, 0.0F, 0.0F);
        if (level.addFreshEntity(letter)) {
            data.addSupplyLetter(new UnreadShipEncounterData.SupplyLetter(
                    letter.getUUID(), letter.blockPosition().getX(), letter.blockPosition().getY(), letter.blockPosition().getZ(), projectile.waveIndex()));
        }
    }

    static Optional<BlockPos> nearestWalkableLanding(ServerLevel level, BlockPos reference) {
        return nearestWalkableLanding(level, reference, Set.of());
    }

    /** 占有済みのanchorを避けて最近接を選ぶ。全部が埋まっていれば重なりを許容して最近接へ倒す。 */
    static Optional<BlockPos> nearestWalkableLanding(ServerLevel level, BlockPos reference, Set<BlockPos> occupied) {
        List<BlockPos> walkable = UnreadShipAssaultService.waveLandingAnchors().stream()
                .filter(pos -> UnreadShipEncounterService.insideBossArena(pos)
                        && level.getBlockState(pos).isAir()
                        && level.getBlockState(pos.above()).isAir()
                        && level.getBlockState(pos.below()).isSolid())
                .toList();
        Optional<BlockPos> vacant = walkable.stream()
                .filter(pos -> !occupied.contains(pos))
                .min(Comparator.comparingDouble(pos -> pos.distSqr(reference)));
        return vacant.isPresent() ? vacant
                : walkable.stream().min(Comparator.comparingDouble(pos -> pos.distSqr(reference)));
    }

    static Set<BlockPos> occupiedSupplyPositions(UnreadShipEncounterData data) {
        Set<BlockPos> occupied = new HashSet<>();
        for (UnreadShipEncounterData.SupplyLetter row : data.supplyLetters().values()) {
            occupied.add(new BlockPos(row.x(), row.y(), row.z()));
        }
        return occupied;
    }

    public static void removeSupplyLedger(MinecraftServer server, UUID uuid) {
        UnreadShipEncounterService.data(server).removeSupplyLetter(uuid);
    }

    /** boss供給手紙の開封完了。通常の霧cell/素材dropとは分け、共有装甲だけを進める。 */
    public static boolean completeBossSupply(ServerPlayer player, SealedLetterEntity letter) {
        UnreadShipEncounterData data = UnreadShipEncounterService.data(player.getServer());
        if (!data.state().combatActive() || !data.isParticipant(player.getUUID()) || letter.opened()
                || !player.isAlive() || player.isSpectator()
                || !UnreadShipEncounterService.insideBossArena(player.blockPosition()) || !UnreadShipEncounterService.insideBossArena(letter.blockPosition())) {
            return false;
        }
        if (!letter.markOpened()) {
            return false;
        }
        data.removeSupplyLetter(letter.getUUID());
        if (data.state() == EncounterState.P1 || data.state() == EncounterState.P2) {
            data.incrementProgress(data.state());
        }
        ServerLevel level = player.serverLevel();
        level.sendParticles(ParticleTypes.END_ROD, letter.getX(), letter.getY() + 0.18D, letter.getZ(), 10, 0.10D, 0.06D, 0.10D, 0.012D);
        letter.discard();
        if (data.state() == EncounterState.P1 && data.p1Progress() >= data.p1RequirementCache()) {
            UnreadShipEncounterService.enterP2(player.getServer(), level, data);
        } else if (data.state() == EncounterState.P2 && data.p2Progress() >= data.p2RequirementCache()) {
            UnreadShipEncounterService.enterP3Open(player.getServer(), level, data);
        }
        return true;
    }

    static void reconcileBossSupply(ServerLevel level, UnreadShipEncounterData data) {
        if (data.supplyLetters().isEmpty() || level.getGameTime() % 40L != 0L) {
            return;
        }
        for (UnreadShipEncounterData.SupplyLetter row : List.copyOf(data.supplyLetters().values())) {
            Entity entity = level.getEntity(row.uuid());
            if (!(entity instanceof SealedLetterEntity letter) || letter.isRemoved() || !letter.isBossSupply()) {
                // chunk unload/tracking喪失を消費と混同しない。実体が居なければ台帳は残す。
                continue;
            }
            if (UnreadShipEncounterService.insideBossArena(letter.blockPosition())) {
                continue;
            }
            // 戻し先も他の供給手紙と重ならないようにする。自分自身の台帳位置は占有判定から外す。
            Set<BlockPos> occupied = occupiedSupplyPositions(data);
            occupied.remove(new BlockPos(row.x(), row.y(), row.z()));
            Optional<BlockPos> returned = nearestWalkableLanding(level, new BlockPos(row.x(), row.y(), row.z()), occupied);
            if (returned.isEmpty()) {
                continue;
            }
            BlockPos pos = returned.get();
            letter.moveTo(pos.getX() + 0.5D, pos.getY() + 0.02D, pos.getZ() + 0.5D, letter.getYRot(), 0.0F);
            data.addSupplyLetter(new UnreadShipEncounterData.SupplyLetter(
                    letter.getUUID(), pos.getX(), pos.getY(), pos.getZ(), letter.bossWaveIndex()));
        }
    }

    public static boolean isPickupSuppressed(ServerPlayer player, BlockPos pos) {
        // docs/15 §5：急の内側で序破は閉じる。戦闘状態へ依存せず、arena内の探索拾得は常に発火させない。
        return player.serverLevel().dimension().equals(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL) && UnreadShipEncounterService.insideBossArena(pos);
    }

    /** arena内の自然mob_shared手紙はboss資源・霧資源へ混ぜず、開封開始を抑止する。 */
    public static boolean shouldSuppressNaturalLetter(SealedLetterEntity letter) {
        return letter.isMobShared() && UnreadShipEncounterService.insideBossArena(letter.blockPosition());
    }
}
