package com.understory.chapter;

import com.understory.TheUnderstory;
import com.understory.attachment.PlayerChapterStates;
import com.understory.attachment.UnderstoryAttachments;
import com.understory.chapter.effect.EndingEffectWorld;
import com.understory.chapter.effect.handlers.RescuerMoveEffectHandler;
import com.understory.content.ContentDefinitions;
import com.understory.content.UnderstoryContentManager;
import com.understory.encounter.MoonWolfData;
import com.understory.encounter.MoonWolfService;
import com.understory.measurement.MeasurementGameplayService;
import com.understory.worldgen.UnderstoryLevelStems;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * HG-0108c/d：第1章（月の林）のgameplay adapter。boss判定・参加者・アリーナはMoonWolfServiceへ委譲する。
 * 結末effect本体はtyped effect lifecycle（`com.understory.chapter.effect`）へ移し、
 * ここには完了後も続く章固有の常駐挙動（救出者の位置enforce・初回到着の農園開示）だけを残す。
 */
public class MoonForestChapterAdapter implements GameplayAdapter {
    public static final String ID = "moon_wolf_chapter01";
    private static final String EFFECT_RESCUER_MOVE = "rescuer_move";

    @Override
    public String id() {
        return ID;
    }

    @Override
    public boolean bossCompleted(MinecraftServer server) {
        return MoonWolfService.data(server).state() == MoonWolfData.CombatState.COMPLETED;
    }

    @Override
    public Set<UUID> participants(MinecraftServer server) {
        return MoonWolfService.data(server).participants();
    }

    @Override
    public boolean isParticipant(MinecraftServer server, UUID playerId) {
        return MoonWolfService.data(server).isParticipant(playerId);
    }

    @Override
    public Optional<BlockPos> arenaCenter(MinecraftServer server) {
        return Optional.of(MoonWolfService.arenaCenter());
    }

    /**
     * 救出者の位置enforceはeffect完了後も続く章固有の常駐挙動。
     * entity dataの非同期読込やhidden重複へ備え、effectと同じreconcile本体を間欠的に回す。
     */
    @Override
    public void tickChapter(MinecraftServer server, ChapterProgressData progress,
                            ContentDefinitions.ChapterDefinition chapter, ChapterProgressData.ChapterRecord record) {
        if (!record.worldEffectsApplied) {
            return;
        }
        if (server.getTickCount() % (record.effectFlag(EFFECT_RESCUER_MOVE, "completed") ? 100 : 20) != 0) {
            return;
        }
        ServerLevel level = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        if (level == null) {
            return;
        }
        boolean rescuerCompletedBefore = record.effectFlag(EFFECT_RESCUER_MOVE, "completed");
        RescuerMoveEffectHandler.reconcileElder(level, record);
        if (!rescuerCompletedBefore && record.effectFlag(EFFECT_RESCUER_MOVE, "completed")) {
            progress.markDirty();
        }
    }

    /** 初回到着：農園の揭示と翁の配置moment。schema post_clearのarrival_visualへ沿う。 */
    @Override
    public void evaluatePlayer(ServerPlayer player, ChapterProgressData.ChapterRecord record) {
        Optional<BlockPos> center = EndingEffectWorld.driftAnchor("village_center");
        if (center.isEmpty() || player.distanceToSqr(net.minecraft.world.phys.Vec3.atCenterOf(center.get())) > 18.0D * 18.0D) {
            return;
        }
        PlayerChapterStates states = PlayerChapterStates.get(player);
        String chapterId = ChapterProgressData.CHAPTER01_CANONICAL;
        if (record.effectFlag(EFFECT_RESCUER_MOVE, "completed")) {
            MeasurementGameplayService.fireMomentsForHook(player, hookForChapter("farm_assignment", "village_elder_farm_assignment"));
        }
        if (states.chapter(chapterId).hookFlag("farm_reveal_seen")) {
            return;
        }
        player.setData(UnderstoryAttachments.PLAYER_CHAPTER_STATES.get(),
                states.updateChapter(chapterId, chapter -> chapter.withHookFlag("farm_reveal_seen", true)));
        player.sendSystemMessage(Component.literal(arrivalMessage()));
        BlockPos farm = EndingEffectWorld.driftAnchor("village_farm_expansion_plot").orElse(center.get());
        player.serverLevel().sendParticles(player, ParticleTypes.HAPPY_VILLAGER, false,
                farm.getX() + 0.5D, farm.getY() + 2.0D, farm.getZ() + 0.5D, 30, 4.0D, 1.0D, 3.0D, 0.0D);
    }

    /** post_clear.measurement_hooks のschema値を読み、欠けたときだけ第1章の現行値へ落ちる。 */
    private static String hookForChapter(String key, String fallback) {
        var chapter = UnderstoryContentManager.chapter(
                ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, ChapterProgressData.CHAPTER01_CANONICAL));
        if (chapter != null && chapter.postClear().isPresent()
                && chapter.postClear().get().measurementHooks().isJsonObject()
                && chapter.postClear().get().measurementHooks().getAsJsonObject().has(key)) {
            return chapter.postClear().get().measurementHooks().getAsJsonObject().get(key).getAsString();
        }
        return fallback;
    }

    private static String arrivalMessage() {
        var chapter = UnderstoryContentManager.chapter(
                ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, ChapterProgressData.CHAPTER01_CANONICAL));
        if (chapter != null && chapter.postClear().isPresent()
                && chapter.postClear().get().arrivalVisual().isJsonObject()
                && chapter.postClear().get().arrivalVisual().getAsJsonObject().has("message")) {
            return chapter.postClear().get().arrivalVisual().getAsJsonObject().get("message").getAsString();
        }
        return "月見翁が連れた種で、村の農園はもう植え終わっている。";
    }
}
