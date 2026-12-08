package com.understory.verify;

import com.understory.TheUnderstory;
import com.understory.attachment.PlayerDiscards;
import com.understory.attachment.UnderstoryAttachments;
import com.understory.block.UnderstoryBlocks;
import com.understory.content.ReefLayoutDefinitions.LayoutAnchor;
import com.understory.content.ReefLayoutDefinitions.ReefLayoutDefinition;
import com.understory.content.UnderstoryContentManager;
import com.understory.discard.DiscardSiteService;
import com.understory.discard.DiscardSiteService.ArrivalTarget;
import com.understory.discard.DiscardSiteService.ArrivalZone;
import com.understory.discard.DiscardSiteService.DiscardObjectKind;
import com.understory.discard.DiscardSiteService.DiscardRoute;
import com.understory.discard.DiscardSiteService.GenerationResult;
import com.understory.world.SharedWorldStateData;
import com.understory.worldgen.UnderstoryLevelStems;
import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.server.ServerStartedEvent;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * VS-12 検証ハーネス——サーバー起動時に自分の捨て場モデルを自動検証する。
 * -Dunderstory.vs12verify=true で有効化。共有層・個別層・設置ブロックは検証後に復元する。
 */
public final class DiscardSiteVerification {
    private static final UUID OWNER = UUID.fromString("45124512-4512-4512-8512-451245124512");
    private static final UUID ORIGIN_ONLY_OWNER = UUID.fromString("45134513-4513-4513-8513-451345134513");
    private static final UUID INTRUDER = UUID.fromString("45144514-4514-4514-8514-451445144514");
    private static final ResourceLocation DRIFT_BEACH = ResourceLocation.fromNamespaceAndPath(TheUnderstory.MODID, "drift_beach");
    private static final String ATTACHMENTS_KEY = "neoforge:attachments";
    private static final String PLAYER_DISCARDS_KEY = TheUnderstory.MODID + ":player_discards";

    private DiscardSiteVerification() {
    }

    public static void onServerStarted(ServerStartedEvent event) {
        if (!Boolean.parseBoolean(System.getProperty("understory.vs12verify", "false"))) {
            return;
        }
        MinecraftServer server = event.getServer();
        ServerLevel country = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        int pass = 0;
        int fail = 0;
        SharedWorldStateData shared = DiscardSiteService.sharedData(server);
        CompoundTag sharedBefore = new CompoundTag();
        shared.save(sharedBefore, server.registryAccess());
        Map<BlockPos, BlockState> blockSnapshot = new LinkedHashMap<>();
        var fake = FakePlayerFactory.getMinecraft(server.overworld());
        PlayerDiscards fakeBefore = fake.getData(UnderstoryAttachments.PLAYER_DISCARDS.get());
        var ownerFake = FakePlayerFactory.get(server.overworld(), new GameProfile(OWNER, "vs12_owner"));
        PlayerDiscards ownerFakeBefore = ownerFake.getData(UnderstoryAttachments.PLAYER_DISCARDS.get());
        Path ownerPlayerFile = server.getWorldPath(net.minecraft.world.level.storage.LevelResource.PLAYER_DATA_DIR).resolve(OWNER + ".dat");
        byte[] ownerPlayerFileBefore;
        try {
            ownerPlayerFileBefore = Files.exists(ownerPlayerFile) ? Files.readAllBytes(ownerPlayerFile) : null;
        } catch (IOException e) {
            TheUnderstory.LOGGER.error("[VS-12] 検証前の playerdata 退避に失敗: FAIL", e);
            return;
        }

        try {
            if (country == null) {
                throw new IllegalStateException("The Understory 次元がありません");
            }

            // --- 0. 個別層：生成状態と増築段階が AttachmentType に保持される ---
            DiscardSiteService.markGenerated(fake);
            PlayerDiscards fakeAfter = fake.getData(UnderstoryAttachments.PLAYER_DISCARDS.get());
            boolean individual = fakeAfter.discardSiteGenerated() && fakeAfter.expansionStage() >= 1;
            pass += individual ? 1 : 0; fail += individual ? 0 : 1;
            TheUnderstory.LOGGER.info("[VS-12][0] 個別層へ生成状態・増築段階を保持: {}", individual ? "PASS" : "FAIL");
            fake.setData(UnderstoryAttachments.PLAYER_DISCARDS.get(), fakeBefore);

            // --- 1. 未生成時：着弾は漂着浜着弾点、ガラクタは共同堆積の自分の区画側 ---
            boolean initiallyUngenerated = !DiscardSiteService.isSiteGenerated(server, OWNER);
            BlockPos landingBefore = DiscardSiteService.resolveTransferLanding(server, OWNER);
            ArrivalTarget garbageBefore = DiscardSiteService.resolveGarbageArrival(server, OWNER);
            boolean ungeneratedBranch = initiallyUngenerated
                    && landingBefore.equals(anchor("landing_point"))
                    && garbageBefore.zone() == ArrivalZone.COMMUNAL_HEAP_PERSONAL_PLOT
                    && garbageBefore.position().equals(anchor("communal_heap"));
            pass += ungeneratedBranch ? 1 : 0; fail += ungeneratedBranch ? 0 : 1;
            TheUnderstory.LOGGER.info("[VS-12][1] 未生成時の着弾・ガラクタ届き先分岐: {}", ungeneratedBranch ? "PASS" : "FAIL");

            // --- 2. 位置割当：同じ UUID は保存往復後も同じ座標へ解決される ---
            BlockPos preview = DiscardSiteService.assignSite(server, OWNER);
            if (containsBlockEntity(country, preview)) {
                throw new IllegalStateException("検証区画に既存のブロックエンティティがあるため、内容物喪失を避けて検証を中止します: " + preview);
            }
            blockSnapshot.putAll(snapshotSite(country, preview));
            shared.restoreFrom(sharedBefore, server.registryAccess()); // 実生成イベントを未生成状態から通すためデータだけ戻す
            GenerationResult generated = DiscardSiteService.onObjectDiscarded(server, ownerFake, DiscardObjectKind.L1_BIN)
                    .orElseThrow(() -> new IllegalStateException("L1 ゴミ箱投入が生成イベントとして受理されませんでした"));
            PlayerDiscards ownerAfterEvent = ownerFake.getData(UnderstoryAttachments.PLAYER_DISCARDS.get());
            // 所有者がオフラインになった状態を再現し、以後の解決が playerdata の個別層を読むことを確認する。
            writeOfflineDiscards(server, OWNER, ownerAfterEvent);
            BlockPos assigned = DiscardSiteService.assignSite(server, OWNER);
            CompoundTag persisted = new CompoundTag();
            shared.save(persisted, server.registryAccess());
            SharedWorldStateData reloaded = SharedWorldStateData.load(persisted, server.registryAccess());
            Long reloadedPacked = reloaded.discardSiteAssignments().get(OWNER);
            boolean stableAssignment = generated.position().equals(preview)
                    && assigned.equals(preview)
                    && reloadedPacked != null
                    && BlockPos.of(reloadedPacked).equals(preview);
            pass += stableAssignment ? 1 : 0; fail += stableAssignment ? 0 : 1;
            TheUnderstory.LOGGER.info("[VS-12][2] UUID→座標割当の保存往復後の一致: {} (pos={})", stableAssignment ? "PASS" : "FAIL", preview);

            // --- 3. 生成遷移：未生成→生成済みとなり、中心の箱が核として置かれる ---
            boolean corePlaced = country.getBlockState(preview).is(UnderstoryBlocks.DISCARD_SITE_CORE.get());
            boolean generationTransition = generated.newlyGenerated()
                    && ownerAfterEvent.discardSiteGenerated()
                    && ownerAfterEvent.expansionStage() >= 1
                    && DiscardSiteService.isSiteGenerated(server, OWNER)
                    && corePlaced;
            pass += generationTransition ? 1 : 0; fail += generationTransition ? 0 : 1;
            TheUnderstory.LOGGER.info("[VS-12][3] ゴミ箱生成遷移と中心の箱の実配置: {}", generationTransition ? "PASS" : "FAIL");

            // --- 3b. 再生成補修はプレイヤー設置ブロックを壊さない ---
            BlockPos playerBuildPos = preview.offset(1, 1, 1);
            country.setBlock(playerBuildPos, Blocks.BRICKS.defaultBlockState(), 3);
            var secondGeneration = DiscardSiteService.onObjectDiscarded(server, ownerFake, DiscardObjectKind.L1_BIN);
            boolean preservesPlayerBlocks = secondGeneration.isPresent()
                    && !secondGeneration.get().newlyGenerated()
                    && country.getBlockState(playerBuildPos).is(Blocks.BRICKS)
                    && country.getBlockState(preview).is(UnderstoryBlocks.DISCARD_SITE_CORE.get());
            pass += preservesPlayerBlocks ? 1 : 0; fail += preservesPlayerBlocks ? 0 : 1;
            TheUnderstory.LOGGER.info("[VS-12][3b] 再生成補修がプレイヤー設置ブロックを保持: {}", preservesPlayerBlocks ? "PASS" : "FAIL");

            // --- 4. 生成済み時：着弾とガラクタは自分の捨て場へ分岐する ---
            BlockPos landingAfter = DiscardSiteService.resolveTransferLanding(server, OWNER);
            ArrivalTarget garbageAfter = DiscardSiteService.resolveGarbageArrival(server, OWNER);
            boolean generatedBranch = landingAfter.equals(preview)
                    && garbageAfter.zone() == ArrivalZone.OWN_DISCARD_SITE
                    && garbageAfter.position().equals(preview)
                    && !landingAfter.equals(landingBefore)
                    && !garbageAfter.position().equals(garbageBefore.position());
            pass += generatedBranch ? 1 : 0; fail += generatedBranch ? 0 : 1;
            TheUnderstory.LOGGER.info("[VS-12][4] 生成済み時の着弾・ガラクタ届き先分岐: {}", generatedBranch ? "PASS" : "FAIL");

            // --- 5. 由来のある物だけでは生成しない——初回転移は漂着浜着弾のまま ---
            // 由来物は生成イベントの受け口に入らず章アフィニティ側へ配送される。ここでは配送ルートと、
            // そのルート判定後も生成状態・初回着弾が変わらないことを否定確認する。
            var originFake = FakePlayerFactory.get(server.overworld(), new GameProfile(ORIGIN_ONLY_OWNER, "vs12_origin"));
            var originEvent = DiscardSiteService.onObjectDiscarded(server, originFake, DiscardObjectKind.ORIGIN_OBJECT);
            boolean originNegative = originEvent.isEmpty()
                    && DiscardSiteService.routeFor(DiscardObjectKind.ORIGIN_OBJECT) == DiscardRoute.CHAPTER_AFFINITY
                    && !DiscardSiteService.isSiteGenerated(server, ORIGIN_ONLY_OWNER)
                    && DiscardSiteService.resolveTransferLanding(server, ORIGIN_ONLY_OWNER).equals(anchor("landing_point"))
                    && DiscardSiteService.resolveTransferLanding(server, ORIGIN_ONLY_OWNER).equals(landingBefore);
            pass += originNegative ? 1 : 0; fail += originNegative ? 0 : 1;
            TheUnderstory.LOGGER.info("[VS-12][5] 由来のある物だけでは生成せず漂着浜着弾のまま: {}", originNegative ? "PASS" : "FAIL");

            // --- 6. 他人の箱：侵入者自身でなく箱所有者の捨て場へ解決する ---
            BlockPos intruderInOwnerBin = DiscardSiteService.resolveBinTransferLanding(server, INTRUDER, OWNER);
            BlockPos intruderInOwnBin = DiscardSiteService.resolveBinTransferLanding(server, INTRUDER, INTRUDER);
            boolean ownerResolution = intruderInOwnerBin.equals(preview)
                    && intruderInOwnBin.equals(anchor("landing_point"))
                    && !intruderInOwnerBin.equals(intruderInOwnBin);
            pass += ownerResolution ? 1 : 0; fail += ownerResolution ? 0 : 1;
            TheUnderstory.LOGGER.info("[VS-12][6] 他人の箱では侵入者でなく箱所有者の捨て場へ解決: {}", ownerResolution ? "PASS" : "FAIL");

            // --- 6b. 実着地点は高さマップの屋根でなく区画内の設計高から解決する ---
            BlockPos roofPos = preview.above(2);
            country.setBlock(roofPos, Blocks.STONE.defaultBlockState(), 3);
            BlockPos arrival = DiscardSiteService.resolveSiteArrival(country, preview);
            int arrivalDx = Math.abs(arrival.getX() - preview.getX());
            int arrivalDz = Math.abs(arrival.getZ() - preview.getZ());
            boolean arrivalInside = !arrival.equals(preview)
                    && arrival.getY() == preview.getY()
                    && Math.max(arrivalDx, arrivalDz) <= 2
                    && country.isEmptyBlock(arrival)
                    && country.isEmptyBlock(arrival.above());
            pass += arrivalInside ? 1 : 0; fail += arrivalInside ? 0 : 1;
            TheUnderstory.LOGGER.info("[VS-12][6b] 屋根があっても区画内の設計高へ着弾解決: {} (arrival={})", arrivalInside ? "PASS" : "FAIL", arrival);

            // --- 6c. 床が嵩上げされ中央柱があっても、埋まらない高さを探す ---
            for (int dx = -2; dx <= 2; dx++) {
                for (int dz = -2; dz <= 2; dz++) {
                    country.setBlock(preview.offset(dx, 0, dz), Blocks.STONE.defaultBlockState(), 3);
                }
            }
            country.setBlock(preview.above(), Blocks.STONE.defaultBlockState(), 3);
            BlockPos raisedArrival = DiscardSiteService.resolveSiteArrival(country, preview);
            int raisedDx = Math.abs(raisedArrival.getX() - preview.getX());
            int raisedDz = Math.abs(raisedArrival.getZ() - preview.getZ());
            boolean raisedFloorSafe = !raisedArrival.equals(preview)
                    && raisedArrival.getY() == preview.getY() + 1
                    && Math.max(raisedDx, raisedDz) <= 2
                    && country.isEmptyBlock(raisedArrival)
                    && country.isEmptyBlock(raisedArrival.above())
                    && !country.isEmptyBlock(raisedArrival.below());
            pass += raisedFloorSafe ? 1 : 0; fail += raisedFloorSafe ? 0 : 1;
            TheUnderstory.LOGGER.info("[VS-12][6c] 嵩上げ床と中央柱でも埋まらない着弾解決: {} (arrival={})", raisedFloorSafe ? "PASS" : "FAIL", raisedArrival);
        } catch (Exception e) {
            fail++;
            TheUnderstory.LOGGER.error("[VS-12] 検証で例外: FAIL", e);
        } finally {
            try {
                shared.restoreFrom(sharedBefore, server.registryAccess());
                for (Map.Entry<BlockPos, BlockState> entry : blockSnapshot.entrySet()) {
                    country.setBlock(entry.getKey(), entry.getValue(), 3);
                }
                fake.setData(UnderstoryAttachments.PLAYER_DISCARDS.get(), fakeBefore);
                ownerFake.setData(UnderstoryAttachments.PLAYER_DISCARDS.get(), ownerFakeBefore);
                if (ownerPlayerFileBefore == null) {
                    Files.deleteIfExists(ownerPlayerFile);
                } else {
                    Files.write(ownerPlayerFile, ownerPlayerFileBefore);
                }
            } catch (Exception e) {
                fail++;
                TheUnderstory.LOGGER.error("[VS-12] 検証状態の復元で例外: FAIL", e);
            }
        }

        TheUnderstory.LOGGER.info("[VS-12] verification end: pass={} fail={}", pass, fail);
        if (Boolean.parseBoolean(System.getProperty("understory.h01halt", "true"))) {
            TheUnderstory.LOGGER.info("[VS-12] verification complete — halting server");
            server.halt(false);
        }
    }

    private static void writeOfflineDiscards(MinecraftServer server, UUID owner, PlayerDiscards data) throws IOException {
        Path path = server.getWorldPath(net.minecraft.world.level.storage.LevelResource.PLAYER_DATA_DIR).resolve(owner + ".dat");
        Files.createDirectories(path.getParent());
        CompoundTag root = Files.exists(path)
                ? NbtIo.readCompressed(path, NbtAccounter.unlimitedHeap())
                : new CompoundTag();
        CompoundTag attachments = root.contains(ATTACHMENTS_KEY, Tag.TAG_COMPOUND)
                ? root.getCompound(ATTACHMENTS_KEY)
                : new CompoundTag();
        Tag encoded = PlayerDiscards.CODEC.encodeStart(NbtOps.INSTANCE, data).result()
                .orElseThrow(() -> new IllegalStateException("個別層の NBT エンコードに失敗しました"));
        attachments.put(PLAYER_DISCARDS_KEY, encoded);
        root.put(ATTACHMENTS_KEY, attachments);
        NbtIo.writeCompressed(root, path);
    }

    private static boolean containsBlockEntity(ServerLevel level, BlockPos center) {
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                for (int dy = -1; dy <= 2; dy++) {
                    if (level.getBlockEntity(center.offset(dx, dy, dz)) != null) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static Map<BlockPos, BlockState> snapshotSite(ServerLevel level, BlockPos center) {
        Map<BlockPos, BlockState> snapshot = new LinkedHashMap<>();
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                BlockPos floorPos = center.offset(dx, -1, dz);
                snapshot.put(floorPos, level.getBlockState(floorPos));
                for (int dy = 0; dy <= 2; dy++) {
                    BlockPos pos = center.offset(dx, dy, dz);
                    snapshot.put(pos, level.getBlockState(pos));
                }
            }
        }
        return snapshot;
    }

    private static BlockPos anchor(String name) {
        ReefLayoutDefinition beach = UnderstoryContentManager.reefLayout(DRIFT_BEACH);
        if (beach == null) {
            throw new IllegalStateException("漂着浜の配置表がありません");
        }
        LayoutAnchor anchor = beach.anchor(name);
        if (anchor == null) {
            throw new IllegalStateException("漂着浜の配置表にアンカーがありません: " + name);
        }
        return new BlockPos(anchor.position().x(), anchor.position().y(), anchor.position().z());
    }
}
