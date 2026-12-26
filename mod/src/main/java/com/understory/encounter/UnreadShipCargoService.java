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

/** C2-05 boss encounterの貨物室——封鎖/開放・核心・F11（差出人のない手紙）の生命週期。 */
final class UnreadShipCargoService {

    /** P3_OPENの40tickを、封鎖が崩れてF11へ視線が落ちる短い幕転換として読めるようにする。 */
    static void playCargoOpening(ServerLevel level) {
        Optional<BlockPos> center = UnreadShipCargoService.cargoRoomCenter().or(() -> UnreadShipEncounterService.anchorPos("ship_f11_spawn"));
        if (center.isEmpty()) {
            return;
        }
        BlockPos pos = center.get();
        level.playSound(null, pos, UnderstorySoundEvents.EVENT_LETTER_PEEL.get(), SoundSource.BLOCKS, 0.9F, 0.72F);
        level.sendParticles(new net.minecraft.core.particles.ItemParticleOption(ParticleTypes.ITEM,
                new ItemStack(UnderstoryItems.UNREAD_LETTER.get())), pos.getX() + 0.5D, pos.getY() + 1.0D, pos.getZ() + 0.5D,
                36, 1.0D, 0.35D, 1.0D, 0.025D);
        level.sendParticles(ParticleTypes.END_ROD, pos.getX() + 0.5D, pos.getY() + 1.0D, pos.getZ() + 0.5D,
                24, 0.8D, 0.3D, 0.8D, 0.012D);
    }

    /** 封鎖されていた戸口（boss_cargo_blockade）の中心。開放後に「あの扉が開いた」と読める位置。 */
    static Optional<BlockPos> cargoDoorwayCenter() {
        LayoutRegion region = UnreadShipEncounterService.region("boss_cargo_blockade");
        if (region == null) {
            return Optional.empty();
        }
        return Optional.of(new BlockPos(
                region.origin().x() + region.size().x() / 2,
                region.origin().y() + Math.max(1, region.size().y() / 2),
                region.origin().z() + region.size().z() / 2));
    }

    static Optional<BlockPos> cargoRoomCenter() {
        LayoutRegion region = UnreadShipEncounterService.region("boss_cargo_room");
        if (region == null) {
            return Optional.empty();
        }
        return Optional.of(new BlockPos(
                region.origin().x() + region.size().x() / 2,
                region.origin().y() + Math.max(1, region.size().y() / 2),
                region.origin().z() + region.size().z() / 2));
    }

    static void spawnLight(ServerLevel level, Vec3 pos) {
        level.sendParticles(ParticleTypes.END_ROD, pos.x, pos.y + 0.15D, pos.z, 5, 0.08D, 0.04D, 0.08D, 0.01D);
    }

    static void reconcileCore(ServerLevel level, UnreadShipEncounterData data) {
        Optional<BlockPos> corePos = UnreadShipEncounterService.anchorPos("ship_deck_core");
        if (corePos.isEmpty() || !level.isLoaded(corePos.get())) {
            return;
        }
        if (!ChapterGateService.isUnlocked(level.getServer(), UnreadShipEncounterService.CHAPTER_ID)) {
            for (UnreadShipCoreEntity stray : level.getEntitiesOfClass(UnreadShipCoreEntity.class, new AABB(corePos.get()).inflate(8.0D))) {
                stray.discard();
            }
            return;
        }
        UnreadShipCoreEntity core = null;
        if (data.coreEntityUuid().isPresent()) {
            Entity entity = level.getEntity(data.coreEntityUuid().get());
            if (entity instanceof UnreadShipCoreEntity found && !found.isRemoved()) {
                core = found;
            }
        }
        List<UnreadShipCoreEntity> nearby = level.getEntitiesOfClass(UnreadShipCoreEntity.class,
                new AABB(corePos.get()).inflate(8.0D));
        if (!nearby.isEmpty()) {
            UnreadShipCoreEntity keep = core == null ? nearby.getFirst() : core;
            for (UnreadShipCoreEntity duplicate : nearby) {
                if (duplicate != keep) {
                    duplicate.discard();
                }
            }
            core = keep;
        }
        if (core == null) {
            core = new UnreadShipCoreEntity(com.understory.foreign.UnderstoryEntities.UNREAD_SHIP_CORE.get(), level);
            core.moveTo(corePos.get().getX() + 0.5D, corePos.get().getY() + 0.35D, corePos.get().getZ() + 0.5D, 180.0F, 0.0F);
            if (!level.addFreshEntity(core)) {
                return;
            }
        }
        data.coreEntityUuid(core.getUUID());
    }

    static void reconcileCargoBlockade(ServerLevel level, UnreadShipEncounterData data) {
        boolean shouldSeal = cargoShouldBeSealed(level.getServer(), data);
        LayoutRegion region = UnreadShipEncounterService.region("boss_cargo_blockade");
        if (region == null) {
            return;
        }
        if (!regionChunksLoaded(level, region)) {
            return;
        }
        boolean anyPlaced = false;
        boolean playerInside = anyPlayerInsideCargoRoom(level);
        boolean entityInsideBlockade = anyEntityInsideCargoBlockade(level, region);
        for (BlockPos pos : BlockPos.betweenClosed(region.origin().x(), region.origin().y(), region.origin().z(),
                region.origin().x() + region.size().x() - 1,
                region.origin().y() + region.size().y() - 1,
                region.origin().z() + region.size().z() - 1)) {
            var state = level.getBlockState(pos);
            if (shouldSeal) {
                if (playerInside || entityInsideBlockade) {
                    continue;
                }
                if (state.isAir()) {
                    level.setBlock(pos, com.understory.block.UnderstoryBlocks.SEALED_MAIL_CARGO.get().defaultBlockState(), 3);
                    anyPlaced = true;
                } else if (state.is(com.understory.block.UnderstoryBlocks.SEALED_MAIL_CARGO.get())) {
                    anyPlaced = true;
                }
            } else if (state.is(com.understory.block.UnderstoryBlocks.SEALED_MAIL_CARGO.get())) {
                level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3);
            }
        }
        data.cargoBlockadePlaced(shouldSeal && anyPlaced);
    }

    static boolean cargoShouldBeSealed(MinecraftServer server, UnreadShipEncounterData data) {
        if (!ChapterGateService.isUnlocked(server, UnreadShipEncounterService.CHAPTER_ID) || data.state() == EncounterState.COMPLETED
                || data.state() == EncounterState.P3_OPEN || data.state() == EncounterState.DELIVERABLE) {
            return false;
        }
        if (data.state() == EncounterState.INTERMISSION) {
            return data.pausedState() == EncounterState.ENGAGED || data.pausedState() == EncounterState.P1 || data.pausedState() == EncounterState.P2;
        }
        return true;
    }

    /** reconcileが未読chunkを生成して章contentの着弾判定を変えないよう、封鎖regionが既読のときだけ触る。 */
    static boolean regionChunksLoaded(ServerLevel level, LayoutRegion region) {
        int minChunkX = region.origin().x() >> 4;
        int maxChunkX = (region.origin().x() + region.size().x() - 1) >> 4;
        int minChunkZ = region.origin().z() >> 4;
        int maxChunkZ = (region.origin().z() + region.size().z() - 1) >> 4;
        for (int chunkX = minChunkX; chunkX <= maxChunkX; chunkX++) {
            for (int chunkZ = minChunkZ; chunkZ <= maxChunkZ; chunkZ++) {
                if (!level.hasChunk(chunkX, chunkZ)) {
                    return false;
                }
            }
        }
        return true;
    }

    /** 封鎖を実体へ重ねない。表示実体・住人・落ちている手紙が居る間はそのまま待つ。 */
    static boolean anyEntityInsideCargoBlockade(ServerLevel level, LayoutRegion region) {
        return !level.getEntities(null, new AABB(
                region.origin().x(), region.origin().y(), region.origin().z(),
                region.origin().x() + region.size().x(),
                region.origin().y() + region.size().y(),
                region.origin().z() + region.size().z())).isEmpty();
    }

    static boolean anyPlayerInsideCargoRoom(ServerLevel level) {
        for (ServerPlayer player : level.players()) {
            if (player.isAlive() && !player.isSpectator() && UnreadShipEncounterService.insideRegionType("boss_cargo_room", player.blockPosition())) {
                return true;
            }
        }
        return false;
    }

    public static void onBlockBreak(BlockEvent.BreakEvent event) {
        if (!(event.getPlayer() instanceof ServerPlayer player) || player.isCreative()) {
            return;
        }
        if (!(player.level() instanceof ServerLevel level) || !level.dimension().equals(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL)) {
            return;
        }
        UnreadShipEncounterData data = UnreadShipEncounterService.data(player.getServer());
        if (cargoShouldBeSealed(player.getServer(), data)
                && event.getState().is(com.understory.block.UnderstoryBlocks.SEALED_MAIL_CARGO.get())
                && UnreadShipEncounterService.insideRegionType("boss_cargo_blockade", event.getPos())) {
            event.setCanceled(true);
        }
    }

    static void spawnF11(ServerLevel level, UnreadShipEncounterData data) {
        if (data.p3LetterState() != P3LetterState.NOT_SPAWNED && data.p3LetterState() != P3LetterState.IN_CARGO) {
            return;
        }
        if (data.f11EntityUuid().isPresent()) {
            Entity existing = level.getEntity(data.f11EntityUuid().get());
            if (existing instanceof SenderlessLetterEntity letter && !letter.isRemoved()) {
                data.p3LetterState(P3LetterState.IN_CARGO);
                return;
            }
        }
        Optional<BlockPos> spawn = UnreadShipEncounterService.anchorPos("ship_f11_spawn");
        if (spawn.isEmpty() || !level.isLoaded(spawn.get())) {
            return;
        }
        SenderlessLetterEntity letter = new SenderlessLetterEntity(
                com.understory.foreign.UnderstoryEntities.SENDERLESS_LETTER.get(), level);
        letter.moveTo(spawn.get().getX() + 0.5D, spawn.get().getY() + 0.03D, spawn.get().getZ() + 0.5D, 0.0F, 0.0F);
        if (level.addFreshEntity(letter)) {
            data.f11EntityUuid(letter.getUUID());
            data.p3LetterState(P3LetterState.IN_CARGO);
        }
    }

    static void reconcileF11(ServerLevel level, UnreadShipEncounterData data) {
        if (data.state() == EncounterState.P3_OPEN || data.state() == EncounterState.DELIVERABLE) {
            if (data.p3LetterState() == P3LetterState.NOT_SPAWNED || data.p3LetterState() == P3LetterState.IN_CARGO) {
                UnreadShipCargoService.spawnF11(level, data);
            }
        }
        if (data.p3LetterState() != P3LetterState.CARRIED || data.f11Carrier().isEmpty()) {
            return;
        }
        UUID carrierId = data.f11Carrier().get();
        ServerPlayer carrier = UnreadShipEncounterService.findPlayer(level.getServer(), carrierId);
        if (carrier == null) {
            // 正常logoutではイベント側で即座に貨物室へ戻す。ここに残るoffline carrierは
            // crash/停止を挟んだ状態なので、再loginの猶予だけcarrier状態を保持し、
            // 戻らない場合は他の参加者が進めないままにしない。
            if (level.getServer().getTickCount() >= UnreadShipEncounterService.CARRIER_RESTART_GRACE_TICKS) {
                UnreadShipCargoService.returnF11(level, data, null);
            }
            return;
        }
        if (!carrier.isAlive() || carrier.isSpectator()
                || !carrier.level().dimension().equals(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL)
                || !UnreadShipEncounterService.insideBossArena(carrier.blockPosition())) {
            UnreadShipCargoService.returnF11(level, data, carrier);
            return;
        }
        if (carrier.tickCount % 10 == 0) {
            level.sendParticles(ParticleTypes.END_ROD, carrier.getX(), carrier.getY() + 1.15D, carrier.getZ(),
                    2, 0.18D, 0.05D, 0.18D, 0.004D);
        }
        if (carrier.tickCount % 60 == 0) {
            carrier.displayClientMessage(Component.literal("差出人のない手紙を、座礁船の核心へ届けよう"), true);
        }
    }

    public static boolean interactSenderlessLetter(ServerPlayer player, SenderlessLetterEntity letter) {
        UnreadShipEncounterData data = UnreadShipEncounterService.data(player.getServer());
        // P3_OPENの40tickは開場演出として読み取り・持出しを止め、DELIVERABLEで操作可能にする。
        if (data.state() != EncounterState.DELIVERABLE) {
            return false;
        }
        if (!data.isParticipant(player.getUUID())) {
            return false;
        }
        PlayerDiscards current = player.getData(UnderstoryAttachments.PLAYER_DISCARDS.get());
        boolean alreadyRead = letter.hasRead(player.getUUID())
                || current.acquiredLoreIds().contains("understory:chapter02_f11");
        if (!alreadyRead) {
            var lore = UnderstoryContentManager.lorePages().get(ResourceLocation.parse("understory:chapter02_f11"));
            List<String> pages = lore == null ? List.of() : lore.pageData().pages().isEmpty()
                    ? List.of(lore.pageData().body())
                    : lore.pageData().pages();
            if (pages.isEmpty()) {
                com.understory.TheUnderstory.LOGGER.warn("TX-02-F11 lore pageがありません");
                return false;
            }
            letter.markRead(player.getUUID());
            player.setData(UnderstoryAttachments.PLAYER_DISCARDS.get(), current.withAcquiredLore("understory:chapter02_f11"));
            PacketDistributor.sendToPlayer(player, new OpenBookPayload(pages));
            player.playNotifySound(UnderstorySoundEvents.UI_PAGE_TURN.get(), SoundSource.PLAYERS, 0.7F, 1.0F);
            // MUS-05：itemを介さない明示open経路——差出人のない手紙はchapter02のletter（docs/80 §12.2）
            com.understory.music.ReadingMusicService.sendForLore(player,
                    ResourceLocation.parse("understory:chapter02_f11"));
            return true;
        }
        if (data.p3LetterState() != P3LetterState.IN_CARGO) {
            return false;
        }
        data.p3LetterState(P3LetterState.CARRIED);
        data.f11Carrier(player.getUUID());
        data.clearF11EntityUuid();
        letter.discard();
        player.sendSystemMessage(Component.literal("差出人のない手紙を持った。核心へ届けよう。"));
        return true;
    }

    static void returnF11(ServerLevel level, UnreadShipEncounterData data, ServerPlayer carrier) {
        if (carrier != null) {
            carrier.sendSystemMessage(Component.literal("差出人のない手紙は貨物室へ戻った。"));
        }
        data.clearF11Carrier();
        data.p3LetterState(P3LetterState.IN_CARGO);
        UnreadShipCargoService.spawnF11(level, data);
    }

    public static boolean interactCore(ServerPlayer player, UnreadShipCoreEntity core) {
        UnreadShipEncounterData data = UnreadShipEncounterService.data(player.getServer());
        if (data.state() != EncounterState.DELIVERABLE || data.p3LetterState() != P3LetterState.CARRIED
                || data.f11Carrier().isEmpty() || !data.f11Carrier().get().equals(player.getUUID())) {
            return false;
        }
        UnreadShipEncounterService.completeEncounter(player.getServer(), player.serverLevel(), data);
        return true;
    }
}
