package com.understory.moonlight;

import com.understory.block.UnderstoryBlocks;
import com.understory.content.ContentDefinitions.PlacementDefinition;
import com.understory.content.ReefLayoutDefinitions.LayoutAnchor;
import com.understory.content.ReefLayoutDefinitions.Position;
import com.understory.content.ReefLayoutDefinitions.ReefLayoutDefinition;
import com.understory.content.PlacementIndex;
import com.understory.content.UnderstoryContentManager;
import com.understory.foreign.UnderstoryEntities;
import com.understory.network.MoonlightCycleSyncPayload;
import com.understory.persistence.PersistentEntityLifecycleService;
import com.understory.salvage.ContentPlacementData;
import com.understory.salvage.ContentPlacementService;
import com.understory.worldgen.UnderstoryLevelStems;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** VS-24：月光の筋・没腐の根・待ちぼうけの獣・45秒月齢のサーバー権威サービス。 */
public final class MoonlightEnvironmentService {
    static final long ROOT_CLOSE_DELAY_TICKS = 60L;
    static final Map<String, Long> EMPTY_DYNAMIC_ROOT_SINCE = new HashMap<>();

    private MoonlightEnvironmentService() {
    }


    /** 月光の筋は主径へ沿って実光源ブロックとして置く。間隔は骨格の読み取り優先で約4m。 */



    /** 根の節は床+1/+2の二段壁。開放時は中央列を抜き、左右の根残りで開いたことを造形で示す。 */

    /** 月光は主導線なので、葉・紙・蛍だけは1ブロックずつ透かす。幹や根の壁そのものは壊さない。 */


    /** 現行の月の林では根へ南/西側から近づく。根口の光は壁の手前へ置き、通過後に初めて見える光へしない。 */

    /** teach の強制節は参道のクリア幅いっぱいへ張り、近道/寄り道は枝口らしい狭さへ留める。 */




    /** 獣は配置台帳を正本に欠損修復し、hidden既読sectionの身体は採用して重複を畳む。 */


    /** 配置された獣の活動域だけを、hidden既読sectionも含めて1体ずつへ畳む。検証配置は現在のsuiteでactiveなものだけを含める。 */

    /** 獣のlifecycle検査域。巡回網からの応戦 leash を含めても全域走査へならない範囲。 */



    /** deferred再試行では削除・種別変更を復活させず、現在の配置定義へ解決し直す。 */


    /** 後からvisibleになった重複した獣は、既にvisibleな身体を残して入場させない。 */


    /** 撃破はmissingではなく終端。同じ配置IDが後のchunk loadで欠損修復されないよう記録する。 */


    public static void onServerTick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        ServerLevel level = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        if (level == null) {
            return;
        }
        MoonlightCycleData cycle = MoonlightCycle.cycleData(server);
        // VS-25 が戦闘月齢の開始・幕間・巻き戻し・停止を所有する。
        // ここでは環境側の根・獣と、VS-14表示への定期補正だけを面倒見る。
        if (server.getTickCount() % 10 == 0) {
            MoonlightRoots.updateRoots(level);
            MoonlightBeast.updatePassiveProvocation(level);
        }
        if (server.getTickCount() % 20 == 0) {
            // chunkがメモリへ残ったままhidden→visibleへ変わる経路ではjoinが出ないことがある。
            // 獣の配置活動域だけを見るbounded監査で、後出しの重複を1秒以内に畳む。
            MoonlightBeast.dedupeLoadedWaitingBeasts(level);
            MoonlightStreaks.updateStreakIntensity(level, cycle);
            MoonlightCycle.syncCycle(server, level, cycle);
        }
    }


    /** 強制節はteachの証跡として開いたまま、近道/寄り道だけが利用後に静かへ戻る。 */

    /** 月が止まっている骨格では、月光の筋へ乗った根へ近づくことを照射発火の再現として使う。 */



    /** 実体の月光だけを戦闘月齢へ追従させる。世界時刻・空描画・戦闘判定はここへ依存させない。 */

    /** 主径の筋と、枝路の根口へ落ちる一点だけの月光。誘導線そのものは枝路へ伸ばさない。 */




    /** 検証では通常接続へ乗らない ServerPlayer を明示的に渡せるようにする。 */




    /** 月齢転相は戦闘スコープの共有イベントなので、国次元にいる全員へ同じ層で届ける。 */



    public static boolean isInMoonForest(BlockPos pos) {
        return pos.getX() >= 220 && pos.getX() <= 420 && pos.getZ() >= -60 && pos.getZ() <= 110;
    }

    /** VS-25 の対峙開始へ渡す骨格条件。素通しでは止まった月を動かさず、摘み籠を持った対峙だけが戦闘月齢を起こす。 */
    public static boolean shouldActivateCombatCycle(ServerPlayer player) {
        return isInPickingHillCombatScope(player.blockPosition()) && player.getInventory().contains(
                stack -> stack.is(com.understory.item.UnderstoryItems.PICKING_BASKET.get()));
    }

    public static boolean isInPickingHillCombatScope(BlockPos pos) {
        ReefLayoutDefinition reef = UnderstoryContentManager.reefLayout(
                ResourceLocation.fromNamespaceAndPath("understory", "moon_forest"));
        if (reef == null) {
            return false;
        }
        Position hill = MoonlightCycle.anchorPosition(reef, "picking_hill");
        return pos.distSqr(new BlockPos(hill.x(), hill.y(), hill.z())) <= 38.0D * 38.0D;
    }

    static AABB moonForestBox() {
        return new AABB(220, 45, -60, 420, 110, 110);
    }

    // ===== 公開APIのfacade——責務分割後も呼び出し側はこのクラスへ向けたままにする =====
    public static boolean materializeRoot(ServerLevel level, String placementId, PlacementDefinition placement, Position pos, ContentPlacementData state) {
        return MoonlightRoots.materializeRoot(level, placementId, placement, pos, state);
    }

    public static String rootAxis(PlacementDefinition placement) {
        return MoonlightRoots.rootAxis(placement);
    }

    public static BlockPos rootGlintPosition(BlockPos base, PlacementDefinition placement) {
        return MoonlightRoots.rootGlintPosition(base, placement);
    }

    public static int rootRadius(PlacementDefinition placement) {
        return MoonlightRoots.rootRadius(placement);
    }

    public static List<BlockPos> rootWallPositions(BlockPos base, String axis, int radius) {
        return MoonlightRoots.rootWallPositions(base, axis, radius);
    }

    public static List<BlockPos> rootPassagePositions(BlockPos base) {
        return MoonlightRoots.rootPassagePositions(base);
    }

    public static boolean rootIsOpen(ServerLevel level, BlockPos base) {
        return MoonlightRoots.rootIsOpen(level, base);
    }

    public static void closeEmptyDynamicRoots(ServerLevel level, long now) {
        MoonlightRoots.closeEmptyDynamicRoots(level, now);
    }

    public static void tryOpenRootsForPlayer(ServerLevel level, ServerPlayer player) {
        MoonlightRoots.tryOpenRootsForPlayer(level, player);
    }

    public static void openRoot(ServerLevel level, BlockPos base) {
        MoonlightRoots.openRoot(level, base);
    }

    public static void closeRoot(ServerLevel level, BlockPos base) {
        MoonlightRoots.closeRoot(level, base);
    }

    public static boolean materializeBeast(ServerLevel level, String placementId, Position pos, ContentPlacementData state) {
        return MoonlightBeast.materializeBeast(level, placementId, pos, state);
    }

    public static boolean materializeBeast(
            ServerLevel level,
            String placementId,
            Position pos,
            ContentPlacementData state,
            Position legacyPos) {
        return MoonlightBeast.materializeBeast(level, placementId, pos, state, legacyPos);
    }

    public static int dedupeLoadedWaitingBeasts(ServerLevel level) {
        return MoonlightBeast.dedupeLoadedWaitingBeasts(level);
    }

    public static PersistentEntityLifecycleService.SearchArea searchAreaForBeast(BlockPos base) {
        return MoonlightBeast.searchAreaForBeast(base);
    }

    public static void onEntityJoinLevel(EntityJoinLevelEvent event) {
        MoonlightBeast.onEntityJoinLevel(event);
    }

    public static void onLivingDeath(net.neoforged.neoforge.event.entity.living.LivingDeathEvent event) {
        MoonlightBeast.onLivingDeath(event);
    }

    public static void updatePassiveProvocation(ServerLevel level, List<ServerPlayer> players) {
        MoonlightBeast.updatePassiveProvocation(level, players);
    }

    public static void onEveFruitPicked(ServerPlayer player) {
        MoonlightBeast.onEveFruitPicked(player);
    }

    public static List<BlockPos> streakPositions() {
        return MoonlightStreaks.streakPositions();
    }

    public static boolean materializeStreak(ServerLevel level, String placementId, Position pos, ContentPlacementData state) {
        return MoonlightStreaks.materializeStreak(level, placementId, pos, state);
    }

    public static void updateStreakIntensity(ServerLevel level, MoonlightCycleData cycle) {
        MoonlightStreaks.updateStreakIntensity(level, cycle);
    }

    public static List<BlockPos> dynamicMoonlightPositions(ServerLevel level) {
        return MoonlightStreaks.dynamicMoonlightPositions(level);
    }

    public static long closeDelayTicksForVerification() {
        return MoonlightStreaks.closeDelayTicksForVerification();
    }

    public static MoonlightCycleData cycleData(MinecraftServer server) {
        return MoonlightCycle.cycleData(server);
    }

    public static boolean isMoonlit(ServerLevel level, BlockPos pos) {
        return MoonlightCycle.isMoonlit(level, pos);
    }

    public static void firePhaseCue(ServerLevel level, MoonlightCycleData cycle, List<ServerPlayer> players) {
        MoonlightCycle.firePhaseCue(level, cycle, players);
    }

    public static void syncCycle(MinecraftServer server, ServerLevel level, MoonlightCycleData cycle) {
        MoonlightCycle.syncCycle(server, level, cycle);
    }

    public static void syncCycleToPlayer(ServerPlayer player, MoonlightCycleData cycle) {
        MoonlightCycle.syncCycleToPlayer(player, cycle);
    }
}
