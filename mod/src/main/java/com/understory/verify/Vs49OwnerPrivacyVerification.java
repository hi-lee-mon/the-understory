package com.understory.verify;

import com.mojang.authlib.GameProfile;
import com.understory.TheUnderstory;
import com.understory.block.UnderstoryBlocks;
import com.understory.privacy.OwnerPrivacyRegistry;
import com.understory.privacy.PayloadPrivacyRegistry;
import com.understory.trashbin.L1TrashBinBlockEntity;
import com.understory.trashbin.L1TrashBinService;
import com.understory.trashbin.L2TrashBinBlockEntity;
import com.understory.transfer.StrandedItemsBlockEntity;
import com.understory.death.MolderRemainsBlockEntity;
import com.understory.itemcache.PersistentItemCacheBlockEntity;
import com.understory.item.UnderstoryItems;
import net.minecraft.world.item.component.BundleContents;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.server.ServerStartedEvent;

import java.util.List;
import java.util.UUID;

/**
 * VS-49 自動検証——所有者限定container/装置の非漏洩検査表（監査問題14・HG-0110a）。
 * OwnerPrivacyRegistryに登録された対象について、server側で検査できる観点を宣言どおり実行する。
 * 実行：-Dunderstory.vs49verify=true
 *
 * <p>注意——entity照合（getEntitiesOfClass）はspawn近傍のticking chunkでしか即時に効かない。
 * 遠方座標ではaddFreshEntity直後の照合が0になりentity依存の検査が空振りするため、
 * 本fixtureは故意にspawn近傍の高空座標で実行する（HG-0110b実測で発覚）。
 */
public final class Vs49OwnerPrivacyVerification {
    private static final UUID OWNER = UUID.fromString("49494949-4949-4549-8549-494949494949");
    private static final UUID STRANGER = UUID.fromString("49504950-4950-4550-8550-495049504950");
    private static final BlockPos L1_POS = new BlockPos(8, 200, 8);
    private static final BlockPos L2_POS = new BlockPos(8, 200, 12);
    private static final BlockPos STRANDED_POS = new BlockPos(8, 200, 16);
    private static final BlockPos MOLDER_POS = new BlockPos(8, 200, 20);

    private Vs49OwnerPrivacyVerification() {
    }

    public static void onServerStarted(ServerStartedEvent event) {
        if (!Boolean.parseBoolean(System.getProperty("understory.vs49verify", "false"))) {
            return;
        }
        MinecraftServer server = event.getServer();
        ServerLevel level = server.overworld();
        VerificationChecker check = new VerificationChecker("VS-49", VerificationChecker.Style.LABEL_THEN_STATUS_INFO);
        BlockState l1Before = level.getBlockState(L1_POS);
        BlockState l2Before = level.getBlockState(L2_POS);
        CompoundTag l1EntityBefore = saveEntity(level, L1_POS);
        CompoundTag l2EntityBefore = saveEntity(level, L2_POS);
        BlockState strandedBefore = level.getBlockState(STRANDED_POS);
        BlockState molderBefore = level.getBlockState(MOLDER_POS);
        CompoundTag strandedEntityBefore = saveEntity(level, STRANDED_POS);
        CompoundTag molderEntityBefore = saveEntity(level, MOLDER_POS);

        try {
            verifyRegistrySelfConsistency(check);
            verifyL1(check, server, level);
            verifyL2(check, level);
            verifyCache(check, level, "stranded_items", STRANDED_POS,
                    UnderstoryBlocks.STRANDED_ITEMS.get().defaultBlockState());
            verifyCache(check, level, "molder_remains", MOLDER_POS,
                    UnderstoryBlocks.MOLDER_REMAINS.get().defaultBlockState());
            verifyPortableContainer(check, level);
            verifyPrivacyClassifications(check);
            verifyPayloadRegistry(check);
            verifyMenuClassifications(check);
        } catch (Exception e) {
            check.fail++;
            TheUnderstory.LOGGER.error("[VS-49] 検証で例外: FAIL", e);
        } finally {
            try {
                restore(level, L1_POS, l1Before, l1EntityBefore);
                restore(level, L2_POS, l2Before, l2EntityBefore);
                restore(level, STRANDED_POS, strandedBefore, strandedEntityBefore);
                restore(level, MOLDER_POS, molderBefore, molderEntityBefore);
            } catch (Exception e) {
                check.fail++;
                TheUnderstory.LOGGER.error("[VS-49] 検証状態の復元で例外: FAIL", e);
            }
        }

        TheUnderstory.LOGGER.info("[VS-49] verification end: pass={} fail={}", check.pass, check.fail);
        if (Boolean.parseBoolean(System.getProperty("understory.vs49halt", "true"))) {
            VerificationChecker.haltServerIfGloballyEnabled(server);
        }
    }

    private static void verifyRegistrySelfConsistency(VerificationChecker check) {
        boolean l1 = OwnerPrivacyRegistry.ROWS.stream().anyMatch(row -> row.targetId().equals("l1_trash_bin"));
        boolean l2 = OwnerPrivacyRegistry.ROWS.stream().anyMatch(row -> row.targetId().equals("l2_trash_bin"));
        check.expect(l1 && l2, "registryにl1/l2の行がある");
        boolean allCovered = OwnerPrivacyRegistry.ROWS.stream().allMatch(row ->
                row.serverTestedAspects().size()
                        + row.clientManualAspects().size()
                        + row.notApplicableReasons().size() == com.understory.privacy.OwnerPrivacyAspect.values().length);
        check.expect(allCovered, "registry全行で8観点がtested/manual/naへ漏れなく分類されている");
    }

    private static void verifyL1(VerificationChecker check, MinecraftServer server, ServerLevel level) {
        var owner = FakePlayerFactory.get(level, new GameProfile(OWNER, "vs49_owner"));
        var stranger = FakePlayerFactory.get(level, new GameProfile(STRANGER, "vs49_stranger"));

        level.setBlock(L1_POS, UnderstoryBlocks.L1_TRASH_BIN.get().defaultBlockState(), 3);
        if (!(level.getBlockEntity(L1_POS) instanceof L1TrashBinBlockEntity bin)) {
            check.expect(false, "L1ゴミ箱のblock entityが配置される");
            return;
        }
        bin.setOwner(OWNER, "vs49_owner");

        // GUI観点——本人は開けて他人は開けない
        check.expect(L1TrashBinService.canOpenPost(owner, bin),
                "L1: 所有者はポスト欄を開ける");
        check.expect(!L1TrashBinService.canOpenPost(stranger, bin),
                "L1: 他人はポスト欄を開けない");
        L1TrashBinBlockEntity unownedProbe = new L1TrashBinBlockEntity(L1_POS, bin.getBlockState());
        check.expect(L1TrashBinService.canOpenPost(stranger, unownedProbe),
                "L1: 所有者未定の装置は初回占有のため誰でも開ける（正典の占有導線）");

        // HOPPER観点——自動搬出入を受け付けない
        check.expect(!bin.canPlaceItem(0, new ItemStack(Items.DIAMOND)),
                "L1: 自動搬入（hopper挿入）を受け付けない");
        bin.setItem(0, new ItemStack(Items.DIAMOND, 3));
        check.expect(!bin.canTakeItem(null, 0, bin.getItem(0)),
                "L1: 自動搬出（hopper吸出し）でポスト内容を読み取られない");

        // RESTART観点——save/loadでownerと内容が保持される
        CompoundTag saved = bin.saveCustomOnly(level.registryAccess());
        L1TrashBinBlockEntity restored = new L1TrashBinBlockEntity(L1_POS, bin.getBlockState());
        restored.loadCustomOnly(saved, level.registryAccess());
        check.expect(restored.ownerUuid().map(OWNER::equals).orElse(false)
                        && "vs49_owner".equals(restored.ownerName())
                        && restored.getItem(0).getCount() == 3,
                "L1: 再起動相当のsave/loadでownerとポスト内容が保持される");

        // BREAK観点——破壊しても現実側へ内容が落ちず、国側へ転送される
        for (int slot = 0; slot < bin.getContainerSize(); slot++) {
            bin.setItem(slot, ItemStack.EMPTY);
        }
        bin.setItem(0, new ItemStack(Items.DIAMOND, 5));
        bin.setItem(1, new ItemStack(Items.BONE, 7));
        long overworldDropsBefore = countDropsNear(level, L1_POS);
        level.removeBlock(L1_POS, false);
        long overworldDropsAfter = countDropsNear(level, L1_POS);
        check.expect(overworldDropsAfter == overworldDropsBefore,
                "L1: 他人が破壊しても内容物は現実側へ落ちない（国側の本人サイトへ転送）");
    }

    private static void verifyL2(VerificationChecker check, ServerLevel level) {
        level.setBlock(L2_POS, UnderstoryBlocks.L2_TRASH_BIN.get().defaultBlockState(), 3);
        if (!(level.getBlockEntity(L2_POS) instanceof L2TrashBinBlockEntity bin)) {
            check.expect(false, "L2ゴミ箱のblock entityが配置される");
            return;
        }
        bin.setOwner(OWNER, "vs49_owner");

        CompoundTag saved = bin.saveCustomOnly(level.registryAccess());
        L2TrashBinBlockEntity restored = new L2TrashBinBlockEntity(L2_POS, bin.getBlockState());
        restored.loadCustomOnly(saved, level.registryAccess());
        check.expect(restored.ownerUuid().map(OWNER::equals).orElse(false)
                        && "vs49_owner".equals(restored.ownerName()),
                "L2: 再起動相当のsave/loadでowner情報が保持される");
    }

    /** stranded/molderに共通する期限なしキャッシュの検査——再起動保持・破壊時に内容が失われない・回収経路。 */
    private static void verifyCache(VerificationChecker check, ServerLevel level, String targetId, BlockPos pos, BlockState state) {
        String label = targetId.equals("stranded_items") ? "残置物" : "没腐遺留物";
        level.setBlock(pos, state, 3);
        if (!(level.getBlockEntity(pos) instanceof PersistentItemCacheBlockEntity cache)) {
            check.expect(false, label + "のblock entityが配置される");
            return;
        }
        cache.setItem(0, new ItemStack(Items.DIAMOND, 4));
        cache.setItem(1, new ItemStack(Items.BONE, 2));

        CompoundTag saved = cache.saveCustomOnly(level.registryAccess());
        PersistentItemCacheBlockEntity restored = cache instanceof StrandedItemsBlockEntity
                ? new StrandedItemsBlockEntity(pos, state)
                : new MolderRemainsBlockEntity(pos, state);
        restored.loadCustomOnly(saved, level.registryAccess());
        check.expect(restored.getItem(0).getCount() == 4 && restored.getItem(1).getCount() == 2,
                label + ": 再起動相当のsave/loadで内容が保持される");

        // 破壊観点——正典「期限なく国に残る」どおり、壊れても内容物は期限なし物品として残る
        long dropsBefore = countDropsNear(level, pos);
        level.removeBlock(pos, false);
        java.util.List<ItemEntity> drops = level.getEntitiesOfClass(ItemEntity.class, new AABB(pos).inflate(4.0D));
        long cacheDrops = drops.stream().filter(entity ->
                entity.getItem().is(Items.DIAMOND) || entity.getItem().is(Items.BONE)).count();
        check.expect(cacheDrops >= 2 && drops.size() > dropsBefore,
                label + ": 破壊しても内容物が期限なし物品として残り失われない"
                        + "（cacheDrops=" + cacheDrops + " drops=" + drops.size() + " before=" + dropsBefore + "）");
        // setUnlimitedLifetimeはageを-32768へ倒して実質消滅しない仕組み（lifespanではない）
        boolean unlimited = drops.stream()
                .filter(entity -> entity.getItem().is(Items.DIAMOND) || entity.getItem().is(Items.BONE))
                .allMatch(entity -> !entity.getItem().isEmpty() && entity.getAge() < 0);
        check.expect(unlimited && drops.stream().anyMatch(entity -> entity.getItem().is(Items.DIAMOND) || entity.getItem().is(Items.BONE)),
                label + ": 退避した物品は期限なしで消滅しない");
        for (ItemEntity entity : drops) {
            entity.discard();
        }
    }

    /** 携行品——bundle内容がitemスタックのNBTで保持されること（他人インベントリ不可侵はvanilla前提）。 */
    private static void verifyPortableContainer(VerificationChecker check, ServerLevel level) {
        ItemStack pouch = new ItemStack(UnderstoryItems.SALVAGE_POUCH.get());
        java.util.List<ItemStack> inner = java.util.List.of(new ItemStack(Items.DIAMOND, 2));
        pouch.set(DataComponents.BUNDLE_CONTENTS, new BundleContents(inner));
        boolean roundtrip = ItemStack.parse(level.registryAccess(), pouch.save(level.registryAccess()))
                .map(parsed -> {
                    BundleContents contents = parsed.get(DataComponents.BUNDLE_CONTENTS);
                    if (contents == null) {
                        return false;
                    }
                    java.util.List<ItemStack> items = new java.util.ArrayList<>();
                    contents.items().forEach(items::add);
                    return items.size() == 1 && items.get(0).getCount() == 2;
                }).orElse(false);
        check.expect(roundtrip, "携行品: bundle内容がitem NBTのsave/loadで保持される（再起動で消えない）");
    }

    /** 各行のプライバシー区分と正典判定が意図どおり宣言されていることの自己検査。 */
    private static void verifyPrivacyClassifications(VerificationChecker check) {
        check.expect(OwnerPrivacyRegistry.row("stranded_items").privacyClass()
                        == OwnerPrivacyRegistry.PrivacyClass.PROVENANCE_SHARED,
                "残置物は由来保持つき共有と判定される（他人回収は正典・漏洩でない）");
        check.expect(OwnerPrivacyRegistry.row("molder_remains").privacyClass()
                        == OwnerPrivacyRegistry.PrivacyClass.PROVENANCE_SHARED,
                "没腐遺留物は由来保持つき共有と判定される");
        check.expect(OwnerPrivacyRegistry.row("portable_container").privacyClass()
                        == OwnerPrivacyRegistry.PrivacyClass.OWNER_EXCLUSIVE,
                "携行品は本人限定と判定される");
        check.expect(OwnerPrivacyRegistry.row("village_common_bin").privacyClass()
                        == OwnerPrivacyRegistry.PrivacyClass.PUBLIC,
                "村の共同箱は公共と判定される（個人データを持たない）");
    }

    /** payload台帳の自己検査——重複なし・クラス実在・broadcastableの意味論。 */
    private static void verifyPayloadRegistry(VerificationChecker check) {
        java.util.Set<String> seen = new java.util.HashSet<>();
        boolean noDuplicates = PayloadPrivacyRegistry.ROWS.stream().allMatch(row -> seen.add(row.payloadSimpleName()));
        check.expect(noDuplicates, "payload台帳に重複登録がない");

        boolean allExist = PayloadPrivacyRegistry.ROWS.stream().allMatch(row -> {
            try {
                Class.forName("com.understory.network." + row.payloadSimpleName());
                return true;
            } catch (ClassNotFoundException e) {
                return false;
            }
        });
        check.expect(allExist, "payload台帳の全行が実在するpayloadクラスを指す");

        check.expect(!PayloadPrivacyRegistry.broadcastable("OpenInvitationPayload")
                        && !PayloadPrivacyRegistry.broadcastable("EdgeCompassTargetPayload"),
                "personal区分payloadはbroadcast不可と判定される");
        check.expect(PayloadPrivacyRegistry.broadcastable("MoonlightCycleSyncPayload")
                        && PayloadPrivacyRegistry.broadcastable("EndingVisualPayload"),
                "shared区分payloadはbroadcast可能と判定される");
    }

    /** menu行の正典判定自己検査——共用施設はPUBLIC、L1 menuはowner限定側の一部。 */
    private static void verifyMenuClassifications(VerificationChecker check) {
        check.expect(OwnerPrivacyRegistry.row("salvage_forge").privacyClass()
                        == OwnerPrivacyRegistry.PrivacyClass.PUBLIC,
                "鍛錬の庭は共用施設（PUBLIC）と判定される");
        check.expect(OwnerPrivacyRegistry.row("naming_stand").privacyClass()
                        == OwnerPrivacyRegistry.PrivacyClass.PUBLIC,
                "名付けの台は共用装置（PUBLIC）と判定される");
        check.expect(OwnerPrivacyRegistry.row("l1_trash_bin").ownerClassSimpleNames().contains("L1TrashBinMenu"),
                "L1 menuはowner限定側の検査面に含まれる");
    }

    private static long countDropsNear(ServerLevel level, BlockPos pos) {
        return level.getEntitiesOfClass(ItemEntity.class, new AABB(pos).inflate(4.0D)).size();
    }

    private static CompoundTag saveEntity(ServerLevel level, BlockPos pos) {
        BlockEntity entity = level.getBlockEntity(pos);
        return entity != null ? entity.saveCustomOnly(level.registryAccess()) : null;
    }

    private static void restore(ServerLevel level, BlockPos pos, BlockState before, CompoundTag entityBefore) {
        level.setBlock(pos, before, 3);
        BlockEntity entity = level.getBlockEntity(pos);
        if (entityBefore != null && entity != null) {
            entity.loadCustomOnly(entityBefore, level.registryAccess());
        }
    }
}
