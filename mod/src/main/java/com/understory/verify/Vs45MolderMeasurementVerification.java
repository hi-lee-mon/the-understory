package com.understory.verify;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.understory.TheUnderstory;
import com.understory.attachment.PlayerDiscards;
import com.understory.attachment.PlayerMeasurementState;
import com.understory.attachment.PlayerMolderState;
import com.understory.attachment.UnderstoryAttachments;
import com.understory.item.OriginData;
import com.understory.item.UnderstoryDataComponents;
import com.understory.item.UnderstoryItems;
import com.understory.measurement.MeasurementEvents;
import com.understory.measurement.MeasurementService;
import com.understory.molder.MolderEconomyService;
import com.understory.network.MeasurementClientHelloPayload;
import com.understory.network.MeasurementControlPayload;
import com.understory.transfer.CarrySchema;
import com.understory.worldgen.UnderstoryLevelStems;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.BundleContents;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.registration.ChannelAttributes;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** HG-0107f/VS-45：没腐度・放置逓増・携行品没腐化の実発火fixture。 */
public final class Vs45MolderMeasurementVerification {
    private static final UUID PLAYER_A = UUID.fromString("6b233d15-69d0-36f1-a912-cc37b55c0000");
    private static boolean tickStarted;

    private Vs45MolderMeasurementVerification() {
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        if (!Boolean.parseBoolean(System.getProperty("understory.vs45verify", "false")) || tickStarted) {
            return;
        }
        if (event.getServer().getTickCount() < 20) {
            return;
        }
        tickStarted = true;
        runVerification(event.getServer());
    }

    private static void runVerification(MinecraftServer server) {
        VerificationChecker check = new VerificationChecker("VS45", VerificationChecker.Style.LABEL_THEN_STATUS_ERROR);
        MeasurementService service = MeasurementService.of(server);
        if (!service.isActive()) {
            check.expect(server.getCommands().getDispatcher().getRoot().getChild("understory_measure") == null,
                    "measurement inactive時はmolder fixtureを起動しない");
            check.finish("vs45");
            return;
        }

        ServerPlayer player = null;
        PlayerMeasurementState measurementBefore = null;
        PlayerDiscards discardsBefore = null;
        PlayerMolderState molderBefore = null;
        try {
            ServerLevel country = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
            player = VerificationPlayers.realPlayer(country, PLAYER_A, "molder_case");
            measurementBefore = player.getData(UnderstoryAttachments.PLAYER_MEASUREMENT.get());
            discardsBefore = player.getData(UnderstoryAttachments.PLAYER_DISCARDS.get());
            molderBefore = player.getData(UnderstoryAttachments.PLAYER_MOLDER.get());
            ChannelAttributes.getOrCreateAdHocChannels(player.connection.getConnection()).add(MeasurementControlPayload.TYPE.id());
            service.handlePlayerLogin(player);
            service.handleClientHello(player, new MeasurementClientHelloPayload("unknown", "", 8, false, "not_implemented", false));

            verifyChapterClearRows(player);
            verifyThresholdEffects(player);
            verifyIdleTicks(player);
            verifyVillageCause(player);
            verifyItemDecay(check, player);

            verifyRows(check, service, player);
        } catch (Exception e) {
            check.expect(false, "VS45 fixtureで例外が発生しない");
            TheUnderstory.LOGGER.error("[VS-45] fixture exception", e);
        } finally {
            if (player != null) {
                if (measurementBefore != null) {
                    player.setData(UnderstoryAttachments.PLAYER_MEASUREMENT.get(), measurementBefore);
                }
                if (discardsBefore != null) {
                    player.setData(UnderstoryAttachments.PLAYER_DISCARDS.get(), discardsBefore);
                }
                if (molderBefore != null) {
                    player.setData(UnderstoryAttachments.PLAYER_MOLDER.get(), molderBefore);
                }
                player.discard();
                VerificationWorld.deleteTemporaryPlayerFiles(server, player);
            }
        }
        check.finish("vs45");
    }

    private static void verifyChapterClearRows(ServerPlayer player) {
        resetPersonal(player);
        MolderEconomyService.setDegree(player, 8);
        MolderEconomyService.applyChapterClearRecovery(player, com.understory.chapter.ChapterProgressData.CHAPTER01_CANONICAL);
        MolderEconomyService.applyChapterClearRecovery(player, com.understory.chapter.ChapterProgressData.CHAPTER01_CANONICAL);

        resetPersonal(player);
        MolderEconomyService.setDegree(player, 2);
        MolderEconomyService.applyChapterClearRecovery(player, com.understory.chapter.ChapterProgressData.CHAPTER01_CANONICAL);
    }

    private static void verifyThresholdEffects(ServerPlayer player) {
        resetPersonal(player);
        for (int i = 0; i < 8; i++) {
            MolderEconomyService.onCountryDeath(player);
        }
        for (int i = 0; i < 8; i++) {
            MolderEconomyService.applyContributionRecovery(player);
        }
    }

    private static void verifyIdleTicks(ServerPlayer player) {
        resetPersonal(player);
        long now = System.currentTimeMillis();
        player.setData(UnderstoryAttachments.PLAYER_MOLDER.get(),
                PlayerMolderState.EMPTY.withAbsenceClock(true, now - 18L * 86_400_000L - 1000L, 0));
        MolderEconomyService.setDegree(player, 9);
        MolderEconomyService.evaluateAbsence(player, now);
    }

    private static void verifyVillageCause(ServerPlayer player) {
        resetPersonal(player);
        MolderEconomyService.setDegree(player, 6);
        player.moveTo(-78.5D, 66.0D, 8.5D, 0.0F, 0.0F);
        MolderEconomyService.simulateVillageStay(player, 12_000);
    }

    private static void verifyItemDecay(VerificationChecker check, ServerPlayer player) {
        resetPersonal(player);
        MolderEconomyService.setDegree(player, 5);
        player.getInventory().setItem(0, pouchWithSalvage(player, 10));
        MolderEconomyService.simulateCountryStayForItems(player, 24_000);
        int contaminated = countDynamicMold(CarrySchema.containedItems(player.getInventory().getItem(0)));
        check.expect(contaminated == 1,
                "decay fixture: 10個の未登録拾得物から1個が実際に没腐化する contaminated=" + contaminated);

        resetPersonal(player);
        MolderEconomyService.setDegree(player, 5);
        player.getInventory().setItem(0, pouchWithSalvage(player, 1));
        MolderEconomyService.simulateCountryStayForItems(player, 24_000);
        int nonFired = countDynamicMold(CarrySchema.containedItems(player.getInventory().getItem(0)));
        check.expect(nonFired == 0,
                "decay fixture: 確率ロール非発火の1個対象は没腐化しない nonFired=" + nonFired);
    }

    private static ItemStack pouchWithSalvage(ServerPlayer player, int count) {
        ItemStack salvage = new ItemStack(Items.FLINT, count);
        salvage.set(UnderstoryDataComponents.ORIGIN.get(),
                OriginData.of(player.getUUID(), player.getGameProfile().getName(), "検証", "がらくた", "未加工"));
        ItemStack pouch = new ItemStack(UnderstoryItems.SALVAGE_POUCH.get());
        pouch.set(DataComponents.BUNDLE_CONTENTS, new BundleContents(List.of(salvage)));
        return pouch;
    }

    private static int countDynamicMold(List<ItemStack> stacks) {
        int count = 0;
        for (ItemStack stack : stacks) {
            if (Boolean.TRUE.equals(stack.get(UnderstoryDataComponents.MOLD_CONTAMINATED_DYNAMIC.get()))) {
                count += stack.getCount();
            }
            count += countDynamicMold(CarrySchema.containedItems(stack));
        }
        return count;
    }

    private static void resetPersonal(ServerPlayer player) {
        player.setData(UnderstoryAttachments.PLAYER_DISCARDS.get(), PlayerDiscards.EMPTY);
        player.setData(UnderstoryAttachments.PLAYER_MOLDER.get(), PlayerMolderState.EMPTY);
        player.getInventory().clearContent();
        player.containerMenu.setCarried(ItemStack.EMPTY);
        for (int slot = 0; slot < player.inventoryMenu.getCraftSlots().getContainerSize(); slot++) {
            player.inventoryMenu.getCraftSlots().setItem(slot, ItemStack.EMPTY);
        }
    }

    private static void verifyRows(VerificationChecker check, MeasurementService service, ServerPlayer player) {
        check.expect(service.awaitQuiescence(5000), "writer quiescent before molder row assertions");
        Path path = service.outputDirectory().resolve(service.sessionFileName(player));
        List<JsonObject> rows = readRows(path);

        check.expect(hasMolderValue(rows, "rescue", -3, 5, -3)
                        && hasMolderValue(rows, "bind", -2, 3, -2),
                "章クリア-5はrescue -3とbind -2の2行へ分解される");
        check.expect(hasClampedMolderValue(rows, "rescue", -3, 0, -2, -2)
                        && hasClampedMolderValue(rows, "bind", -2, 0, 0, -2),
                "clampされた章クリアでも名目deltaと実変化・合計変化が分かる");
        check.expect(countCause(rows, "rescue") == 2 && countCause(rows, "bind") == 2,
                "章クリア回復は一度だけ適用され、二度目の呼び出しで増えない");

        check.expect(hasEffect(rows, "enemy_strength", "up", 3)
                        && hasEffect(rows, "decay", "up", 5)
                        && hasEffect(rows, "resident_hostility", "up", 8)
                        && hasEffect(rows, "enemy_strength", "down", 3)
                        && hasEffect(rows, "decay", "down", 5)
                        && hasEffect(rows, "resident_hostility", "down", 8),
                "閾値3/5/8の上向き/下向き跨ぎで実装済み効果だけが出る");
        check.expect(hasEffectAction(rows, "enemy_strength", "changed", "up", 5)
                        && hasEffectAction(rows, "decay", "changed", "up", 8)
                        && hasEffectAction(rows, "discard_distortion", "changed", "up", 8)
                        && rows.stream().noneMatch(row -> MeasurementEvents.MOLDER_EFFECT.equals(event(row))
                        && "removed".equals(dataString(row, "action")) && intData(row, "threshold") == 8
                        && (hasEffectType(row, "decay") || hasEffectType(row, "enemy_strength")
                        || hasEffectType(row, "discard_distortion"))),
                "深腐帯の強さ変更を、効果全体の解除へ偽装しない");
        check.expect(rows.stream().anyMatch(row -> MeasurementEvents.MOLDER_EFFECT.equals(event(row))
                        && hasEffectType(row, "enemy_strength")
                        && intData(row, "threshold") == 5
                        && doubleData(row, "scrap_spirit_approach_range_multiplier_before") == 1.0D
                        && doubleData(row, "scrap_spirit_approach_range_multiplier_after") == 1.3D
                        && doubleData(row, "waiting_beast_charge_damage_bonus_before") == 0.0D
                        && doubleData(row, "waiting_beast_charge_damage_bonus_after") == 1.0D)
                        && rows.stream().anyMatch(row -> MeasurementEvents.MOLDER_EFFECT.equals(event(row))
                        && hasEffectType(row, "resident_hostility")
                        && "reef_resident_pick".equals(dataString(row, "scope"))),
                "実装済みの敵行動係数と住人敵対化の限定対象を嘘なく残す");
        check.expect(rows.stream().noneMatch(row -> MeasurementEvents.MOLDER_EFFECT.equals(event(row))
                        && (hasEffectType(row, "discard_remnant") || hasEffectType(row, "ambient_molder_bed")
                        || hasEffectType(row, "resident_favor_reduction") || hasEffectType(row, "mold_compass")
                        || hasEffectType(row, "discard_edge_loss"))),
                "未実装のmolder効果を捏造しない");

        List<JsonObject> idleRows = rows.stream()
                .filter(row -> MeasurementEvents.IDLE_TICK.equals(event(row))
                        || (MeasurementEvents.MOLDER_VALUE.equals(event(row)) && "idle".equals(dataString(row, "cause"))))
                .toList();
        boolean alternating = idleRows.size() == 8;
        for (int i = 0; alternating && i < idleRows.size(); i++) {
            alternating = MeasurementEvents.IDLE_TICK.equals(event(idleRows.get(i))) == (i % 2 == 0);
        }
        check.expect(alternating
                        && count(rows, MeasurementEvents.IDLE_TICK) == 4
                        && countCause(rows, "idle") == 4
                        && hasData(rows, MeasurementEvents.IDLE_TICK, "interval", "7d")
                        && hasData(rows, MeasurementEvents.IDLE_TICK, "interval", "5d")
                        && countData(rows, MeasurementEvents.IDLE_TICK, "interval", "3d") == 2
                        && hasData(rows, MeasurementEvents.IDLE_TICK, "absence_days", 7)
                        && hasData(rows, MeasurementEvents.IDLE_TICK, "absence_days", 12)
                        && hasData(rows, MeasurementEvents.IDLE_TICK, "absence_days", 15)
                        && hasData(rows, MeasurementEvents.IDLE_TICK, "absence_days", 18),
                "複数閾値の一括通過でもidle.tickとmolder.valueが時系列どおり各閾値ごとに出る");
        long clampedIdle = rows.stream()
                .filter(row -> MeasurementEvents.MOLDER_VALUE.equals(event(row))
                        && "idle".equals(dataString(row, "cause"))
                        && intData(row, "delta") == 1
                        && intData(row, "actual_delta") == 0
                        && row.getAsJsonObject("data").get("clamped").getAsBoolean())
                .count();
        check.expect(clampedIdle == 3
                        && rows.stream().noneMatch(row -> MeasurementEvents.MOLDER_VALUE.equals(event(row))
                        && "idle".equals(dataString(row, "cause"))
                        && row.getAsJsonObject("data").has("clamped_total_delta")),
                "放置tickのclampでも名目deltaと実変化を区別し、複合cause専用の合計変化を混入しない");
        check.expect(countCause(rows, "death") == 8
                        && countCause(rows, "contribution") == 8
                        && countCause(rows, "village") == 1,
                "death/contribution/villageもcause付きで出る");

        check.expect(count(rows, MeasurementEvents.ITEM_DECAY) == 1
                        && hasData(rows, MeasurementEvents.ITEM_DECAY, "item_id", "minecraft:flint")
                        && hasData(rows, MeasurementEvents.ITEM_DECAY, "count", 1)
                        && hasData(rows, MeasurementEvents.ITEM_DECAY, "decay_rate_percent", 10)
                        && hasData(rows, MeasurementEvents.ITEM_DECAY, "cause", "country_stay"),
                "item.decayは実適用1件だけ出て、確率ロール非発火を発火扱いしない");
        check.expect(rows.stream().noneMatch(row -> row.toString().contains(PLAYER_A.toString())),
                "molder rowsへraw UUIDを書かない");
    }

    private static List<JsonObject> readRows(Path path) {
        try {
            if (!Files.exists(path)) {
                return List.of();
            }
            List<JsonObject> rows = new ArrayList<>();
            for (String line : Files.readAllLines(path, StandardCharsets.UTF_8)) {
                if (!line.isBlank()) {
                    rows.add(JsonParser.parseString(line).getAsJsonObject());
                }
            }
            return rows;
        } catch (IOException e) {
            throw new IllegalStateException("measurement rows read", e);
        }
    }

    private static String event(JsonObject row) {
        return row.get("event").getAsString();
    }

    private static String dataString(JsonObject row, String key) {
        JsonObject data = row.getAsJsonObject("data");
        return data != null && data.has(key) && !data.get(key).isJsonNull() ? data.get(key).getAsString() : null;
    }

    private static long count(List<JsonObject> rows, String event) {
        return rows.stream().filter(row -> event.equals(event(row))).count();
    }

    private static long countCause(List<JsonObject> rows, String cause) {
        return rows.stream().filter(row -> MeasurementEvents.MOLDER_VALUE.equals(event(row))
                && cause.equals(dataString(row, "cause"))).count();
    }

    private static long countData(List<JsonObject> rows, String event, String key, String value) {
        return rows.stream().filter(row -> event.equals(event(row)) && value.equals(dataString(row, key))).count();
    }

    private static boolean hasData(List<JsonObject> rows, String event, String key, String value) {
        return rows.stream().anyMatch(row -> event.equals(event(row)) && value.equals(dataString(row, key)));
    }

    private static boolean hasData(List<JsonObject> rows, String event, String key, int value) {
        return rows.stream().anyMatch(row -> event.equals(event(row))
                && row.getAsJsonObject("data").has(key)
                && row.getAsJsonObject("data").get(key).getAsInt() == value);
    }

    private static boolean hasMolderValue(List<JsonObject> rows, String cause, int delta, int value, int actualDelta) {
        return rows.stream().anyMatch(row -> MeasurementEvents.MOLDER_VALUE.equals(event(row))
                && cause.equals(dataString(row, "cause"))
                && intData(row, "delta") == delta
                && intData(row, "value") == value
                && intData(row, "actual_delta") == actualDelta);
    }

    private static boolean hasClampedMolderValue(List<JsonObject> rows, String cause, int delta, int value,
                                                 int actualDelta, int clampedTotalDelta) {
        return rows.stream().anyMatch(row -> MeasurementEvents.MOLDER_VALUE.equals(event(row))
                && cause.equals(dataString(row, "cause"))
                && intData(row, "delta") == delta
                && intData(row, "value") == value
                && intData(row, "actual_delta") == actualDelta
                && intData(row, "clamped_total_delta") == clampedTotalDelta
                && row.getAsJsonObject("data").get("clamped").getAsBoolean());
    }

    private static boolean hasEffect(List<JsonObject> rows, String effectType, String direction, int threshold) {
        return rows.stream().anyMatch(row -> MeasurementEvents.MOLDER_EFFECT.equals(event(row))
                && effectType.equals(dataString(row, "effect_type"))
                && direction.equals(dataString(row, "direction"))
                && intData(row, "threshold") == threshold);
    }

    private static boolean hasEffectAction(List<JsonObject> rows, String effectType, String action, String direction, int threshold) {
        return rows.stream().anyMatch(row -> MeasurementEvents.MOLDER_EFFECT.equals(event(row))
                && effectType.equals(dataString(row, "effect_type"))
                && action.equals(dataString(row, "action"))
                && direction.equals(dataString(row, "direction"))
                && intData(row, "threshold") == threshold);
    }

    private static boolean hasEffectType(JsonObject row, String effectType) {
        return effectType.equals(dataString(row, "effect_type"));
    }

    private static double doubleData(JsonObject row, String key) {
        JsonObject data = row.getAsJsonObject("data");
        return data != null && data.has(key) && !data.get(key).isJsonNull() ? data.get(key).getAsDouble() : Double.NaN;
    }

    private static int intData(JsonObject row, String key) {
        JsonObject data = row.getAsJsonObject("data");
        return data != null && data.has(key) && !data.get(key).isJsonNull() ? data.get(key).getAsInt() : Integer.MIN_VALUE;
    }
}
