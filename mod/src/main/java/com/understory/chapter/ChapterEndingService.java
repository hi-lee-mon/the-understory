package com.understory.chapter;

import com.understory.TheUnderstory;
import com.understory.attachment.PlayerChapterStates;
import com.understory.attachment.UnderstoryAttachments;
import com.understory.content.ContentDefinitions;
import com.understory.content.UnderstoryContentManager;
import com.understory.item.UnderstoryDataComponents;
import com.understory.item.UnderstoryItems;
import com.understory.measurement.MeasurementGameplayService;
import com.understory.network.EndingBlackoutPayload;
import com.understory.network.OpenEndingScreenPayload;
import com.understory.village.VillageProgressData;
import com.understory.worldgen.UnderstoryLevelStems;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * HG-0108c/d：結末綴じ・幕切れ・綴じ判定のサーバー権威骨格。章汎化済み——
 * 章ID文字列・ボス実装・結末enum・欠片ID列挙へ依存せず、章schemaとgameplay adapterから解決する。
 * effect実行はtyped effect lifecycle（`EndingEffectService`）へ委譲し、本体は綴じ・暗転・画面の権威だけを担う。
 */
public final class ChapterEndingService {
    /** epilogue visual再生後の余韻。色が戻る場面を見終える間として2秒置く。 */
    private static final long FORECAST_EPILOGUE_BUFFER_TICKS = 40L;
    private ChapterEndingService() {
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        tick(event.getServer());
    }

    public static void tick(MinecraftServer server) {
        ChapterProgressData progress = ChapterProgressData.get(server);
        long now = server.overworld().getGameTime();
        for (GameplayAdapters.ChapterContext context : GameplayAdapters.activeChapters(server)) {
            ContentDefinitions.ChapterDefinition chapter = context.chapter();
            GameplayAdapter adapter = context.adapter();
            String chapterId = chapter.canonicalId();
            ChapterProgressData.ChapterRecord record = progress.chapter(chapterId);
            if (server.getTickCount() % 20 == 0) {
                ensureFinalPageAfterDefeat(server, progress, chapter, adapter, record);
                com.understory.chapter.effect.EndingEffectService.maintainChapter(server, chapter, record);
            }
            adapter.tickChapter(server, progress, chapter, record);
            if (record.isBound() && !record.worldEffectsApplied) {
                int soundInterval = chapter.ending().map(e -> e.blackout().soundIntervalTicks()).orElse(40);
                boolean justEnded = false;
                if (record.blackoutTicksRemaining > 0) {
                    if (soundInterval > 0 && record.blackoutTicksRemaining % soundInterval == 0) {
                        playBindingSound(server, 0.4F);
                    }
                    record.blackoutTicksRemaining--;
                    progress.markDirty();
                    if (record.blackoutTicksRemaining <= 0) {
                        justEnded = true;
                        MeasurementGameplayService.recordSequenceStep(server, chapterRecordAudience(server, chapterId), "curtain");
                    }
                }
                if (record.blackoutTicksRemaining <= 0 || now >= record.blackoutEndsAt) {
                    // blackout countdownとeffect reconcileは分離している。幕が折れた瞬間に初回pass、
                    // 以後は20tickごとに未完effectだけを再開する。途中でサーバーが止まっても再開できる。
                    if (justEnded || server.getTickCount() % 20 == 0) {
                        if (com.understory.chapter.effect.EndingEffectService.reconcileChapter(server, chapter, record)) {
                            record.worldEffectsApplied = true;
                        }
                        progress.markDirty();
                    }
                    com.understory.chapter.effect.EndingEffectService.diagnoseStalled(server, chapter, record);
                }
            }
        }
    }

    public static void onPlayerTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || player.level().isClientSide()) {
            return;
        }
        if (player.level().dimension() != UnderstoryLevelStems.THE_UNDERSTORY_LEVEL || player.tickCount % 20 != 0) {
            return;
        }
        evaluatePlayer(player);
    }

    public static void evaluatePlayer(ServerPlayer player) {
        ChapterProgressData progress = ChapterProgressData.get(player.server);
        List<GameplayAdapters.ChapterContext> applied = new ArrayList<>();
        boolean postClearDialoguePending = false;
        // 結末後の章固有対話と予告交付は同じ評価へ重ねない。adapter評価前にpendingを確定し、
        // その評価で一度きり対話が完了しても予告は次回へ送る。書見画面と台詞が互いを埋めないための順序。
        for (GameplayAdapters.ChapterContext context : GameplayAdapters.activeChapters(player.server)) {
            ChapterProgressData.ChapterRecord record = progress.chapter(context.chapter().canonicalId());
            if (!record.worldEffectsApplied) {
                continue;
            }
            applied.add(context);
            updatePersonalRegistry(player, progress, context.chapter().canonicalId(), record);
            postClearDialoguePending |= context.adapter().hasPendingPostClearDialogue(player, record);
        }
        for (GameplayAdapters.ChapterContext context : applied) {
            context.adapter().evaluatePlayer(player, progress.chapter(context.chapter().canonicalId()));
        }
        if (!postClearDialoguePending) {
            long now = player.server.overworld().getGameTime();
            // epilogue visual（色の回帰）はeffect確定と同じpassでclientへ発火されvisualTicks分続く。
            // その最中に予告頁を開くと演出が書物UIへ隠れるため、再生完了＋余韻まで待ってから交付する
            // （chapter01結末の実機検証で「色が戻る場面がほぼ見えない」ことを確認）。
            // 複数章が完了している局面では、過去の章のblackoutはとっくに終わっているため
            // 章ごとのゲートは新しい章の暗転を守れない——chapter02完了の暗転中にchapter01側の
            // 古い窓で即交付され、epilogueが予告頁へ隠れた（Issue #606実機検証）。
            // 交付は全章の窓の最大を使い、いずれかのepilogueが開いている間は待つ。
            // 窓の計算は適用済み章へ限定できない——結末を綴んだ直後の章は暗転が終わるまで
            // worldEffectsAppliedが立たずappliedへ入らない。その間に古い章の窓だけで判定すると
            // 暗転の最中へ即交付される（Issue #606実機検証で、chapter02暗転中にchapter01経由の
            // 即交付が起きたことを確認）。binding済みの章はblackoutEndsAtを持つので、
            // activeChapters全体から窓を拾う。
            long maxEarliestDelivery = 0L;
            GameplayAdapters.ChapterContext latest = null;
            for (GameplayAdapters.ChapterContext context : GameplayAdapters.activeChapters(player.server)) {
                ChapterProgressData.ChapterRecord chapterRecord = progress.chapter(context.chapter().canonicalId());
                if (chapterRecord.blackoutEndsAt < 0L) {
                    continue;
                }
                int visualTicks = context.chapter().ending().map(e -> e.blackout().durationTicks()).orElse(200);
                long earliestDelivery = chapterRecord.blackoutEndsAt + visualTicks + FORECAST_EPILOGUE_BUFFER_TICKS;
                maxEarliestDelivery = Math.max(maxEarliestDelivery, earliestDelivery);
                if (latest == null
                        || chapterRecord.blackoutEndsAt >= progress.chapter(latest.chapter().canonicalId()).blackoutEndsAt) {
                    latest = context;
                }
            }
            if (now >= maxEarliestDelivery && !applied.isEmpty() && latest != null) {
                // 交付記録は直近に完了した章（blackoutEndsAtが最大の章）へ載せる。
                // 予告はどの章から見ても同じ「次への指し示し」であり、記録の載せ先は
                // 台帳上の帰属でしかないが、直近の結末へ結びつけるのが自然な読みになる。
                ensureForecastPage(player, latest.chapter(), progress.chapter(latest.chapter().canonicalId()));
            }
        }
    }

    /** 同期検証は実tickを進められないため、20tick境界の撃破後処理だけを明示的に呼ぶ入口。 */
    public static void ensureFinalPagesAfterDefeatForVerification(MinecraftServer server) {
        ChapterProgressData progress = ChapterProgressData.get(server);
        for (GameplayAdapters.ChapterContext context : GameplayAdapters.activeChapters(server)) {
            ContentDefinitions.ChapterDefinition chapter = context.chapter();
            String chapterId = chapter.canonicalId();
            ensureFinalPageAfterDefeat(server, progress, chapter, context.adapter(), progress.chapter(chapterId));
        }
    }

    /** 撃破後：参加者へ白紙の最終頁を渡し、最初の1回だけ画面を開く。 */
    private static void ensureFinalPageAfterDefeat(MinecraftServer server, ChapterProgressData progress,
                                                   ContentDefinitions.ChapterDefinition chapter, GameplayAdapter adapter,
                                                   ChapterProgressData.ChapterRecord record) {
        if (!adapter.bossCompleted(server)) {
            return;
        }
        String chapterId = chapter.canonicalId();
        for (UUID participant : adapter.participants(server)) {
            // server player list優先だが、国次元levelのplayersも見る——playersInUnderstoryと同じ構え。
            // 実運用では両者一致するが、test fixtureのplayerはlevel側にだけ載る。
            ServerPlayer player = server.getPlayerList().getPlayer(participant);
            if (player == null) {
                ServerLevel understory = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
                if (understory != null
                        && understory.getPlayerByUUID(participant) instanceof ServerPlayer serverPlayer) {
                    player = serverPlayer;
                }
            }
            if (player == null || player.level().dimension() != UnderstoryLevelStems.THE_UNDERSTORY_LEVEL) {
                continue;
            }
            ensureFinalPage(player, chapterId);
            PlayerChapterStates states = PlayerChapterStates.get(player);
            if (!states.chapter(chapterId).endingScreenAutoOpened()) {
                player.setData(UnderstoryAttachments.PLAYER_CHAPTER_STATES.get(),
                        states.updateChapter(chapterId, PlayerChapterStates.ChapterState::withEndingScreenAutoOpened));
                openEndingScreen(player, chapterId);
            }
        }
    }

    /** 最終頁stackが属する章。component欠損の旧stackは移行期間中だけ第1章として読む。 */
    public static String chapterIdOfPage(ItemStack stack) {
        if (!stack.is(UnderstoryItems.BLANK_FINAL_PAGE.get())) {
            return "";
        }
        String component = stack.get(UnderstoryDataComponents.FINAL_PAGE_CHAPTER.get());
        if (component != null && !component.isEmpty()) {
            return ChapterProgressData.canonicalChapterId(component);
        }
        return ChapterProgressData.CHAPTER01_CANONICAL;
    }

    /** 対象章の未綴じ頁だけを数える。別章の頁は充当できない。 */
    public static int countFinalPages(ServerPlayer player, String chapterId) {
        int count = 0;
        for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++) {
            ItemStack stack = player.getInventory().getItem(slot);
            if (!stack.isEmpty() && stack.is(UnderstoryItems.BLANK_FINAL_PAGE.get())
                    && chapterId.equals(chapterIdOfPage(stack))) {
                count += stack.getCount();
            }
        }
        return count;
    }

    public static void ensureFinalPage(ServerPlayer player, String chapterId) {
        PlayerChapterStates states = PlayerChapterStates.get(player);
        PlayerChapterStates.ChapterState state = states.chapter(chapterId);
        PlayerChapterStates.ChapterState updated = state;
        if (countFinalPages(player, chapterId) > 0) {
            updated = updated.withFinalPage(false);
        } else if (!state.finalPageReceived()) {
            ItemStack page = new ItemStack(UnderstoryItems.BLANK_FINAL_PAGE.get());
            page.set(UnderstoryDataComponents.FINAL_PAGE_CHAPTER.get(), chapterId);
            updated = updated.withFinalPage(false);
            if (!player.getInventory().add(page) && !updated.finalPageOverflowDropped()) {
                player.drop(page, false);
                updated = updated.withFinalPage(true);
            }
        }
        if (!updated.equals(state)) {
            player.setData(UnderstoryAttachments.PLAYER_CHAPTER_STATES.get(), states.withChapter(chapterId, updated));
        }
    }

    /** 最終頁の実体を失くしても、自分のノミへ話しかければ綴じ画面へ戻れるようにする。 */
    public static void onEntityInteract(net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.EntityInteract event) {
        if (!(event.getEntity() instanceof ServerPlayer player)
                || !(event.getTarget() instanceof com.understory.nomi.NomiEntity nomi)
                || !player.getUUID().equals(nomi.getOwnerUUID())
                || player.level().dimension() != UnderstoryLevelStems.THE_UNDERSTORY_LEVEL) {
            return;
        }
        PlayerChapterStates states = PlayerChapterStates.get(player);
        for (GameplayAdapters.ChapterContext context : GameplayAdapters.activeChapters(player.server)) {
            String chapterId = context.chapter().canonicalId();
            if (context.adapter().bossCompleted(player.server) && states.chapter(chapterId).finalPageReceived()) {
                openEndingScreen(player, chapterId);
                return;
            }
        }
    }

    public static void openEndingScreen(ServerPlayer player, String chapterId) {
        Optional<GameplayAdapters.ChapterContext> context = GameplayAdapters.chapterContext(player.server, chapterId);
        if (context.isEmpty()) {
            return;
        }
        ContentDefinitions.ChapterDefinition chapter = context.get().chapter();
        ChapterProgressData progress = ChapterProgressData.get(player.server);
        ChapterProgressData.ChapterRecord record = progress.chapter(chapterId);
        updatePersonalRegistry(player, progress, chapterId, record);
        boolean canChoose = !record.isBound();
        int fragmentCount = endingFragmentCount(player, chapterId);
        int fragmentTotal = chapter.ending().map(ContentDefinitions.EndingDefinition::fragmentCount).orElse(0);
        List<OpenEndingScreenPayload.EndingChoice> choices = chapter.ending()
                .map(ending -> ending.choices().stream()
                        .map(choice -> new OpenEndingScreenPayload.EndingChoice(choice.id(), choice.label(), choice.hint()))
                        .toList())
                .orElse(List.of());
        PacketDistributor.sendToPlayer(player, new OpenEndingScreenPayload(
                chapterId,
                record.ending,
                record.binderName,
                fragmentCount,
                fragmentTotal,
                canChoose,
                record.screenGeneration,
                choices));
        MeasurementGameplayService.recordUiBindOpen(player, canChoose, fragmentCount, fragmentTotal);
    }

    /** clientの選択をserver権威で再検証する。章ID・選択肢・boss完了・最終頁・generationがずれた送信は確定できない。 */
    public static void handleSelect(ServerPlayer player, String chapterId, String choiceId, long generation) {
        String canonicalChapterId = ChapterProgressData.canonicalChapterId(chapterId);
        Optional<GameplayAdapters.ChapterContext> context = GameplayAdapters.chapterContext(player.server, canonicalChapterId);
        if (context.isEmpty()) {
            return;
        }
        ContentDefinitions.ChapterDefinition chapter = context.get().chapter();
        GameplayAdapter adapter = context.get().adapter();
        if (!chapter.endingChoices().contains(choiceId)) {
            return;
        }
        ChapterProgressData progress = ChapterProgressData.get(player.server);
        ChapterProgressData.ChapterRecord record = progress.chapter(canonicalChapterId);
        // 「最終頁受領」は個別層の章状態が正本。物理stackは失くしてもノミ経由で綴じ直せるため要求しない。
        if (player.level().dimension() != UnderstoryLevelStems.THE_UNDERSTORY_LEVEL
                || !adapter.bossCompleted(player.server)
                || !PlayerChapterStates.get(player).chapter(canonicalChapterId).finalPageReceived()) {
            return;
        }
        if (generation != record.screenGeneration || record.isBound()) {
            // 古い画面・二重確定は拒否し、今の状態だけを返す。
            openEndingScreen(player, canonicalChapterId);
            return;
        }
        long now = player.server.overworld().getGameTime();
        int blackoutTicks = chapter.ending().map(e -> e.blackout().durationTicks()).orElse(200);
        record.ending = choiceId;
        record.binderUuid = player.getUUID().toString();
        record.binderName = player.getGameProfile().getName();
        record.boundAt = now;
        record.blackoutEndsAt = now + blackoutTicks;
        record.blackoutTicksRemaining = blackoutTicks;
        record.screenGeneration++;
        progress.markDirty();
        String endingHook = measurementHook(chapter, "ending_selected");
        String fallbackEndingHook = ChapterProgressData.CHAPTER01_CANONICAL.equals(canonicalChapterId)
                ? "moon_chapter_ending_selected" : "";
        MeasurementGameplayService.recordChoiceEnding(player, choiceId, chapter.endingChoices(),
                endingHook.isEmpty() ? fallbackEndingHook : endingHook);

        VillageProgressData.get(player.server).markChapterCompleted(canonicalChapterId, player);
        markPersonalRecord(player, progress, canonicalChapterId, record, "binder");
        BlockPos arena = adapter.arenaCenter(player.server).orElse(player.blockPosition());
        double witnessRadius = adapter.witnessRadius();
        List<ServerPlayer> endingAudience = new ArrayList<>();
        for (ServerPlayer online : playersInUnderstory(player.server)) {
            if (online.level().dimension() != UnderstoryLevelStems.THE_UNDERSTORY_LEVEL) {
                continue;
            }
            boolean witness = !online.getUUID().equals(player.getUUID())
                    && (adapter.isParticipant(player.server, online.getUUID())
                    || online.distanceToSqr(net.minecraft.world.phys.Vec3.atCenterOf(arena)) <= witnessRadius * witnessRadius);
            if (witness) {
                markPersonalRecord(online, progress, canonicalChapterId, record, "witness");
                record.witnessNames.add(online.getGameProfile().getName());
                com.understory.molder.MolderEconomyService.applyChapterClearRecovery(online, canonicalChapterId);
            }
            if (online.getUUID().equals(player.getUUID())) {
                com.understory.molder.MolderEconomyService.applyChapterClearRecovery(online, canonicalChapterId);
            }
            if (witness || online.getUUID().equals(player.getUUID())) {
                endingAudience.add(online);
                PacketDistributor.sendToPlayer(online, new EndingBlackoutPayload(canonicalChapterId, blackoutTicks));
                online.playNotifySound(com.understory.sound.UnderstorySoundEvents.EVENT_CURTAIN_FALL.get(),
                        net.minecraft.sounds.SoundSource.AMBIENT, 0.85F, 1.0F);
                online.sendSystemMessage(Component.literal(record.binderName + "が結末を綴じた。"));
            }
        }
        com.understory.measurement.MeasurementService.of(player.server).sendSyncMarker(endingAudience, "scene_start");
        MeasurementGameplayService.recordEndingFirstBind(player.server, player, endingAudience, canonicalChapterId);
        MeasurementGameplayService.recordSequenceStep(player.server, endingAudience, "bind");
        progress.markDirty();
        playBindingSound(player.server, 0.9F);
    }

    /** 暗転payloadを受けたbinder/witnessは、個別record確定済みのonline playerとして後段でも再構成する。 */
    private static List<ServerPlayer> chapterRecordAudience(MinecraftServer server, String chapterId) {
        List<ServerPlayer> recipients = new ArrayList<>();
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (PlayerChapterStates.get(player).chapter(chapterId).recordWritten()) {
                recipients.add(player);
            }
        }
        return recipients;
    }

    private static List<ServerPlayer> playersInUnderstory(MinecraftServer server) {
        java.util.LinkedHashMap<UUID, ServerPlayer> players = new java.util.LinkedHashMap<>();
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (player.level().dimension() == UnderstoryLevelStems.THE_UNDERSTORY_LEVEL) {
                players.put(player.getUUID(), player);
            }
        }
        ServerLevel level = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        if (level != null) {
            for (ServerPlayer player : level.players()) {
                players.putIfAbsent(player.getUUID(), player);
            }
        }
        return List.copyOf(players.values());
    }

    private static void markPersonalRecord(ServerPlayer player, ChapterProgressData progress, String chapterId,
                                           ChapterProgressData.ChapterRecord record, String role) {
        PlayerChapterStates states = PlayerChapterStates.get(player);
        boolean firstPersonalRecord = !states.chapter(chapterId).recordWritten();
        player.setData(UnderstoryAttachments.PLAYER_CHAPTER_STATES.get(),
                states.updateChapter(chapterId, chapter -> chapter.withPersonalRecord(role, record.ending)));
        updatePersonalRegistry(player, progress, chapterId, record);
        MeasurementGameplayService.recordChapterClear(player, role, firstPersonalRecord, chapterId);
    }

    /** 検証や後続イベントから個別の「見届けた」記録を補うための入口。 */
    public static void markWitnessForTest(ServerPlayer player, String chapterId) {
        ChapterProgressData progress = ChapterProgressData.get(player.server);
        String canonicalChapterId = ChapterProgressData.canonicalChapterId(chapterId);
        markPersonalRecord(player, progress, canonicalChapterId, progress.chapter(canonicalChapterId), "witness");
    }

    /** 予告targetは保存済みindexでなく、個別forecast計算の結果だけをcacheする。 */
    public static void updatePersonalRegistry(ServerPlayer player, ChapterProgressData progress, String chapterId,
                                              ChapterProgressData.ChapterRecord record) {
        String registryState = record.worldEffectsApplied ? "rescued" : record.isBound() ? "bound" : "unbound";
        String forecastTarget = ChapterForecastService.forecastTarget(player);
        PlayerChapterStates.update(player, states -> states.updateChapter(chapterId,
                chapter -> chapter.withRegistry(registryState, forecastTarget)));
    }

    /** 結末の欠片数。lore IDはschemaの fragment_lore_ids が正本で、本章へ列挙を持たない。 */
    public static int endingFragmentCount(ServerPlayer player, String chapterId) {
        var chapter = UnderstoryContentManager.chapter(
                ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, ChapterProgressData.canonicalChapterId(chapterId)));
        if (chapter == null || chapter.ending().isEmpty()) {
            return 0;
        }
        var acquired = player.getData(UnderstoryAttachments.PLAYER_DISCARDS.get()).acquiredLoreIds();
        int count = 0;
        for (String loreId : chapter.ending().get().fragmentLoreIds()) {
            String bare = loreId.contains(":") ? loreId.substring(loreId.indexOf(':') + 1) : loreId;
            if (acquired.contains(loreId) || acquired.contains(bare)) {
                count++;
            }
        }
        return count;
    }

    private static void playBindingSound(MinecraftServer server, float volume) {
        // 綴じ音は暗転演出そのもの。初回は決意の一拍、暗転中の間欠は volume 0.4 で細く繋ぐ。
        // アリーナ中心の位置音にすると、選択位置によって
        // 字幕だけ出て実音がほぼ無音になるため、国にいる各プレイヤーへ直接届ける。
        for (ServerPlayer player : playersInUnderstory(server)) {
            player.playNotifySound(com.understory.sound.UnderstorySoundEvents.UI_PAGE_BIND.get(), SoundSource.PLAYERS, volume, 1.0F);
        }
    }

    private static String measurementHook(ContentDefinitions.ChapterDefinition chapter, String key) {
        if (chapter.postClear().isPresent() && chapter.postClear().get().measurementHooks().isJsonObject()
                && chapter.postClear().get().measurementHooks().getAsJsonObject().has(key)) {
            return chapter.postClear().get().measurementHooks().getAsJsonObject().get(key).getAsString();
        }
        return "";
    }

    /**
     * 予告頁の交付。対象は個別forecast計算、文言はtarget側のpreview definition、
     * 方角cueはtarget reef layoutの中心とプレイヤー位置の水平成分から都度計算する。
     * 頁へ書かれた文言は交付時の写しとして個人stateへ残り、閉じても図鑑で再読できる。
     */
    private static void ensureForecastPage(ServerPlayer player, ContentDefinitions.ChapterDefinition chapter,
                                           ChapterProgressData.ChapterRecord record) {
        String chapterId = chapter.canonicalId();
        String target = ChapterForecastService.forecastTarget(player);
        if (target.isEmpty()) {
            return;
        }
        PlayerChapterStates states = PlayerChapterStates.get(player);
        // 交付はtargetにつきプレイヤー全体で1度。章ごとの記録で判定すると、複数章の完了後に
        // 同じtargetが各章へ重複記録され、書物へ同じ予告が何枚も並ぶ（Issue #606実機検証で
        // chapter01/chapter02両方へのchapter03予告重複を確認）。いずれかの章が書いていれば交付済み。
        boolean alreadyWritten = states.chapters().values().stream()
                .anyMatch(c -> c.previewWritten(target));
        if (alreadyWritten) {
            return;
        }
        ContentDefinitions.PreviewPageDefinition preview = previewFor(target);
        if (preview == null) {
            return;
        }
        String pageLine = previewPageLine(preview);
        String narratorLine = preview.narratorLine();
        player.setData(UnderstoryAttachments.PLAYER_CHAPTER_STATES.get(),
                states.updateChapter(chapterId, c -> c.withPreviewWritten(target, pageLine)));
        if (!narratorLine.isEmpty()) {
            player.sendSystemMessage(Component.literal("ノミ「" + narratorLine + "」"));
        }
        com.understory.village.VillageBookService.openGuidebookAtForecastPage(player, pageLine);
        // MUS-05：予告頁の交付open——target chapterのnarrative formを明示送信（docs/80 §12.2）。
        // 混合guidebookの一部分だが、serverがtargetを知っている場所で送るため形式を決められる
        ContentDefinitions.ChapterDefinition targetChapter = UnderstoryContentManager.chapters().get(
                ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, target));
        if (targetChapter != null) {
            com.understory.music.ReadingMusicService.sendForForm(player, targetChapter.narrativeForm());
        }
        showDirectionCue(player, target);
        MeasurementGameplayService.recordSequenceStep(player, "preview");
        String forecastHook = measurementHook(chapter, "forecast_delivered");
        MeasurementGameplayService.fireMomentsForHook(player,
                forecastHook.isEmpty() ? "next_chapter_forecast_delivered" : forecastHook);
    }

    /** preview definitionはtarget章側が正本——source chapterへ文言を複写しない。 */
    private static ContentDefinitions.PreviewPageDefinition previewFor(String targetChapterId) {
        return UnderstoryContentManager.previewPages().get(
                ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, targetChapterId));
    }

    /** 頁本文は語り行と声の断片の合成。色・情景はvisual要素で、書物の字へは載せない。 */
    private static String previewPageLine(ContentDefinitions.PreviewPageDefinition preview) {
        if (!preview.pages().isEmpty()) {
            return String.join("\n\n", preview.pages());
        }
        StringBuilder line = new StringBuilder();
        if (!preview.narratorLine().isEmpty()) {
            line.append(preview.narratorLine());
        }
        if (!preview.voiceFragment().isEmpty()) {
            if (line.length() > 0) {
                line.append("\n\n");
            }
            line.append(preview.voiceFragment());
        }
        return line.toString();
    }

    /** 方角cueはtarget reef layout中心への水平成分。距離の数値化はしない——気配の粒が並ぶだけ。 */
    private static void showDirectionCue(ServerPlayer player, String targetChapterId) {
        net.minecraft.world.phys.Vec3 direction = directionToTarget(player, targetChapterId);
        if (direction == null) {
            return;
        }
        net.minecraft.world.phys.Vec3 start = player.position().add(0.0D, 1.2D, 0.0D);
        for (int i = 1; i <= 7; i++) {
            net.minecraft.world.phys.Vec3 point = start.add(direction.scale(i * 1.6D));
            player.serverLevel().sendParticles(player, net.minecraft.core.particles.ParticleTypes.END_ROD, false,
                    point.x, point.y, point.z, 2, 0.04D, 0.04D, 0.04D, 0.0D);
        }
    }

    /** targetの主環礁layout中心とプレイヤー位置の水平差分。layout未生成ならcueなし。 */
    private static net.minecraft.world.phys.Vec3 directionToTarget(ServerPlayer player, String targetChapterId) {
        ContentDefinitions.ChapterDefinition targetChapter = UnderstoryContentManager.chapter(
                ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, targetChapterId));
        if (targetChapter == null || targetChapter.reefs().isEmpty()) {
            return null;
        }
        var layout = UnderstoryContentManager.reefLayouts().get(
                ResourceLocation.parse(targetChapter.reefs().get(0)));
        if (layout == null) {
            return null;
        }
        double dx = layout.center().x() - player.getX();
        double dz = layout.center().z() - player.getZ();
        if (dx * dx + dz * dz < 1.0E-4D) {
            return null;
        }
        return new net.minecraft.world.phys.Vec3(dx, 0.0D, dz).normalize();
    }
}
