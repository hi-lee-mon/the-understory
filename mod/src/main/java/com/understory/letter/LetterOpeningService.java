package com.understory.letter;

import com.understory.chapter.ChapterGateService;
import com.understory.content.ReefLayoutDefinitions.Position;
import com.understory.measurement.MeasurementGameplayService;
import com.understory.salvage.ContentPlacementData;
import com.understory.salvage.ContentPlacementService;
import com.understory.sound.UnderstorySoundEvents;
import com.understory.worldgen.UnderstoryLevelStems;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** C2-04：封を切る30tick行為。serverだけが完了を確定し、中断・距離・生存を再検証する。 */
public final class LetterOpeningService {
    private static final int REQUIRED_TICKS = 30;
    private static final double COMPLETION_DISTANCE = 3.5D;
    private static final Map<UUID, OpeningSession> SESSIONS = new HashMap<>();
    private static final Map<UUID, UUID> TARGET_OPENERS = new HashMap<>();

    private record OpeningSession(UUID targetId, Vec3 startPos, float startHealth, long startTick) {
    }

    private LetterOpeningService() {
    }

    public static boolean tryStart(ServerPlayer player, SealedLetterEntity letter) {
        if (!player.serverLevel().dimension().equals(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL) || letter.isRemoved()) {
            return false;
        }
        if (isLocked(player, letter)) {
            player.sendSystemMessage(net.minecraft.network.chat.Component.literal("この港の手紙は、まだ読めない"));
            return false;
        }
        if (letter.isAuthoredPersonal()
                && ContentPlacementService.hasPersonalInstanceAcquired(player.server, letter.placementId(), player.getUUID())) {
            return false;
        }
        if (com.understory.encounter.UnreadShipEncounterService.shouldSuppressNaturalLetter(letter)) {
            return false;
        }
        UUID activeOpener = TARGET_OPENERS.get(letter.getUUID());
        if (activeOpener != null && !activeOpener.equals(player.getUUID())) {
            return false;
        }
        OpeningSession current = SESSIONS.get(player.getUUID());
        if (current != null && current.targetId().equals(letter.getUUID())) {
            return true;
        }
        endSession(player);
        SESSIONS.put(player.getUUID(), new OpeningSession(letter.getUUID(), player.position(), player.getHealth(), player.serverLevel().getGameTime()));
        TARGET_OPENERS.put(letter.getUUID(), player.getUUID());
        playPaperSound(player, letter, 0.38F);
        return true;
    }

    public static void onPlayerTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || player.level().isClientSide()) {
            return;
        }
        OpeningSession session = SESSIONS.get(player.getUUID());
        if (session == null) {
            return;
        }
        if (!player.isAlive() || player.isSpectator()
                || !player.serverLevel().dimension().equals(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL)
                || player.position().distanceToSqr(session.startPos()) > 1.0D
                || player.getHealth() < session.startHealth()) {
            endSession(player);
            return;
        }
        SealedLetterEntity letter = findLetter(player.serverLevel(), session.targetId());
        if (letter == null || letter.isRemoved() || player.distanceTo(letter) > COMPLETION_DISTANCE) {
            endSession(player);
            return;
        }
        long elapsed = player.serverLevel().getGameTime() - session.startTick();
        if (elapsed == 10 || elapsed == 22) {
            playPaperSound(player, letter, 0.25F);
        }
        if (elapsed % 8 == 0) {
            player.serverLevel().sendParticles(
                    new net.minecraft.core.particles.ItemParticleOption(ParticleTypes.ITEM,
                            new ItemStack(com.understory.item.UnderstoryItems.UNREAD_LETTER.get())),
                    letter.getX(), letter.getY() + 0.12D, letter.getZ(), 2, 0.05D, 0.02D, 0.05D, 0.005D);
        }
        if (elapsed >= REQUIRED_TICKS) {
            endSession(player);
            complete(player, letter);
        }
    }

    /** ダメージ発生そのものを中断条件にする。absorptionや防具で体力が減らない命中でも封を切る手は止まる。 */
    public static void onLivingDamagePre(LivingDamageEvent.Pre event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            endSession(player);
        }
    }

    public static void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            endSession(player);
        }
    }

    /** integrated serverのworld再入室で、旧worldのletter UUIDが開封独占を残さないようにする。 */
    public static void onServerStopping(net.neoforged.neoforge.event.server.ServerStoppingEvent event) {
        SESSIONS.clear();
        TARGET_OPENERS.clear();
    }

    private static void endSession(ServerPlayer player) {
        OpeningSession removed = SESSIONS.remove(player.getUUID());
        if (removed != null && player.getUUID().equals(TARGET_OPENERS.get(removed.targetId()))) {
            TARGET_OPENERS.remove(removed.targetId());
        }
    }

    private static SealedLetterEntity findLetter(ServerLevel level, UUID uuid) {
        Entity entity = level.getEntity(uuid);
        return entity instanceof SealedLetterEntity letter ? letter : null;
    }

    private static void complete(ServerPlayer player, SealedLetterEntity letter) {
        if (!player.isAlive() || player.distanceTo(letter) > COMPLETION_DISTANCE || isLocked(player, letter)) {
            return;
        }
        if (letter.isBossSupply()) {
            if (!com.understory.encounter.UnreadShipEncounterService.completeBossSupply(player, letter)) {
                return;
            }
            player.serverLevel().playSound(null, letter.getX(), letter.getY(), letter.getZ(),
                    UnderstorySoundEvents.EVENT_LETTER_PEEL.get(), SoundSource.PLAYERS, 0.72F, 0.92F + player.getRandom().nextFloat() * 0.12F);
            player.serverLevel().sendParticles(ParticleTypes.END_ROD,
                    letter.getX(), letter.getY() + 0.18D, letter.getZ(), 8, 0.10D, 0.06D, 0.10D, 0.012D);
            return;
        }
        boolean firstCompletion = false;
        if (letter.isAuthoredPersonal()) {
            ContentPlacementData state = ContentPlacementService.placementData(player.server);
            if (!state.hasAcquired(letter.placementId(), player.getUUID())) {
                state.markAcquired(letter.placementId(), player.getUUID(), ContentPlacementService.PLACEMENT_SCHEMA_VERSION);
                if (com.understory.salvage.SalvageObjectData.PERSONAL_INSTANCE.equals(letter.authoritativeLayer())
                        && player.server.getPlayerList().getPlayer(player.getUUID()) == player) {
                    // 静止したItemDisplayでもtrackingを再評価させ、開いた本人のclientから即座に外す。
                    player.serverLevel().getChunkSource().move(player);
                }
                firstCompletion = true;
            }
        } else if (letter.isMobShared()) {
            firstCompletion = letter.markOpened();
        }
        if (!firstCompletion) {
            return;
        }

        giveOrDrop(player, Chapter2LetterItems.deliveredLetter());
        if (letter.isMobShared()) {
            double unansweredChance = unansweredChance(player);
            if (player.getRandom().nextDouble() < unansweredChance) {
                giveOrDrop(player, Chapter2LetterItems.unansweredLetter());
            }
        }
        UnreadHarborFogService.clearAround(player, letter.blockPosition());
        MeasurementGameplayService.fireMomentsForHook(player, "chapter02_letter_opened");
        player.serverLevel().playSound(null, letter.getX(), letter.getY(), letter.getZ(),
                UnderstorySoundEvents.EVENT_LETTER_PEEL.get(), SoundSource.PLAYERS, 0.72F, 0.92F + player.getRandom().nextFloat() * 0.12F);
        player.serverLevel().sendParticles(ParticleTypes.END_ROD,
                letter.getX(), letter.getY() + 0.18D, letter.getZ(), 8, 0.10D, 0.06D, 0.10D, 0.012D);
        if (letter.isMobShared()) {
            letter.discard();
        }
    }

    private static double unansweredChance(ServerPlayer player) {
        var mob = UnreadHarborFogService.mobRule(player.server);
        return mob == null ? 0.02D : mob.unansweredLetterDropChance();
    }

    private static boolean isLocked(ServerPlayer player, SealedLetterEntity letter) {
        return ChapterGateService.isContentSuppressed(player.server, UnreadHarborFogService.CHAPTER_ID,
                new Position(letter.blockPosition().getX(), letter.blockPosition().getY(), letter.blockPosition().getZ()));
    }

    private static void playPaperSound(ServerPlayer player, SealedLetterEntity letter, float volume) {
        player.serverLevel().playSound(null, letter.getX(), letter.getY(), letter.getZ(),
                UnderstorySoundEvents.UI_PAGE_TURN.get(), SoundSource.PLAYERS, volume, 0.94F + player.getRandom().nextFloat() * 0.10F);
    }

    private static void giveOrDrop(ServerPlayer player, ItemStack stack) {
        ItemStack copy = stack.copy();
        boolean inserted = player.getInventory().add(copy);
        if (!inserted && !copy.isEmpty()) {
            player.drop(copy, false);
        }
    }

    /** VS-55がtickを回さず完了判定だけを確認する入口。通常playでは使わない。 */
    public static void completeForVerification(ServerPlayer player, SealedLetterEntity letter) {
        complete(player, letter);
    }

    public static boolean hasSessionForVerification(ServerPlayer player, UUID targetId) {
        OpeningSession session = SESSIONS.get(player.getUUID());
        return session != null && session.targetId().equals(targetId);
    }
}
