package com.understory.chapter;

import com.understory.encounter.UnreadShipEncounterData;
import com.understory.encounter.UnreadShipEncounterService;
import com.understory.content.ReefLayoutDefinitions.LayoutAnchor;
import com.understory.content.ReefLayoutDefinitions.ReefLayoutDefinition;
import com.understory.content.UnderstoryContentManager;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.Vec3;
import com.understory.attachment.PlayerChapterStates;
import com.understory.attachment.PlayerNomiState;
import com.understory.attachment.UnderstoryAttachments;
import com.understory.chapter.effect.EndingEffectWorld;
import com.understory.discard.AffinityDeliveryCompassService;
import com.understory.measurement.MeasurementGameplayService;
import com.understory.village.LighthouseKeeperService;
import com.understory.worldgen.UnderstoryLevelStems;

import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** C2-05/C2-06：第2章boss adapter。boss判定に加え、救出者の出現と手紙屋開放セレモニーを章固有挙動として持つ。 */
public class UnreadShipChapterAdapter implements GameplayAdapter {
    public static final String ID = "unread_ship_chapter02";
    private static final java.util.Map<MinecraftServer, Integer> NEXT_RESCUE_SCAN_TICK = new java.util.WeakHashMap<>();

    @Override
    public String id() {
        return ID;
    }

    @Override
    public boolean bossCompleted(MinecraftServer server) {
        return UnreadShipEncounterService.data(server).state() == UnreadShipEncounterData.EncounterState.COMPLETED;
    }

    @Override
    public Set<UUID> participants(MinecraftServer server) {
        return UnreadShipEncounterService.data(server).participants();
    }

    @Override
    public boolean isParticipant(MinecraftServer server, UUID playerId) {
        return UnreadShipEncounterService.data(server).isParticipant(playerId);
    }

    @Override
    public Optional<BlockPos> arenaCenter(MinecraftServer server) {
        ReefLayoutDefinition layout = UnderstoryContentManager.reefLayout(ResourceLocation.tryParse("understory:unread_harbor"));
        LayoutAnchor anchor = layout == null ? null : layout.anchor("ship_deck_core");
        if (anchor == null) {
            return Optional.empty();
        }
        return Optional.of(new BlockPos(anchor.position().x(), anchor.position().y(), anchor.position().z()));
    }

    @Override
    public void tickChapter(MinecraftServer server, ChapterProgressData progress,
                            com.understory.content.ContentDefinitions.ChapterDefinition chapter,
                            ChapterProgressData.ChapterRecord record) {
        if (!bossCompleted(server)) {
            NEXT_RESCUE_SCAN_TICK.remove(server);
            return;
        }
        ServerLevel level = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        if (level == null || record.effectFlag(LighthouseKeeperService.MOVE_EFFECT_ID, "ship_spawned")) {
            NEXT_RESCUE_SCAN_TICK.remove(server);
            return;
        }
        // hidden body確認はchunkを触る重い例外処理。boss完了直後の1回は即時に見るが、
        // 読み切れなかった再走は20tick間隔へ抑える。初回tickの偶奇で検証fixtureを不安定にしない。
        int now = server.getTickCount();
        Integer nextScan = NEXT_RESCUE_SCAN_TICK.get(server);
        if (nextScan != null && now < nextScan) {
            return;
        }
        NEXT_RESCUE_SCAN_TICK.put(server, now + 20);
        // pendingを先に永続化する。pending=falseの初回は「以前のbodyが保存へ残りうる」ことがないため、
        // 未読sectionを待たずに生成できる。pending=trueの再開/再起動ではhidden bodyを読み切るまで生成しない。
        boolean rescueMayAlreadyExist = record.effectFlag(LighthouseKeeperService.MOVE_EFFECT_ID, "ship_spawn_pending");
        if (!rescueMayAlreadyExist) {
            record.setEffectFlag(LighthouseKeeperService.MOVE_EFFECT_ID, "ship_spawn_pending", true);
            progress.markDirty();
        }
        for (long chunkKey : LighthouseKeeperService.lifecycleSearchArea().chunkKeys()) {
            level.getChunk(net.minecraft.world.level.ChunkPos.getX(chunkKey), net.minecraft.world.level.ChunkPos.getZ(chunkKey));
            level.entityManager.updateChunkStatus(new net.minecraft.world.level.ChunkPos(chunkKey),
                    net.minecraft.server.level.FullChunkStatus.ENTITY_TICKING);
        }
        if (LighthouseKeeperService.ensureRescuedAtShip(level, rescueMayAlreadyExist).isPresent()) {
            record.setEffectFlag(LighthouseKeeperService.MOVE_EFFECT_ID, "ship_spawned", true);
            // measurementは発生瞬間の全員配信ではなく、永続状態を観測した個人側で評価する。
            progress.markDirty();
        }
    }

    @Override
    public boolean hasPendingPostClearDialogue(ServerPlayer player, ChapterProgressData.ChapterRecord record) {
        if (!record.worldEffectsApplied) {
            return false;
        }
        PlayerNomiState nomiState = player.getData(UnderstoryAttachments.PLAYER_NOMI.get());
        boolean keeperNear = LighthouseKeeperService.findKeeperNear(player, 10.0).isPresent();
        if (rescueIntroPending(nomiState, keeperNear)
                || (keeperNear && nomiState.said("c2_rescue_exchange_settle"))) {
            return true;
        }
        if (!LighthouseKeeperService.officeOpened(player.getServer())
                || LighthouseKeeperService.openingCeremonyDone(player.getServer())) {
            return false;
        }
        BlockPos office = LighthouseKeeperService.officeAnchor();
        // 開放セレモニー自体も結末直後の一度きり対話なので、予告とは別の評価へ分ける。
        return player.distanceToSqr(Vec3.atCenterOf(office)) <= 8.0D * 8.0D;
    }

    @Override
    public void evaluatePlayer(ServerPlayer player, ChapterProgressData.ChapterRecord record) {
        if (!record.worldEffectsApplied) {
            return;
        }
        ensureCompassAttunement(player, record);
        PlayerNomiState nomiState = player.getData(UnderstoryAttachments.PLAYER_NOMI.get());
        boolean keeperNear = LighthouseKeeperService.findKeeperNear(player, 10.0).isPresent();
        if (keeperNear && nomiState.said("c2_rescue_exchange_settle")) {
            // 3段目を出した同じtickへ開放セレモニーを重ねない。1回だけ評価を送らせ、
            // 次回の接近/評価でSER02を出す。flagは永続化されるためrestart後も同tick重なりを防げる。
            PlayerNomiState.Editor editor = nomiState.edit();
            editor.removeSaid("c2_rescue_exchange_settle");
            player.setData(UnderstoryAttachments.PLAYER_NOMI.get(), editor.build());
            return;
        }
        if (!LighthouseKeeperService.officeOpened(player.getServer())
                || LighthouseKeeperService.openingCeremonyDone(player.getServer())) {
            return;
        }
        BlockPos office = LighthouseKeeperService.officeAnchor();
        if (player.distanceToSqr(Vec3.atCenterOf(office)) > 8.0D * 8.0D) {
            return;
        }
        if (!keeperNear) {
            // 台詞の話者本人がいない店でセレモニーだけ成立させない。hidden bodyの回復を待って再評価する。
            return;
        }
        // 救出直後の会話をまだ見ていない通常の同行者にはSER01/NOMI01を先に読ませる。
        // Nomi未会合の例外経路で開放セレモニー自体が永久に止まらないよう、未会合時は抑制しない。
        if (rescueIntroPending(nomiState, keeperNear)) {
            return;
        }
        // 開放は共有の一度きり。同じ場へ居合わせたwitnessにも台詞を届け、trigger playerだけの独白にしない。
        java.util.LinkedHashSet<ServerPlayer> audience = new java.util.LinkedHashSet<>();
        audience.add(player);
        for (ServerPlayer online : EndingEffectWorld.playersInUnderstory(player.getServer())) {
            if (online.distanceToSqr(Vec3.atCenterOf(office)) <= 12.0D * 12.0D) {
                audience.add(online);
            }
        }
        for (ServerPlayer recipient : audience) {
            recipient.sendSystemMessage(Component.literal("灯台守「届けるのが役目でした。……読む方も、やってみます」"));
        }
        LighthouseKeeperService.markOpeningCeremonyDone(player.getServer());
    }

    private void ensureCompassAttunement(ServerPlayer player, ChapterProgressData.ChapterRecord record) {
        String chapterId = AffinityDeliveryCompassService.CHAPTER_ID;
        PlayerChapterStates states = PlayerChapterStates.get(player);
        boolean clearer = states.chapter(chapterId).recordWritten()
                || UnreadShipEncounterService.data(player.getServer()).isParticipant(player.getUUID());
        if (!clearer) {
            return;
        }
        if (!states.chapter(chapterId).hookFlag(AffinityDeliveryCompassService.ATTUNEMENT_HOOK)) {
            PlayerChapterStates.update(player, current -> current.updateChapter(chapterId,
                    chapter -> chapter
                            .withHookFlag(AffinityDeliveryCompassService.ATTUNEMENT_HOOK, true)
                            .withHookFlag(AffinityDeliveryCompassService.ATTUNEMENT_NOTICE_PENDING_HOOK, true)));
        }
        emitAttunementNoticeWhenSettled(player, record);
    }

    /** 強化通知は一度きり対話へ割り込ませない。 guidance自体は即時有効にし、表示だけを会話の後ろへ送る。 */
    private void emitAttunementNoticeWhenSettled(ServerPlayer player, ChapterProgressData.ChapterRecord record) {
        String chapterId = AffinityDeliveryCompassService.CHAPTER_ID;
        PlayerChapterStates states = PlayerChapterStates.get(player);
        if (!states.chapter(chapterId).hookFlag(AffinityDeliveryCompassService.ATTUNEMENT_HOOK)
                || !states.chapter(chapterId).hookFlag(AffinityDeliveryCompassService.ATTUNEMENT_NOTICE_PENDING_HOOK)
                || hasPendingPostClearDialogue(player, record)) {
            return;
        }
        PlayerChapterStates.update(player, current -> current.updateChapter(chapterId,
                chapter -> chapter.withHookFlag(AffinityDeliveryCompassService.ATTUNEMENT_NOTICE_PENDING_HOOK, false)));
        player.sendSystemMessage(Component.literal("縁の羅針盤が、港に届いた自分の物を指すようになった。"));
        MeasurementGameplayService.fireMomentsForHook(player, "chapter02_compass_attuned");
    }

    private static boolean rescueIntroPending(PlayerNomiState nomiState, boolean keeperNear) {
        return nomiState.met() && !nomiState.said("c2_nomi01_rescue") && keeperNear;
    }
}
