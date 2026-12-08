package com.understory.verify;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.understory.foreign.ForeignBlockDisplay;
import com.understory.foreign.UnderstoryEntities;
import com.understory.item.OriginData;
import com.understory.item.UnderstoryDataComponents;
import com.understory.foreign.ForeignOverlayData;
import com.understory.foreign.OverlayService;
import com.understory.attachment.PlayerDiscards;
import com.understory.attachment.UnderstoryAttachments;
import com.understory.bin.L1BinBlockEntity;
import com.understory.discard.DiscardSiteService;
import com.understory.item.UnderstoryItems;
import com.understory.transfer.TransferService;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

/**
 * スパイク検証用の開発コマンド——クライアント実機検証工程で使用。
 * 本実装ではコマンド自体は残さない（検証用の足場）。
 *
 *   /understory foreign           足元に異物表示ブロックを出す（初期は誰にも見えない）
 *   /understory discover          自分を発見者に登録し、実体を再スポーンして追跡を再評価
 *   /understory origin_paper      由来付きの紙を手に入れる（由来札ツールチップの確認用）
 *   /understory discard_generate  ゴミ箱投入イベントを実行し、自分の捨て場を生成する
 *   /understory discard_status    自分の捨て場生成状態と着弾/届き先解決を表示する
 *   /understory transfer          箱転移の往路を実行（国へ）
 *   /understory bin_test_kit      L1 ゴミ箱検証用に没の板材16個とゴミ箱1個を付与
 *   /understory bin_insert_origin 近くのL1へ名付き紙を投入し由来物経路を検証
 *   /understory bin_insert_garbage 近くのL1へ土65個を投入しフォールバック経路を検証
 *   /understory bin_deliver       近くのL1へ返礼検証用の紙を届ける
 *   /understory bin_status        自分の投入統計・個別記憶・招待状トリガー状態を表示
 */
public final class DebugCommands {

    private DebugCommands() {
    }

    public static void register(RegisterCommandsEvent event) {
        LiteralArgumentBuilder<CommandSourceStack> root = Commands.literal("understory")
                .requires(src -> src.hasPermission(2))

                .then(Commands.literal("foreign").executes(ctx -> {
                    ServerPlayer player = ctx.getSource().getPlayerOrException();
                    ServerLevel level = player.serverLevel();
                    BlockPos pos = player.blockPosition();
                    ForeignBlockDisplay display = new ForeignBlockDisplay(UnderstoryEntities.FOREIGN_BLOCK_DISPLAY.get(), level);
                    display.setPos(pos.getX() + 0.5, pos.getY() + 1.0, pos.getZ() + 0.5);
                    display.setDisplayedState(Blocks.GLASS.defaultBlockState());
                    level.addFreshEntity(display);
                    ctx.getSource().sendSuccess(() -> net.minecraft.network.chat.Component.literal(
                            "異物表示ブロックを配置（発見者未登録——誰にも見えないはず）"), false);
                    return 1;
                }))

                .then(Commands.literal("discover").executes(ctx -> {
                    ServerPlayer player = ctx.getSource().getPlayerOrException();
                    ServerLevel level = player.serverLevel();
                    var displays = level.getEntitiesOfClass(ForeignBlockDisplay.class, player.getBoundingBox().inflate(16.0));
                    if (displays.isEmpty()) {
                        ctx.getSource().sendFailure(net.minecraft.network.chat.Component.literal("近くに異物表示ブロックがない"));
                        return 0;
                    }
                    ForeignBlockDisplay display = displays.get(0);
                    display.addDiscoverer(player.getUUID());
                    // 追跡再評価は区画移動時のみ——再スポーンして即時反映（遅延発見の本実装課題として docs に注記）
                    net.minecraft.nbt.CompoundTag nbt = new net.minecraft.nbt.CompoundTag();
                    display.saveWithoutId(nbt);
                    display.discard();
                    ForeignBlockDisplay respawned = new ForeignBlockDisplay(UnderstoryEntities.FOREIGN_BLOCK_DISPLAY.get(), level);
                    respawned.load(nbt);
                    level.addFreshEntity(respawned);
                    ctx.getSource().sendSuccess(() -> net.minecraft.network.chat.Component.literal(
                            "発見者に登録・再スポーン——見えるはず"), false);
                    return 1;
                }))

                .then(Commands.literal("origin_paper").executes(ctx -> {
                    ServerPlayer player = ctx.getSource().getPlayerOrException();
                    ItemStack stack = new ItemStack(Items.PAPER, 1);
                    stack.set(UnderstoryDataComponents.ORIGIN.get(),
                            OriginData.of(player.getUUID(), player.getGameProfile().getName(), "捨て場の祠", "がらくた", "誰かの宝物"));
                    player.getInventory().add(stack);
                    ItemStack others = new ItemStack(Items.PAPER, 1);
                    others.set(UnderstoryDataComponents.ORIGIN.get(),
                            OriginData.of(java.util.UUID.randomUUID(), "よその誰か", "海沿いの捨て場", "がらくた", "鍵のかかった箱"));
                    player.getInventory().add(others);
                    ItemStack unknown = new ItemStack(Items.PAPER, 1);
                    unknown.set(UnderstoryDataComponents.ORIGIN.get(), OriginData.unknown("読まれなかった港", "がらくた", ""));
                    player.getInventory().add(unknown);
                    ctx.getSource().sendSuccess(() -> net.minecraft.network.chat.Component.literal(
                            "由来付き紙3件（自分/他人/不明）を付与——ホバーで由来札を確認"), false);
                    return 1;
                }))

                .then(Commands.literal("overlay").executes(ctx -> {
                    ServerPlayer player = ctx.getSource().getPlayerOrException();
                    ForeignOverlayData data = OverlayService.data(player.getServer());
                    // 目視判別しやすい異質パッチ——足元前方に色抜け/歪みの試験ブロック列（ガラス＝仮の異物質感）
                    BlockPos base = player.blockPosition().offset(3, 0, 3);
                    data.clear();
                    for (int dx = 0; dx < 4; dx++) {
                        for (int dz = 0; dz < 4; dz++) {
                            for (int dy = 0; dy < 3; dy++) {
                                data.putFake(base.offset(dx, dy, dz),
                                        dy == 2 ? Blocks.PURPUR_BLOCK.defaultBlockState() : Blocks.GLASS.defaultBlockState());
                            }
                        }
                    }
                    data.addDiscoverer(player.getUUID());
                    OverlayService.sendOverlay(player, data);
                    ctx.getSource().sendSuccess(() -> net.minecraft.network.chat.Component.literal(
                            "偽地形オーバーレイを定義・送信——発見者のあなたにだけ見えるはず"), false);
                    return 1;
                }))

                .then(Commands.literal("discard_generate").executes(ctx -> {
                    ServerPlayer player = ctx.getSource().getPlayerOrException();
                    var result = DiscardSiteService.onObjectDiscarded(
                            player.getServer(), player, DiscardSiteService.DiscardObjectKind.L1_BIN);
                    ctx.getSource().sendSuccess(() -> net.minecraft.network.chat.Component.literal(
                            result.map(r -> "ゴミ箱投入イベントを実行——捨て場: " + formatPos(r.position())
                                    + " / 新規生成: " + r.newlyGenerated()
                                    + " / 中心の箱を確認してください")
                                    .orElse("捨て場生成イベントとして処理されませんでした")), false);
                    return result.isPresent() ? 1 : 0;
                }))

                .then(Commands.literal("discard_status").executes(ctx -> {
                    ServerPlayer player = ctx.getSource().getPlayerOrException();
                    boolean generated = DiscardSiteService.isSiteGenerated(player.getServer(), player.getUUID());
                    BlockPos landing = DiscardSiteService.resolveTransferLanding(player.getServer(), player.getUUID());
                    var garbage = DiscardSiteService.resolveGarbageArrival(player.getServer(), player.getUUID());
                    ctx.getSource().sendSuccess(() -> net.minecraft.network.chat.Component.literal(
                            "捨て場生成: " + generated
                                    + " / 着弾解決: " + formatPos(landing)
                                    + " / ガラクタ届き先: " + garbage.zone() + " " + formatPos(garbage.position())), false);
                    return 1;
                }))

                .then(Commands.literal("transfer").executes(ctx -> {
                    ServerPlayer player = ctx.getSource().getPlayerOrException();
                    var id = TransferService.enterBin(player, player.getUUID(), player.blockPosition(), player.getServer());
                    ctx.getSource().sendSuccess(() -> net.minecraft.network.chat.Component.literal(
                            "転移実行——口ID: " + id.map(String::valueOf).orElse("失敗")), false);
                    return 1;
                }))

                .then(Commands.literal("bin_test_kit").executes(ctx -> {
                    ServerPlayer player = ctx.getSource().getPlayerOrException();
                    player.getInventory().add(new ItemStack(UnderstoryItems.FORSAKEN_PLANKS.get(), 16));
                    player.getInventory().add(new ItemStack(UnderstoryItems.L1_BIN_ITEM.get(), 1));
                    ctx.getSource().sendSuccess(() -> net.minecraft.network.chat.Component.literal(
                            "L1検証セットを付与——没の板材16個（クラフト確認用）とゴミ箱1個"), false);
                    return 1;
                }))

                .then(Commands.literal("bin_insert_origin").executes(ctx -> {
                    ServerPlayer player = ctx.getSource().getPlayerOrException();
                    ItemStack paper = new ItemStack(Items.PAPER);
                    paper.set(DataComponents.CUSTOM_NAME, Component.literal("検証用の手紙"));
                    boolean inserted = insertIntoNearestBin(player, paper);
                    if (inserted) {
                        ctx.getSource().sendSuccess(() -> net.minecraft.network.chat.Component.literal(
                                "近くのL1へ名付き紙を投入——由来物記録と初投入トリガーを確認"), false);
                    } else {
                        ctx.getSource().sendFailure(net.minecraft.network.chat.Component.literal("近くに投入可能なL1ゴミ箱がない"));
                    }
                    return inserted ? 1 : 0;
                }))

                .then(Commands.literal("bin_insert_garbage").executes(ctx -> {
                    ServerPlayer player = ctx.getSource().getPlayerOrException();
                    boolean inserted = insertIntoNearestBin(player, new ItemStack(Items.DIRT, 65));
                    if (inserted) {
                        ctx.getSource().sendSuccess(() -> net.minecraft.network.chat.Component.literal(
                                "近くのL1へ土65個を投入——次回開封でフォールバックトリガーを確認"), false);
                    } else {
                        ctx.getSource().sendFailure(net.minecraft.network.chat.Component.literal("近くに投入可能なL1ゴミ箱がない"));
                    }
                    return inserted ? 1 : 0;
                }))

                .then(Commands.literal("bin_deliver").executes(ctx -> {
                    ServerPlayer player = ctx.getSource().getPlayerOrException();
                    L1BinBlockEntity bin = findNearestBin(player);
                    if (bin == null) {
                        ctx.getSource().sendFailure(net.minecraft.network.chat.Component.literal("近くにL1ゴミ箱がない"));
                        return 0;
                    }
                    ItemStack delivered = new ItemStack(Items.PAPER);
                    delivered.set(DataComponents.CUSTOM_NAME, Component.literal("返礼の検証"));
                    bin.deliverPost(delivered);
                    ctx.getSource().sendSuccess(() -> net.minecraft.network.chat.Component.literal(
                            "近くのL1へ返礼検証用の紙を配達——開いて届きもの欄を確認"), false);
                    return 1;
                }))

                .then(Commands.literal("bin_status").executes(ctx -> {
                    ServerPlayer player = ctx.getSource().getPlayerOrException();
                    PlayerDiscards data = player.getData(UnderstoryAttachments.PLAYER_DISCARDS.get());
                    String latest = data.discardHistory().isEmpty()
                            ? "なし"
                            : data.discardHistory().getLast().itemId() + "×" + data.discardHistory().getLast().count()
                                    + " (" + data.discardHistory().getLast().originType() + ")";
                    ctx.getSource().sendSuccess(() -> net.minecraft.network.chat.Component.literal(
                            "投入統計: total=" + data.discardStatistics().getOrDefault("total_count", 0)
                                    + " garbage=" + data.discardStatistics().getOrDefault("garbage_count", 0)
                                    + " / 個別記憶=" + data.discardHistory().size() + "件"
                                    + " / 最新=" + latest
                                    + " / 招待状トリガー=" + data.invitationTriggered()), false);
                    return 1;
                }));

        event.getDispatcher().register(root);
    }

    private static boolean insertIntoNearestBin(ServerPlayer player, ItemStack stack) {
        L1BinBlockEntity bin = findNearestBin(player);
        if (bin == null) {
            return false;
        }
        for (int slot = 0; slot < L1BinBlockEntity.INPUT_SLOTS; slot++) {
            if (bin.inputHandler().getStackInSlot(slot).isEmpty()) {
                bin.inputHandler().setStackInSlot(slot, stack.copy());
                bin.attributeInput(slot, player);
                if (bin.getLevel() instanceof ServerLevel serverLevel) {
                    L1BinBlockEntity.serverTick(serverLevel, bin.getBlockPos(), bin.getBlockState(), bin);
                }
                return true;
            }
        }
        return false;
    }

    private static L1BinBlockEntity findNearestBin(ServerPlayer player) {
        ServerLevel level = player.serverLevel();
        BlockPos center = player.blockPosition();
        L1BinBlockEntity nearest = null;
        double nearestDistance = Double.MAX_VALUE;
        for (BlockPos pos : BlockPos.betweenClosed(center.offset(-5, -3, -5), center.offset(5, 3, 5))) {
            if (level.getBlockEntity(pos) instanceof L1BinBlockEntity bin) {
                double distance = pos.distSqr(center);
                if (distance < nearestDistance) {
                    nearest = bin;
                    nearestDistance = distance;
                }
            }
        }
        return nearest;
    }

    private static String formatPos(BlockPos pos) {
        return pos.getX() + "," + pos.getY() + "," + pos.getZ();
    }
}
