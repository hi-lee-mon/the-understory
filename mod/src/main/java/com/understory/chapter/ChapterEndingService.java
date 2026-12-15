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
import com.understory.network.EndingVisualPayload;
import com.understory.network.OpenEndingScreenPayload;
import com.understory.village.VillageProgressData;
import com.understory.world.SharedChronicleData;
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
 * HG-0108c：結末綴じ・幕切れ・綴じ判定のサーバー権威骨格。章汎化済み——
 * 章ID文字列・ボス実装・結末enum・欠片ID列挙へ依存せず、章schemaとgameplay adapterから解決する。
 * 章固有の世界差分effectはadapterへ委譲し、HG-0108dのtyped effectへ移しやすい境界を保つ。
 */
public final class ChapterEndingService {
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
                adapter.ensureLegacyMigrations(server, progress, record);
            }
            adapter.tickChapter(server, progress, chapter, record);
            if (record.isBound() && !record.worldEffectsApplied) {
                int soundInterval = chapter.ending().map(e -> e.blackout().soundIntervalTicks()).orElse(40);
                if (record.blackoutTicksRemaining > 0) {
                    if (soundInterval > 0 && record.blackoutTicksRemaining % soundInterval == 0) {
                        playBindingSound(server, 0.4F);
                    }
                    record.blackoutTicksRemaining--;
                    progress.markDirty();
                }
                if (record.blackoutTicksRemaining <= 0 || now >= record.blackoutEndsAt) {
                    applyWorldEffects(server, progress, chapter, adapter, record);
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
        for (GameplayAdapters.ChapterContext context : GameplayAdapters.activeChapters(player.server)) {
            ChapterProgressData.ChapterRecord record = progress.chapter(context.chapter().canonicalId());
            if (!record.worldEffectsApplied) {
                continue;
            }
            updatePersonalRegistry(player, progress, context.chapter().canonicalId(), record);
            ensureForecastPage(player, context.chapter(), record);
            context.adapter().evaluatePlayer(player, record);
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
            ServerPlayer player = server.getPlayerList().getPlayer(participant);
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
        MeasurementGameplayService.recordChoiceEnding(player, choiceId, chapter.endingChoices());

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

    /** 予告targetは保存済みindexでなく、章schemaから毎回計算した結果だけをcacheする。 */
    public static void updatePersonalRegistry(ServerPlayer player, ChapterProgressData progress, String chapterId,
                                              ChapterProgressData.ChapterRecord record) {
        String registryState = record.worldEffectsApplied ? "rescued" : record.isBound() ? "bound" : "unbound";
        PlayerChapterStates.update(player, states -> states.updateChapter(chapterId,
                chapter -> chapter.withRegistry(registryState, computedForecastTarget(chapterId))));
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

    /** 幕開け：章固有effectはadapterへ委譲し、本体はgeneration・記録・visual同期だけを担う。 */
    private static void applyWorldEffects(MinecraftServer server, ChapterProgressData progress,
                                          ContentDefinitions.ChapterDefinition chapter, GameplayAdapter adapter,
                                          ChapterProgressData.ChapterRecord record) {
        ServerLevel level = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        if (level == null) {
            return;
        }
        String chapterId = chapter.canonicalId();
        MeasurementGameplayService.recordSequenceStep(server, chapterRecordAudience(server, chapterId), "curtain");
        adapter.applyEndingEffects(server, progress, chapter, record);
        record.worldEffectsApplied = true;
        progress.markDirty();

        SharedChronicleData.get(server).addEntry(record.binderName + "が" + chapterId + "を" + record.ending + "で綴じた");
        String palette = resolvePalette(chapter, record.ending);
        int visualTicks = chapter.ending().map(e -> e.blackout().durationTicks()).orElse(200);
        String epilogueHook = measurementHook(chapter, "epilogue_viewed");
        List<ServerPlayer> visualRecipients = new ArrayList<>();
        for (ServerPlayer online : playersInUnderstory(server)) {
            if (online.level().dimension() == UnderstoryLevelStems.THE_UNDERSTORY_LEVEL) {
                visualRecipients.add(online);
                PacketDistributor.sendToPlayer(online, new EndingVisualPayload(chapterId, record.ending, palette, visualTicks));
                online.sendSystemMessage(Component.literal("幕が開いた。色と動きと音が、村へ戻ってくる。"));
                if (!epilogueHook.isEmpty()) {
                    MeasurementGameplayService.fireMomentsForHook(online, epilogueHook);
                }
            }
        }
        com.understory.measurement.MeasurementService.of(server).sendSyncMarker(visualRecipients, "scene_end");
        MeasurementGameplayService.recordSequenceStep(server, visualRecipients, "color_return");
    }

    /** 選択肢schemaのvisual paletteキーを引く。色そのものの決定はclient側のpalette解決。 */
    private static String resolvePalette(ContentDefinitions.ChapterDefinition chapter, String endingId) {
        if (chapter.ending().isEmpty()) {
            return "";
        }
        for (ContentDefinitions.EndingChoiceDefinition choice : chapter.ending().get().choices()) {
            if (choice.id().equals(endingId) && choice.visual().isJsonObject()
                    && choice.visual().getAsJsonObject().has("palette")) {
                return choice.visual().getAsJsonObject().get("palette").getAsString();
            }
        }
        return "";
    }

    private static String measurementHook(ContentDefinitions.ChapterDefinition chapter, String key) {
        if (chapter.postClear().isPresent() && chapter.postClear().get().measurementHooks().isJsonObject()
                && chapter.postClear().get().measurementHooks().getAsJsonObject().has(key)) {
            return chapter.postClear().get().measurementHooks().getAsJsonObject().get(key).getAsString();
        }
        return "";
    }

    /** schema v3以降、淀みinputは保存せず、現在の章schemaから予告対象を都度計算する。 */
    private static String computedForecastTarget(String clearedChapterId) {
        return UnderstoryContentManager.chapters().values().stream()
                .filter(chapter -> !clearedChapterId.equals(chapter.canonicalId()))
                .filter(chapter -> "free_order".equals(chapter.progression().kind()))
                .min(java.util.Comparator.comparingInt(chapter -> chapter.progression().order()))
                .map(com.understory.content.ContentDefinitions.ChapterDefinition::canonicalId)
                .orElse("");
    }

    private static void ensureForecastPage(ServerPlayer player, ContentDefinitions.ChapterDefinition chapter,
                                           ChapterProgressData.ChapterRecord record) {
        String chapterId = chapter.canonicalId();
        String target = computedForecastTarget(chapterId);
        if (target.isEmpty()) {
            return;
        }
        PlayerChapterStates states = PlayerChapterStates.get(player);
        if (states.chapter(chapterId).previewWritten(target)) {
            return;
        }
        player.setData(UnderstoryAttachments.PLAYER_CHAPTER_STATES.get(),
                states.updateChapter(chapterId, c -> c.withPreviewWritten(target, "封を切られなかった手紙が積もる港へ")));
        player.sendSystemMessage(Component.literal("ノミ「……東だ。手紙の気配が、淀んでいる」"));
        com.understory.village.VillageBookService.openGuidebookAtForecastPage(player);
        showHarborCue(player);
        MeasurementGameplayService.recordSequenceStep(player, "preview");
        String forecastHook = measurementHook(chapter, "forecast_delivered");
        MeasurementGameplayService.fireMomentsForHook(player,
                forecastHook.isEmpty() ? "next_chapter_forecast_delivered" : forecastHook);
    }

    private static void showHarborCue(ServerPlayer player) {
        net.minecraft.world.phys.Vec3 start = player.position().add(0.0D, 1.2D, 0.0D);
        net.minecraft.world.phys.Vec3 direction = new net.minecraft.world.phys.Vec3(0.9D, 0.0D, -0.45D).normalize();
        for (int i = 1; i <= 7; i++) {
            net.minecraft.world.phys.Vec3 point = start.add(direction.scale(i * 1.6D));
            player.serverLevel().sendParticles(player, net.minecraft.core.particles.ParticleTypes.END_ROD, false,
                    point.x, point.y, point.z, 2, 0.04D, 0.04D, 0.04D, 0.0D);
        }
    }

    /** 既存worldのlegacy farm補正は章adapter側の責務。検証との互換入口だけ残す。 */
    public static boolean ensureLegacyFarmMigrated(MinecraftServer server) {
        ChapterProgressData progress = ChapterProgressData.get(server);
        boolean migrated = false;
        for (GameplayAdapters.ChapterContext context : GameplayAdapters.activeChapters(server)) {
            if (context.adapter() instanceof MoonForestChapterAdapter moonForest) {
                migrated |= moonForest.ensureLegacyFarmMigrated(server, progress,
                        progress.chapter(context.chapter().canonicalId()));
            }
        }
        return migrated;
    }
}
