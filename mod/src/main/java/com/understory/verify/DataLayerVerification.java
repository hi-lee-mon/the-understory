package com.understory.verify;

import com.understory.TheUnderstory;
import com.understory.attachment.PlayerDiscards;
import com.understory.attachment.UnderstoryAttachments;
import com.understory.item.OriginData;
import com.understory.item.UnderstoryDataComponents;
import com.understory.world.SharedChronicleData;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.server.ServerStartedEvent;

import java.util.Optional;
import java.util.UUID;

/**
 * H-15/H-04 スパイク検証フック——サーバー起動時にデータ層の機構成立を自動検証する。
 * H-01 と同じく自動停止式。検証完了済みのため既定＝無効——再実行は -Dunderstory.h15verify=true。
 *
 * 検証するもの：
 *   A. 由来コンポーネントの実存性——copy/スタック分割/NBT シリアライズで欠落しない（T-U2-01a の頭）
 *   B. プレイヤーアタッチメントの読み書き（FakePlayer——T-U2-02a の機構）
 *   C. SavedData 共有記録の読み書き（T-U2-02b の機構）
 *   D. コンテナ入れ出し＋セーブ/ロード横断——チェストに由来付きアイテムを入れて停止、
 *      次ランで読み出して由来が欠落していないことを確認（T-U2-01a/T-U2-02c の端到端）
 *      ※初回ラン＝書き込み、2回目ラン＝検証。同じワールドで2回起動する運用。
 *
 * 検証しないもの（クライアント実機待ち——Issue #13 に残件記録）：
 *   ・由来札の4分岐表示そのもの（クライアント描画）
 *   ・同期の非漏洩（LAN 2アカウント実機——T-U2-02d）
 *   ・copyOnDeath の死亡横断（実プレイヤーの死亡が必要）
 */
public final class DataLayerVerification {
    private static final BlockPos CHEST_POS = new BlockPos(8, 80, 8);
    private static final UUID TEST_OWNER = UUID.fromString("3f5d3a2e-0000-4a00-b000-000000000001");
    private static final UUID TEST_OWNER_2 = UUID.fromString("3f5d3a2e-0000-4a00-b000-000000000002");

    private DataLayerVerification() {
    }

    public static void onServerStarted(ServerStartedEvent event) {
        if (!Boolean.parseBoolean(System.getProperty("understory.h15verify", "false"))) {
            return;
        }
        MinecraftServer server = event.getServer();
        ServerLevel level = server.overworld();
        int pass = 0;
        int fail = 0;

        // --- A. 由来コンポーネントの実存性 ---
        ItemStack original = new ItemStack(Items.PAPER, 8);
        OriginData origin = OriginData.of(TEST_OWNER, "テスト捨て人", "捨て場の祠", "がらくた", "誰かの宝物");
        original.set(UnderstoryDataComponents.ORIGIN.get(), origin);

        // A-1: copy()
        ItemStack copied = original.copy();
        boolean a1 = origin.equals(copied.get(UnderstoryDataComponents.ORIGIN.get()));
        pass += a1 ? 1 : 0; fail += a1 ? 0 : 1;
        TheUnderstory.LOGGER.info("[H-15/04][A-1] copy() 由来保持: {}", a1 ? "PASS" : "FAIL");

        // A-2: split() スタック分割——分割された側にも由来が残ること
        ItemStack split = original.split(3);
        boolean a2 = origin.equals(split.get(UnderstoryDataComponents.ORIGIN.get()))
                && origin.equals(original.get(UnderstoryDataComponents.ORIGIN.get()));
        pass += a2 ? 1 : 0; fail += a2 ? 0 : 1;
        TheUnderstory.LOGGER.info("[H-15/04][A-2] split() 分割両側で由来保持: {}", a2 ? "PASS" : "FAIL");

        // A-3: NBT シリアライズ往復
        try {
            Tag saved = original.save(level.registryAccess());
            Optional<ItemStack> loaded = ItemStack.parse(level.registryAccess(), saved);
            OriginData restored = loaded.map(s -> s.get(UnderstoryDataComponents.ORIGIN.get())).orElse(null);
            boolean a3 = origin.equals(restored);
            pass += a3 ? 1 : 0; fail += a3 ? 0 : 1;
            TheUnderstory.LOGGER.info("[H-15/04][A-3] NBT 往復で由来保持: {}", a3 ? "PASS" : "FAIL");
        } catch (Exception e) {
            fail++;
            TheUnderstory.LOGGER.error("[H-15/04][A-3] NBT 往復で例外: FAIL", e);
        }

        // --- B. プレイヤーアタッチメント読み書き（FakePlayer）---
        try {
            var fake = FakePlayerFactory.getMinecraft(level);
            PlayerDiscards stats = PlayerDiscards.EMPTY
                    .withDiscard(new PlayerDiscards.DiscardRecord("minecraft:paper", 7, 0L, "がらくた", "prologue"))
                    .withMolderDegree(2);
            fake.setData(UnderstoryAttachments.PLAYER_DISCARDS.get(), stats);
            PlayerDiscards readBack = fake.getData(UnderstoryAttachments.PLAYER_DISCARDS.get());
            boolean b1 = stats.equals(readBack);
            pass += b1 ? 1 : 0; fail += b1 ? 0 : 1;
            TheUnderstory.LOGGER.info("[H-15/04][B-1] アタッチメント読み書き: {}", b1 ? "PASS" : "FAIL");

            // B-2: 非漏洩送信判定——持ち主本人以外には送らない述語
            boolean b2 = !UnderstoryAttachments.shouldSyncTo(fake, null)
                    && UnderstoryAttachments.shouldSyncTo(fake, fake);
            pass += b2 ? 1 : 0; fail += b2 ? 0 : 1;
            TheUnderstory.LOGGER.info("[H-15/04][B-2] 同期送信先＝本人のみ: {}", b2 ? "PASS" : "FAIL");
        } catch (Exception e) {
            fail += 2;
            TheUnderstory.LOGGER.error("[H-15/04][B] アタッチメント検証で例外: FAIL", e);
        }

        // --- C. SavedData 共有記録 ---
        try {
            var storage = level.getDataStorage();
            SharedChronicleData chronicle = storage.computeIfAbsent(SharedChronicleData.factory(), "understory_chronicle");
            int before = chronicle.counter();
            if (before == 0) {
                chronicle.addEntry("検証用の共有記録");
                TheUnderstory.LOGGER.info("[H-15/04][C-1] SavedData 初回書き込み（次ランで永続化を確認）");
            } else {
                boolean c1 = chronicle.entries().contains("検証用の共有記録");
                pass += c1 ? 1 : 0; fail += c1 ? 0 : 1;
                TheUnderstory.LOGGER.info("[H-15/04][C-1] SavedData セーブ横断で共有記録が残存: {}", c1 ? "PASS" : "FAIL");
            }
        } catch (Exception e) {
            fail++;
            TheUnderstory.LOGGER.error("[H-15/04][C] SavedData 検証で例外: FAIL", e);
        }

        // --- D. チェスト経由の端到端（コンテナ＋セーブ横断）---
        try {
            if (!(level.getBlockEntity(CHEST_POS) instanceof ChestBlockEntity) && level.getBlockState(CHEST_POS).isAir()) {
                level.setBlock(CHEST_POS, Blocks.CHEST.defaultBlockState(), 3);
            }
            BlockEntity be = level.getBlockEntity(CHEST_POS);
            if (be instanceof ChestBlockEntity chest) {
                ItemStack stored = chest.getItem(0);
                if (stored.isEmpty()) {
                    // 初回：由来付きアイテムを入れて次ランの検証に備える
                    ItemStack toStore = new ItemStack(Items.PAPER, 1);
                    toStore.set(UnderstoryDataComponents.ORIGIN.get(),
                            OriginData.of(TEST_OWNER_2, "二人目の捨て人", "海沿いの捨て場", "がらくた", "鍵のかかった箱"));
                    chest.setItem(0, toStore);
                    chest.setChanged();
                    level.setBlock(CHEST_POS, level.getBlockState(CHEST_POS), 3);
                    TheUnderstory.LOGGER.info("[H-15/04][D-1] チェストへ由来付きアイテムを書き込み（次ランで検証）");
                } else {
                    OriginData restored = stored.get(UnderstoryDataComponents.ORIGIN.get());
                    boolean d1 = restored != null
                            && restored.ownerUuid().map(TEST_OWNER_2::equals).orElse(false)
                            && "二人目の捨て人".equals(restored.ownerName())
                            && "海沿いの捨て場".equals(restored.discardedLocation());
                    pass += d1 ? 1 : 0; fail += d1 ? 0 : 1;
                    TheUnderstory.LOGGER.info("[H-15/04][D-1] チェスト経由・セーブ横断で由来保持: {}", d1 ? "PASS" : "FAIL");
                }
            } else {
                fail++;
                TheUnderstory.LOGGER.error("[H-15/04][D] チェストの設置に失敗: FAIL");
            }
        } catch (Exception e) {
            fail++;
            TheUnderstory.LOGGER.error("[H-15/04][D] チェスト検証で例外: FAIL", e);
        }

        TheUnderstory.LOGGER.info("[H-15/04] verification end: pass={} fail={}", pass, fail);
        if (Boolean.parseBoolean(System.getProperty("understory.h01halt", "true"))) {
            TheUnderstory.LOGGER.info("[H-15/04] verification complete — halting server");
            server.halt(false);
        }
    }
}
