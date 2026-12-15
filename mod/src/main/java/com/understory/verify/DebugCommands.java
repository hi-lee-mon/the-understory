package com.understory.verify;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.understory.foreign.ForeignBlockDisplay;
import com.understory.foreign.UnderstoryEntities;
import com.understory.item.OriginData;
import com.understory.item.UnderstoryDataComponents;
import com.understory.discard.DiscardSiteService;
import com.understory.trashbin.L1TrashBinBlockEntity;
import com.understory.trashbin.L1TrashBinService;
import com.understory.transfer.TransferService;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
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
 *   /understory post_test         近くのL1ゴミ箱へ検証用の届きものを入れる
 *   /understory transfer          箱転移の往路を実行（国へ）
 *   /understory specimen_book     画面見本台——手記画面をfixture頁で開く（HG-0109c）
 *   /understory specimen_ending   画面見本台——結末綴じ画面をfixture payloadで開く（HG-0109c）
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

                .then(Commands.literal("post_test").executes(ctx -> {
                    ServerPlayer player = ctx.getSource().getPlayerOrException();
                    ServerLevel level = player.serverLevel();
                    BlockPos center = player.blockPosition();
                    L1TrashBinBlockEntity found = null;
                    for (BlockPos pos : BlockPos.betweenClosed(center.offset(-5, -3, -5), center.offset(5, 3, 5))) {
                        if (level.getBlockEntity(pos) instanceof L1TrashBinBlockEntity bin) {
                            found = bin;
                            break;
                        }
                    }
                    if (found == null) {
                        ctx.getSource().sendFailure(net.minecraft.network.chat.Component.literal("近くにL1ゴミ箱がない"));
                        return 0;
                    }
                    ItemStack post = new ItemStack(Items.PAPER, 1);
                    post.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME,
                            net.minecraft.network.chat.Component.literal("検証用の届きもの"));
                    int inserted = L1TrashBinService.depositPostItem(found, post);
                    ctx.getSource().sendSuccess(() -> net.minecraft.network.chat.Component.literal(
                            "検証用の届きものをポストへ投入——開いて受け取れるはず"), false);
                    return inserted;
                }))

                .then(Commands.literal("transfer").executes(ctx -> {
                    ServerPlayer player = ctx.getSource().getPlayerOrException();
                    var id = TransferService.enterBin(player, player.getUUID(), player.blockPosition(), player.getServer());
                    ctx.getSource().sendSuccess(() -> net.minecraft.network.chat.Component.literal(
                            "転移実行——口ID: " + id.map(String::valueOf).orElse("失敗")), false);
                    return 1;
                }))

                .then(Commands.literal("specimen_book").executes(ctx -> {
                    // 画面見本台（HG-0109c）——fixture頁で手記画面を開く。見た目の基準画像を同じ条件で撮るための足場。
                    ServerPlayer player = ctx.getSource().getPlayerOrException();
                    java.util.List<String> pages = java.util.List.of(
                            "小さな島に、ひとつの実が落ちました。月は、ずっとそれを見ていました。実は、だれにも摘まれないまま、島の土に還りました。種は、まだ眠っています。",
                            "次の者へ——　帰りは、自分の箱の口からだ。　口は浜に残る。持ち去ると、閉まる。",
                            "この頁は見本台の3枚目。頁送り・綴じ目・余白の見え方を同じ条件で確認するためのfixture。");
                    net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(player,
                            new com.understory.network.OpenBookPayload(pages, 0));
                    ctx.getSource().sendSuccess(() -> net.minecraft.network.chat.Component.literal(
                            "見本台: 手記画面をfixture頁で開く"), false);
                    return 1;
                }))

                .then(Commands.literal("specimen_ending").executes(ctx -> {
                    // 画面見本台（HG-0109c）——fixture payloadで結末綴じ画面を開く。選択は生成7・欠片3/4の固定状態。
                    ServerPlayer player = ctx.getSource().getPlayerOrException();
                    net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(player,
                            new com.understory.network.OpenEndingScreenPayload("chapter01_moon_forest", "", "", 3, 4, true, 7L,
                                    java.util.List.of(
                                            new com.understory.network.OpenEndingScreenPayload.EndingChoice("full_moon", "月を満ちさせる", "満月の先"),
                                            new com.understory.network.OpenEndingScreenPayload.EndingChoice("new_moon", "新月を受け入れる", "新月の先"))));
                    ctx.getSource().sendSuccess(() -> net.minecraft.network.chat.Component.literal(
                            "見本台: 結末綴じ画面をfixture payloadで開く（選択は送信しないこと——見本の画面を閉じるだけでよい）"), false);
                    return 1;
                }));

        event.getDispatcher().register(root);
    }

    private static String formatPos(BlockPos pos) {
        return pos.getX() + "," + pos.getY() + "," + pos.getZ();
    }
}
