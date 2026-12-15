package com.understory.molder;

import com.understory.attachment.PlayerDiscards;
import com.understory.attachment.PlayerMolderState;
import com.understory.attachment.UnderstoryAttachments;
import com.understory.item.UnderstoryDataComponents;
import com.understory.measurement.MeasurementGameplayService;
import com.understory.transfer.CarrySchema;
import com.understory.worldgen.UnderstoryLevelStems;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.BundleContents;
import net.minecraft.world.item.component.ItemContainerContents;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** S2-02：個人没腐度の増減・閾値演出・携行品没腐化。数値正本は PlayerDiscards、時計は PLAYER_MOLDER。 */
public final class MolderEconomyService {
    private static final long DAY_MS = 86_400_000L;
    private static final int[] ABSENCE_THRESHOLDS_DAYS = {7, 12, 15, 18};
    private static final int VILLAGE_RECOVERY_TICKS = 12_000;
    private static final int ITEM_MOLDER_INTERVAL_TICKS = 24_000;
    private static final BlockPos VILLAGE_CENTER = new BlockPos(-78, 65, 8);
    private static final double VILLAGE_RADIUS_SQR = 30.0D * 30.0D;

    private MolderEconomyService() {
    }

    public static int degree(ServerPlayer player) {
        return player.getData(UnderstoryAttachments.PLAYER_DISCARDS.get()).molderDegree();
    }

    public static PlayerMolderState meta(ServerPlayer player) {
        return player.getData(UnderstoryAttachments.PLAYER_MOLDER.get());
    }

    private static void putMeta(ServerPlayer player, PlayerMolderState meta) {
        player.setData(UnderstoryAttachments.PLAYER_MOLDER.get(), meta);
    }

    /** 検証セットアップ用の無cause代入。実gameplayの増減は必ずcause付きAPIを通す。 */
    public static void setDegree(ServerPlayer player, int value) {
        applyDegreeValue(player, value, null, 0, true);
    }

    // docs/63 S-4：個人没腐度の上昇率係数（SERVER config）。度は整数なので、
    // 係数を掛けた端数はserver内でcarryし、再起動を跨ぐcarryは持たない（上昇causeは稀な行事であり、
    // 端数の損失は1度未満に限定される）。回復（負のdelta）へは掛けない——ペナルティの調整であって回復阻害ではない。
    private static final java.util.Map<java.util.UUID, Double> MOLDER_RATE_CARRY = new java.util.concurrent.ConcurrentHashMap<>();

    private static int scaledPositiveDelta(java.util.UUID playerId, int nominalDelta) {
        double rate = com.understory.config.UnderstoryConfig.molderPersonalRate();
        if (rate == 1.0D) {
            return nominalDelta;
        }
        double exact = nominalDelta * rate + MOLDER_RATE_CARRY.getOrDefault(playerId, 0.0D);
        int applied = (int) Math.floor(exact + 1.0E-9);
        MOLDER_RATE_CARRY.put(playerId, exact - applied);
        return applied;
    }

    private static int applyCause(ServerPlayer player, int nominalDelta, String cause) {
        int before = degree(player);
        int delta = nominalDelta > 0 ? scaledPositiveDelta(player.getUUID(), nominalDelta) : nominalDelta;
        return applyDegreeValue(player, before + delta, cause, nominalDelta, true);
    }

    private static int applyDegreeValue(ServerPlayer player, int value, String cause, int nominalDelta, boolean notifyThreshold) {
        int clamped = clampDegree(value);
        PlayerDiscards current = player.getData(UnderstoryAttachments.PLAYER_DISCARDS.get());
        int before = current.molderDegree();
        player.setData(UnderstoryAttachments.PLAYER_DISCARDS.get(), current.withMolderDegree(clamped));
        if (cause != null) {
            MeasurementGameplayService.recordMolderValue(player, before, clamped, nominalDelta, cause, null);
            MeasurementGameplayService.recordMolderEffects(player, before, clamped);
        }
        if (notifyThreshold) {
            notifyThresholdIfNeeded(player, before, clamped);
        }
        return clamped;
    }

    private static int clampDegree(int value) {
        return Math.max(0, Math.min(10, value));
    }

    public static String stageName(int degree) {
        if (degree >= 8) {
            return "深腐";
        }
        if (degree >= 5) {
            return "歪み";
        }
        if (degree >= 3) {
            return "淀み";
        }
        return "澄明";
    }

    public static double hpCoefficient(int degree) {
        if (degree >= 8) {
            return 1.25D;
        }
        if (degree >= 5) {
            return 1.15D;
        }
        if (degree >= 3) {
            return 1.10D;
        }
        return 1.00D;
    }

    public static int portableDecayRatePercent(int degree) {
        if (degree >= 8) {
            return 25;
        }
        return degree >= 5 ? 10 : 0;
    }

    public static int discardDistortionParticleCount(int degree) {
        if (degree >= 8) {
            return 18;
        }
        return degree >= 5 ? 8 : 0;
    }

    public static double scrapSpiritApproachRangeMultiplier(int degree) {
        return degree >= 5 ? 1.3D : 1.0D;
    }

    public static float waitingBeastChargeDamageBonus(int degree) {
        return degree >= 5 ? 1.0F : 0.0F;
    }

    public static double waitingBeastSpeedFactor(int degree) {
        return degree >= 5 ? 1.2D : 1.0D;
    }

    public static double damageCoefficient(int degree) {
        if (degree >= 8) {
            return 1.15D;
        }
        if (degree >= 5) {
            return 1.10D;
        }
        if (degree >= 3) {
            return 1.05D;
        }
        return 1.00D;
    }

    private static void notifyThresholdIfNeeded(ServerPlayer player, int before, int after) {
        String beforeStage = stageName(before);
        String afterStage = stageName(after);
        PlayerMolderState meta = meta(player);
        String last = meta.lastStage();
        if (last.isEmpty()) {
            last = beforeStage;
        }
        if (beforeStage.equals(afterStage) && last.equals(afterStage)) {
            return;
        }
        putMeta(player, meta.withLastStage(afterStage));
        if (beforeStage.equals(afterStage)) {
            return;
        }
        boolean worsened = after > before;
        player.displayClientMessage(Component.literal(worsened
                ? "淀みが増えた——" + afterStage
                : "淀みがほどけた——" + afterStage), true);
        player.playNotifySound(worsened
                ? com.understory.sound.UnderstorySoundEvents.WORLD_REMNANT_WARP.get()
                : com.understory.sound.UnderstorySoundEvents.WORLD_BELL_KYOUKAI.get(),
                SoundSource.PLAYERS, 0.35F, worsened ? 0.72F : 1.05F);
        if (player.level() instanceof ServerLevel level) {
            level.sendParticles(worsened ? ParticleTypes.SMOKE : ParticleTypes.END_ROD,
                    player.getX(), player.getY() + 1.0D, player.getZ(),
                    18, 0.35D, 0.45D, 0.35D, 0.015D);
        }
    }

    public static void onCountryDeath(ServerPlayer player) {
        applyCause(player, 1, "death");
    }

    public static void applyContributionRecovery(ServerPlayer player) {
        applyCause(player, -1, "contribution");
    }

    /** 章の救出 -3 と綴じ -2 を正典どおり同一機会で -5 として一度だけ適用する。 */
    /** HG-0108c：章IDごとの回復済み集合を正本にする。同じ章で二重回復しない。 */
    public static void applyChapterClearRecovery(ServerPlayer player, String chapterId) {
        String canonicalChapterId = com.understory.chapter.ChapterProgressData.canonicalChapterId(chapterId);
        PlayerMolderState meta = meta(player);
        if (meta.chapterRecovered(canonicalChapterId)) {
            return;
        }
        putMeta(player, meta.withChapterRecovered(canonicalChapterId));
        int before = degree(player);
        int afterRescue = clampDegree(before - 3);
        int afterBind = clampDegree(afterRescue - 2);
        int totalDelta = afterBind - before;
        Integer clampedTotal = totalDelta == -5 ? null : totalDelta;
        applyDegreeValue(player, afterBind, null, 0, false);
        MeasurementGameplayService.recordMolderValue(player, before, afterRescue, -3, "rescue", clampedTotal);
        MeasurementGameplayService.recordMolderEffects(player, before, afterRescue);
        MeasurementGameplayService.recordMolderValue(player, afterRescue, afterBind, -2, "bind", clampedTotal);
        MeasurementGameplayService.recordMolderEffects(player, afterRescue, afterBind);
        notifyThresholdIfNeeded(player, before, afterBind);
    }

    public static void onPlayerLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            tickAbsence(player, System.currentTimeMillis());
        }
    }

    public static void onPlayerTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || player.level().isClientSide || player.tickCount % 20 != 0) {
            return;
        }
        if (player.level().dimension() == UnderstoryLevelStems.THE_UNDERSTORY_LEVEL) {
            markCountryVisit(player);
            tickVillageStay(player, 20);
            tickPortableMoldering(player, 20);
            emitDiscardSiteDistortion(player);
        } else {
            resetVillageStay(player);
            tickAbsence(player, System.currentTimeMillis());
        }
    }

    private static void markCountryVisit(ServerPlayer player) {
        putMeta(player, meta(player).withCountryVisit(System.currentTimeMillis()));
    }

    /** 検証でも同じ時間経過路を通すための公開入口。戻り値は今回増えた放置由来の回数。 */
    public static int evaluateAbsence(ServerPlayer player, long nowMs) {
        int before = meta(player).absenceAdded();
        tickAbsence(player, nowMs);
        return meta(player).absenceAdded() - before;
    }

    private static void tickAbsence(ServerPlayer player, long nowMs) {
        PlayerMolderState meta = meta(player);
        if (!meta.hasVisitedCountry()) {
            return;
        }
        long start = meta.lastVisitMs();
        if (start <= 0L) {
            return;
        }
        int added = meta.absenceAdded();
        int gained = 0;
        while (added + gained < ABSENCE_THRESHOLDS_DAYS.length
                && nowMs - start >= ABSENCE_THRESHOLDS_DAYS[added + gained] * DAY_MS) {
            int index = added + gained;
            int absenceDays = ABSENCE_THRESHOLDS_DAYS[index];
            putMeta(player, meta(player).withAbsenceAdded(index + 1));
            MeasurementGameplayService.recordIdleTick(player, absenceIntervalLabel(index), absenceDays);
            applyCause(player, 1, "idle");
            gained++;
        }
    }

    private static String absenceIntervalLabel(int thresholdIndex) {
        return switch (thresholdIndex) {
            case 0 -> "7d";
            case 1 -> "5d";
            default -> "3d";
        };
    }

    private static boolean inVillage(ServerPlayer player) {
        return player.level().dimension() == UnderstoryLevelStems.THE_UNDERSTORY_LEVEL
                && player.distanceToSqr(net.minecraft.world.phys.Vec3.atCenterOf(VILLAGE_CENTER)) <= VILLAGE_RADIUS_SQR;
    }

    /** 村滞在回復。検証からも同じ処理を刻めるように公開する。 */
    public static void simulateVillageStay(ServerPlayer player, int ticks) {
        int remaining = Math.max(0, ticks);
        while (remaining > 0) {
            int step = Math.min(20, remaining);
            tickVillageStay(player, step);
            remaining -= step;
        }
    }

    private static void tickVillageStay(ServerPlayer player, int ticks) {
        if (!inVillage(player)) {
            resetVillageStay(player);
            return;
        }
        PlayerMolderState meta = meta(player);
        int stay = meta.villageStayTicks() + ticks;
        int recovered = meta.villageStayRecovered();
        while (stay >= VILLAGE_RECOVERY_TICKS && recovered < 3) {
            stay -= VILLAGE_RECOVERY_TICKS;
            recovered++;
            applyCause(player, -1, "village");
        }
        if (recovered >= 3) {
            stay = Math.min(stay, VILLAGE_RECOVERY_TICKS - 1);
        }
        // 回復中に閾値通知がlastStageを更新しうるため、時計だけ最新状態へ重ねる。
        putMeta(player, meta(player).withVillageStay(stay, recovered));
    }

    private static void resetVillageStay(ServerPlayer player) {
        PlayerMolderState meta = meta(player);
        if (meta.villageStayTicks() != 0 || meta.villageStayRecovered() != 0) {
            putMeta(player, meta.withVillageStay(0, 0));
        }
    }

    /** 国滞在時間だけを進める。検証ではこの公開入口へ任意tickを入れる。 */
    public static void simulateCountryStayForItems(ServerPlayer player, int ticks) {
        tickPortableMoldering(player, ticks);
    }

    private static void tickPortableMoldering(ServerPlayer player, int ticks) {
        int degree = degree(player);
        if (degree < 5) {
            return;
        }
        PlayerMolderState meta = meta(player);
        int progress = meta.itemMolderProgress() + ticks;
        int cycles = 0;
        while (progress >= ITEM_MOLDER_INTERVAL_TICKS) {
            progress -= ITEM_MOLDER_INTERVAL_TICKS;
            cycles++;
        }
        putMeta(player, meta.withItemMolderProgress(progress));
        for (int i = 0; i < cycles; i++) {
            contaminatePortableItems(player);
        }
    }

    /** 携行品内の未登録・未加工拾得物を没腐化する。戻り値は汚染した個数。 */
    public static int contaminatePortableItems(ServerPlayer player) {
        int rate = portableDecayRatePercent(degree(player));
        Map<String, Integer> decayedByItem = new LinkedHashMap<>();
        PlayerMolderState meta = meta(player);
        int cycle = meta.itemMolderCycles();
        putMeta(player, meta.withItemMolderCycles(cycle + 1));
        int seed = player.getUUID().hashCode() + cycle * 0x9E3779B9;
        int contaminated = 0;
        java.util.function.Predicate<ItemStack> registered = stack ->
                com.understory.registry.SalvageRegistryService.isRegistered(player, stack);
        for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++) {
            ItemStack stack = player.getInventory().getItem(slot);
            if (stack.isEmpty() || CarrySchema.containedItems(stack).isEmpty()) {
                continue;
            }
            ItemStack copy = stack.copy();
            int changed = contaminateContainerContentsInPlace(copy, rate, seed, slot, registered, decayedByItem);
            if (changed > 0) {
                player.getInventory().setItem(slot, copy);
                contaminated += changed;
            }
        }
        ItemStack carried = player.containerMenu.getCarried();
        if (!carried.isEmpty() && !CarrySchema.containedItems(carried).isEmpty()) {
            ItemStack copy = carried.copy();
            int changed = contaminateContainerContentsInPlace(copy, rate, seed, 1_000, registered, decayedByItem);
            if (changed > 0) {
                player.containerMenu.setCarried(copy);
                contaminated += changed;
            }
        }
        for (int slot = 0; slot < player.inventoryMenu.getCraftSlots().getContainerSize(); slot++) {
            ItemStack stack = player.inventoryMenu.getCraftSlots().getItem(slot);
            if (stack.isEmpty() || CarrySchema.containedItems(stack).isEmpty()) {
                continue;
            }
            ItemStack copy = stack.copy();
            int changed = contaminateContainerContentsInPlace(copy, rate, seed, 1_100 + slot, registered, decayedByItem);
            if (changed > 0) {
                player.inventoryMenu.getCraftSlots().setItem(slot, copy);
                contaminated += changed;
            }
        }
        if (contaminated > 0) {
            player.displayClientMessage(Component.literal("器の中の拾い物が、薄く淀んだ。"), true);
            player.playNotifySound(com.understory.sound.UnderstorySoundEvents.WORLD_REMNANT_WARP.get(), SoundSource.PLAYERS, 0.22F, 0.8F);
            MeasurementGameplayService.recordItemDecay(player, decayedByItem, rate, "country_stay");
        }
        return contaminated;
    }

    private static int contaminateContainerContentsInPlace(ItemStack container, int rate, int seed, int slot,
                                                           java.util.function.Predicate<ItemStack> registered,
                                                           Map<String, Integer> decayedByItem) {
        int changed = 0;
        ItemContainerContents itemContainer = container.get(DataComponents.CONTAINER);
        if (itemContainer != null) {
            List<ItemStack> direct = new ArrayList<>();
            itemContainer.stream().forEach(stack -> direct.add(stack.copy()));
            int before = countDynamicMold(direct);
            List<ItemStack> rewritten = contaminateSlotListInPlace(direct, rate, seed, slot, registered, decayedByItem);
            container.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(rewritten));
            changed += countDynamicMold(rewritten) - before;
        }
        BundleContents bundle = container.get(DataComponents.BUNDLE_CONTENTS);
        if (bundle != null) {
            List<ItemStack> direct = new ArrayList<>();
            bundle.items().forEach(stack -> direct.add(stack.copy()));
            int before = countDynamicMold(direct);
            List<ItemStack> rewritten = contaminateList(direct, rate, seed, slot, 1, registered, decayedByItem);
            container.set(DataComponents.BUNDLE_CONTENTS, new BundleContents(rewritten));
            changed += countDynamicMold(rewritten) - before;
        }
        return changed;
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

    private static List<ItemStack> contaminateSlotListInPlace(List<ItemStack> slots, int rate, int seed, int slot,
                                                              java.util.function.Predicate<ItemStack> registered,
                                                              Map<String, Integer> decayedByItem) {
        for (int index = 0; index < slots.size(); index++) {
            ItemStack stack = slots.get(index);
            if (stack.isEmpty()) {
                continue;
            }
            if (!CarrySchema.containedItems(stack).isEmpty()) {
                contaminateContainerContentsInPlace(stack, rate, seed + index, slot, registered, decayedByItem);
            }
            if (!eligibleForMoldering(stack, registered)) {
                continue;
            }
            int contaminated = contaminatedCount(stack.getCount(), rate, seed, slot, 0, index);
            if (contaminated <= 0) {
                continue;
            }
            if (contaminated >= stack.getCount()) {
                ItemStack moldy = stack.copy();
                moldy.set(UnderstoryDataComponents.MOLD_CONTAMINATED_DYNAMIC.get(), true);
                slots.set(index, moldy);
                noteItemDecay(decayedByItem, stack, stack.getCount());
                continue;
            }
            int emptyIndex = firstEmptySlot(slots);
            if (emptyIndex < 0) {
                // 満杯の箱ではスロット数を増やせない。抜け道にしないため、その束ごと淀ませる。
                ItemStack moldy = stack.copy();
                moldy.set(UnderstoryDataComponents.MOLD_CONTAMINATED_DYNAMIC.get(), true);
                slots.set(index, moldy);
                noteItemDecay(decayedByItem, stack, stack.getCount());
                continue;
            }
            ItemStack moldy = stack.copy();
            moldy.setCount(contaminated);
            moldy.set(UnderstoryDataComponents.MOLD_CONTAMINATED_DYNAMIC.get(), true);
            ItemStack clean = stack.copy();
            clean.setCount(stack.getCount() - contaminated);
            slots.set(index, clean);
            slots.set(emptyIndex, moldy);
            noteItemDecay(decayedByItem, stack, contaminated);
        }
        return slots;
    }

    private static int firstEmptySlot(List<ItemStack> slots) {
        for (int i = 0; i < slots.size(); i++) {
            if (slots.get(i).isEmpty()) {
                return i;
            }
        }
        return -1;
    }

    private static int contaminatedCount(int total, int rate, int seed, int slot, int nesting, int index) {
        int contaminated = total * rate / 100;
        int remainder = total * rate % 100;
        if (remainder > 0 && deterministicPercent(seed, slot, nesting, index) < remainder) {
            contaminated++;
        }
        return Math.min(total, contaminated);
    }

    private static List<ItemStack> contaminateList(List<ItemStack> input, int rate, int seed, int slot, int nesting,
                                                   java.util.function.Predicate<ItemStack> registered,
                                                   Map<String, Integer> decayedByItem) {
        List<ItemStack> output = new ArrayList<>();
        for (int index = 0; index < input.size(); index++) {
            ItemStack stack = input.get(index);
            if (!CarrySchema.containedItems(stack).isEmpty()) {
                contaminateContainerContentsInPlace(stack, rate, seed + nesting * 31 + index, slot, registered, decayedByItem);
            }
            if (eligibleForMoldering(stack, registered)) {
                int total = stack.getCount();
                int contaminated = contaminatedCount(total, rate, seed, slot, nesting, index);
                if (contaminated > 0) {
                    ItemStack moldy = stack.copy();
                    moldy.setCount(contaminated);
                    moldy.set(UnderstoryDataComponents.MOLD_CONTAMINATED_DYNAMIC.get(), true);
                    output.add(moldy);
                    noteItemDecay(decayedByItem, stack, contaminated);
                    int clean = total - contaminated;
                    if (clean > 0) {
                        ItemStack cleanStack = stack.copy();
                        cleanStack.setCount(clean);
                        output.add(cleanStack);
                    }
                    continue;
                }
            }
            output.add(stack);
        }
        return output;
    }

    private static void noteItemDecay(Map<String, Integer> decayedByItem, ItemStack stack, int count) {
        if (count <= 0) {
            return;
        }
        String itemId = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
        decayedByItem.merge(itemId, count, Integer::sum);
    }

    private static boolean eligibleForMoldering(ItemStack stack, java.util.function.Predicate<ItemStack> registered) {
        return CarrySchema.isUnregisteredUnprocessedSalvage(stack, registered)
                && !CarrySchema.isMoldContaminated(stack)
                && !CarrySchema.isMoldPurified(stack);
    }

    private static int deterministicPercent(int seed, int slot, int nesting, int index) {
        long mixed = seed * 0x9E3779B97F4A7C15L;
        mixed ^= (slot + 1L) * 0xBF58476D1CE4E5B9L;
        mixed ^= (nesting + 1L) * 0x94D049BB133111EBL;
        mixed ^= (index + 1L) * 0xD6E8FEB86659FD93L;
        mixed ^= mixed >>> 29;
        mixed ^= mixed >>> 33;
        return (int) Math.floorMod(mixed, 100L);
    }

    private static void emitDiscardSiteDistortion(ServerPlayer player) {
        if (degree(player) < 5 || player.tickCount % 100 != 0 || !(player.level() instanceof ServerLevel level)) {
            return;
        }
        var shared = com.understory.discard.DiscardSiteService.sharedData(player.server);
        Long assigned = shared.discardSiteAssignments().get(player.getUUID());
        if (assigned == null) {
            return;
        }
        BlockPos center = BlockPos.of(assigned);
        if (center.distSqr(player.blockPosition()) > 36.0D * 36.0D) {
            return;
        }
        level.sendParticles(ParticleTypes.SMOKE,
                center.getX() + 0.5D, center.getY() + 1.2D, center.getZ() + 0.5D,
                discardDistortionParticleCount(degree(player)),
                3.0D, 0.35D, 3.0D, 0.01D);
    }

    /** 国の敵からのダメージを正典係数へ寄せ、戦闘実体への実効HPを個人係数で見せる。 */
    public static void onIncomingDamage(LivingIncomingDamageEvent event) {
        if (event.getEntity() instanceof ServerPlayer victim
                && ScrapSpiritService.isScrapSpirit(event.getSource().getEntity())) {
            event.setAmount(roundMolderDamage(2.0D * damageCoefficient(degree(victim))));
            return;
        }
        if (event.getEntity() instanceof ServerPlayer victim
                && victim.level().dimension() == UnderstoryLevelStems.THE_UNDERSTORY_LEVEL
                && event.getSource().getEntity() instanceof LivingEntity attackerEntity
                && !(attackerEntity instanceof Player)
                && !ResidentMolderService.isManagedResident(attackerEntity)) {
            event.setAmount(scaleMolderDamage(event.getAmount(), damageCoefficient(degree(victim))));
            return;
        }
        if (!(event.getSource().getEntity() instanceof Player attacker)
                || !(attacker instanceof ServerPlayer serverAttacker)) {
            return;
        }
        if (event.getEntity().level().dimension() == UnderstoryLevelStems.THE_UNDERSTORY_LEVEL
                && isMolderCombatEntity(event.getEntity())) {
            event.setAmount(scaleDamageForEffectiveHp(event.getAmount(), event.getEntity(), hpCoefficient(degree(serverAttacker))));
        }
    }

    /** 共有実体のHPを個人別へ書き換えられないため、丸めた実効HPへ達する入力量が同じになるよう被ダメージへ換算する。 */
    private static float scaleDamageForEffectiveHp(float amount, LivingEntity target, double hpCoefficient) {
        if (hpCoefficient == 1.0D) {
            return amount;
        }
        float baseHealth = target.getMaxHealth();
        if (baseHealth <= 0.0F) {
            return amount;
        }
        long effectiveHealth = Math.max(1L, Math.round(baseHealth * hpCoefficient));
        return (float) (amount * (baseHealth / (double) effectiveHealth));
    }

    private static float scaleMolderDamage(float amount, double coefficient) {
        if (coefficient == 1.0D) {
            return amount;
        }
        return (float) Math.max(0, Math.round(amount * coefficient));
    }

    private static float roundMolderDamage(double amount) {
        return (float) Math.max(0, Math.round(amount));
    }

    private static boolean isMolderCombatEntity(net.minecraft.world.entity.Entity entity) {
        return entity instanceof Enemy
                || entity instanceof com.understory.encounter.MoonWolfEntity
                || entity instanceof com.understory.moonlight.WaitingBeastEntity
                || ScrapSpiritService.isScrapSpirit(entity)
                || ResidentMolderService.isManagedResident(entity);
    }
}
