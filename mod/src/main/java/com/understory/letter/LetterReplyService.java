package com.understory.letter;

import com.understory.item.UnderstoryDataComponents;
import com.understory.trashbin.L1TrashBinBlockEntity;
import com.understory.village.LighthouseKeeperService;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.StringUtil;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.server.network.Filterable;
import net.minecraft.world.item.component.WritableBookContent;
import net.minecraft.world.item.component.WrittenBookContent;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** C2-07：手紙投函の記録、30分/1日/FIFO配送、誤配、救出前の遅れた返信を司る。 */
public final class LetterReplyService {
    private static final long THIRTY_MINUTES_MILLIS = 30L * 60L * 1000L;
    private static final long DAY_MILLIS = 24L * 60L * 60L * 1000L;
    private static final int MAX_ACTIVE_PER_OWNER = 64;
    private static final int MAX_TERMINAL_ROWS_PER_OWNER = 32;
    private static final int MAX_RESCUE_BATCH = 10;
    private static final int QUOTE_LIMIT = 28;

    private static final String[] REPLY_LINES = {
            "読みました。届きました。　あんたが書いた『◯◯』を、読みました。　返事を書くのは、はじめてです。",
            "『◯◯』と書いてくれましたね。——届いています。",
            "読みました。読む側も、ここにいます。",
            "あんたの手紙の字は、あんたの字だ。覚えました。"
    };
    private static final String[] MISDELIVERY_LINES = {
            "町はずれのおばさんへ——米と種籾を頼む。魚はまだある。",
            "宿屋の女将さんへ——風呂はもう洗ってある。湯も張った。",
            "宛名『みんなへ』——祭り、やってます。来てほしい。",
            "『摘みに来る人』へ——実は、まだかたいです。",
            "宛名『集める者』へ——もう、集めるのはやめてほしい。",
            "宛名『奥の王』へ——返事は来ていない。"
    };
    private static final String[] AURA_LINES = {
            "——どこかで、読まれている気配がする。",
            "返事は、まだ来ない。でも、箱の底はあたたかい。",
            "手紙は届いた——読む側は、まだいない。"
    };

    public record PostedLetterResult(long recordId, String status, boolean accepted) {
    }

    public record DeliveryResult(int deliveredCount, int misdeliveredCount) {
        static final DeliveryResult NONE = new DeliveryResult(0, 0);
    }

    public record MisdeliveryDecision(int roll, int variant) {
    }

    private record LetterMetadata(
            String itemId,
            String title,
            String signature,
            String quote,
            String fingerprint) {
    }

    private LetterReplyService() {
    }

    /** 記入済みの本だけを返信対象にする。署名の有無ではなく、本文があるかを見る。 */
    public static boolean isReplyEligibleLetter(ItemStack stack) {
        if (stack.is(Items.WRITABLE_BOOK)) {
            WritableBookContent content = stack.get(DataComponents.WRITABLE_BOOK_CONTENT);
            return content != null && content.getPages(true).anyMatch(page -> !page.isBlank());
        }
        if (stack.is(Items.WRITTEN_BOOK)) {
            WrittenBookContent content = stack.get(DataComponents.WRITTEN_BOOK_CONTENT);
            return content != null && content.pages().stream()
                    .map(page -> page.raw().getString())
                    .anyMatch(page -> !StringUtil.isBlank(page));
        }
        return false;
    }

    public static PostedLetterResult recordPostedLetter(ServerPlayer player, ItemStack stack) {
        return recordPostedLetter(player, stack, System.currentTimeMillis());
    }

    /** 検証ではepoch millisを注入し、本番では現実時計を使う。 */
    public static PostedLetterResult recordPostedLetter(ServerPlayer player, ItemStack stack, long nowEpochMillis) {
        if (stack.getCount() > 1) {
            PostedLetterResult first = new PostedLetterResult(0, "", false);
            for (int i = 0; i < stack.getCount(); i++) {
                PostedLetterResult current = recordPostedLetter(player, stack.copyWithCount(1), nowEpochMillis);
                if (!first.accepted()) {
                    first = current;
                }
            }
            return first;
        }
        if (!isReplyEligibleLetter(stack)) {
            return new PostedLetterResult(0, "", false);
        }
        MinecraftServer server = player.getServer();
        LetterReplyData data = LetterReplyData.get(server);
        LetterMetadata metadata = metadata(stack).orElse(null);
        if (metadata == null) {
            return new PostedLetterResult(0, "", false);
        }
        LetterReplyData.OwnerSummary summary = data.owner(player.getUUID());
        LetterReplyData.ReplyRecord record = new LetterReplyData.ReplyRecord();
        record.id = data.allocateRecordId();
        record.owner = player.getUUID();
        record.postedEpoch = nowEpochMillis;
        record.itemId = metadata.itemId();
        record.title = metadata.title();
        record.signature = metadata.signature();
        record.quote = metadata.quote();
        record.fingerprint = metadata.fingerprint();
        record.postedBeforeRescue = !LighthouseKeeperService.officeOpened(server);
        record.dueEpoch = nowEpochMillis + THIRTY_MINUTES_MILLIS;
        MisdeliveryDecision misdelivery = decideMisdelivery(record.id, record.owner, record.fingerprint);
        record.misdeliveryRoll = misdelivery.roll();
        record.misdeliveryVariant = misdelivery.variant();
        if (record.postedBeforeRescue) {
            record.scheduleDay = Long.MIN_VALUE;
        } else {
            record.scheduleDay = nextScheduleDay(summary, epochDay(record.dueEpoch));
        }
        if (activeCount(data, player.getUUID()) >= MAX_ACTIVE_PER_OWNER) {
            terminalizeNewExpired(data, summary, record, nowEpochMillis);
            data.setDirty();
            return new PostedLetterResult(record.id, LetterReplyData.STATUS_EXPIRED, true);
        }
        if (!record.postedBeforeRescue) {
            commitScheduleDay(summary, record.scheduleDay);
        }
        record.status = statusFor(record, server, nowEpochMillis);
        data.putActive(record);
        data.setDirty();
        return new PostedLetterResult(record.id, record.status, true);
    }

    /** 手紙屋開放時に、救出前投函のまとめ着弾対象と溢れ分の翌日FIFOを確定する。 */
    public static void onLetterOfficeOpened(MinecraftServer server) {
        onLetterOfficeOpened(server, System.currentTimeMillis());
    }

    public static void onLetterOfficeOpened(MinecraftServer server, long openedEpochMillis) {
        LetterReplyData data = LetterReplyData.get(server);
        for (UUID owner : ownersWithActive(data)) {
            initializeRescueSchedules(data, data.owner(owner), openedEpochMillis);
        }
        data.setDirty();
    }

    public static DeliveryResult tryDeliverOnOpen(ServerPlayer player, L1TrashBinBlockEntity bin) {
        return tryDeliverOnOpen(player, bin, System.currentTimeMillis());
    }

    /** 本人のL1ポストを開いた時だけ配送する。ポストへ入った分だけterminalへ進める。 */
    public static DeliveryResult tryDeliverOnOpen(ServerPlayer player, L1TrashBinBlockEntity bin, long nowEpochMillis) {
        if (bin.ownerUuid().isEmpty() || !bin.ownerUuid().orElseThrow().equals(player.getUUID())) {
            return DeliveryResult.NONE;
        }
        MinecraftServer server = player.getServer();
        LetterReplyData data = LetterReplyData.get(server);
        boolean hasActiveRecord = false;
        for (LetterReplyData.ReplyRecord copy : data.activeRecords()) {
            if (player.getUUID().equals(copy.owner)) {
                hasActiveRecord = true;
                break;
            }
        }
        if (!hasActiveRecord) {
            return DeliveryResult.NONE;
        }
        LetterReplyData.OwnerSummary summary = data.owner(player.getUUID());
        refreshOwner(data, summary, server, nowEpochMillis);

        int delivered = 0;
        int misdelivered = 0;
        List<LetterReplyData.ReplyRecord> queued = new ArrayList<>();
        for (LetterReplyData.ReplyRecord copy : data.activeRecords()) {
            if (!player.getUUID().equals(copy.owner) || !LetterReplyData.STATUS_QUEUED.equals(copy.status)) {
                continue;
            }
            LetterReplyData.ReplyRecord mutable = data.mutableActive(copy.id);
            if (mutable != null) {
                queued.add(mutable);
            }
        }
        queued.sort(Comparator.comparingLong(record -> record.id));
        for (LetterReplyData.ReplyRecord record : queued) {
            boolean misdelivery = record.misdeliveryVariant >= 0;
            int replyTemplate = misdelivery ? -1 : summary.normalRepliesDelivered % REPLY_LINES.length;
            ItemStack reply = createReplyItem(record, replyTemplate);
            int inserted = bin.addPostItem(reply);
            if (inserted < 1) {
                break;
            }
            terminalizeDelivered(data, summary, record, nowEpochMillis, replyTemplate);
            delivered++;
            if (misdelivery) {
                misdelivered++;
                com.understory.measurement.MeasurementGameplayService.fireMomentsForHook(player, "chapter02_misdelivered_letter_received");
            } else {
                if (summary.normalRepliesDelivered == 1) {
                    com.understory.measurement.MeasurementGameplayService.fireMomentsForHook(player, "chapter02_first_reply_received");
                }
            }
        }
        if (delivered > 0) {
            data.setDirty();
            return new DeliveryResult(delivered, misdelivered);
        }

        if (!LighthouseKeeperService.officeOpened(server) && hasWaitingRescueLetter(data, player.getUUID())) {
            String line = AURA_LINES[Math.floorMod(summary.auraIndex, AURA_LINES.length)];
            player.sendSystemMessage(Component.literal(line));
            summary.auraIndex = Math.floorMod(summary.auraIndex + 1, AURA_LINES.length);
            data.setDirty();
        }
        return DeliveryResult.NONE;
    }

    /** 誤配抽選はrecord idを含む決定論seedで行う。同文の手紙でも投函ごとに独立し、restartで振り直されない。 */
    public static MisdeliveryDecision decideMisdelivery(long recordId, UUID owner, String fingerprint) {
        long seed = owner.getMostSignificantBits() ^ Long.rotateLeft(owner.getLeastSignificantBits(), 17)
                ^ Long.rotateLeft(recordId, 29) ^ fingerprint.hashCode();
        long mixed = mix(seed);
        int roll = positiveMod(mixed, 10_000);
        if (roll >= 500) {
            return new MisdeliveryDecision(roll, -1);
        }
        long variantSeed = mix(mixed ^ 0x63b7d3d1d5a69d95L);
        int variantRoll = positiveMod(variantSeed, 10_000);
        int variant;
        if (variantRoll < 9_000) {
            variant = positiveMod(variantSeed >>> 17, 4);
        } else {
            variant = 4 + positiveMod(variantSeed >>> 23, 2);
        }
        return new MisdeliveryDecision(roll, variant);
    }

    public static ItemStack createReplyItem(LetterReplyData.ReplyRecord record, int replyTemplate) {
        boolean misdelivery = record.misdeliveryVariant >= 0;
        String title = misdelivery ? "誤配の手紙" : "灯台守からの返信";
        String body;
        if (misdelivery) {
            body = MISDELIVERY_LINES[record.misdeliveryVariant];
        } else {
            body = REPLY_LINES[Math.floorMod(replyTemplate, REPLY_LINES.length)].replace("◯◯", record.quote);
        }
        ItemStack stack = new ItemStack(Items.WRITTEN_BOOK);
        stack.set(DataComponents.CUSTOM_NAME, Component.literal(title));
        stack.set(UnderstoryDataComponents.REPLY_LETTER.get(), true);
        stack.set(DataComponents.WRITTEN_BOOK_CONTENT, new WrittenBookContent(
                Filterable.passThrough(title),
                LighthouseKeeperService.DISPLAY_NAME,
                0,
                List.of(Filterable.passThrough(Component.literal(body))),
                true));
        if (misdelivery) {
            stack.set(UnderstoryDataComponents.MISDELIVERED_LETTER.get(), true);
        }
        return stack;
    }

    static boolean hasWaitingRescueLetter(LetterReplyData data, UUID owner) {
        for (LetterReplyData.ReplyRecord record : data.activeRecords()) {
            if (owner.equals(record.owner) && LetterReplyData.STATUS_WAITING_RESCUE.equals(record.status)) {
                return true;
            }
        }
        return false;
    }

    private static void refreshOwner(LetterReplyData data, LetterReplyData.OwnerSummary summary,
                                     MinecraftServer server, long nowEpochMillis) {
        if (LighthouseKeeperService.officeOpened(server) && !summary.rescueScheduleInitialized) {
            initializeRescueSchedules(data, summary, nowEpochMillis);
        }
        for (LetterReplyData.ReplyRecord copy : data.activeRecords()) {
            if (!summary.owner.equals(copy.owner)) {
                continue;
            }
            LetterReplyData.ReplyRecord mutable = data.mutableActive(copy.id);
            if (mutable != null) {
                mutable.status = statusFor(mutable, server, nowEpochMillis);
            }
        }
    }

    private static void initializeRescueSchedules(LetterReplyData data, LetterReplyData.OwnerSummary summary, long openedEpochMillis) {
        List<LetterReplyData.ReplyRecord> preRescue = new ArrayList<>();
        for (LetterReplyData.ReplyRecord copy : data.activeRecords()) {
            if (summary.owner.equals(copy.owner) && copy.postedBeforeRescue) {
                LetterReplyData.ReplyRecord mutable = data.mutableActive(copy.id);
                if (mutable != null) {
                    preRescue.add(mutable);
                }
            }
        }
        preRescue.sort(Comparator.comparingLong(record -> record.id));
        int batchSlots = Math.max(0, MAX_RESCUE_BATCH - summary.rescueBatchDelivered);
        int batchAssigned = 0;
        long firstOverflowDay = epochDay(openedEpochMillis) + 1;
        for (LetterReplyData.ReplyRecord record : preRescue) {
            if (batchAssigned < batchSlots) {
                record.rescueBatch = true;
                batchAssigned++;
            } else if (!record.rescueBatch && record.scheduleDay == Long.MIN_VALUE) {
                record.scheduleDay = assignScheduleDay(summary, firstOverflowDay);
            }
        }
        summary.rescueScheduleInitialized = true;
    }

    private static String statusFor(LetterReplyData.ReplyRecord record, MinecraftServer server, long nowEpochMillis) {
        if (record.postedBeforeRescue && !LighthouseKeeperService.officeOpened(server)) {
            return LetterReplyData.STATUS_WAITING_RESCUE;
        }
        if (nowEpochMillis < record.dueEpoch) {
            return LetterReplyData.STATUS_WAITING_DUE;
        }
        if (record.rescueBatch) {
            return LetterReplyData.STATUS_QUEUED;
        }
        if (record.scheduleDay != Long.MIN_VALUE && epochDay(nowEpochMillis) >= record.scheduleDay) {
            return LetterReplyData.STATUS_QUEUED;
        }
        return LetterReplyData.STATUS_WAITING_DUE;
    }

    private static void terminalizeDelivered(LetterReplyData data, LetterReplyData.OwnerSummary summary,
                                             LetterReplyData.ReplyRecord active, long terminalEpoch, int replyTemplate) {
        LetterReplyData.ReplyRecord removed = data.removeActive(active.id);
        if (removed == null) {
            return;
        }
        boolean misdelivery = removed.misdeliveryVariant >= 0;
        LetterReplyData.TerminalRecord terminal = new LetterReplyData.TerminalRecord();
        terminal.id = removed.id;
        terminal.owner = removed.owner;
        terminal.terminalState = misdelivery ? LetterReplyData.STATUS_MISDELIVERED : LetterReplyData.STATUS_DELIVERED;
        terminal.terminalEpoch = terminalEpoch;
        terminal.itemId = removed.itemId;
        terminal.title = removed.title;
        terminal.quote = removed.quote;
        terminal.fingerprint = removed.fingerprint;
        terminal.rescueBatch = removed.rescueBatch;
        terminal.misdeliveryVariant = removed.misdeliveryVariant;
        terminal.replyTemplate = replyTemplate;
        data.putTerminal(terminal);
        if (misdelivery) {
            summary.misdeliveredTotal++;
        } else {
            summary.deliveredTotal++;
            summary.normalRepliesDelivered++;
        }
        if (removed.rescueBatch) {
            summary.rescueBatchDelivered++;
        }
        compactTerminal(data, summary.owner);
    }

    private static void terminalizeNewExpired(LetterReplyData data, LetterReplyData.OwnerSummary summary,
                                              LetterReplyData.ReplyRecord active, long terminalEpoch) {
        LetterReplyData.TerminalRecord terminal = new LetterReplyData.TerminalRecord();
        terminal.id = active.id;
        terminal.owner = active.owner;
        terminal.terminalState = LetterReplyData.STATUS_EXPIRED;
        terminal.terminalEpoch = terminalEpoch;
        terminal.itemId = active.itemId;
        terminal.title = active.title;
        terminal.quote = active.quote;
        terminal.fingerprint = active.fingerprint;
        terminal.rescueBatch = active.rescueBatch;
        terminal.misdeliveryVariant = active.misdeliveryVariant;
        data.putTerminal(terminal);
        summary.expiredTotal++;
        compactTerminal(data, summary.owner);
    }

    private static void compactTerminal(LetterReplyData data, UUID owner) {
        while (terminalCount(data, owner) > MAX_TERMINAL_ROWS_PER_OWNER) {
            long oldest = Long.MAX_VALUE;
            for (LetterReplyData.TerminalRecord record : data.terminalRecords()) {
                if (owner.equals(record.owner)) {
                    oldest = Math.min(oldest, record.id);
                }
            }
            if (oldest == Long.MAX_VALUE) {
                return;
            }
            data.removeTerminal(oldest);
        }
    }

    private static int activeCount(LetterReplyData data, UUID owner) {
        int count = 0;
        for (LetterReplyData.ReplyRecord record : data.activeRecords()) {
            if (owner.equals(record.owner)) {
                count++;
            }
        }
        return count;
    }

    private static int terminalCount(LetterReplyData data, UUID owner) {
        int count = 0;
        for (LetterReplyData.TerminalRecord record : data.terminalRecords()) {
            if (owner.equals(record.owner)) {
                count++;
            }
        }
        return count;
    }

    private static List<UUID> ownersWithActive(LetterReplyData data) {
        List<UUID> owners = new ArrayList<>();
        for (LetterReplyData.ReplyRecord record : data.activeRecords()) {
            if (!owners.contains(record.owner)) {
                owners.add(record.owner);
            }
        }
        return owners;
    }

    private static long nextScheduleDay(LetterReplyData.OwnerSummary summary, long earliestDay) {
        if (summary.lastScheduledDay == Long.MIN_VALUE || summary.lastScheduledDay < earliestDay) {
            return earliestDay;
        }
        return summary.lastScheduledDay + 1;
    }

    private static void commitScheduleDay(LetterReplyData.OwnerSummary summary, long day) {
        summary.lastScheduledDay = Math.max(summary.lastScheduledDay, day);
    }

    private static long assignScheduleDay(LetterReplyData.OwnerSummary summary, long earliestDay) {
        long day = nextScheduleDay(summary, earliestDay);
        commitScheduleDay(summary, day);
        return day;
    }

    private static long epochDay(long epochMillis) {
        return Math.floorDiv(epochMillis, DAY_MILLIS);
    }

    private static Optional<LetterMetadata> metadata(ItemStack stack) {
        String itemId = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
        String title = "";
        String signature = "";
        List<String> pages = new ArrayList<>();
        if (stack.is(Items.WRITABLE_BOOK)) {
            WritableBookContent content = stack.get(DataComponents.WRITABLE_BOOK_CONTENT);
            if (content == null) {
                return Optional.empty();
            }
            content.getPages(true).forEach(pages::add);
            Component customName = stack.get(DataComponents.CUSTOM_NAME);
            title = customName == null ? "" : customName.getString();
        } else if (stack.is(Items.WRITTEN_BOOK)) {
            WrittenBookContent content = stack.get(DataComponents.WRITTEN_BOOK_CONTENT);
            if (content == null) {
                return Optional.empty();
            }
            title = content.title().raw();
            signature = content.author();
            for (Filterable<Component> page : content.pages()) {
                pages.add(page.raw().getString());
            }
        } else {
            return Optional.empty();
        }
        String firstPage = pages.stream().filter(page -> !StringUtil.isBlank(page)).findFirst().orElse("");
        String quote = abbreviate(firstPage, QUOTE_LIMIT);
        StringBuilder canonical = new StringBuilder(itemId).append('\n')
                .append(title).append('\n')
                .append(signature).append('\n');
        for (String page : pages) {
            canonical.append(page).append('\n');
        }
        return Optional.of(new LetterMetadata(itemId, title, signature, quote, sha256(canonical.toString())));
    }

    private static String abbreviate(String value, int limit) {
        String normalized = value == null ? "" : value.replace('\n', ' ').replace('\r', ' ').trim();
        if (normalized.codePointCount(0, normalized.length()) <= limit) {
            return normalized;
        }
        int end = normalized.offsetByCodePoints(0, Math.max(0, limit - 2));
        return normalized.substring(0, end) + "……";
    }

    private static String sha256(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256が利用できません", e);
        }
    }

    private static long mix(long value) {
        value ^= value >>> 33;
        value *= 0xff51afd7ed558ccdL;
        value ^= value >>> 33;
        value *= 0xc4ceb9fe1a85ec53L;
        value ^= value >>> 33;
        return value;
    }

    private static int positiveMod(long value, int divisor) {
        return (int) Math.floorMod(value, divisor);
    }
}
