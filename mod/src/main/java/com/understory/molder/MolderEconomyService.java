package com.understory.molder;

import com.understory.attachment.PlayerDiscards;
import com.understory.attachment.UnderstoryAttachments;
import com.understory.item.UnderstoryDataComponents;
import com.understory.transfer.CarrySchema;
import com.understory.worldgen.UnderstoryLevelStems;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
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
import java.util.List;

/** S2-02：個人没腐度の増減・閾値演出・携行品没腐化。数値正本は PlayerDiscards、時計は PLAYER_MOLDER。 */
public final class MolderEconomyService {
    private static final String HAS_VISITED = "has_visited_country";
    private static final String LAST_VISIT_MS = "last_visit_ms";
    private static final String ABSENCE_ADDED = "absence_added";
    private static final String VILLAGE_STAY_TICKS = "village_stay_ticks";
    private static final String VILLAGE_STAY_RECOVERED = "village_stay_recovered";
    private static final String ITEM_MOLDER_PROGRESS = "item_molder_progress";
    private static final String ITEM_MOLDER_CYCLES = "item_molder_cycles";
    private static final String LAST_STAGE = "last_stage";
    private static final String CHAPTER01_RECOVERED = "chapter01_recovered";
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

    public static CompoundTag meta(ServerPlayer player) {
        return player.getData(UnderstoryAttachments.PLAYER_MOLDER.get()).copy();
    }

    private static void putMeta(ServerPlayer player, CompoundTag meta) {
        player.setData(UnderstoryAttachments.PLAYER_MOLDER.get(), meta);
    }

    public static void setDegree(ServerPlayer player, int value) {
        int clamped = Math.max(0, Math.min(10, value));
        PlayerDiscards current = player.getData(UnderstoryAttachments.PLAYER_DISCARDS.get());
        int before = current.molderDegree();
        player.setData(UnderstoryAttachments.PLAYER_DISCARDS.get(), current.withMolderDegree(clamped));
        notifyThresholdIfNeeded(player, before, clamped);
    }

    public static int addDegree(ServerPlayer player, int delta) {
        int before = degree(player);
        setDegree(player, before + delta);
        return degree(player);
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
        CompoundTag meta = meta(player);
        String last = meta.getString(LAST_STAGE);
        if (last.isEmpty()) {
            last = beforeStage;
        }
        if (beforeStage.equals(afterStage) && last.equals(afterStage)) {
            return;
        }
        meta.putString(LAST_STAGE, afterStage);
        putMeta(player, meta);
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
        addDegree(player, 1);
    }

    public static void applyContributionRecovery(ServerPlayer player) {
        addDegree(player, -1);
    }

    /** 章の救出 -3 と綴じ -2 を正典どおり同一機会で -5 として一度だけ適用する。 */
    public static void applyChapterClearRecovery(ServerPlayer player) {
        CompoundTag meta = meta(player);
        if (meta.getBoolean(CHAPTER01_RECOVERED)) {
            return;
        }
        meta.putBoolean(CHAPTER01_RECOVERED, true);
        putMeta(player, meta);
        addDegree(player, -5);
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
        CompoundTag meta = meta(player);
        meta.putBoolean(HAS_VISITED, true);
        meta.putLong(LAST_VISIT_MS, System.currentTimeMillis());
        meta.putInt(ABSENCE_ADDED, 0);
        putMeta(player, meta);
    }

    /** 検証でも同じ時間経過路を通すための公開入口。戻り値は今回増えた放置由来の回数。 */
    public static int evaluateAbsence(ServerPlayer player, long nowMs) {
        int before = meta(player).getInt(ABSENCE_ADDED);
        tickAbsence(player, nowMs);
        return meta(player).getInt(ABSENCE_ADDED) - before;
    }

    private static void tickAbsence(ServerPlayer player, long nowMs) {
        CompoundTag meta = meta(player);
        if (!meta.getBoolean(HAS_VISITED)) {
            return;
        }
        long start = meta.getLong(LAST_VISIT_MS);
        if (start <= 0L) {
            return;
        }
        int added = meta.getInt(ABSENCE_ADDED);
        int gained = 0;
        while (added + gained < ABSENCE_THRESHOLDS_DAYS.length
                && nowMs - start >= ABSENCE_THRESHOLDS_DAYS[added + gained] * DAY_MS) {
            gained++;
        }
        if (gained > 0) {
            meta.putInt(ABSENCE_ADDED, added + gained);
            putMeta(player, meta);
            addDegree(player, gained);
        }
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
        CompoundTag meta = meta(player);
        int stay = meta.getInt(VILLAGE_STAY_TICKS) + ticks;
        int recovered = meta.getInt(VILLAGE_STAY_RECOVERED);
        while (stay >= VILLAGE_RECOVERY_TICKS && recovered < 3) {
            stay -= VILLAGE_RECOVERY_TICKS;
            recovered++;
            addDegree(player, -1);
        }
        if (recovered >= 3) {
            stay = Math.min(stay, VILLAGE_RECOVERY_TICKS - 1);
        }
        meta.putInt(VILLAGE_STAY_TICKS, stay);
        meta.putInt(VILLAGE_STAY_RECOVERED, recovered);
        putMeta(player, meta);
    }

    private static void resetVillageStay(ServerPlayer player) {
        CompoundTag meta = meta(player);
        if (meta.getInt(VILLAGE_STAY_TICKS) != 0 || meta.getInt(VILLAGE_STAY_RECOVERED) != 0) {
            meta.putInt(VILLAGE_STAY_TICKS, 0);
            meta.putInt(VILLAGE_STAY_RECOVERED, 0);
            putMeta(player, meta);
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
        CompoundTag meta = meta(player);
        int progress = meta.getInt(ITEM_MOLDER_PROGRESS) + ticks;
        int cycles = 0;
        while (progress >= ITEM_MOLDER_INTERVAL_TICKS) {
            progress -= ITEM_MOLDER_INTERVAL_TICKS;
            cycles++;
        }
        meta.putInt(ITEM_MOLDER_PROGRESS, progress);
        putMeta(player, meta);
        for (int i = 0; i < cycles; i++) {
            contaminatePortableItems(player);
        }
    }

    /** 携行品内の未登録・未加工拾得物を没腐化する。戻り値は汚染した個数。 */
    public static int contaminatePortableItems(ServerPlayer player) {
        int rate = degree(player) >= 8 ? 25 : 10;
        CompoundTag meta = meta(player);
        int cycle = meta.getInt(ITEM_MOLDER_CYCLES);
        meta.putInt(ITEM_MOLDER_CYCLES, cycle + 1);
        putMeta(player, meta);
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
            int changed = contaminateContainerContentsInPlace(copy, rate, seed, slot, registered);
            if (changed > 0) {
                player.getInventory().setItem(slot, copy);
                contaminated += changed;
            }
        }
        ItemStack carried = player.containerMenu.getCarried();
        if (!carried.isEmpty() && !CarrySchema.containedItems(carried).isEmpty()) {
            ItemStack copy = carried.copy();
            int changed = contaminateContainerContentsInPlace(copy, rate, seed, 1_000, registered);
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
            int changed = contaminateContainerContentsInPlace(copy, rate, seed, 1_100 + slot, registered);
            if (changed > 0) {
                player.inventoryMenu.getCraftSlots().setItem(slot, copy);
                contaminated += changed;
            }
        }
        if (contaminated > 0) {
            player.displayClientMessage(Component.literal("器の中の拾い物が、薄く淀んだ。"), true);
            player.playNotifySound(com.understory.sound.UnderstorySoundEvents.WORLD_REMNANT_WARP.get(), SoundSource.PLAYERS, 0.22F, 0.8F);
        }
        return contaminated;
    }

    private static int contaminateContainerContentsInPlace(ItemStack container, int rate, int seed, int slot, java.util.function.Predicate<ItemStack> registered) {
        int changed = 0;
        ItemContainerContents itemContainer = container.get(DataComponents.CONTAINER);
        if (itemContainer != null) {
            List<ItemStack> direct = new ArrayList<>();
            itemContainer.stream().forEach(stack -> direct.add(stack.copy()));
            int before = countDynamicMold(direct);
            List<ItemStack> rewritten = contaminateSlotListInPlace(direct, rate, seed, slot, registered);
            container.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(rewritten));
            changed += countDynamicMold(rewritten) - before;
        }
        BundleContents bundle = container.get(DataComponents.BUNDLE_CONTENTS);
        if (bundle != null) {
            List<ItemStack> direct = new ArrayList<>();
            bundle.items().forEach(stack -> direct.add(stack.copy()));
            int before = countDynamicMold(direct);
            List<ItemStack> rewritten = contaminateList(direct, rate, seed, slot, 1, registered);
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

    private static List<ItemStack> contaminateSlotListInPlace(List<ItemStack> slots, int rate, int seed, int slot, java.util.function.Predicate<ItemStack> registered) {
        for (int index = 0; index < slots.size(); index++) {
            ItemStack stack = slots.get(index);
            if (stack.isEmpty()) {
                continue;
            }
            if (!CarrySchema.containedItems(stack).isEmpty()) {
                contaminateContainerContentsInPlace(stack, rate, seed + index, slot, registered);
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
                continue;
            }
            int emptyIndex = firstEmptySlot(slots);
            if (emptyIndex < 0) {
                // 満杯の箱ではスロット数を増やせない。抜け道にしないため、その束ごと淀ませる。
                ItemStack moldy = stack.copy();
                moldy.set(UnderstoryDataComponents.MOLD_CONTAMINATED_DYNAMIC.get(), true);
                slots.set(index, moldy);
                continue;
            }
            ItemStack moldy = stack.copy();
            moldy.setCount(contaminated);
            moldy.set(UnderstoryDataComponents.MOLD_CONTAMINATED_DYNAMIC.get(), true);
            ItemStack clean = stack.copy();
            clean.setCount(stack.getCount() - contaminated);
            slots.set(index, clean);
            slots.set(emptyIndex, moldy);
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

    private static List<ItemStack> contaminateList(List<ItemStack> input, int rate, int seed, int slot, int nesting, java.util.function.Predicate<ItemStack> registered) {
        List<ItemStack> output = new ArrayList<>();
        for (int index = 0; index < input.size(); index++) {
            ItemStack stack = input.get(index);
            if (!CarrySchema.containedItems(stack).isEmpty()) {
                contaminateContainerContentsInPlace(stack, rate, seed + nesting * 31 + index, slot, registered);
            }
            if (eligibleForMoldering(stack, registered)) {
                int total = stack.getCount();
                int contaminated = contaminatedCount(total, rate, seed, slot, nesting, index);
                if (contaminated > 0) {
                    ItemStack moldy = stack.copy();
                    moldy.setCount(contaminated);
                    moldy.set(UnderstoryDataComponents.MOLD_CONTAMINATED_DYNAMIC.get(), true);
                    output.add(moldy);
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
                degree(player) >= 8 ? 18 : 8,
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
