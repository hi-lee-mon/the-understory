package com.understory.verify;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.understory.TheUnderstory;
import com.understory.chapter.ChapterProgressData;
import com.understory.item.UnderstoryDataComponents;
import com.understory.letter.LetterReplyData;
import com.understory.letter.LetterReplyService;
import com.understory.measurement.MeasurementService;
import com.understory.trashbin.L1TrashBinBlockEntity;
import com.understory.trashbin.L1TrashBinMenu;
import com.understory.trashbin.L1TrashBinService;
import com.understory.village.LighthouseKeeperService;
import com.understory.village.MoonForestContentService;
import com.understory.village.TwiceDiscardedData;
import com.understory.block.UnderstoryBlocks;
import com.understory.item.UnderstoryItems;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.TickTask;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.Filterable;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.WritableBookContent;
import net.minecraft.world.item.component.WrittenBookContent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

/**
 * VS-58：返信・誤配・遅れた返信。通常は時刻注入で30分/1日/FIFO/max10/保存圧縮を検え、
 * restart regressionではactive/terminal・scheduleDay・誤配抽選が保存復元されることを検える。
 * 実行：-Dunderstory.vs58verify=true
 */
public final class Vs58LetterReplyVerification {
    private static final String CH02 = "chapter02_unread_harbor";
    private static final long DAY = 86_400_000L;
    private static final long HALF_HOUR = 1_800_000L;
    private static final long T0 = 1_704_067_200_000L + 3_600_000L;
    private static final long T_OPEN = T0 + 2 * DAY;
    private static final long T_POST = T_OPEN + HALF_HOUR + 60_000L;
    private static final UUID MAIN = UUID.fromString("58585858-5858-4858-8858-585858585801");
    private static final UUID BATCH = UUID.fromString("58585858-5858-4858-8858-585858585802");
    private static final UUID SCHEDULE = UUID.fromString("58585858-5858-4858-8858-585858585803");
    private static final UUID PILEUP = UUID.fromString("58585858-5858-4858-8858-585858585804");
    private static final UUID COMPACTION = UUID.fromString("58585858-5858-4858-8858-585858585805");
    private static final UUID FULL_POST = UUID.fromString("58585858-5858-4858-8858-585858585806");
    private static final UUID RESTART = UUID.fromString("58585858-5858-4858-8858-585858585807");
    private static final UUID RESTART_PRE = UUID.fromString("58585858-5858-4858-8858-585858585808");
    private static final UUID PROBE = UUID.fromString("58585858-5858-4858-8858-585858585809");

    private static final BlockPos MAIN_BIN = new BlockPos(20, 80, 20);
    private static final BlockPos BATCH_BIN = new BlockPos(24, 80, 20);
    private static final BlockPos SCHEDULE_BIN = new BlockPos(28, 80, 20);
    private static final BlockPos PILEUP_BIN = new BlockPos(32, 80, 20);
    private static final BlockPos COMPACTION_BIN = new BlockPos(36, 80, 20);
    private static final BlockPos FULL_BIN = new BlockPos(40, 80, 20);
    private static final BlockPos RESTART_BIN = new BlockPos(44, 80, 20);
    private static final BlockPos PROBE_BIN = new BlockPos(48, 80, 20);
    private static final BlockPos CAP_BIN = new BlockPos(52, 80, 20);

    private Vs58LetterReplyVerification() {
    }

    public static void onServerStarted(ServerStartedEvent event) {
        if (!Boolean.parseBoolean(System.getProperty("understory.vs58verify", "false"))) {
            return;
        }
        MinecraftServer server = event.getServer();
        server.tell(new TickTask(server.getTickCount() + 1, () -> new Run(server).run()));
    }

    private static final class Run {
        private final MinecraftServer server;
        private final ServerLevel level;
        private final VerificationChecker check = new VerificationChecker("VS-58", VerificationChecker.Style.LABEL_THEN_STATUS_ERROR);
        private final boolean restartPhase;
        private final boolean restartFirstPhase;

        private Run(MinecraftServer server) {
            this.server = server;
            this.level = server.overworld();
            this.restartPhase = "restart".equals(System.getProperty("understory.restartRegressionPhase", ""));
            this.restartFirstPhase = "first".equals(System.getProperty("understory.restartRegressionPhase", ""));
        }

        private void run() {
            try {
                if (restartPhase) {
                    verifyRestartPersistence();
                } else if (restartFirstPhase) {
                    writeRestartFixture();
                } else {
                    verifyNormal();
                }
            } catch (Exception exception) {
                check.fail++;
                TheUnderstory.LOGGER.error("[VS-58] 検証で例外: FAIL", exception);
            }
            check.finish("vs58");
        }

        private void verifyNormal() {
            LetterReplyData data = LetterReplyData.get(server);
            verifyStaticAndPrivacySchema(data);

            ServerPlayer probe = player(PROBE, "vs58_probe");
            L1TrashBinBlockEntity probeBin = placeBin(PROBE_BIN, probe);
            verifyEligibilityAndDiscardCapture(probe, probeBin, data);

            ServerPlayer main = player(MAIN, "vs58_main");
            level.addNewPlayer(main);
            VerificationPlayers.CapturingPackets packets = VerificationPlayers.CapturingPackets.install(server, main);
            startMeasurementSession(main);
            L1TrashBinBlockEntity mainBin = placeBin(MAIN_BIN, main);
            LetterReplyService.recordPostedLetter(main, writable("最初の手紙"), T0);

            ServerPlayer batchPlayer = player(BATCH, "vs58_batch");
            L1TrashBinBlockEntity batchBin = placeBin(BATCH_BIN, batchPlayer);
            for (int i = 0; i < 11; i++) {
                LetterReplyService.recordPostedLetter(batchPlayer, writable("救出前の手紙" + i), T0 + i);
            }

            ServerPlayer fullPlayer = player(FULL_POST, "vs58_full");
            L1TrashBinBlockEntity fullBin = placeBin(FULL_BIN, fullPlayer);
            LetterReplyService.recordPostedLetter(fullPlayer, writable("満杯ポストへの返信"), T0);

            check.expect(LetterReplyService.tryDeliverOnOpen(main, mainBin, T0 + HALF_HOUR + 1).deliveredCount() == 0
                            && mainBin.postItemCount() == 0,
                    "救出前の投函は手紙屋開放前に返信へ化けない");
            String aura = packets.lastSystemChatContent();
            check.expect("——どこかで、読まれている気配がする。".equals(aura),
                    "救出前の返信待ちではTX-VIL-LET06の1行目から気配を返す");
            LetterReplyService.tryDeliverOnOpen(main, mainBin, T0 + HALF_HOUR + 2);
            String auraSecond = packets.lastSystemChatContent();
            LetterReplyService.tryDeliverOnOpen(main, mainBin, T0 + HALF_HOUR + 3);
            check.expect("返事は、まだ来ない。でも、箱の底はあたたかい。".equals(auraSecond)
                            && "手紙は届いた——読む側は、まだいない。".equals(packets.lastSystemChatContent()),
                    "TX-VIL-LET06の気配行はownerごとに3行巡回する");

            markOfficeOpen(T_OPEN);
            LetterReplyService.DeliveryResult first = LetterReplyService.tryDeliverOnOpen(main, mainBin, T_OPEN + HALF_HOUR + 1);
            check.expect(first.deliveredCount() == 1 && first.misdeliveredCount() == 0 && mainBin.postItemCount() == 1,
                    "救出前投函は手紙屋開放後の初回開封で返信1通になる");
            ItemStack firstReply = mainBin.getItem(0);
            check.expect("読みました。届きました。　あんたが書いた『最初の手紙』を、読みました。　返事を書くのは、はじめてです。"
                            .equals(writtenPage(firstReply)),
                    "初返信はTX-VIL-LET01の固定templateへquoteを埋める");

            LetterReplyService.DeliveryResult batch = LetterReplyService.tryDeliverOnOpen(batchPlayer, batchBin, T_OPEN + HALF_HOUR + 1);
            check.expect(batch.deliveredCount() == 10 && batchBin.postItemCount() == 10
                            && activeCount(data, BATCH) == 1,
                    "救出前11通のうち初回はmax10まで届き11通目はactiveへ残る");
            LetterReplyService.tryDeliverOnOpen(batchPlayer, batchBin, T_OPEN + DAY + HALF_HOUR + 1);
            check.expect(batchBin.postItemCount() == 11 && activeCount(data, BATCH) == 0,
                    "救出前11通目は翌epoch dayのFIFOで届く");

            for (int slot = 0; slot < fullBin.getContainerSize(); slot++) {
                fullBin.setItem(slot, new ItemStack(Items.PAPER));
            }
            check.expect(LetterReplyService.tryDeliverOnOpen(fullPlayer, fullBin, T_OPEN + HALF_HOUR + 1).deliveredCount() == 0
                            && activeCount(data, FULL_POST) == 1,
                    "満杯ポストでは返信を落とさずqueuedのまま残す");
            fullBin.setItem(17, ItemStack.EMPTY);
            check.expect(LetterReplyService.tryDeliverOnOpen(fullPlayer, fullBin, T_OPEN + HALF_HOUR + 2).deliveredCount() == 1
                            && activeCount(data, FULL_POST) == 0,
                    "満杯ポストへ空きができた開封で残りを補完配送する");

            verifyDailyFifo(data);
            verifyPileupAndCompaction(data);
            verifyMisdelivery(main, mainBin, data);
            verifyMeasurementRows(main);
        }

        private void verifyStaticAndPrivacySchema(LetterReplyData data) {
            check.expect(data.schemaVersion() == LetterReplyData.CURRENT_SCHEMA_VERSION,
                    "LetterReplyDataがschema_version 1を宣言する");
            L1TrashBinBlockEntity sizingBin = new L1TrashBinBlockEntity(MAIN_BIN, UnderstoryBlocks.L1_TRASH_BIN.get().defaultBlockState());
            check.expect(sizingBin.getContainerSize() == 18,
                    "L1ポストは9x2へ拡張され空ポストへ10通入る物理容量を持つ");
            UUID emptyOwner = UUID.fromString("58585858-5858-4858-8858-585858585898");
            sizingBin.setOwner(emptyOwner, "vs58_empty");
            LetterReplyService.tryDeliverOnOpen(player(emptyOwner, "vs58_empty"), sizingBin, T_POST);
            check.expect(data.ownerSummary(emptyOwner) == null,
                    "返信のない開封ではowner summaryの空行を保存台帳へ作らない");
            ServerPlayer menuPlayer = player(UUID.fromString("58585858-5858-4858-8858-585858585899"), "vs58_menu");
            L1TrashBinMenu menu = new L1TrashBinMenu(0, menuPlayer.getInventory(), sizingBin);
            check.expect(menu.slots.size() == 54 && !menu.slots.getFirst().mayPlace(new ItemStack(Items.DIRT)),
                    "9x2 menuはpost18+player36のindex構成でpost入力禁止を保つ");
            for (int slot = 0; slot < 9; slot++) {
                sizingBin.setItem(slot, new ItemStack(Items.PAPER));
            }
            CompoundTag legacyNineSlotSave = sizingBin.saveCustomOnly(level.registryAccess());
            if (legacyNineSlotSave.contains("Size")) {
                legacyNineSlotSave.putInt("Size", 9);
            }
            L1TrashBinBlockEntity migrated = new L1TrashBinBlockEntity(MAIN_BIN, sizingBin.getBlockState());
            migrated.loadCustomOnly(legacyNineSlotSave, level.registryAccess());
            check.expect(migrated.getContainerSize() == 18 && migrated.getItem(0).is(Items.PAPER)
                            && migrated.getItem(8).is(Items.PAPER) && migrated.getItem(9).isEmpty(),
                    "旧9slotポストの保存内容は先頭9slotを保ったまま9x2へ移行される");
            check.expect("読みました。届きました。　あんたが書いた『引用』を、読みました。　返事を書くのは、はじめてです。"
                            .equals(writtenPage(replyTemplateProbe("引用", 0)))
                            && "『引用』と書いてくれましたね。——届いています。".equals(writtenPage(replyTemplateProbe("引用", 1)))
                            && "読みました。読む側も、ここにいます。".equals(writtenPage(replyTemplateProbe("引用", 2)))
                            && "あんたの手紙の字は、あんたの字だ。覚えました。".equals(writtenPage(replyTemplateProbe("引用", 3))),
                    "TX-VIL-LET01の返信templateは初回固定後に4種巡回する");

            long misdelivered = 0;
            long rare = 0;
            for (long id = 1; id <= 2000; id++) {
                LetterReplyService.MisdeliveryDecision decision = LetterReplyService.decideMisdelivery(
                        id, MAIN, "distribution-" + id);
                if (decision.variant() >= 0) {
                    misdelivered++;
                    if (decision.variant() >= 4) {
                        rare++;
                    }
                }
            }
            check.expect(misdelivered >= 65 && misdelivered <= 135,
                    "誤配抽選は2000件固定seedで5%周辺へ収束する count=" + misdelivered);
            check.expect(rare >= 2 && rare <= 25,
                    "誤配6variantのうち稀少2variantは約10%の範囲へ出る rare=" + rare + " total=" + misdelivered);
        }

        private void verifyEligibilityAndDiscardCapture(ServerPlayer probe, L1TrashBinBlockEntity probeBin, LetterReplyData data) {
            check.expect(!LetterReplyService.isReplyEligibleLetter(writable("")),
                    "空のwritable bookは返信対象から外れる");
            check.expect(!LetterReplyService.isReplyEligibleLetter(written("", "")),
                    "空のwritten bookは返信対象から外れる");
            check.expect(LetterReplyService.isReplyEligibleLetter(written("題", "本文")),
                    "本文のあるsigned written bookは返信対象になる");

            int before = recordsForOwner(data, PROBE).size();
            LetterReplyService.recordPostedLetter(probe, written("署名済み題名", "署名済み本文"), T0);
            List<LetterReplyData.ReplyRecord> signedRecords = recordsForOwner(data, PROBE);
            check.expect(!signedRecords.isEmpty() && "署名済み本文".equals(signedRecords.getLast().quote)
                            && "署名済み題名".equals(signedRecords.getLast().title)
                            && "vs58_author".equals(signedRecords.getLast().signature),
                    "signed bookのquoteは題名でなく最初の非空pageから取り題名/署名を別列へ残す");

            ItemStack stackedLetters = written("束ねた手紙", "束ねた本文");
            stackedLetters.setCount(2);
            int beforeStack = recordsForOwner(data, PROBE).size();
            LetterReplyService.recordPostedLetter(probe, stackedLetters, T0);
            check.expect(recordsForOwner(data, PROBE).size() == beforeStack + 2,
                    "stack済みwritten bookは1個ごと独立した返信recordになる");

            String secretTail = "SECRET_TAIL_SHOULD_NOT_SAVE";
            ItemStack posted = writable("これは検証用の長い手紙です。前28字だけが引用され、" + secretTail);
            L1TrashBinService.discard(probe, probeBin, posted);
            List<LetterReplyData.ReplyRecord> records = recordsForOwner(data, PROBE);
            check.expect(records.size() == before + 4,
                    "個人L1への記入済み本投入が返信台帳へ記録される");
            if (!records.isEmpty()) {
                LetterReplyData.ReplyRecord record = records.getLast();
                check.expect(record.quote.length() <= 28 && record.quote.endsWith("……") && !record.quote.contains(secretTail)
                                && !record.fingerprint.isBlank() && record.owner.equals(PROBE),
                        "active recordはowner UUID・省略記号つき28字以内quote・fingerprintを持ち本文末尾を保存しない");
            }
            CompoundTag serialized = data.save(new CompoundTag(), server.registryAccess());
            check.expect(!serialized.toString().contains(secretTail),
                    "保存schemaへ返信本文全文を残さない");
        }

        private void verifyDailyFifo(LetterReplyData data) {
            ServerPlayer player = player(SCHEDULE, "vs58_schedule");
            L1TrashBinBlockEntity bin = placeBin(SCHEDULE_BIN, player);
            for (int i = 0; i < 3; i++) {
                LetterReplyService.recordPostedLetter(player, writable("同日追加" + i), T_POST + i * 1000L);
            }
            check.expect(LetterReplyService.tryDeliverOnOpen(player, bin, T_POST + HALF_HOUR).deliveredCount() == 1
                            && bin.postItemCount() == 1,
                    "30分経過後はその日の1往復目だけ届く");
            check.expect(LetterReplyService.tryDeliverOnOpen(player, bin, T_POST + HALF_HOUR + 3_600_000L).deliveredCount() == 0
                            && bin.postItemCount() == 1,
                    "同日追加投函は同日へ繰り上がらない");
            check.expect(LetterReplyService.tryDeliverOnOpen(player, bin, T_POST + DAY + HALF_HOUR).deliveredCount() == 1
                            && bin.postItemCount() == 2,
                    "同日2通目は翌epoch dayのFIFOで届く");
            check.expect(LetterReplyService.tryDeliverOnOpen(player, bin, T_POST + 2 * DAY + HALF_HOUR).deliveredCount() == 1
                            && bin.postItemCount() == 3 && activeCount(data, SCHEDULE) == 0,
                    "同日3通目はさらに翌epoch dayで届く");
        }

        private void verifyPileupAndCompaction(LetterReplyData data) {
            ServerPlayer pileupPlayer = player(PILEUP, "vs58_pileup");
            L1TrashBinBlockEntity pileupBin = placeBin(PILEUP_BIN, pileupPlayer);
            LetterReplyService.recordPostedLetter(pileupPlayer, writable("未開封1"), T_POST);
            LetterReplyService.recordPostedLetter(pileupPlayer, writable("未開封2"), T_POST + 1000L);
            check.expect(LetterReplyService.tryDeliverOnOpen(pileupPlayer, pileupBin, T_POST + 3 * DAY).deliveredCount() == 2
                            && pileupBin.postItemCount() == 2,
                    "開かなかった過去分はschedule day順のまままとめて積み上がる");

            ServerPlayer compactionPlayer = player(COMPACTION, "vs58_compact");
            L1TrashBinBlockEntity compactionBin = placeBin(COMPACTION_BIN, compactionPlayer);
            for (int i = 0; i < 33; i++) {
                LetterReplyService.recordPostedLetter(compactionPlayer, writable("圧縮確認" + i), T_POST + i * 1000L);
            }
            long afterAllDays = T_POST + 40 * DAY;
            int first = LetterReplyService.tryDeliverOnOpen(compactionPlayer, compactionBin, afterAllDays).deliveredCount();
            clearPost(compactionBin);
            int second = LetterReplyService.tryDeliverOnOpen(compactionPlayer, compactionBin, afterAllDays + 1).deliveredCount();
            LetterReplyData.OwnerSummary summary = data.ownerSummary(COMPACTION);
            check.expect(first >= 18 && first < 33 && first + second == 33 && activeCount(data, COMPACTION) == 0,
                    "33件のFIFO返信はポスト容量内の複数回開封で全件配送できる first=" + first + " second=" + second);
            check.expect(terminalCount(data, COMPACTION) == 32 && summary != null
                            && summary.deliveredTotal + summary.misdeliveredTotal == 33,
                    "terminal recordはownerごと最新32件へ圧縮しdelivered/misdelivered累計は欠損しない");

            UUID capOwner = UUID.fromString("58585858-5858-4858-8858-585858585810");
            ServerPlayer capPlayer = player(capOwner, "vs58_cap");
            for (int i = 0; i < 65; i++) {
                LetterReplyService.recordPostedLetter(capPlayer, writable("active上限" + i), T_POST + i);
            }
            LetterReplyData.OwnerSummary capSummary = data.ownerSummary(capOwner);
            check.expect(activeCount(data, capOwner) == 64 && terminalRecordsForOwner(data, capOwner).size() == 1
                            && "expired".equals(terminalRecordsForOwner(data, capOwner).getFirst().terminalState)
                            && capSummary != null && capSummary.expiredTotal == 1
                            && activeRecordsForOwner(data, capOwner).stream().anyMatch(record -> "active上限0".equals(record.quote)),
                    "active 64件/ownerを超えた新規投函は古い返信を押し出さずexpiredへ落とす");

            L1TrashBinBlockEntity capBin = placeBin(CAP_BIN, capPlayer);
            long capDeliveryTime = T_POST + 63 * DAY + HALF_HOUR;
            for (int round = 0; round < 4; round++) {
                LetterReplyService.tryDeliverOnOpen(capPlayer, capBin, capDeliveryTime + round);
                clearPost(capBin);
            }
            LetterReplyService.recordPostedLetter(capPlayer, writable("expired後の新規投函"), capDeliveryTime + 10);
            List<LetterReplyData.ReplyRecord> capActive = activeRecordsForOwner(data, capOwner);
            long expectedNextDay = Math.floorDiv(T_POST, DAY) + 64;
            check.expect(capActive.size() == 1 && capActive.getFirst().scheduleDay == expectedNextDay,
                    "active上限でexpiredへ落ちた投函は1日/FIFOのschedule dayを消費しない");
        }

        private void verifyMisdelivery(ServerPlayer main, L1TrashBinBlockEntity mainBin, LetterReplyData data) {
            ItemStack candidate = findMisdeliveredCandidate(data, main.getUUID());
            long beforeTerminal = terminalCount(data, MAIN);
            LetterReplyService.PostedLetterResult posted = LetterReplyService.recordPostedLetter(main, candidate, T_POST);
            check.expect(posted.accepted() && data.activeRecords().stream()
                            .anyMatch(record -> record.id == posted.recordId() && record.misdeliveryVariant >= 0),
                    "誤配抽選はrecord idを含む決定論seedで投函時に保存される");
            LetterReplyService.DeliveryResult result = LetterReplyService.tryDeliverOnOpen(main, mainBin, T_POST + HALF_HOUR);
            check.expect(result.deliveredCount() == 1 && result.misdeliveredCount() == 1,
                    "誤配はrestartなしの配送で振り直されず誤配の手紙として届く");
            ItemStack misdelivered = null;
            int slot = -1;
            for (int i = 0; i < mainBin.getContainerSize(); i++) {
                ItemStack item = mainBin.getItem(i);
                if (item.has(UnderstoryDataComponents.MISDELIVERED_LETTER.get())) {
                    misdelivered = item.copy();
                    slot = i;
                    break;
                }
            }
            check.expect(misdelivered != null && isMisdeliveryLine(writtenPage(misdelivered)),
                    "誤配の本文はTX-VIL-LET02の6variantだけを使う");
            check.expect(terminalCount(data, MAIN) == beforeTerminal + 1,
                    "誤配はdeliveredではなくmisdelivered terminalとして別記録になる");
            if (misdelivered != null && slot >= 0) {
                mainBin.setItem(slot, ItemStack.EMPTY);
                int recordsBefore = TwiceDiscardedData.get(server).records().size();
                main.setItemInHand(InteractionHand.MAIN_HAND, misdelivered);
                MoonForestContentService.acceptTwiceDiscarded(main, InteractionHand.MAIN_HAND);
                List<TwiceDiscardedData.Record> records = TwiceDiscardedData.get(server).records();
                check.expect(records.size() == recordsBefore + 1
                                && "misdelivered_letter".equals(records.getLast().sourceKind()),
                        "誤配の二度棄てはmisdelivered_letter source kindで区別される");
            }
        }

        private void writeRestartFixture() {
            LetterReplyData data = LetterReplyData.get(server);
            ServerPlayer prePlayer = player(RESTART_PRE, "vs58_restart_pre");
            LetterReplyService.recordPostedLetter(prePlayer, writable("再起跨ぎの救出前"), T0);
            markOfficeOpen(T_OPEN);

            ServerPlayer player = player(RESTART, "vs58_restart");
            placeBin(RESTART_BIN, player);
            LetterReplyService.recordPostedLetter(player, writable("再起動の1通目"), T_POST);
            LetterReplyService.recordPostedLetter(player, writable("再起動の2通目"), T_POST + 1000L);
            L1TrashBinBlockEntity bin = (L1TrashBinBlockEntity) level.getBlockEntity(RESTART_BIN);
            int delivered = LetterReplyService.tryDeliverOnOpen(player, bin, T_POST + HALF_HOUR).deliveredCount();
            check.expect(delivered == 1 && terminalCount(data, RESTART) == 1 && activeCount(data, RESTART) == 1,
                    "restart fixtureはterminal1件と翌日active1件を保存する");
            check.expect(recordsForOwner(data, RESTART_PRE).size() == 1,
                    "restart fixtureは救出前active1件を保存する");
        }

        private void verifyRestartPersistence() {
            LetterReplyData data = LetterReplyData.get(server);
            List<LetterReplyData.ReplyRecord> active = activeRecordsForOwner(data, RESTART);
            List<LetterReplyData.TerminalRecord> terminal = terminalRecordsForOwner(data, RESTART);
            check.expect(terminal.size() == 1 && "delivered".equals(terminal.getFirst().terminalState)
                            && "再起動の1通目".equals(terminal.getFirst().quote),
                    "restart後もterminal状態と28字quoteを保持する");
            check.expect(active.size() == 1 && "再起動の2通目".equals(active.getFirst().quote)
                            && active.getFirst().scheduleDay != Long.MIN_VALUE,
                    "restart後も翌日FIFOのactive状態とscheduleDayを保持する");
            if (!active.isEmpty()) {
                LetterReplyData.ReplyRecord record = active.getFirst();
                LetterReplyService.MisdeliveryDecision recomputed = LetterReplyService.decideMisdelivery(
                        record.id, record.owner, record.fingerprint);
                check.expect(record.misdeliveryRoll == recomputed.roll() && record.misdeliveryVariant == recomputed.variant(),
                        "restart後も誤配抽選roll/variantが保存値として一致する");
            }
            check.expect(activeRecordsForOwner(data, RESTART_PRE).size() == 1
                            && activeRecordsForOwner(data, RESTART_PRE).getFirst().rescueBatch,
                    "restart後も救出前返信のbatch属性を保持する");

            ServerPlayer player = player(RESTART, "vs58_restart");
            L1TrashBinBlockEntity bin = level.getBlockEntity(RESTART_BIN) instanceof L1TrashBinBlockEntity found ? found : null;
            check.expect(bin != null && bin.ownerUuid().map(RESTART::equals).orElse(false) && bin.getContainerSize() == 18,
                    "restart後も所有者付き9x2ポストを復元する");
            if (bin != null) {
                int delivered = LetterReplyService.tryDeliverOnOpen(player, bin, T_POST + DAY + HALF_HOUR).deliveredCount();
                check.expect(delivered == 1 && bin.postItemCount() >= 1 && activeCount(data, RESTART) == 0,
                        "restart後の開封で残りの翌日FIFO返信を配送できる");
            }
        }

        private void markOfficeOpen(long openedAt) {
            ChapterProgressData.ChapterRecord record = ChapterProgressData.get(server).chapter(CH02);
            record.effectStateForWrite(LighthouseKeeperService.OFFICE_OPEN_EFFECT_ID).putString("status", "completed");
            ChapterProgressData.get(server).markDirty();
            LetterReplyService.onLetterOfficeOpened(server, openedAt);
        }

        private ServerPlayer player(UUID uuid, String name) {
            return VerificationPlayers.realPlayer(level, uuid, name);
        }

        private L1TrashBinBlockEntity placeBin(BlockPos pos, ServerPlayer player) {
            level.setBlock(pos, UnderstoryBlocks.L1_TRASH_BIN.get().defaultBlockState(), 3);
            UnderstoryBlocks.L1_TRASH_BIN.get().setPlacedBy(level, pos, level.getBlockState(pos), player,
                    new ItemStack(UnderstoryItems.L1_TRASH_BIN_ITEM.get()));
            return (L1TrashBinBlockEntity) level.getBlockEntity(pos);
        }

        private static ItemStack writable(String text) {
            ItemStack stack = new ItemStack(Items.WRITABLE_BOOK);
            List<Filterable<String>> pages = text.isEmpty() ? List.of() : List.of(Filterable.passThrough(text));
            stack.set(DataComponents.WRITABLE_BOOK_CONTENT, new WritableBookContent(pages));
            return stack;
        }

        private static ItemStack written(String title, String text) {
            ItemStack stack = new ItemStack(Items.WRITTEN_BOOK);
            List<Filterable<Component>> pages = text.isEmpty() ? List.of() : List.of(Filterable.passThrough(Component.literal(text)));
            stack.set(DataComponents.WRITTEN_BOOK_CONTENT, new WrittenBookContent(
                    Filterable.passThrough(title), "vs58_author", 0, pages, true));
            return stack;
        }

        private static ItemStack replyTemplateProbe(String quote, int template) {
            LetterReplyData.ReplyRecord record = new LetterReplyData.ReplyRecord();
            record.quote = quote;
            return LetterReplyService.createReplyItem(record, template);
        }

        private static String writtenPage(ItemStack stack) {
            WrittenBookContent content = stack.get(DataComponents.WRITTEN_BOOK_CONTENT);
            if (content == null || content.pages().isEmpty()) {
                return "";
            }
            return content.pages().getFirst().raw().getString();
        }

        private static boolean isMisdeliveryLine(String page) {
            return List.of(
                    "町はずれのおばさんへ——米と種籾を頼む。魚はまだある。",
                    "宿屋の女将さんへ——風呂はもう洗ってある。湯も張った。",
                    "宛名『みんなへ』——祭り、やってます。来てほしい。",
                    "『摘みに来る人』へ——実は、まだかたいです。",
                    "宛名『集める者』へ——もう、集めるのはやめてほしい。",
                    "宛名『奥の王』へ——返事は来ていない。"
            ).contains(page);
        }

        private static List<LetterReplyData.ReplyRecord> recordsForOwner(LetterReplyData data, UUID owner) {
            return activeRecordsForOwner(data, owner);
        }

        private static List<LetterReplyData.ReplyRecord> activeRecordsForOwner(LetterReplyData data, UUID owner) {
            List<LetterReplyData.ReplyRecord> result = new ArrayList<>();
            for (LetterReplyData.ReplyRecord record : data.activeRecords()) {
                if (owner.equals(record.owner)) {
                    result.add(record);
                }
            }
            return result;
        }

        private static List<LetterReplyData.TerminalRecord> terminalRecordsForOwner(LetterReplyData data, UUID owner) {
            List<LetterReplyData.TerminalRecord> result = new ArrayList<>();
            for (LetterReplyData.TerminalRecord record : data.terminalRecords()) {
                if (owner.equals(record.owner)) {
                    result.add(record);
                }
            }
            return result;
        }

        private static int activeCount(LetterReplyData data, UUID owner) {
            return activeRecordsForOwner(data, owner).size();
        }

        private static int terminalCount(LetterReplyData data, UUID owner) {
            return terminalRecordsForOwner(data, owner).size();
        }

        private static void clearPost(L1TrashBinBlockEntity bin) {
            for (int slot = 0; slot < bin.getContainerSize(); slot++) {
                bin.setItem(slot, ItemStack.EMPTY);
            }
        }

        private static ItemStack findMisdeliveredCandidate(LetterReplyData data, UUID owner) {
            long recordId = data.peekNextRecordId();
            for (int i = 0; i < 2000; i++) {
                String text = "誤配候補" + i;
                String fingerprint = sha256("minecraft:writable_book\n\n\n" + text + "\n");
                if (LetterReplyService.decideMisdelivery(recordId, owner, fingerprint).variant() >= 0) {
                    return writable(text);
                }
            }
            throw new IllegalStateException("決定論seed内で誤配候補を見つけられませんでした");
        }

        private static String sha256(String value) {
            try {
                return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                        .digest(value.getBytes(StandardCharsets.UTF_8)));
            } catch (java.security.NoSuchAlgorithmException e) {
                throw new IllegalStateException(e);
            }
        }

        private void startMeasurementSession(ServerPlayer player) {
            MeasurementService service = MeasurementService.of(server);
            if (!service.isActive()) {
                return;
            }
            net.neoforged.neoforge.network.registration.ChannelAttributes.getOrCreateAdHocChannels(player.connection.getConnection())
                    .add(com.understory.network.MeasurementControlPayload.TYPE.id());
            service.handlePlayerLogin(player);
            service.handleClientHello(player,
                    new com.understory.network.MeasurementClientHelloPayload("unknown", "", 8, false, "not_implemented", false));
        }

        private void verifyMeasurementRows(ServerPlayer player) {
            MeasurementService service = MeasurementService.of(server);
            if (!service.isActive()) {
                check.expect(true, "measurement無効buildではC2-07 measurement行検査をskipする");
                return;
            }
            check.expect(service.awaitQuiescence(5000), "measurement writerがquiescentになる");
            Path path = service.outputDirectory().resolve(service.sessionFileName(player));
            List<JsonObject> rows = new ArrayList<>();
            try {
                for (String line : Files.readAllLines(path)) {
                    if (!line.isBlank()) {
                        rows.add(JsonParser.parseString(line).getAsJsonObject());
                    }
                }
            } catch (java.io.IOException e) {
                check.expect(false, "measurement JSONLを読める");
                return;
            }
            boolean first = rows.stream().anyMatch(row -> "moment.fired".equals(row.get("event").getAsString())
                    && "M-02-15".equals(row.getAsJsonObject("data").get("moment_id").getAsString()));
            boolean misdelivery = rows.stream().anyMatch(row -> "moment.fired".equals(row.get("event").getAsString())
                    && "M-02-16".equals(row.getAsJsonObject("data").get("moment_id").getAsString()));
            check.expect(first, "M-02-15初返信measurementが個人へ1度発火する");
            check.expect(misdelivery, "M-02-16誤配measurementが個人へ発火する");
            boolean leaked = rows.stream().anyMatch(row -> row.toString().contains("最初の手紙")
                    || row.toString().contains("誤配候補") || row.toString().contains(MAIN.toString()));
            check.expect(!leaked, "measurement JSONLへquote/本文/owner UUIDを書かない");
        }
    }
}
