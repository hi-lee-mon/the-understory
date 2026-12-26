package com.understory.verify;

import com.understory.TheUnderstory;
import com.understory.attachment.PlayerDiscards;
import com.understory.attachment.UnderstoryAttachments;
import com.understory.attachment.PlayerChapterStates;
import com.understory.chapter.ChapterEndingService;
import com.understory.chapter.ChapterProgressData;
import com.understory.content.ReefLayoutDefinitions.LayoutAnchor;
import com.understory.content.ReefLayoutDefinitions.ReefLayoutDefinition;
import com.understory.content.UnderstoryContentManager;
import com.understory.encounter.MoonWolfService;
import com.understory.item.UnderstoryItems;
import com.understory.moonlight.MoonlightCycleData;
import com.understory.network.OpenBookPayload;
import com.understory.network.EndingBlackoutPayload;
import com.understory.network.EndingVisualPayload;
import com.understory.network.OpenEndingScreenPayload;
import com.understory.network.SelectEndingPayload;
import com.understory.salvage.SalvageObjectEntity;
import com.understory.village.VillageBookService;
import com.understory.village.VillageNpcService;
import com.understory.village.VillageProgressData;
import com.understory.village.VillageReportData;
import com.understory.worldgen.UnderstoryLevelStems;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** VS-26 自動検証——結末綴じ・救出・村変化骨格。実行：-Dunderstory.vs26verify=true */
public final class Vs26ChapterEndingVerification {
    private static boolean tickStarted = false;

    private Vs26ChapterEndingVerification() {
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        if (!Boolean.parseBoolean(System.getProperty("understory.vs26verify", "false")) || tickStarted) {
            return;
        }
        if (event.getServer().getTickCount() < 60) {
            return;
        }
        tickStarted = true;
        runVerification(event.getServer());
    }

    private static void runVerification(MinecraftServer server) {
        VerificationChecker check = new VerificationChecker("VS-26", VerificationChecker.Style.STATUS_THEN_LABEL_ERROR);
        ServerLevel level = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        if (level == null) {
            check.expect(false, "国次元が存在する");
            check.finish("vs26");
            return;
        }
        var chapterDefinition = UnderstoryContentManager.chapter(ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, "chapter01_moon_forest"));
        check.expect(chapterDefinition != null
                        && chapterDefinition.endingChoices().equals(List.of("full_moon", "new_moon")),
                "第1章データは正典2択だけを持ち第三項を出さない");
        ChapterProgressData progress = ChapterProgressData.get(server);
        MoonlightCycleData cycle = MoonWolfService.cycleData(server);
        VillageProgressData villageProgress = VillageProgressData.get(server);
        VillageReportData villageReports = VillageReportData.get(server);
        var wolfData = MoonWolfService.data(server);
        CompoundTag wolfBefore = wolfData.save(new CompoundTag(), server.overworld().registryAccess());
        CompoundTag progressBefore = progress.save(new CompoundTag(), server.overworld().registryAccess());
        CompoundTag cycleBefore = cycle.save(new CompoundTag(), server.overworld().registryAccess());
        CompoundTag villageBefore = villageProgress.save(new CompoundTag(), server.overworld().registryAccess());
        CompoundTag villageReportsBefore = villageReports.save(new CompoundTag(), server.overworld().registryAccess());
        List<ServerPlayer> players = new ArrayList<>();
        Map<UUID, ElderSnapshot> elderSnapshots = captureElders(level);
        Set<UUID> endingDisplaysBefore = captureEndingDisplays(level);
        Map<BlockPos, VerificationWorld.BlockSnapshot> blockSnapshots = snapshotVs26Areas(level);
        try {
            ServerPlayer binder = VerificationPlayers.realPlayer(level, "vs26_binder");
            ServerPlayer witness = VerificationPlayers.realPlayer(level, "vs26_witness");
            players.add(binder);
            players.add(witness);
            level.addNewPlayer(binder);
            level.addNewPlayer(witness);
            VerificationPlayers.CapturingPackets binderPackets = VerificationPlayers.CapturingPackets.install(server, binder);
            VerificationPlayers.CapturingPackets witnessPackets = VerificationPlayers.CapturingPackets.install(server, witness);

            verifyScreenContract(check, binder, binderPackets);
            verifyBindingAndRegistries(check, server, progress, binder, witness, binderPackets, witnessPackets);
            verifyEndingBranch(check, server, level, progress, cycle, binder, witness, binderPackets,
                    ChapterProgressData.ENDING_FULL_MOON);
            resetRecord(progress.chapter(ChapterProgressData.CHAPTER01_CANONICAL));
            verifyEndingBranch(check, server, level, progress, cycle, binder, witness, binderPackets,
                    ChapterProgressData.ENDING_NEW_MOON);
            verifyBooks(check, server, binder, binderPackets);
            verifyEffectLifecycle(check, server, level, progress, binder);
            verifyMultiChapterForecastGate(check, server, level, progress);
        } catch (Exception e) {
            check.expect(false, "検証で例外が発生しない");
            TheUnderstory.LOGGER.error("[VS-26] verification exception", e);
        } finally {
            try {
                for (ServerPlayer player : players) {
                    player.discard();
                }
                restoreElders(level, elderSnapshots);
                restoreEndingDisplays(level, endingDisplaysBefore);
                VerificationWorld.restoreBlocks(level, blockSnapshots);
                progress.restoreFrom(progressBefore, server.overworld().registryAccess());
                wolfData.restoreFrom(wolfBefore, server.overworld().registryAccess());
                cycle.restoreFrom(cycleBefore, server.overworld().registryAccess());
                villageProgress.restoreFrom(villageBefore, server.overworld().registryAccess());
                villageReports.restoreFrom(villageReportsBefore, server.overworld().registryAccess());
            } catch (Exception e) {
                check.expect(false, "検証状態を復元できる");
                TheUnderstory.LOGGER.error("[VS-26] restore exception", e);
            }
        }
        check.finish("vs26");
    }

    private static void verifyScreenContract(VerificationChecker check, ServerPlayer binder, VerificationPlayers.CapturingPackets packets) {
        PlayerDiscards discards = binder.getData(UnderstoryAttachments.PLAYER_DISCARDS.get());
        for (int i = 1; i <= 3; i++) {
            discards = discards.withAcquiredLore("understory:chapter01_end0" + i);
        }
        binder.setData(UnderstoryAttachments.PLAYER_DISCARDS.get(), discards);
        check.expect(ChapterEndingService.endingFragmentCount(binder, ChapterProgressData.CHAPTER01_CANONICAL) == 3, "結末の欠片収集数3/4を読める");
        ChapterEndingService.ensureFinalPage(binder, ChapterProgressData.CHAPTER01_CANONICAL);
        check.expect(binder.getInventory().countItem(UnderstoryItems.BLANK_FINAL_PAGE.get()) == 1,
                "白紙の最終頁を受け取れる");
        ChapterEndingService.ensureFinalPage(binder, ChapterProgressData.CHAPTER01_CANONICAL);
        check.expect(binder.getInventory().countItem(UnderstoryItems.BLANK_FINAL_PAGE.get()) == 1,
                "最終頁の補充は重複量産しない");
        ChapterEndingService.openEndingScreen(binder, ChapterProgressData.CHAPTER01_CANONICAL);
        OpenEndingScreenPayload payload = packets.lastOpenEndingScreen();
        check.expect(payload != null && payload.canChoose() && payload.fragmentCount() == 3 && payload.fragmentTotal() == 4,
                "結末綴じ画面へ未選択状態と欠片数が同期される");
        check.expect(fragmentTotal() == 4, "第1章の結末の欠片総数は4");
        selectEnding(binder, "withered_third_choice");
        ChapterProgressData.ChapterRecord record = ChapterProgressData.get(binder.server).chapter(ChapterProgressData.CHAPTER01_CANONICAL);
        check.expect(!record.isBound(), "第三項相当の不正な選択は受理されない");
        selectEnding(binder, "full_moon");
        check.expect(!record.isBound(), "撃破前には正規2択のパケットでも結末を綴れない");
        check.expect(blackoutTicks() == 200, "幕切れは約10秒=200tick");
        verifyWireAndRejection(check, binder, packets);
    }

    /** HG-0108c：payload codecのwire roundtripと、章ID/選択肢/generation/別章の頁のserver拒否を固定する。 */
    private static void verifyWireAndRejection(VerificationChecker check, ServerPlayer binder, VerificationPlayers.CapturingPackets packets) {
        MinecraftServer server = binder.server;
        RegistryFriendlyByteBuf buf = new RegistryFriendlyByteBuf(io.netty.buffer.Unpooled.buffer(), server.registryAccess());
        OpenEndingScreenPayload open = new OpenEndingScreenPayload("chapter01_moon_forest", "", "", 3, 4, true, 7L,
                java.util.List.of(new OpenEndingScreenPayload.EndingChoice("full_moon", "月を満ちさせる", "満月の先"),
                        new OpenEndingScreenPayload.EndingChoice("new_moon", "新月を受け入れる", "新月の先")));
        OpenEndingScreenPayload.STREAM_CODEC.encode(buf, open);
        OpenEndingScreenPayload openRoundtrip = OpenEndingScreenPayload.STREAM_CODEC.decode(buf);
        check.expect(openRoundtrip.chapterId().equals(open.chapterId()) && openRoundtrip.generation() == 7L
                        && openRoundtrip.choices().size() == 2
                        && openRoundtrip.choices().get(0).id().equals("full_moon")
                        && openRoundtrip.choices().get(0).label().equals("月を満ちさせる")
                        && openRoundtrip.choices().get(0).hint().equals("満月の先")
                        && openRoundtrip.choices().get(1).id().equals("new_moon"),
                "wire: OpenEndingScreenPayloadが章ID・generation・選択肢id/label/hintをroundtripする");
        SelectEndingPayload.STREAM_CODEC.encode(buf, new SelectEndingPayload("chapter01_moon_forest", "full_moon", 7L));
        SelectEndingPayload selectRoundtrip = SelectEndingPayload.STREAM_CODEC.decode(buf);
        check.expect(selectRoundtrip.chapterId().equals("chapter01_moon_forest")
                        && selectRoundtrip.endingChoice().equals("full_moon") && selectRoundtrip.generation() == 7L,
                "wire: SelectEndingPayloadが章ID・選択肢・generationをroundtripする");
        EndingBlackoutPayload.STREAM_CODEC.encode(buf, new EndingBlackoutPayload("chapter01_moon_forest", 200));
        EndingBlackoutPayload blackoutRoundtrip = EndingBlackoutPayload.STREAM_CODEC.decode(buf);
        check.expect(blackoutRoundtrip.chapterId().equals("chapter01_moon_forest") && blackoutRoundtrip.durationTicks() == 200,
                "wire: EndingBlackoutPayloadが章IDと時間をroundtripする");
        EndingVisualPayload.STREAM_CODEC.encode(buf, new EndingVisualPayload("chapter01_moon_forest", "new_moon", "amber", 200));
        EndingVisualPayload visualRoundtrip = EndingVisualPayload.STREAM_CODEC.decode(buf);
        check.expect(visualRoundtrip.chapterId().equals("chapter01_moon_forest")
                        && visualRoundtrip.endingChoice().equals("new_moon")
                        && visualRoundtrip.palette().equals("amber") && visualRoundtrip.durationTicks() == 200,
                "wire: EndingVisualPayloadが章ID・結末・palette・時間をroundtripする");
        buf.release();

        // 画面payloadは章ID・schema選択肢・現在generationを映す。
        ChapterProgressData.ChapterRecord record = ChapterProgressData.get(server).chapter(ChapterProgressData.CHAPTER01_CANONICAL);
        ChapterEndingService.openEndingScreen(binder, ChapterProgressData.CHAPTER01_CANONICAL);
        OpenEndingScreenPayload livePayload = packets.lastOpenEndingScreen();
        check.expect(livePayload != null
                        && livePayload.chapterId().equals(ChapterProgressData.CHAPTER01_CANONICAL)
                        && livePayload.generation() == record.screenGeneration
                        && livePayload.choices().size() == 2
                        && livePayload.choices().stream().anyMatch(c -> c.id().equals("full_moon") && c.label().equals("月を満ちさせる") && !c.hint().isEmpty())
                        && livePayload.choices().stream().anyMatch(c -> c.id().equals("new_moon") && c.label().equals("新月を受け入れる")),
                "wire: 開かれた画面が章ID・schema選択肢・現在generationを同期する");

        // 章ID欠損・未知章・別章の選択は、boss完了後でも確定できない。
        MoonWolfService.data(server).state(com.understory.encounter.MoonWolfData.CombatState.COMPLETED);
        ChapterEndingService.handleSelect(binder, "", "full_moon", record.screenGeneration);
        check.expect(!record.isBound(), "wire: 章ID欠損の選択は受理されない");
        ChapterEndingService.handleSelect(binder, "chapter02_unread_harbor", "full_moon", record.screenGeneration);
        check.expect(!record.isBound(), "wire: adapterのない別章への選択は受理されない");
        ChapterEndingService.handleSelect(binder, "chapter99_unknown", "full_moon", record.screenGeneration);
        check.expect(!record.isBound(), "wire: 未知の章IDへの選択は受理されない");
        ChapterEndingService.handleSelect(binder, ChapterProgressData.CHAPTER01_CANONICAL, "full_moon", record.screenGeneration + 99L);
        check.expect(!record.isBound(), "wire: 未来generationの古い画面送信は受理されない");
        check.expect(!record.isBound() && record.screenGeneration == 0L,
                "wire: 拒否だけではgenerationも結末も進まない");
        MoonWolfService.data(server).state(com.understory.encounter.MoonWolfData.CombatState.PATROL);

        // 別章の頁は対象章へ充当できない。componentのない旧頁は第1章として読める。
        ItemStack otherChapterPage = new ItemStack(UnderstoryItems.BLANK_FINAL_PAGE.get());
        otherChapterPage.set(com.understory.item.UnderstoryDataComponents.FINAL_PAGE_CHAPTER.get(), "chapter02_unread_harbor");
        binder.getInventory().add(otherChapterPage.copy());
        check.expect(ChapterEndingService.countFinalPages(binder, ChapterProgressData.CHAPTER01_CANONICAL) == 1,
                "wire: 別章の最終頁は対象章の枚数へ数えない");
        check.expect("chapter02_unread_harbor".equals(ChapterEndingService.chapterIdOfPage(otherChapterPage)),
                "wire: component付きの頁は自分の章IDを返す");
        ItemStack legacyPage = new ItemStack(UnderstoryItems.BLANK_FINAL_PAGE.get());
        check.expect(ChapterProgressData.CHAPTER01_CANONICAL.equals(ChapterEndingService.chapterIdOfPage(legacyPage)),
                "wire: componentのない旧頁は第1章として読める");
        int before = ChapterEndingService.countFinalPages(binder, ChapterProgressData.CHAPTER01_CANONICAL);
        binder.getInventory().add(legacyPage.copy());
        check.expect(ChapterEndingService.countFinalPages(binder, ChapterProgressData.CHAPTER01_CANONICAL) == before + 1,
                "wire: 旧頁は第1章の未綴じ頁として数えられる");
        // fixtureが作ったitemは検証内で除去し、後続の受領確認へ残さない。
        // 新規発行済みの正規頁（component付き）は残し、別章頁とcomponent無し頁だけを外す。
        for (int slot = 0; slot < binder.getInventory().getContainerSize(); slot++) {
            ItemStack stack = binder.getInventory().getItem(slot);
            if (!stack.isEmpty() && stack.is(UnderstoryItems.BLANK_FINAL_PAGE.get())
                    && !ChapterProgressData.CHAPTER01_CANONICAL.equals(
                            stack.get(com.understory.item.UnderstoryDataComponents.FINAL_PAGE_CHAPTER.get()))) {
                binder.getInventory().setItem(slot, ItemStack.EMPTY);
            }
        }
        boolean issuedPageHasComponent = false;
        for (int slot = 0; slot < binder.getInventory().getContainerSize(); slot++) {
            ItemStack stack = binder.getInventory().getItem(slot);
            if (!stack.isEmpty() && stack.is(UnderstoryItems.BLANK_FINAL_PAGE.get())
                    && ChapterProgressData.CHAPTER01_CANONICAL.equals(
                            stack.get(com.understory.item.UnderstoryDataComponents.FINAL_PAGE_CHAPTER.get()))) {
                issuedPageHasComponent = true;
            }
        }
        check.expect(issuedPageHasComponent
                        && ChapterEndingService.countFinalPages(binder, ChapterProgressData.CHAPTER01_CANONICAL) == 1,
                "wire: 新規発行の最終頁は必ず章ID componentを持ち別章頁は残らない");
    }

    private static void verifyBindingAndRegistries(VerificationChecker check, MinecraftServer server, ChapterProgressData progress,
                                                   ServerPlayer binder, ServerPlayer witness,
                                                   VerificationPlayers.CapturingPackets binderPackets,
                                                   VerificationPlayers.CapturingPackets witnessPackets) {
        MoonWolfService.data(server).addParticipant(witness.getUUID());
        MoonWolfService.data(server).state(com.understory.encounter.MoonWolfData.CombatState.COMPLETED);
        selectEnding(binder, "full_moon");
        ChapterProgressData.ChapterRecord record = progress.chapter(ChapterProgressData.CHAPTER01_CANONICAL);
        check.expect(ChapterProgressData.ENDING_FULL_MOON.equals(record.ending),
                "先着の結末Aが共有層へ記録される");
        check.expect(binder.getUUID().toString().equals(record.binderUuid) && "vs26_binder".equals(record.binderName),
                "綴じた者が共有記録へ残る");
        check.expect(record.blackoutTicksRemaining == blackoutTicks(),
                "結末確定で暗転カウントダウンが始まる");
        check.expect(binderPackets.lastEndingBlackout() != null
                        && binderPackets.lastEndingBlackout().durationTicks() == blackoutTicks()
                        && witnessPackets.lastEndingBlackout() != null,
                "綴じた者と近くの見届けた者へ暗転通知が届く");
        check.expect(binderPackets.lastSoundEvent() == com.understory.sound.UnderstorySoundEvents.UI_PAGE_BIND.get()
                        && witnessPackets.lastSoundEvent() == com.understory.sound.UnderstorySoundEvents.UI_PAGE_BIND.get(),
                "暗転中の綴じ音が距離に潰されず各プレイヤーへ直接届く");
        check.expect("binder".equals(PlayerChapterStates.get(binder).chapter(ChapterProgressData.CHAPTER01_CANONICAL).endingRole()),
                "綴じた者の個人記録はbinderになる");
        selectEnding(witness, "new_moon");
        check.expect(ChapterProgressData.ENDING_FULL_MOON.equals(record.ending),
                "後から別結末を選んでも先着不可逆で変わらない");
        check.expect("witness".equals(PlayerChapterStates.get(witness).chapter(ChapterProgressData.CHAPTER01_CANONICAL).endingRole())
                        && record.witnessNames.contains("vs26_witness"),
                "見届けた者の個人記録はwitnessに分かれる");
        CompoundTag saved = progress.save(new CompoundTag(), server.overworld().registryAccess());
        ChapterProgressData restored = ChapterProgressData.load(saved, server.overworld().registryAccess());
        ChapterProgressData.ChapterRecord restoredRecord = restored.chapter(ChapterProgressData.CHAPTER01_CANONICAL);
        check.expect(restoredRecord.ending.equals(record.ending) && restoredRecord.binderUuid.equals(record.binderUuid)
                        && restoredRecord.witnessNames.contains("vs26_witness"),
                "共有の結末記録がSavedData保存/復元を往復する");
        ChapterEndingService.updatePersonalRegistry(witness, progress, ChapterProgressData.CHAPTER01_CANONICAL, record);
        PlayerChapterStates.ChapterState registry = PlayerChapterStates.get(witness).chapter(ChapterProgressData.CHAPTER01_CANONICAL);
        check.expect("bound".equals(registry.registryState()),
                "章進行状態が個別層派生レジストリへ写る");
        check.expect("chapter02_unread_harbor".equals(registry.forecastTarget()),
                "淀み計算結果だけがforecast cacheへ残り港を指す");
    }

    private static void verifyEndingBranch(VerificationChecker check, MinecraftServer server, ServerLevel level,
                                           ChapterProgressData progress, MoonlightCycleData cycle,
                                           ServerPlayer binder, ServerPlayer witness,
                                           VerificationPlayers.CapturingPackets binderPackets,
                                           String choice) {
        ChapterProgressData.ChapterRecord record = progress.chapter(ChapterProgressData.CHAPTER01_CANONICAL);
        if (!record.isBound()) {
            selectEnding(binder, choice);
        }
        for (int i = 0; i < blackoutTicks(); i++) {
            ChapterEndingService.tick(server);
        }
        check.expect(record.worldEffectsApplied, choice + "：暗転後に世界差分が一度だけ適用される");
        check.expect(binderPackets.lastEndingVisual() != null && choice.equals(binderPackets.lastEndingVisual().endingChoice()),
                choice + "：幕開けの色/動き/音復帰通知が届く");
        check.expect(record.effectFlag("rescuer_move", "completed"), choice + "：月見翁が村へ救出される");
        check.expect(record.effectFlag(farmEffectId(choice), "built") && record.effectFlag(farmEffectId(choice), "village_light_added"), choice + "：農園拡張と村の灯り+1が残る");
        check.expect(record.effectFlag("letters_move", "completed") && record.effectFlag("village_report_first", "issued"), choice + "：手紙の束と村報第1号が残る");

        BlockPos farm = driftAnchor("village_farm_expansion_plot").orElse(new BlockPos(-89, 64, 33));
        if (ChapterProgressData.ENDING_FULL_MOON.equals(choice)) {
            check.expect(cycle.active() && !cycle.paused(), "A：月が再び動き始める");
            MoonWolfService.data(server).state(com.understory.encounter.MoonWolfData.CombatState.COMPLETED);
            MoonWolfService.tickEncounter(server);
            check.expect(cycle.phase() == MoonlightCycleData.Phase.FULL_MOON_WINDOW,
                    "A：一度だけ満月窓を迎える");
            check.expect(countCrop(level, farm, com.understory.block.UnderstoryBlocks.FULL_MOON_CROP.get()) >= 20
                            && countCrop(level, farm, com.understory.block.UnderstoryBlocks.EVE_FRUIT_CROP.get()) == 0,
                    "A：農園が満月の実系作物へ変わる");
            check.expect(findDisplay(level, "chapter01_full_moon_harvest") != null,
                    "A：一度だけ大実の収穫が共有世界へ出る");
        } else {
            check.expect(cycle.active() && cycle.paused() && cycle.phase() == MoonlightCycleData.Phase.WANING,
                    "B：月は欠けたまま止まる");
            check.expect(countCrop(level, farm, com.understory.block.UnderstoryBlocks.EVE_FRUIT_CROP.get()) >= 20
                            && countCrop(level, farm, com.understory.block.UnderstoryBlocks.FULL_MOON_CROP.get()) == 0,
                    "B：農園が宵の実系作物へ変わる");
            BlockPos orchard = moonAnchor("unwritten_orchard").orElse(new BlockPos(286, 66, 33));
            check.expect(level.getBlockState(new BlockPos(orchard.getX() - 5, orchard.getY() + 8, orchard.getZ() - 3)).is(Blocks.END_ROD),
                    "B：月の欠片が星めいた光として空へ散る");
            check.expect(level.getBlockState(new BlockPos(orchard.getX() - 5, orchard.getY() + 1, orchard.getZ() + 4)).is(Blocks.OCHRE_FROGLIGHT),
                    "B：果樹園の一隅に琥珀の灯りが残る");
        }
        check.expect(level.getBlockState(new BlockPos(farm.getX() + 4, farm.getY() + 2, farm.getZ() - 3)).is(Blocks.LANTERN),
                choice + "：農園の灯りが村の灯り+1として残る");
        Villager elder = findElder(level);
        check.expect(elder != null && elder.distanceToSqr(farm.getX() + 2.5D, farm.getY() + 1.0D, farm.getZ() + 1.5D) < 16.0D,
                choice + "：月見翁が農園のそばへ移る");
        check.expect(findDisplay(level, "decor:chapter01_elder_letter_bundle") != null,
                choice + "：手紙の束が翁の机へ移される");

        // epilogue visualの再生中は予告頁を開かない——即座に評価してもまだ交付されない（Issue #591）。
        // 個人stateはbranch間で持ち越されるため、binderは最初のbranchでのみ、witnessは両branchで未交付を確かめる。
        // 個人stateはbranch間で持ち越されるため、遅延確認はbranchごとに新しいプレイヤーで行う。
        ServerPlayer timingPlayer = VerificationPlayers.realPlayer(level, "vs26_timing_" + choice);
        level.addNewPlayer(timingPlayer);
        ChapterEndingService.evaluatePlayer(timingPlayer);
        check.expect(!PlayerChapterStates.get(timingPlayer).chapter(ChapterProgressData.CHAPTER01_CANONICAL).previewWritten("chapter02_unread_harbor"),
                choice + "：epilogue visualの再生中は予告頁の交付が遅延される");
        // visualTicks＋余韻分だけworld時間を進めると交付される。検証serverは実tickを進められないため直接進める。
        ((net.minecraft.world.level.storage.ServerLevelData) server.overworld().getLevelData())
                .setGameTime(record.blackoutEndsAt + blackoutTicks() + 40L + 20L);
        ChapterEndingService.evaluatePlayer(timingPlayer);
        ChapterEndingService.evaluatePlayer(binder);
        check.expect(PlayerChapterStates.get(timingPlayer).chapter(ChapterProgressData.CHAPTER01_CANONICAL).previewWritten("chapter02_unread_harbor")
                        && PlayerChapterStates.get(binder).chapter(ChapterProgressData.CHAPTER01_CANONICAL).previewWritten("chapter02_unread_harbor"),
                choice + "：epilogue visual後に読まれなかった港の予告頁が図鑑へ綴じられる");
        // MUS-05：予告頁の交付open——target chapter（chapter02＝letter）のreading contextが送られる（docs/80 §12.2）
        int shokanContexts = 0;
        if (timingPlayer.connection instanceof VerificationPlayers.CapturingPackets timingPackets) {
            for (com.understory.network.ReadingMusicContextPayload context : timingPackets.readingContexts()) {
                if (context.trackId().getPath().equals("reading_shokan")) {
                    shokanContexts++;
                }
            }
        }
        check.expect(shokanContexts == 1,
                choice + "：予告頁の交付openでtarget chapter形式（letter）のreading contextが1件送られる");
        timingPlayer.discard();
        if (ChapterProgressData.ENDING_FULL_MOON.equals(choice)) {
            OpenBookPayload book = binderPackets.lastOpenBook();
            int forecastIndex = -1;
            if (book != null) {
                for (int i = 0; i < book.pages().size(); i++) {
                    if (book.pages().get(i).startsWith("予告頁")) {
                        forecastIndex = i;
                        break;
                    }
                }
            }
            boolean forecastCanonWritten = false;
            if (book != null && forecastIndex >= 0) {
                for (int i = forecastIndex; i < book.pages().size(); i++) {
                    if (book.pages().get(i).contains("あっちの方角、紙と潮の匂いがするよ")) {
                        forecastCanonWritten = true;
                        break;
                    }
                }
            }
            // 題字だけの頁ではなく最初の本文頁（題字の次）が直接開く（Issue #591）。
            check.expect(book != null && forecastIndex >= 0 && book.initialPage() == forecastIndex + 1
                            && forecastCanonWritten,
                    choice + "：予告頁本文が直接開いて提示され閉じて読み返せる");
        }
    }

    private static String farmEffectId(String ending) {
        return ChapterProgressData.ENDING_NEW_MOON.equals(ending) ? "farm_new" : "farm_full";
    }

    private static int countCrop(ServerLevel level, BlockPos farm, net.minecraft.world.level.block.Block crop) {
        int count = 0;
        for (int x = farm.getX() - 8; x <= farm.getX() + 8; x++) {
            for (int y = farm.getY(); y <= farm.getY() + 3; y++) {
                for (int z = farm.getZ() - 6; z <= farm.getZ() + 6; z++) {
                    if (level.getBlockState(new BlockPos(x, y, z)).is(crop)) {
                        count++;
                    }
                }
            }
        }
        return count;
    }

    /**
     * HG-0108d：typed effect lifecycleの冪等性・途中再開・serialization経由の再起動再開・legacy migrationを固定する。
     * 呼び出し時点ではnew_moon branchが完了済み。最後にrecordをresetして後続検証へ影響を残さない。
     */
    private static void verifyMultiChapterForecastGate(VerificationChecker check, MinecraftServer server,
                                                       ServerLevel level, ChapterProgressData progress) {
        // Issue #606：複数章が完了した局面で、古い章の交付窓はとっくに開いているため
        // 章ごとのゲートだと新しい章の暗転中に即交付されてしまう型の回帰。
        // chapter01の完了は実際のbranch検証で起きている。chapter02の完了直後（epilogue窓の最中）を
        // 台帳へ再現し、交付が窓の終了まで遅延され・1度だけ・直近章へだけ記録されることを確かめる。
        // verifyEffectLifecycleはworldEffectsAppliedを戻して効果の再適用を確かめるため、
        // ここではchapter01を実運用どおり適用済みへ戻す。復元はsuite末尾のfinallyへ任せる。
        progress.chapter(ChapterProgressData.CHAPTER01_CANONICAL).worldEffectsApplied = true;
        ChapterProgressData.ChapterRecord chapter02 = progress.chapter("chapter02_unread_harbor");
        chapter02.ending = "vs26_forge";
        // 実際の暗転中はeffect未適用——worldEffectsAppliedが立つのは暗転終了後。
        // ここをtrueへするとappliedへ入ってしまい、実機で起きた「暗転中はappliedへ入らない」
        // 経路を検証できない（Issue #606実機検証の教訓）。
        chapter02.worldEffectsApplied = false;
        long now = server.overworld().getGameTime();
        chapter02.blackoutEndsAt = now + 10_000L;
        ServerPlayer multi = VerificationPlayers.realPlayer(level, "vs26_multi_forecast");
        level.addNewPlayer(multi);
        String target = com.understory.chapter.ChapterForecastService.computeTargetUncached(multi);
        check.expect(!target.isEmpty(), "複数章局面のforecast対象が計算できる target=" + target);
        ChapterEndingService.evaluatePlayer(multi);
        boolean writtenTooEarly = PlayerChapterStates.get(multi).chapter("chapter02_unread_harbor").previewWritten(target)
                || PlayerChapterStates.get(multi).chapter(ChapterProgressData.CHAPTER01_CANONICAL).previewWritten(target);
        check.expect(!writtenTooEarly,
                "複数章完了局面で新しい章のepilogue窓が開いている間は予告が交付されない");
        ((net.minecraft.world.level.storage.ServerLevelData) server.overworld().getLevelData())
                .setGameTime(chapter02.blackoutEndsAt + blackoutTicks() + 40L + 20L);
        ChapterEndingService.evaluatePlayer(multi);
        check.expect(PlayerChapterStates.get(multi).chapter("chapter02_unread_harbor").previewWritten(target),
                "epilogue窓の終了後に予告が交付される");
        check.expect(!PlayerChapterStates.get(multi).chapter(ChapterProgressData.CHAPTER01_CANONICAL).previewWritten(target),
                "交付記録は直近の完了章へだけ載り古い章へ重複しない");
        ChapterEndingService.evaluatePlayer(multi);
        int writtenCount = 0;
        for (var chapterState : PlayerChapterStates.get(multi).chapters().values()) {
            if (chapterState.previewWritten(target)) {
                writtenCount++;
            }
        }
        check.expect(writtenCount == 1,
                "再評価しても交付はtargetにつき1度だけ count=" + writtenCount);
        // 書物の頁順は章entryの格納順で交付順ではない——交付した本文を直接探して開く
        // （Issue #606実機検証で古いchapter02予告が最終頁へ来て開かれた）。
        String deliveredLine = PlayerChapterStates.get(multi).chapter("chapter02_unread_harbor")
                .previewDeliveries().values().stream()
                .filter(d -> d.written() && !d.line().isEmpty())
                .map(d -> d.line())
                .findFirst().orElse("");
        check.expect(!deliveredLine.isEmpty(), "交付された予告の本文を読める");
        java.util.List<String> shuffled = new java.util.ArrayList<>(java.util.List.of(
                "村の節", "予告頁", "古い章の予告本文", deliveredLine));
        check.expect(com.understory.village.VillageBookService.forecastInitialPage(shuffled, deliveredLine) == 3,
                "交付した予告本文の頁を格納順に関係なく直接開く");
        check.expect(com.understory.village.VillageBookService.forecastInitialPage(shuffled, null) == 2,
                "本文不明なら題字の次の本文頁へ退く");
        multi.discard();
    }

    private static void verifyEffectLifecycle(VerificationChecker check, MinecraftServer server, ServerLevel level,
                                              ChapterProgressData progress, ServerPlayer binder) {
        var chapter = UnderstoryContentManager.chapter(ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, ChapterProgressData.CHAPTER01_CANONICAL));
        ChapterProgressData.ChapterRecord record = progress.chapter(ChapterProgressData.CHAPTER01_CANONICAL);

        // 1. 完了済みrecordへの再reconcileは実体・村報・編纂を重複させない（desired-stateの冪等性）。
        int displaysBefore = countEndingDisplays(level);
        int reportsBefore = VillageReportData.get(server).entryCount();
        int chronicleBefore = com.understory.world.SharedChronicleData.get(server).entries().size();
        for (int i = 0; i < 3; i++) {
            com.understory.chapter.effect.EndingEffectService.reconcileChapter(server, chapter, record);
        }
        check.expect(displaysBefore == countEndingDisplays(level)
                        && reportsBefore == VillageReportData.get(server).entryCount()
                        && chronicleBefore == com.understory.world.SharedChronicleData.get(server).entries().size(),
                "effect lifecycle: 完了済みrecordの再reconcileは表示実体・村報・編纂を重複させない");

        // 2. epilogueだけ未完のcrash相当状態から、依存が揃っていれば再開して完了できる。編纂は二重化しない。
        record.effectStateForWrite("epilogue_new").remove("status");
        com.understory.chapter.effect.EndingEffectService.reconcileChapter(server, chapter, record);
        check.expect("completed".equals(record.effectState("epilogue_new").getString("status"))
                        && chronicleBefore == com.understory.world.SharedChronicleData.get(server).entries().size(),
                "effect lifecycle: 未完effectは再開で完了し編纂を二重に増やさない");

        // 3. blackout途中の再起動相当（serialize roundtrip）でも、残りの暗転とeffectが欠落せず進む。
        resetRecord(record);
        MoonWolfService.data(server).state(com.understory.encounter.MoonWolfData.CombatState.COMPLETED);
        selectEnding(binder, "full_moon");
        check.expect(record.isBound() && record.blackoutTicksRemaining > 0,
                "effect lifecycle: fixtureとして結末を綴り暗転へ入れる");
        for (int i = 0; i < 100; i++) {
            ChapterEndingService.tick(server);
        }
        check.expect(!record.worldEffectsApplied && record.blackoutTicksRemaining > 0,
                "effect lifecycle: blackout途中ではeffectもworldEffectsAppliedも未適用");
        CompoundTag saved = progress.save(new CompoundTag(), server.overworld().registryAccess());
        progress.restoreFrom(saved, server.overworld().registryAccess());
        record = progress.chapter(ChapterProgressData.CHAPTER01_CANONICAL);
        check.expect(record.isBound() && record.blackoutTicksRemaining > 0 && record.blackoutTicksRemaining <= 100,
                "effect lifecycle: 再起動相当の読込で暗転残りが保持される");
        int displaysBeforeResume = countEndingDisplays(level);
        for (int i = 0; i < 130; i++) {
            ChapterEndingService.tick(server);
        }
        check.expect(record.worldEffectsApplied
                        && record.effectFlag("farm_full", "built")
                        && record.effectFlag("rescuer_move", "completed")
                        && "completed".equals(record.effectState("epilogue_full").getString("status"))
                        && countEndingDisplays(level) == displaysBeforeResume,
                "effect lifecycle: blackout途中の再起動後もeffectが欠落・重複せず完了する");

        // 4. legacy migration：worldEffectsApplied済みでstatus未記入の旧recordへcompletedを補記し、二重発火しない。
        resetRecord(record);
        record = progress.chapter(ChapterProgressData.CHAPTER01_CANONICAL);
        record.ending = ChapterProgressData.ENDING_FULL_MOON;
        record.binderName = "migration_fixture";
        record.worldEffectsApplied = true;
        record.setEffectFlag("farm_full", "built", true);
        record.setEffectInt("farm_full", "farm_schema_version", 2);
        record.setEffectFlag("rescuer_move", "completed", true);
        int chronicleBeforeMigration = com.understory.world.SharedChronicleData.get(server).entries().size();
        int reportsBeforeMigration = VillageReportData.get(server).entryCount();
        com.understory.chapter.effect.EndingEffectService.maintainChapter(server, chapter, record);
        boolean allCompleted = true;
        for (var effect : com.understory.chapter.effect.EndingEffectService.applicableEffects(chapter, record.ending)) {
            if (!"completed".equals(record.effectState(effect.id()).getString("status"))) {
                allCompleted = false;
            }
        }
        check.expect(allCompleted
                        && chronicleBeforeMigration == com.understory.world.SharedChronicleData.get(server).entries().size()
                        && reportsBeforeMigration == VillageReportData.get(server).entryCount()
                        && countEndingDisplays(level) == displaysBeforeResume,
                "effect lifecycle: legacy recordへ完了を補記するだけでeffectを再発火しない");

        resetRecord(record);
    }

    private static int countEndingDisplays(ServerLevel level) {
        return level.getEntitiesOfClass(SalvageObjectEntity.class,
                new AABB(-130, 40, -60, 430, 130, 130),
                entity -> entity.placementId() != null && entity.placementId().startsWith("chapter01_") && !entity.isRemoved()).size();
    }

    private static void verifyBooks(VerificationChecker check, MinecraftServer server, ServerPlayer binder,
                                    VerificationPlayers.CapturingPackets packets) {
        List<String> guide = VillageBookService.fallbackGuidebookPages(binder);
        check.expect(guide.stream().anyMatch(page -> page.contains("むらだより 第1号"))
                        && guide.stream().anyMatch(page -> page.contains("月の林のおじいさんが村に来てくれました——畑を開きます")),
                "拾得図鑑に村報第1号が正典の紙名・号・見出しで載る");
        check.expect(guide.stream().anyMatch(page -> page.contains("あっちの方角、紙と潮の匂いがするよ")),
                "拾得図鑑に読まれなかった港の予告頁が正典の語りで載る");
        check.expect(guide.stream().anyMatch(page -> page.contains("が綴じた結末")),
                "拾得図鑑に先着の結末記録が載る");
        check.expect(guide.stream().anyMatch(page -> page.contains("あんたは月を満ちさせた") || page.contains("あんたは新月を受け入れた")),
                "結末記録は正典の史記調を伴う");
        VillageBookService.openBulletinBoard(binder);
        OpenBookPayload board = packets.lastOpenBook();
        check.expect(board != null && board.pages().stream().anyMatch(page -> page.contains("むらだより 第1号"))
                        && board.pages().stream().anyMatch(page -> page.contains("月の林のおじいさんが村に来てくれました——畑を開きます")),
                "掲示板に村報第1号が正典の紙名・見出しで載る");
    }

    private static void resetRecord(ChapterProgressData.ChapterRecord record) {
        record.ending = "";
        record.binderUuid = "";
        record.binderName = "";
        record.boundAt = -1L;
        record.blackoutEndsAt = -1L;
        record.blackoutTicksRemaining = 0;
        record.worldEffectsApplied = false;
        record.clearEffectStatesForTest();
        record.witnessNames.clear();
    }

    private static SalvageObjectEntity findDisplay(ServerLevel level, String placementId) {
        return level.getEntitiesOfClass(SalvageObjectEntity.class,
                        new AABB(-130, 40, -60, 430, 130, 130),
                        entity -> placementId.equals(entity.placementId()) && !entity.isRemoved())
                .stream().findFirst().orElse(null);
    }

    private static Villager findElder(ServerLevel level) {
        for (Entity entity : level.getAllEntities()) {
            if (entity instanceof Villager villager && "moon_viewing_elder".equals(VillageNpcService.roleOf(villager)) && !villager.isRemoved()) {
                return villager;
            }
        }
        return null;
    }

    private record ElderSnapshot(double x, double y, double z, Set<String> tags) {
    }

    private static Map<UUID, ElderSnapshot> captureElders(ServerLevel level) {
        Map<UUID, ElderSnapshot> snapshots = new LinkedHashMap<>();
        for (Entity entity : level.getAllEntities()) {
            if (entity instanceof Villager villager && "moon_viewing_elder".equals(VillageNpcService.roleOf(villager))) {
                snapshots.put(villager.getUUID(), new ElderSnapshot(villager.getX(), villager.getY(), villager.getZ(), new HashSet<>(villager.getTags())));
            }
        }
        return snapshots;
    }

    private static void restoreElders(ServerLevel level, Map<UUID, ElderSnapshot> snapshots) {
        for (Entity entity : level.getAllEntities()) {
            if (!(entity instanceof Villager villager) || !"moon_viewing_elder".equals(VillageNpcService.roleOf(villager))) {
                continue;
            }
            ElderSnapshot snapshot = snapshots.get(villager.getUUID());
            if (snapshot == null) {
                villager.discard();
                continue;
            }
            villager.setPos(snapshot.x(), snapshot.y(), snapshot.z());
            for (String tag : Set.copyOf(villager.getTags())) {
                if (!snapshot.tags().contains(tag)) {
                    villager.removeTag(tag);
                }
            }
            for (String tag : snapshot.tags()) {
                villager.addTag(tag);
            }
        }
    }

    private static Set<UUID> captureEndingDisplays(ServerLevel level) {
        Set<UUID> ids = new HashSet<>();
        for (SalvageObjectEntity entity : level.getEntitiesOfClass(SalvageObjectEntity.class,
                new AABB(-140, 30, -220, 520, 140, 140))) {
            if (entity.placementId() != null && (entity.placementId().startsWith("chapter01_") || entity.placementId().startsWith("decor:chapter01_"))) {
                ids.add(entity.getUUID());
            }
        }
        return ids;
    }

    private static void restoreEndingDisplays(ServerLevel level, Set<UUID> before) {
        for (SalvageObjectEntity entity : level.getEntitiesOfClass(SalvageObjectEntity.class,
                new AABB(-140, 30, -220, 520, 140, 140))) {
            if (entity.placementId() != null && (entity.placementId().startsWith("chapter01_") || entity.placementId().startsWith("decor:chapter01_")) && !before.contains(entity.getUUID())) {
                entity.discard();
            }
        }
    }

    private static Map<BlockPos, VerificationWorld.BlockSnapshot> snapshotVs26Areas(ServerLevel level) {
        Map<BlockPos, VerificationWorld.BlockSnapshot> snapshots = new LinkedHashMap<>();
        BlockPos farm = driftAnchor("village_farm_expansion_plot").orElse(new BlockPos(-89, 64, 33));
        BlockPos orchard = moonAnchor("unwritten_orchard").orElse(new BlockPos(286, 66, 33));
        BlockPos hut = moonAnchor("moon_view_hut").orElse(new BlockPos(314, 65, 16));
        snapshots.putAll(VerificationWorld.snapshotBox(level, farm.offset(-6, -1, -5), farm.offset(6, 4, 5)));
        snapshots.putAll(VerificationWorld.snapshotBox(level, orchard.offset(-8, -1, -8), orchard.offset(8, 14, 8)));
        snapshots.putAll(VerificationWorld.snapshotBox(level, hut.offset(-3, -1, -3), hut.offset(3, 4, 3)));
        return snapshots;
    }

    private static Optional<BlockPos> driftAnchor(String name) {
        return anchor("drift_beach", name);
    }

    private static Optional<BlockPos> moonAnchor(String name) {
        return anchor("moon_forest", name);
    }

    private static Optional<BlockPos> anchor(String reef, String name) {
        ReefLayoutDefinition layout = UnderstoryContentManager.reefLayout(ResourceLocation.fromNamespaceAndPath("understory", reef));
        if (layout == null) {
            return Optional.empty();
        }
        LayoutAnchor anchor = layout.anchor(name);
        return anchor == null ? Optional.empty() : Optional.of(new BlockPos(anchor.position().x(), anchor.position().y(), anchor.position().z()));
    }


    private static int blackoutTicks() {
        var chapter = UnderstoryContentManager.chapter(ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, ChapterProgressData.CHAPTER01_CANONICAL));
        return chapter == null ? 200 : chapter.ending().map(e -> e.blackout().durationTicks()).orElse(200);
    }

    private static int fragmentTotal() {
        var chapter = UnderstoryContentManager.chapter(ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, ChapterProgressData.CHAPTER01_CANONICAL));
        return chapter == null ? 0 : chapter.ending().map(e -> e.fragmentCount()).orElse(0);
    }

    /** clientの正規flowどおり、開かれた画面のgenerationを読んで選択を送るtest helper。 */
    private static void selectEnding(ServerPlayer player, String choice) {
        long generation = ChapterProgressData.get(player.server).chapter(ChapterProgressData.CHAPTER01_CANONICAL).screenGeneration;
        ChapterEndingService.handleSelect(player, ChapterProgressData.CHAPTER01_CANONICAL, choice, generation);
    }
}
