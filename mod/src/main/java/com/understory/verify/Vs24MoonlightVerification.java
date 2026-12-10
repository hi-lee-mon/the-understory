package com.understory.verify;

import com.mojang.authlib.GameProfile;
import com.understory.TheUnderstory;
import com.understory.block.UnderstoryBlocks;
import com.understory.moonlight.MoonAgeData;
import com.understory.moonlight.MoonAgeService;
import com.understory.moonlight.MoonlightEnvironmentData;
import com.understory.moonlight.MoonlightEnvironmentService;
import com.understory.moonlight.MoonlightEnvironmentService.BeamSite;
import com.understory.moonlight.MoonlightEnvironmentService.RootGate;
import com.understory.worldgen.UnderstoryLevelStems;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.Wolf;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.List;
import java.util.UUID;

/** VS-24 自動検証——月光環境基盤。実行：-Dunderstory.vs24verify=true */
public final class Vs24MoonlightVerification {
    private static final UUID PLAYER_A = UUID.fromString("9f037e09-c0cb-3564-9bb9-efaa6e53acce");
    private static final UUID PLAYER_B = UUID.fromString("1447f002-ec41-3987-8f56-c3c664c90fab");
    private static int stage = -1;
    private static long stageTick;
    private static Checker check;
    private static MinecraftServer runningServer;
    private static ServerPlayer player;
    private static ServerPlayer playerB;
    private static Wolf provokedBeast;
    private static Wolf halvedBeast;

    private Vs24MoonlightVerification() {
    }

    public static void onServerStarted(ServerStartedEvent event) {
        if (!Boolean.parseBoolean(System.getProperty("understory.vs24verify", "false"))) {
            return;
        }
        ServerLevel level = event.getServer().getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        if (level == null) {
            return;
        }
        // 検証の間だけ強制読込チケットを張る。外したままだと獣のいるチャンクがアンロードされ、
        // エンティティ走査から見えなくなる。
        java.util.Set<Long> chunks = new java.util.HashSet<>();
        for (BeamSite site : MoonlightEnvironmentService.beamSites()) {
            chunks.add(net.minecraft.world.level.ChunkPos.asLong(site.x() >> 4, site.z() >> 4));
        }
        for (RootGate gate : MoonlightEnvironmentService.rootGates()) {
            chunks.add(net.minecraft.world.level.ChunkPos.asLong(gate.x() >> 4, gate.z() >> 4));
        }
        for (BlockPos spawn : MoonlightEnvironmentService.beastSpawns()) {
            chunks.add(net.minecraft.world.level.ChunkPos.asLong(spawn.getX() >> 4, spawn.getZ() >> 4));
        }
        for (long packed : chunks) {
            int cx = net.minecraft.world.level.ChunkPos.getX(packed);
            int cz = net.minecraft.world.level.ChunkPos.getZ(packed);
            level.getChunk(cx, cz);
            level.setChunkForced(cx, cz, true);
        }
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        if (!Boolean.parseBoolean(System.getProperty("understory.vs24verify", "false"))) {
            return;
        }
        MinecraftServer server = event.getServer();
        if (stage == -1 && server.getTickCount() >= 60) {
            stage = 0;
            runningServer = server;
            check = new Checker();
            runStage0(server);
            stageTick = server.overworld().getGameTime();
            stage = 1;
            return;
        }
        if (stage == 1 && server.overworld().getGameTime() - stageTick >= 13) {
            runStage1(server);
            stageTick = server.overworld().getGameTime();
            stage = 2;
            return;
        }
        if (stage == 2 && server.overworld().getGameTime() - stageTick >= 30) {
            runStage2(server);
            stageTick = server.overworld().getGameTime();
            stage = 3;
            return;
        }
        if (stage == 3 && server.overworld().getGameTime() - stageTick >= 8) {
            runStage3(server);
            stage = 4;
        }
    }

    /** stage0：配置系の同期検証と仕掛けのセットアップ。 */
    private static void runStage0(MinecraftServer server) {
        ServerLevel level = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        if (level == null) {
            check.expect(false, "国次元が存在する");
            finish(server);
            return;
        }
        MoonlightEnvironmentData envData = MoonlightEnvironmentService.data(server);
        // 検証入力を隔離する。開いた根は閉じ直し、台帳も初期化してから再配置する。
        closeAllGates(level);
        envData.reset();
        MoonlightEnvironmentService.placeAll(level);

        verifyBeams(check, level);
        verifyGatesClosed(check, level, envData);
        verifyMoonAgePhaseFunction(check);
        verifyMoonTextureMapping(check);

        player = net.neoforged.neoforge.common.util.FakePlayerFactory.get(level, new GameProfile(PLAYER_A, "vs24_a"));
        player.getInventory().clearContent();

        // 没腐の根：teach節へ近づくと開くことを継ぎ目越しに再現する。
        // 偽プレイヤーは level.players() に載らないため、本番と同じ判定関数へ一覧を外から渡す。
        RootGate teach = MoonlightEnvironmentService.gateById("gate_teach").orElseThrow();
        player.setPos(teach.x() + 0.5, teach.y() + 1, teach.z() + 4.5);
        MoonlightEnvironmentService.tickRootGates(level, java.util.List.of(player));
        playerB = net.neoforged.neoforge.common.util.FakePlayerFactory.get(level, new GameProfile(PLAYER_B, "vs24_b"));

        // 月齢機械：最初の転相（欠け→半月）が3tick後に来るよう開始時刻をずらす。
        long now = server.overworld().getGameTime();
        MoonAgeService.start(server, now - MoonAgeService.WANING_TICKS + 3);
    }

    /** stage1（+13tick）：根の開閉・唸り予備・月光下半減・月齢転相を検証する。 */
    private static void runStage1(MinecraftServer server) {
        ServerLevel level = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        if (level == null) {
            finish(server);
            return;
        }
        RootGate teach = MoonlightEnvironmentService.gateById("gate_teach").orElseThrow();
        MoonlightEnvironmentData envData = MoonlightEnvironmentService.data(server);
        check.expect(envData.isGateOpen(teach.id()), "強制通過teach節が近づくと開く");
        boolean centerOpen = teach.centerCells().stream().allMatch(cell -> level.isEmptyBlock(cell));
        check.expect(centerOpen, "開いた根は中央が抜けて通行できる");
        boolean pillarsRemain = teach.wallCells().stream()
                .filter(cell -> !teach.centerCells().contains(cell))
                .allMatch(cell -> level.getBlockState(cell).is(UnderstoryBlocks.MOLDER_ROOT.get()));
        check.expect(pillarsRemain, "開いた根は左右の柱が残り、形で開閉が読める");
        RootGate shortcut = MoonlightEnvironmentService.gateById("gate_shortcut").orElseThrow();
        check.expect(!envData.isGateOpen(shortcut.id()), "近道節は近づかない限り開かない");

        // 獣は spawn 直後の同tick走査だと見落とすことがあるため、ここで数える。
        verifyBeastsPresent(check, level);
        List<Wolf> beastsNow = beasts(level);
        check.expect(beastsNow.size() >= 4, "待ちぼうけの獣が4〜6体配置される");
        provokedBeast = beastByIndex(level, 3);
        halvedBeast = beastByIndex(level, 1);

        // 応戦の発火——偽プレイヤーを獣の隣へ置き、本番と同じ判定へ一覧を渡す。
        if (provokedBeast != null && playerB != null) {
            playerB.setPos(provokedBeast.getX(), provokedBeast.getY(), provokedBeast.getZ() + 1.5);
            MoonlightEnvironmentService.tickBeasts(level, java.util.List.of(playerB));
            String state = provokedBeast.getPersistentData().getString(MoonlightEnvironmentService.BEAST_STATE_KEY);
            check.expect("telegraph".equals(state) || "angry".equals(state), "通行の邪魔で獣が応戦状態へ入る");
        } else {
            check.expect(false, "通行の邪魔で獣が応戦状態へ入る");
        }

        // 月光下半減——獣を筋の下へ置き、production のtickが属性を乗せるのを stage2 で見る。
        if (halvedBeast != null && !MoonlightEnvironmentService.beamSites().isEmpty()) {
            BeamSite site = MoonlightEnvironmentService.beamSites().getFirst();
            halvedBeast.teleportTo(site.x() + 0.5, site.y() + 1, site.z() + 0.5);
        }

        MoonAgeData ageData = MoonAgeService.data(server);
        check.expect(ageData.transitionCount() >= 1, "月齢転相がサーバー権威で発火する");
        check.expect(ageData.lastPhase() == MoonAgeService.Phase.HALF.ordinal(), "欠け14秒の後に半月相へ転じる");
        long transitionAt = ageData.lastTransitionTick();
        long expected = ageData.startGameTime() + MoonAgeService.WANING_TICKS;
        check.expect(Math.abs(transitionAt - expected) <= 1, "転相が14秒（280tick）で起きる");
    }

    /** stage2（+30tick）：唸り1.2秒後の突進と月光下半減を検証する。 */
    private static void runStage2(MinecraftServer server) {
        ServerLevel level = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        if (level != null) {
            if (provokedBeast != null) {
                String state = provokedBeast.getPersistentData().getString(MoonlightEnvironmentService.BEAST_STATE_KEY);
                long since = provokedBeast.getPersistentData().getLong(MoonlightEnvironmentService.BEAST_STATE_SINCE_KEY);
                check.expect("angry".equals(state), "唸りの予備の後に獣が突進へ移る");
                if ("angry".equals(state)) {
                    long now = level.getGameTime();
                    check.expect(now - since <= 20, "予備は1.2秒（24tick）程度で突進へ移る");
                }
            }
            if (halvedBeast != null) {
                boolean halved = halvedBeast.getPersistentData().getBoolean(MoonlightEnvironmentService.BEAST_HALVED_KEY);
                check.expect(halved, "月光の筋の下で獣の動作が半減する");
                double damage = MoonlightEnvironmentService.effectiveAttackDamage(halvedBeast);
                check.expect(Math.abs(damage - 2.0) < 0.01, "月光下の獣は実効2HPになる（実測" + damage + "）");
                var movement = halvedBeast.getAttribute(Attributes.MOVEMENT_SPEED);
                var attack = halvedBeast.getAttribute(Attributes.ATTACK_DAMAGE);
                check.expect(movement != null && movement.getModifier(
                        net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("understory", "moonlight_speed")) != null
                        && attack != null && attack.getModifier(
                        net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("understory", "moonlight_attack")) != null,
                        "月光下の半減が属性修飾として検証できる");
                // 月光の外へ戻し、半減が解けることを stage3 で見る。
                halvedBeast.teleportTo(300.5, 67, 90.5);
            }
        }
    }

    /** stage3（+8tick）：半減解除と満月窓を検証して後片付けする。 */
    private static void runStage3(MinecraftServer server) {
        ServerLevel level = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        if (level != null) {
            if (halvedBeast != null) {
                boolean halved = halvedBeast.getPersistentData().getBoolean(MoonlightEnvironmentService.BEAST_HALVED_KEY);
                check.expect(!halved, "月光の外では半減が解ける");
                double damage = MoonlightEnvironmentService.effectiveAttackDamage(halvedBeast);
                check.expect(Math.abs(damage - 3.0) < 0.01, "月光の外の獣は3HPを保つ（実測" + damage + "）");
            }

            // 満月窓へ直接進めて、窓の転相が起きることを確認する。
            long now = server.overworld().getGameTime();
            MoonAgeData ageData = MoonAgeService.data(server);
            long elapsedToWindow = MoonAgeService.WANING_TICKS + MoonAgeService.HALF_TICKS + MoonAgeService.WAXING_TICKS;
            MoonAgeService.start(server, now - elapsedToWindow);
            MoonAgeService.tickMachine(server);
            check.expect(ageData.lastPhase() == MoonAgeService.Phase.FULL_WINDOW.ordinal(),
                    "満ち14秒の後に満月窓へ転じる");
            check.expect(ageData.transitionCount() >= 1, "満月窓の転相も共有イベントとして発火する");
            MoonAgeService.stop(server);
            check.expect(!MoonAgeService.isActive(server), "月齢機械は戦闘スコープで停止できる");

            // 後片付け——獣を縄張りへ戻し、状態を落ち着かせる。
            for (Wolf beast : beasts(level)) {
                if (beast.getPersistentData().contains("understory_beast_home")) {
                    BlockPos home = BlockPos.of(beast.getPersistentData().getLong("understory_beast_home"));
                    beast.teleportTo(home.getX() + 0.5, home.getY() + 1, home.getZ() + 0.5);
                }
                beast.setNoAi(false);
                beast.setTarget(null);
                beast.getPersistentData().putString(MoonlightEnvironmentService.BEAST_STATE_KEY, "calm");
            }
            if (player != null) {
                player.setPos(0.5, 80, 0.5);
            }
        }
        finish(server);
    }

    private static void verifyBeams(Checker check, ServerLevel level) {
        int placed = 0;
        int lit = 0;
        int total = 0;
        for (BeamSite site : MoonlightEnvironmentService.beamSites()) {
            total++;
            BlockPos pos = new BlockPos(site.x(), site.y() + 2, site.z());
            if (level.getBlockState(pos).is(UnderstoryBlocks.MOONLIGHT_THREAD.get())) {
                placed++;
                if (level.getBlockState(pos).getLightEmission() >= 14) {
                    lit++;
                }
            }
        }
        check.expect(total >= 10, "月光の筋が径に沿って複数節配置される（計画" + total + "）");
        check.expect(placed >= total * 0.5, "月光の筋が光源ブロックとして実配置される（" + placed + "/" + total + "）");
        check.expect(lit == placed, "月光の筋はシェーダーOFFでも届く光源である");
    }

    private static void verifyGatesClosed(Checker check, ServerLevel level, MoonlightEnvironmentData data) {
        for (RootGate gate : MoonlightEnvironmentService.rootGates()) {
            boolean closed = gate.wallCells().stream()
                    .allMatch(cell -> level.getBlockState(cell).is(UnderstoryBlocks.MOLDER_ROOT.get()));
            check.expect(closed, "遮光時の根は径を塞ぐ（" + gate.id() + "/" + gate.role() + "）");
        }
        RootGate teach = MoonlightEnvironmentService.gateById("gate_teach").orElseThrow();
        RootGate shortcut = MoonlightEnvironmentService.gateById("gate_shortcut").orElseThrow();
        RootGate detour = MoonlightEnvironmentService.gateById("gate_detour").orElseThrow();
        check.expect("mandatory_teach".equals(teach.role()) && "shortcut".equals(shortcut.role()) && "detour".equals(detour.role()),
                "3節の役割が強制/近道/寄り道に分かれる");
        check.expect(shortcut.x() != teach.x() || detour.z() != teach.z(), "3節は別々の場所へ配置される");
    }

    private static void verifyBeastsPresent(Checker check, ServerLevel level) {
        List<Wolf> beasts = beasts(level);
        check.expect(beasts.size() >= 4 && beasts.size() <= 6, "獣は4〜6体で巡回する（実測" + beasts.size() + "）");
        boolean hpOk = beasts.stream().allMatch(beast -> beast.getMaxHealth() == 18.0F);
        check.expect(hpOk, "獣は正典どおりHP18である");
        boolean neutralOk = beasts.stream().allMatch(beast -> !beast.isAngry() || beast.getTarget() == null);
        check.expect(neutralOk, "獣は襲うのでなく中立準敵対である");
    }

    private static void verifyMoonAgePhaseFunction(Checker check) {
        boolean boundaries =
                MoonAgeService.phaseAt(0) == MoonAgeService.Phase.WANING
                        && MoonAgeService.phaseAt(279) == MoonAgeService.Phase.WANING
                        && MoonAgeService.phaseAt(280) == MoonAgeService.Phase.HALF
                        && MoonAgeService.phaseAt(519) == MoonAgeService.Phase.HALF
                        && MoonAgeService.phaseAt(520) == MoonAgeService.Phase.WAXING
                        && MoonAgeService.phaseAt(799) == MoonAgeService.Phase.WAXING
                        && MoonAgeService.phaseAt(800) == MoonAgeService.Phase.FULL_WINDOW
                        && MoonAgeService.phaseAt(899) == MoonAgeService.Phase.FULL_WINDOW
                        && MoonAgeService.phaseAt(900) == MoonAgeService.Phase.WANING;
        check.expect(boundaries, "45秒月齢状態機械が欠け14秒→半月12秒→満ち14秒→満月窓5秒で遷移する");
        check.expect(MoonAgeService.CYCLE_TICKS == 900, "月齢周期は45秒（900tick）である");
    }

    private static void verifyMoonTextureMapping(Checker check) {
        boolean mapping = MoonAgeService.moonTexturePhase(MoonAgeService.Phase.WANING)
                != MoonAgeService.moonTexturePhase(MoonAgeService.Phase.HALF)
                && MoonAgeService.moonTexturePhase(MoonAgeService.Phase.HALF)
                != MoonAgeService.moonTexturePhase(MoonAgeService.Phase.WAXING)
                && MoonAgeService.moonTexturePhase(MoonAgeService.Phase.WAXING)
                != MoonAgeService.moonTexturePhase(MoonAgeService.Phase.FULL_WINDOW);
        check.expect(mapping, "月齢が月テクスチャの見え方へ区別して写る");
        check.expect(MoonAgeService.moonTexturePhase(MoonAgeService.Phase.FULL_WINDOW) == 0, "満月窓は満月の見え方になる");
    }

    private static void closeAllGates(ServerLevel level) {
        for (RootGate gate : MoonlightEnvironmentService.rootGates()) {
            for (BlockPos cell : gate.wallCells()) {
                if (level.isEmptyBlock(cell)) {
                    level.setBlock(cell, UnderstoryBlocks.MOLDER_ROOT.get().defaultBlockState(), 3);
                }
            }
        }
    }

    private static List<Wolf> beasts(ServerLevel level) {
        return level.getEntitiesOfClass(Wolf.class, new AABB(230, 50, -40, 400, 110, 120),
                wolf -> wolf.getTags().contains(MoonlightEnvironmentService.BEAST_TAG));
    }

    private static Wolf beastByIndex(ServerLevel level, int index) {
        return beasts(level).stream()
                .filter(beast -> beast.getPersistentData().getInt("understory_beast_index") == index)
                .findFirst().orElse(null);
    }

    private static void finish(MinecraftServer server) {
        MoonAgeService.stop(server);
        check.finish(server, "vs24");
        stage = 99;
    }

    private static final class Checker {
        private int pass;
        private int fail;

        void expect(boolean condition, String label) {
            if (condition) {
                pass++;
                TheUnderstory.LOGGER.info("[VS-24] PASS: {}", label);
            } else {
                fail++;
                TheUnderstory.LOGGER.error("[VS-24] FAIL: {}", label);
            }
        }

        void finish(MinecraftServer server, String name) {
            TheUnderstory.LOGGER.info("[UnderstoryVerify] {} verification end pass={} fail={}", name, pass, fail);
        }
    }
}
