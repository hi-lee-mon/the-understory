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

/** C2-05 boss encounterの戦闘圧——wave/郵便袋/群体の生成と攻撃停止。状態機構のtickから呼ばれる。 */
final class UnreadShipAssaultService {

    static void tickWaveState(MinecraftServer server, ServerLevel level, UnreadShipEncounterData data) {
        tickPendingAttacks(server, level, data);
        int ticks = data.waveTicksRemaining();
        if (isBackpressured(level, data)) {
            if (ticks < 90) {
                data.waveTicksRemaining(60);
            }
            return;
        }
        if (ticks <= 0) {
            return;
        }
        ticks--;
        data.waveTicksRemaining(ticks);
        if (ticks == UnreadShipEncounterService.ENGAGED_TELEGRAPH_TICKS) {
            UnreadShipAssaultService.playSailTelegraph(level, data);
        } else if (ticks < UnreadShipEncounterService.ENGAGED_TELEGRAPH_TICKS && ticks > 0 && ticks % 5 == 0) {
            UnreadShipAssaultService.playSailTelegraphPulse(level);
        }
        if (ticks == 0) {
            UnreadShipAssaultService.launchWave(server, level, data);
            data.waveTicksRemaining(UnreadShipAssaultService.nextWaveInterval(data));
        }
    }

    static void tickPendingAttacks(MinecraftServer server, ServerLevel level, UnreadShipEncounterData data) {
        if (data.pendingMailbagTicks() >= 0) {
            int next = data.pendingMailbagTicks() - 1;
            data.pendingMailbagTicks(next);
            if (next <= 0) {
                data.pendingMailbagTicks(-1);
                spawnMailbag(level, data);
            }
        }
        if (data.pendingSwarmTicks() >= 0) {
            if (data.pendingSwarmTicks() % 10 == 0) {
                Optional<BlockPos> swarmCenter = swarmCenter(data);
                if (swarmCenter.isPresent()) {
                    BlockPos center = swarmCenter.get();
                    level.sendParticles(ParticleTypes.ASH, center.getX() + 0.5D, center.getY() + 2.2D, center.getZ() + 0.5D,
                            18, 1.4D, 0.5D, 1.4D, 0.01D);
                    level.sendParticles(ParticleTypes.END_ROD, center.getX() + 0.5D, center.getY() + 0.35D, center.getZ() + 0.5D,
                            8, 0.7D, 0.08D, 0.7D, 0.004D);
                }
            }
            int next = data.pendingSwarmTicks() - 1;
            data.pendingSwarmTicks(next);
            if (next <= 0) {
                data.pendingSwarmTicks(-1);
                spawnSwarm(level, data);
            }
        }
    }

    static boolean isBackpressured(ServerLevel level, UnreadShipEncounterData data) {
        int threshold = Math.max(1, scaledMaxWaveSize(data) * 2);
        int active = data.supplyLetters().size() + countBossProjectiles(level);
        return active >= threshold;
    }

    /** backpressureは実際に出た乱数枚数ではなく、現行倍率での最大1波4×係数を見る。 */
    static int scaledMaxWaveSize(UnreadShipEncounterData data) {
        double factor = 1.0D + 0.5D * Math.max(0, data.maxParticipants() - 1);
        return Math.max(1, (int) Math.ceil(4.0D * factor));
    }

    static int countBossProjectiles(ServerLevel level) {
        int count = 0;
        for (LetterProjectileEntity projectile : level.getEntitiesOfClass(LetterProjectileEntity.class, UnreadShipEncounterService.arenaBox().inflate(8.0D))) {
            if (projectile.bossOwned() && !projectile.isRemoved()) {
                count++;
            }
        }
        return count;
    }

    static int nextWaveInterval(UnreadShipEncounterData data) {
        Random random = new Random(data.waveSeed() + data.waveIndex() * 104729L);
        return 400 + random.nextInt(100);
    }

    static int scaledWaveSize(UnreadShipEncounterData data, Random random) {
        int base = 3 + random.nextInt(2);
        double factor = 1.0D + 0.5D * Math.max(0, data.maxParticipants() - 1);
        return Math.max(1, (int) Math.ceil(base * factor));
    }

    static void launchWave(MinecraftServer server, ServerLevel level, UnreadShipEncounterData data) {
        if (data.state() != EncounterState.ENGAGED && data.state() != EncounterState.P1 && data.state() != EncounterState.P2) {
            return;
        }
        int nextWave = data.waveIndex() + 1;
        Random random = new Random(data.waveSeed() + nextWave * 7919L);
        int count = scaledWaveSize(data, random);
        List<BlockPos> targets = waveTargets(level, data, count, random);
        if (targets.isEmpty()) {
            return;
        }
        Optional<BlockPos> mastPos = UnreadShipEncounterService.anchorPos("harbor_ship_mast_base");
        if (mastPos.isEmpty()) {
            return;
        }
        data.incrementWaveIndex();
        int wave = data.waveIndex();
        BlockPos mast = mastPos.get();
        Vec3 start = Vec3.atCenterOf(mast).add(0.0D, 6.0D, 0.0D);
        for (int i = 0; i < count; i++) {
            BlockPos target = targets.get(i % targets.size());
            LetterProjectileEntity projectile = new LetterProjectileEntity(
                    com.understory.foreign.UnderstoryEntities.LETTER_PROJECTILE.get(), level);
            projectile.configure(start, Vec3.atCenterOf(target), 40, 3.0F + random.nextInt(2), wave);
            projectile.moveTo(start.x, start.y, start.z, 0.0F, 0.0F);
            level.addFreshEntity(projectile);
        }
        level.playSound(null, mast, UnderstorySoundEvents.MOB_LETTER_STORM.get(), SoundSource.HOSTILE, 0.9F, 0.92F + random.nextFloat() * 0.12F);
        if (data.state() == EncounterState.P2) {
            data.pendingMailbagTicks(UnreadShipEncounterService.MAILBAG_DELAY_TICKS);
        }
        if ((wave & 1) == 1 && !hasBossSwarm(level)) {
            data.pendingSwarmTicks(UnreadShipEncounterService.SWARM_DELAY_TICKS);
        }
    }

    static List<BlockPos> waveTargets(ServerLevel level, UnreadShipEncounterData data, int count, Random random) {
        List<BlockPos> anchors = UnreadShipAssaultService.waveLandingAnchors();
        if (anchors.isEmpty()) {
            UnreadShipEncounterService.anchorPos("ship_deck_core").ifPresent(anchors::add);
        }
        if (anchors.isEmpty()) {
            return List.of();
        }
        List<ServerPlayer> participants = UnreadShipEncounterService.participantPlayers(level, data);
        List<BlockPos> result = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            BlockPos target = anchors.get(random.nextInt(anchors.size()));
            if (!participants.isEmpty() && i % 3 == 0) {
                ServerPlayer player = participants.get(random.nextInt(participants.size()));
                target = nearestAnchorInRange(player.blockPosition(), anchors, 6.0D, 10.0D).orElse(target);
            }
            result.add(target);
        }
        return result;
    }

    static Optional<BlockPos> nearestAnchorInRange(BlockPos player, List<BlockPos> anchors, double min, double max) {
        return anchors.stream()
                .filter(pos -> {
                    double distance = Math.sqrt(pos.distSqr(player));
                    return distance >= min && distance <= max;
                })
                .min(Comparator.comparingDouble(pos -> pos.distSqr(player)));
    }

    static List<BlockPos> waveLandingAnchors() {
        ReefLayoutDefinition layout = UnreadShipEncounterService.layout();
        List<BlockPos> result = new ArrayList<>();
        if (layout == null) {
            return result;
        }
        for (LayoutAnchor anchor : layout.anchors()) {
            if (anchor.name().startsWith("ship_wave_landing_")) {
                Position p = anchor.position();
                result.add(new BlockPos(p.x(), p.y(), p.z()));
            }
        }
        result.sort(Comparator.comparingInt((BlockPos pos) -> pos.getX()).thenComparingInt(pos -> pos.getZ()));
        return result;
    }

    static void spawnMailbag(ServerLevel level, UnreadShipEncounterData data) {
        List<ServerPlayer> participants = UnreadShipEncounterService.participantPlayers(level, data);
        Random random = new Random(data.waveSeed() + data.waveIndex() * 31L + 17L);
        BlockPos target;
        if (!participants.isEmpty()) {
            target = participants.get(random.nextInt(participants.size())).blockPosition();
        } else {
            Optional<BlockPos> core = UnreadShipEncounterService.anchorPos("ship_deck_core");
            if (core.isEmpty()) {
                return;
            }
            target = core.get();
        }
        MailbagProjectileEntity marker = new MailbagProjectileEntity(
                com.understory.foreign.UnderstoryEntities.MAILBAG_PROJECTILE.get(), level);
        marker.configure(data.waveIndex());
        marker.moveTo(target.getX() + 0.5D, target.getY() + 0.05D, target.getZ() + 0.5D, 0.0F, 0.0F);
        level.addFreshEntity(marker);
        level.playSound(null, target, UnderstorySoundEvents.MOB_MAILBAG_THROW.get(), SoundSource.HOSTILE, 0.9F, 0.88F);
        // MUS-04：見得一打ち——郵袋投擲telegraphの開始を増幅する（高被害・応答要求の見得。docs/80 §11）。
        // wave自体でなく投擲が見え始めるこの瞬間がtelegraph開始
        for (ServerPlayer cuePlayer : UnreadShipEncounterService.audience(level.getServer(), level, data)) {
            if (cuePlayer.level() != level) {
                continue;
            }
            cuePlayer.playNotifySound(UnderstorySoundEvents.EVENT_WAVE_CUE_POSE.get(),
                    SoundSource.BLOCKS, 0.85F, 1.0F);
        }
        MeasurementGameplayService.recordBossTelegraphForAudience(level.getServer(), UnreadShipEncounterService.audience(level.getServer(), level, data), "mailbag_throw", MailbagProjectileEntity.TELEGRAPH_TICKS);
    }

    static boolean hasBossSwarm(ServerLevel level) {
        for (UnreadCharacterEntity entity : level.getEntitiesOfClass(UnreadCharacterEntity.class, UnreadShipEncounterService.arenaBox().inflate(4.0D))) {
            if ("ship_arena_boss".equals(entity.zoneId()) && !entity.isRemoved()) {
                return true;
            }
        }
        return false;
    }

    static Optional<BlockPos> swarmCenter(UnreadShipEncounterData data) {
        List<BlockPos> anchors = UnreadShipAssaultService.waveLandingAnchors();
        if (anchors.isEmpty()) {
            return Optional.empty();
        }
        Random random = new Random(data.waveSeed() + data.waveIndex() * 101L + 5L);
        return Optional.of(anchors.get(random.nextInt(anchors.size())));
    }

    static void spawnSwarm(ServerLevel level, UnreadShipEncounterData data) {
        Optional<BlockPos> centerPos = swarmCenter(data);
        if (centerPos.isEmpty()) {
            return;
        }
        Random random = new Random(data.waveSeed() + data.waveIndex() * 101L + 5L);
        BlockPos center = centerPos.get();
        int count = 4 + random.nextInt(3);
        String group = "boss_wave_" + data.waveIndex();
        for (int i = 0; i < count; i++) {
            UnreadCharacterEntity character = new UnreadCharacterEntity(
                    com.understory.foreign.UnderstoryEntities.UNREAD_CHARACTER.get(), level);
            character.configureGroup("ship_arena_boss", group, false);
            character.setBossOwnedForC205(true);
            character.moveTo(center.getX() + 0.5D + (random.nextDouble() * 2.0D - 1.0D) * 1.4D,
                    center.getY() + 2.0D,
                    center.getZ() + 0.5D + (random.nextDouble() * 2.0D - 1.0D) * 1.4D,
                    random.nextFloat() * 360.0F, 0.0F);
            level.addFreshEntity(character);
        }
        level.playSound(null, center, UnderstorySoundEvents.MOB_LETTERS_SWARM.get(), SoundSource.HOSTILE, 0.8F, 0.95F);
    }

    static void stopAttacks(ServerLevel level, boolean convertLettersToSupply) {
        for (LetterProjectileEntity projectile : level.getEntitiesOfClass(LetterProjectileEntity.class, UnreadShipEncounterService.arenaBox().inflate(8.0D))) {
            if (projectile.bossOwned()) {
                if (convertLettersToSupply) {
                    UnreadShipSupplyService.convertProjectileToSupply(level, projectile, true);
                } else {
                    UnreadShipCargoService.spawnLight(level, projectile.position());
                    projectile.discard();
                }
            }
        }
        for (MailbagProjectileEntity marker : level.getEntitiesOfClass(MailbagProjectileEntity.class, UnreadShipEncounterService.arenaBox().inflate(8.0D))) {
            if (marker.bossOwned()) {
                marker.discard();
            }
        }
        for (UnreadCharacterEntity character : level.getEntitiesOfClass(UnreadCharacterEntity.class, UnreadShipEncounterService.arenaBox().inflate(4.0D))) {
            if (!character.isRemoved()) {
                character.beginScatter();
            }
        }
    }

    static void clearCombatActors(ServerLevel level, UnreadShipEncounterData data) {
        UnreadShipAssaultService.stopAttacks(level, false);
        for (SealedLetterEntity letter : level.getEntitiesOfClass(SealedLetterEntity.class, UnreadShipEncounterService.arenaBox().inflate(4.0D))) {
            if (letter.isBossSupply()) {
                UnreadShipCargoService.spawnLight(level, letter.position());
                data.removeSupplyLetter(letter.getUUID());
                letter.discard();
            }
        }
        for (UnreadCharacterEntity character : level.getEntitiesOfClass(UnreadCharacterEntity.class, UnreadShipEncounterService.arenaBox().inflate(4.0D))) {
            if (!character.isRemoved()) {
                character.beginScatter();
            }
        }
        data.clearSupplyLetters();
    }

    static void playSailTelegraph(ServerLevel level, UnreadShipEncounterData data) {
        Optional<BlockPos> mastPos = UnreadShipEncounterService.anchorPos("harbor_ship_mast_base");
        if (mastPos.isEmpty()) {
            return;
        }
        BlockPos mast = mastPos.get();
        level.playSound(null, mast, UnderstorySoundEvents.MOB_SHIP_SAIL.get(), SoundSource.HOSTILE, 0.95F, 0.95F);
        level.sendParticles(ParticleTypes.CLOUD, mast.getX() + 0.5D, mast.getY() + 7.0D, mast.getZ() + 0.5D,
                28, 1.8D, 2.8D, 0.35D, 0.015D);
        // 帆panelを粒子で矩形に描く。音だけのtelegraphにせず、甲板から白い帆が張る形が見えるようにする。
        for (int row = 0; row < 6; row++) {
            double halfWidth = 1.8D - row * 0.22D;
            for (int col = -4; col <= 4; col++) {
                double xOffset = halfWidth * col / 4.0D;
                level.sendParticles(ParticleTypes.END_ROD,
                        mast.getX() + 0.5D + xOffset,
                        mast.getY() + 4.2D + row * 0.55D,
                        mast.getZ() + 0.5D,
                        1, 0.0D, 0.0D, 0.0D, 0.0D);
            }
        }
        MeasurementGameplayService.recordBossTelegraphForAudience(level.getServer(), UnreadShipEncounterService.audience(level.getServer(), level, data), "letter_storm", UnreadShipEncounterService.ENGAGED_TELEGRAPH_TICKS);
    }

    /** 帆の見え始めだけでなく1.5秒の読み合い中も、帆panelと帆索が甲板から見え続けるようにする。 */
    static void playSailTelegraphPulse(ServerLevel level) {
        Optional<BlockPos> mastPos = UnreadShipEncounterService.anchorPos("harbor_ship_mast_base");
        if (mastPos.isEmpty()) {
            return;
        }
        BlockPos mast = mastPos.get();
        for (int rope = -1; rope <= 1; rope++) {
            for (int segment = 0; segment < 5; segment++) {
                level.sendParticles(ParticleTypes.ASH,
                        mast.getX() + 0.5D + rope * 1.25D,
                        mast.getY() + 3.0D + segment * 0.9D,
                        mast.getZ() + 0.5D,
                        1, 0.0D, 0.0D, 0.0D, 0.0D);
            }
        }
        for (int row = 0; row < 4; row++) {
            double halfWidth = 1.45D - row * 0.22D;
            for (int col = -3; col <= 3; col++) {
                level.sendParticles(ParticleTypes.END_ROD,
                        mast.getX() + 0.5D + halfWidth * col / 3.0D,
                        mast.getY() + 4.35D + row * 0.62D,
                        mast.getZ() + 0.5D,
                        1, 0.0D, 0.0D, 0.0D, 0.0D);
            }
        }
    }
}
