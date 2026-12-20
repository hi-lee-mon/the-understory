package com.understory.verify;

import com.mojang.authlib.GameProfile;
import com.understory.TheUnderstory;
import com.understory.attachment.PlayerDiscards;
import com.understory.attachment.UnderstoryAttachments;
import com.understory.block.UnderstoryBlocks;
import com.understory.discard.DiscardHeapService;
import com.understory.discard.OriginDeliveryData;
import com.understory.discard.OriginDeliveryService;
import com.understory.discard.DiscardSiteService;
import com.understory.foreign.UnderstoryEntities;
import com.understory.item.UnderstoryItems;
import com.understory.salvage.ContentPlacementData;
import com.understory.salvage.ContentPlacementService;
import com.understory.salvage.SalvageObjectData;
import com.understory.salvage.SalvageObjectEntity;
import com.understory.salvage.SalvagePickupService;
import com.understory.trashbin.L1TrashBinBlockEntity;
import com.understory.world.SharedWorldStateData;
import com.understory.worldgen.UnderstoryLevelStems;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.StandingSignBlock;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.server.ServerStartedEvent;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * VS-17 検証ハーネス——ガラクタ集約漂着、自分の区画/捨て場成長、不在表現を確認する。
 * 実行：-Dunderstory.vs17verify=true
 */
public final class Vs17DiscardHeapVerification {
    private static final UUID OWNER = UUID.fromString("57175717-5717-4517-8517-571757175717");
    private static final UUID VISITOR = UUID.fromString("57185718-5718-4518-8518-571857185718");
    private static final BlockPos BIN_POS = new BlockPos(5200, 200, 5200);

    private Vs17DiscardHeapVerification() {
    }

    public static void onServerStarted(ServerStartedEvent event) {
        if (!Boolean.parseBoolean(System.getProperty("understory.vs17verify", "false"))) {
            return;
        }
        MinecraftServer server = event.getServer();
        VerificationTickScheduler.schedule(server, 5, () -> new Run(server).start());
    }

    private static final class Run {
        private final MinecraftServer server;
        private final ServerLevel overworld;
        private final ServerLevel country;
        private final VerificationChecker check = new VerificationChecker("VS-17", VerificationChecker.Style.LABEL_THEN_STATUS_INFO);
        private final Map<BlockPos, BlockSnapshot> blockSnapshots = new LinkedHashMap<>();
        private SharedWorldStateData shared;
        private ContentPlacementData placements;
        private CompoundTag sharedBefore;
        private CompoundTag placementsBefore;
        private CompoundTag deliveriesBefore;
        private BlockState binPosBefore;
        private CompoundTag binEntityBefore;
        private String pickedMolderPlacementId = "";
        private ServerPlayer owner;
        private ServerPlayer visitor;
        private PlayerDiscards ownerBefore;
        private PlayerDiscards visitorBefore;
        private BlockPos plotCenter;
        private BlockPos siteCenter;
        private BlockPos visitorPlotCenter;
        private DiscardHeapService.SyncResult initialResult;
        private DiscardHeapService.SyncResult communalResult;
        private DiscardHeapService.SyncResult siteResult;
        private DiscardHeapService.SyncResult capResult;
        private boolean absenceBeforeOrigin;
        private boolean communalMainSignReadable;
        private boolean siteMainSignReadable;
        private int plotNaturalFirstAir;
        private int siteNaturalFirstAir;
        private boolean plotChunkForcedBefore;
        private boolean siteChunkForcedBefore;
        private int initialWaitStartedTick = -1;
        private int initialWaitElapsedTick = -1;

        private Run(MinecraftServer server) {
            this.server = server;
            this.overworld = server.overworld();
            this.country = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        }

        private void start() {
            try {
                prepare();
                initialWaitStartedTick = server.getTickCount();
                schedule(5, () -> {
                    initialWaitElapsedTick = server.getTickCount() - initialWaitStartedTick;
                    performDiscards();
                    schedule(12, this::verifyMain);
                });
            } catch (Exception e) {
                check.fail++;
                TheUnderstory.LOGGER.error("[VS-17] 検証の開始で例外: FAIL", e);
                finish();
            }
        }

        private void prepare() {
            if (country == null) {
                throw new IllegalStateException("The Understory 次元がありません");
            }
            shared = DiscardSiteService.sharedData(server);
            placements = ContentPlacementService.placementData(server);
            sharedBefore = new CompoundTag();
            shared.save(sharedBefore, server.registryAccess());
            placementsBefore = new CompoundTag();
            placements.save(placementsBefore, server.registryAccess());
            OriginDeliveryData deliveries = OriginDeliveryService.deliveryData(server);
            deliveriesBefore = new CompoundTag();
            deliveries.save(deliveriesBefore, server.registryAccess());
            deliveries.clearOwnerRecords(OWNER);
            binPosBefore = overworld.getBlockState(BIN_POS);
            binEntityBefore = overworld.getBlockEntity(BIN_POS) != null
                    ? overworld.getBlockEntity(BIN_POS).saveCustomOnly(overworld.registryAccess())
                    : null;

            shared.clearPlayerDiscardAssignments(OWNER);
            shared.clearPlayerDiscardAssignments(VISITOR);
            placements.clearPlacementPrefixForVerification("discard_object:" + OWNER + ":");
            owner = FakePlayerFactory.get(overworld, new GameProfile(OWNER, "vs17_owner"));
            visitor = FakePlayerFactory.get(overworld, new GameProfile(VISITOR, "vs17_visitor"));
            ownerBefore = owner.getData(UnderstoryAttachments.PLAYER_DISCARDS.get());
            visitorBefore = visitor.getData(UnderstoryAttachments.PLAYER_DISCARDS.get());
            owner.setData(UnderstoryAttachments.PLAYER_DISCARDS.get(), PlayerDiscards.EMPTY);
            visitor.setData(UnderstoryAttachments.PLAYER_DISCARDS.get(), PlayerDiscards.EMPTY);

            overworld.setBlock(BIN_POS, UnderstoryBlocks.L1_TRASH_BIN.get().defaultBlockState(), 3);
            UnderstoryBlocks.L1_TRASH_BIN.get().setPlacedBy(
                    overworld,
                    BIN_POS,
                    overworld.getBlockState(BIN_POS),
                    owner,
                    new ItemStack(UnderstoryItems.L1_TRASH_BIN_ITEM.get()));
            if (!(overworld.getBlockEntity(BIN_POS) instanceof L1TrashBinBlockEntity)) {
                throw new IllegalStateException("VS-17用のL1ゴミ箱を設置できませんでした");
            }

            plotCenter = DiscardHeapService.assignCommunalPlot(server, OWNER);
            siteCenter = DiscardSiteService.assignSite(server, OWNER);
            // 捨て場座標の事前把握のため一度割当を読むが、生成本番では未割当へ戻す。
            // 既割当だと修理経路になり、地形へ埋まった中心を作り直す初回実体化を検証できない。
            shared.clearPlayerDiscardAssignments(OWNER);
            plotCenter = DiscardHeapService.assignCommunalPlot(server, OWNER);
            visitorPlotCenter = DiscardHeapService.assignCommunalPlot(server, VISITOR);
            plotNaturalFirstAir = naturalFirstAir(plotCenter);
            siteNaturalFirstAir = naturalFirstAir(siteCenter);
            snapshotArea(plotCenter, 4);
            snapshotArea(siteCenter, 4);
            plotChunkForcedBefore = isChunkForced(plotCenter);
            siteChunkForcedBefore = isChunkForced(siteCenter);
            forceChunk(plotCenter);
            forceChunk(siteCenter);
            removeGeneratedEntities(plotCenter);
            removeGeneratedEntities(siteCenter);
        }

        private void performDiscards() {
            useBin(new ItemStack(Items.PAPER, 5));
            initialResult = sync();
            absenceBeforeOrigin = hasAbsenceSign(initialResult.center());

            useBin(new ItemStack(Items.DIRT, 7));
            useBin(new ItemStack(UnderstoryItems.MOLDER_PLANK.get(), 2));
            useBin(new ItemStack(UnderstoryItems.UNCLASSIFIABLE_OBJECT.get(), 1));
            communalResult = sync();
            communalMainSignReadable = hasReadableMainSign(communalResult.center(), "vs17_owner", "仮の区画");

            ItemStack namedPaper = new ItemStack(Items.PAPER, 1);
            namedPaper.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME, Component.literal("vs17の名付き紙"));
            useBin(namedPaper);
            useBin(new ItemStack(UnderstoryItems.UNCLASSIFIABLE_OBJECT.get(), 1));

            useBin(new ItemStack(UnderstoryItems.L1_TRASH_BIN_ITEM.get(), 1));
            siteResult = sync();
            siteMainSignReadable = hasReadableMainSign(siteResult.center(), "vs17_owner", "定着した捨て場");

            useBin(new ItemStack(Items.DIRT, 60));
            capResult = sync();
            sync();
        }

        private void verifyMain() {
            try {
                check.expect(initialWaitElapsedTick >= 5,
                        "捨て場検証の初期待機が即時実行されず5tick以上またぐ elapsed=" + initialWaitElapsedTick);
                sync();
                verifyPlacementAndAggregate();
                verifyPhysicalObjectsAndAbsence();
                verifyGrowthAndCompatibility();
                verifyIdempotenceAndVisibility();
                beginPickupRegression();
            } catch (Exception e) {
                check.fail++;
                TheUnderstory.LOGGER.error("[VS-17] 検証で例外: FAIL", e);
                finish();
            }
        }

        private void verifyPlacementAndAggregate() {
            boolean firstPlot = initialResult.communalPlot()
                    && initialResult.stage() == 0
                    && initialResult.center().equals(plotCenter)
                    && initialResult.aggregateBlocks() > 0
                    && shared.communalPlotAssignments().containsKey(OWNER);
            check.expect(firstPlot, "ガラクタだけの初回投棄で共同堆積に仮の自分の区画が出る");

            CompoundTag saved = new CompoundTag();
            shared.save(saved, server.registryAccess());
            SharedWorldStateData reloaded = SharedWorldStateData.load(saved, server.registryAccess());
            boolean sharedPositions = reloaded.communalPlotAssignments().containsKey(OWNER)
                    && BlockPos.of(reloaded.communalPlotAssignments().get(OWNER)).equals(plotCenter)
                    && reloaded.discardSiteAssignments().containsKey(OWNER)
                    && BlockPos.of(reloaded.discardSiteAssignments().get(OWNER)).equals(siteCenter)
                    && visitorPlotCenter != null
                    && (visitorPlotCenter.getX() != plotCenter.getX() || visitorPlotCenter.getZ() != plotCenter.getZ());
            check.expect(sharedPositions, "仮区画と捨て場の位置が共有層へ保存・復帰される");
            boolean terrainAligned = Math.abs(plotCenter.getY() - plotNaturalFirstAir) <= 1
                    && Math.abs(siteCenter.getY() - siteNaturalFirstAir) <= 1;
            check.expect(terrainAligned, "仮区画と捨て場の中心が配置表の仮高さでなく実地表の1段以内へ着く");

            PlayerDiscards data = owner.getData(UnderstoryAttachments.PLAYER_DISCARDS.get());
            Map<String, Integer> categories = DiscardHeapService.aggregateCategoriesForTest(data);
            boolean aggregate = categories.getOrDefault("FIBER", 0) >= 5
                    && categories.getOrDefault("SOIL", 0) >= 67
                    && !categories.containsKey("minecraft:paper")
                    && !categories.containsKey("minecraft:dirt");
            check.expect(aggregate, "ガラクタが正確な物品列でなく種類×量の広い素材系へ集約される");
            boolean pileComposition = countBlocksAtHeapLevel(siteCenter, net.minecraft.world.level.block.Blocks.COARSE_DIRT) == 4
                    && countBlocksAtHeapLevel(siteCenter, net.minecraft.world.level.block.Blocks.WHITE_WOOL) == 1;
            check.expect(pileComposition,
                    "素材系の登場順が変わっても既存の山を別素材へ重ねず種類×量どおりへ並べ直す");
        }

        private void verifyPhysicalObjectsAndAbsence() {
            boolean physicalAtCommunal = communalResult.physicalObjects() >= 2;
            check.expect(physicalAtCommunal, "没素材と不可分類が集約へ溶かされず実物として残る");

            boolean absenceOnlyAfterOrigin = !absenceBeforeOrigin && hasSupportedAbsenceSign(siteCenter);
            check.expect(absenceOnlyAfterOrigin, "activeな由来物の個別記憶がある間だけ名付き品の不在表現が出る");

            OriginDeliveryData deliveries = OriginDeliveryService.deliveryData(server);
            OriginDeliveryData.DeliveryRecord originMemory = deliveries.recordsForOwner(OWNER).stream()
                    .filter(row -> "minecraft:paper".equals(row.itemId))
                    .filter(row -> OriginDeliveryData.isActiveInFlow(row.status))
                    .findFirst()
                    .orElse(null);
            if (originMemory != null) {
                deliveries.degradeMemory(originMemory.id, originMemory.activeMemoryCount);
            }
            sync();
            boolean absenceFoldsWhenNoActiveMemory = originMemory != null
                    && deliveries.activeIndividualOriginCount(OWNER) == 0
                    && deliveries.degradedAggregateCount(OWNER) == 1
                    && !hasAbsenceSign(siteCenter);
            check.expect(absenceFoldsWhenNoActiveMemory,
                    "全individual memoryがdegrade/custodyへ進んだ後は不在札を畳む");
            check.expect(communalMainSignReadable && siteMainSignReadable,
                    "共同区画と定着した捨て場の看板文が通常の接近方向から読める");

            List<SalvageObjectEntity> objects = physicalObjectsAt(siteCenter);
            boolean noOriginEntity = objects.stream().noneMatch(entity -> entity.carriedItem().is(Items.PAPER));
            check.expect(noOriginEntity, "由来物は自分の区画/捨て場へ実体配置されない");
        }

        private void verifyGrowthAndCompatibility() {
            boolean generatedSite = siteResult != null
                    && !siteResult.communalPlot()
                    && siteResult.stage() == 1
                    && siteResult.center().equals(siteCenter)
                    && country.getBlockState(siteCenter).is(UnderstoryBlocks.DISCARD_SITE_CORE.get());
            boolean communalVacated = !country.getBlockState(plotCenter.offset(0, 0, -1)).is(Blocks.OAK_SIGN)
                    && !country.getBlockState(plotCenter.offset(1, 1, -1)).is(Blocks.OAK_SIGN);
            check.expect(generatedSite && communalVacated, "自分のゴミ箱類の投棄で仮区画から定着した捨て場へ移行する");

            PlayerDiscards data = owner.getData(UnderstoryAttachments.PLAYER_DISCARDS.get());
            boolean expansionCap = capResult.stage() == 2
                    && data.expansionStage() == 2
                    && data.discardSiteGenerated();
            check.expect(expansionCap, "非由来物の累積64個で増築上限段へ保存される");

            net.minecraft.nbt.Tag encoded = PlayerDiscards.CODEC.encodeStart(NbtOps.INSTANCE, data).result()
                    .orElseThrow(() -> new IllegalStateException("個別層エンコード失敗"));
            PlayerDiscards decoded = PlayerDiscards.CODEC.parse(NbtOps.INSTANCE, encoded).result().orElse(PlayerDiscards.EMPTY);
            boolean personalRoundtrip = decoded.expansionStage() == 2
                    && decoded.discardHistory().size() == data.discardHistory().size()
                    && decoded.discardStatistics().equals(data.discardStatistics());
            check.expect(personalRoundtrip, "3段拡張と投棄履歴が個別層の保存往復で消えない");

            CompoundTag legacy = new CompoundTag();
            legacy.putInt("schema_version", 1);
            legacy.putBoolean("village_established", true);
            legacy.putInt("village_level", 3);
            SharedWorldStateData legacyLoaded = SharedWorldStateData.load(legacy, server.registryAccess());
            boolean oldSaveCompatible = legacyLoaded.villageEstablished()
                    && legacyLoaded.villageLevel() == 3
                    && legacyLoaded.communalPlotAssignments().isEmpty();
            check.expect(oldSaveCompatible, "旧セーブ形式に仮区画割当がなくても既存データを失わず読める");

            CompoundTag legacyPlacements = new CompoundTag();
            legacyPlacements.putInt("schema_version", 1);
            net.minecraft.nbt.ListTag placementRows = new net.minecraft.nbt.ListTag();
            CompoundTag placementRow = new CompoundTag();
            placementRow.putString("placement_id", "legacy_static");
            placementRow.putBoolean("materialized", true);
            placementRow.putInt("schema_version", 1);
            placementRows.add(placementRow);
            legacyPlacements.put("placements", placementRows);
            ContentPlacementData legacyPlacementLoaded = ContentPlacementData.load(legacyPlacements, server.registryAccess());
            boolean oldPlacementCompatible = legacyPlacementLoaded.isMaterialized("legacy_static")
                    && !legacyPlacementLoaded.isSuperseded("legacy_static")
                    && legacyPlacementLoaded.materializedPosition("legacy_static").isEmpty();
            check.expect(oldPlacementCompatible, "旧配置台帳に世代無効化と位置がなくても実体化済み状態を失わず読める");
        }

        private void verifyIdempotenceAndVisibility() {
            List<SalvageObjectEntity> objects = physicalObjectsAt(siteCenter);
            long molderCount = objects.stream().filter(entity -> entity.carriedItem().is(UnderstoryItems.MOLDER_PLANK.get())).count();
            long unclassifiableCount = objects.stream().filter(entity -> entity.carriedItem().is(UnderstoryItems.UNCLASSIFIABLE_OBJECT.get())).count();
            long binCount = objects.stream().filter(entity -> entity.carriedItem().is(UnderstoryItems.L1_TRASH_BIN_ITEM.get())).count();
            boolean exactlyOnce = molderCount == 1 && unclassifiableCount == 1 && binCount == 1;
            boolean latestAmount = objects.stream()
                    .filter(entity -> entity.carriedItem().is(UnderstoryItems.UNCLASSIFIABLE_OBJECT.get()))
                    .allMatch(entity -> entity.carriedItem().getCount() == 2);
            check.expect(exactlyOnce && latestAmount, "繰り返し同期しても実物オブジェクトが二重生成されず追加投棄量へ更新される");

            boolean visitorCanSee = objects.stream()
                    .allMatch(entity -> SalvageObjectData.WORLD_UNIQUE.equals(entity.layer()) && entity.broadcastToPlayer(visitor));
            check.expect(visitorCanSee, "区画位置と内容は共有世界へ置かれ他人の見学ができる");
        }

        private void beginPickupRegression() {
            SalvageObjectEntity molder = physicalObjectsAt(siteCenter).stream()
                    .filter(entity -> entity.carriedItem().is(UnderstoryItems.MOLDER_PLANK.get()))
                    .findFirst()
                    .orElse(null);
            pickedMolderPlacementId = molder != null ? molder.placementId() : "";
            boolean picked = molder != null && SalvagePickupService.tryPickup(owner, molder);
            ItemStack pickedMolder = owner.getInventory().items.stream()
                    .filter(stack -> stack.is(UnderstoryItems.MOLDER_PLANK.get()))
                    .findFirst()
                    .orElse(ItemStack.EMPTY);
            boolean returnedAsPlainMaterial = !pickedMolder.isEmpty()
                    && !pickedMolder.has(com.understory.item.UnderstoryDataComponents.ORIGIN.get());
            check.expect(picked && returnedAsPlainMaterial, "実物として残った没素材を分類を変えずに接触拾得できる");

            sync();
            boolean noRespawn = physicalObjectsAt(siteCenter).stream()
                    .noneMatch(entity -> entity.carriedItem().is(UnderstoryItems.MOLDER_PLANK.get()));
            check.expect(noRespawn, "拾われた実物は新しい投棄がない限り復活しない");

            ItemStack rediscarded = pickedMolder.isEmpty()
                    ? new ItemStack(UnderstoryItems.MOLDER_PLANK.get(), 1)
                    : pickedMolder.copy();
            rediscarded.setCount(1);
            useBin(rediscarded);
            sync();
            schedule(2, this::verifyRespawn);
        }

        private void verifyRespawn() {
            try {
                List<SalvageObjectEntity> molder = physicalObjectsAt(siteCenter).stream()
                        .filter(entity -> entity.carriedItem().is(UnderstoryItems.MOLDER_PLANK.get()))
                        .toList();
                boolean respawned = molder.size() == 1 && molder.getFirst().carriedItem().getCount() == 1;
                check.expect(respawned, "新しく捨てた分だけが未回収の実物として再び届く");

                boolean staleRejected = false;
                if (!pickedMolderPlacementId.isEmpty()) {
                    SalvageObjectEntity stale = new SalvageObjectEntity(UnderstoryEntities.SALVAGE_OBJECT.get(), country);
                    stale.setPos(siteCenter.getX() + 0.5D, siteCenter.getY() + 0.3D, siteCenter.getZ() + 0.5D);
                    stale.configure(pickedMolderPlacementId, SalvageObjectData.WORLD_UNIQUE,
                            java.util.Optional.empty(), java.util.Optional.empty(),
                            new ItemStack(UnderstoryItems.MOLDER_PLANK.get(), 1));
                    if (country.addFreshEntity(stale)) {
                        staleRejected = !SalvagePickupService.tryPickup(owner, stale) && stale.isRemoved();
                    }
                }
                check.expect(staleRejected, "hiddenに残った拾得済み世代の実体から二重取得できない");
            } catch (Exception e) {
                check.fail++;
                TheUnderstory.LOGGER.error("[VS-17] 再配達検証で例外: FAIL", e);
            } finally {
                finish();
            }
        }

        private void finish() {
            try {
                if (plotCenter != null) {
                    removeGeneratedEntities(plotCenter);
                }
                if (siteCenter != null) {
                    removeGeneratedEntities(siteCenter);
                }
                for (Map.Entry<BlockPos, BlockSnapshot> entry : blockSnapshots.entrySet()) {
                    country.setBlock(entry.getKey(), entry.getValue().state(), 3);
                    if (entry.getValue().tag() != null && country.getBlockEntity(entry.getKey()) != null) {
                        country.getBlockEntity(entry.getKey()).loadCustomOnly(entry.getValue().tag(), country.registryAccess());
                    }
                }
                if (owner != null) {
                    owner.setData(UnderstoryAttachments.PLAYER_DISCARDS.get(), ownerBefore);
                }
                if (visitor != null) {
                    visitor.setData(UnderstoryAttachments.PLAYER_DISCARDS.get(), visitorBefore);
                }
                if (overworld.getBlockEntity(BIN_POS) instanceof L1TrashBinBlockEntity bin) {
                    for (int slot = 0; slot < bin.getContainerSize(); slot++) {
                        bin.setItem(slot, ItemStack.EMPTY);
                    }
                }
                overworld.setBlock(BIN_POS, binPosBefore, 3);
                if (binEntityBefore != null && overworld.getBlockEntity(BIN_POS) != null) {
                    overworld.getBlockEntity(BIN_POS).loadCustomOnly(binEntityBefore, overworld.registryAccess());
                }
                if (plotCenter != null) {
                    restoreForcedChunk(plotCenter, plotChunkForcedBefore);
                }
                if (siteCenter != null) {
                    restoreForcedChunk(siteCenter, siteChunkForcedBefore);
                }
                shared.restoreFrom(sharedBefore, server.registryAccess());
                placements.restoreFrom(placementsBefore, server.registryAccess());
                if (deliveriesBefore != null) {
                    OriginDeliveryService.deliveryData(server).restoreFrom(deliveriesBefore, server.registryAccess());
                }
            } catch (Exception e) {
                check.fail++;
                TheUnderstory.LOGGER.error("[VS-17] 検証状態の復元で例外: FAIL", e);
            }

            TheUnderstory.LOGGER.info("[VS-17] verification end: pass={} fail={}", check.pass, check.fail);
            if (Boolean.parseBoolean(System.getProperty("understory.vs17halt", "true"))) {
                VerificationChecker.haltServerIfGloballyEnabled(server);
            }
        }

        private DiscardHeapService.SyncResult sync() {
            return DiscardHeapService.syncOwner(
                    server,
                    OWNER,
                    "vs17_owner",
                    owner.getData(UnderstoryAttachments.PLAYER_DISCARDS.get()));
        }

        private void useBin(ItemStack held) {
            overworld.getBlockState(BIN_POS).useItemOn(
                    held,
                    overworld,
                    owner,
                    InteractionHand.MAIN_HAND,
                    new BlockHitResult(Vec3.atCenterOf(BIN_POS), Direction.UP, BIN_POS, false));
        }

        private void schedule(int delay, Runnable runnable) {
            VerificationTickScheduler.schedule(server, delay, runnable);
        }

        private int naturalFirstAir(BlockPos center) {
            for (int y = 90; y >= 55; y--) {
                BlockState state = country.getBlockState(new BlockPos(center.getX(), y, center.getZ()));
                if (state.is(Blocks.SAND)
                        || state.is(Blocks.DIRT)
                        || state.is(Blocks.GRASS_BLOCK)
                        || state.is(Blocks.GRAVEL)
                        || state.is(Blocks.STONE)
                        || state.is(Blocks.CLAY)) {
                    return y + 1;
                }
            }
            return center.getY();
        }

        private int countBlocksAtHeapLevel(BlockPos center, net.minecraft.world.level.block.Block block) {
            int count = 0;
            for (int dx = -2; dx <= 2; dx++) {
                for (int dz = -2; dz <= 2; dz++) {
                    if (country.getBlockState(center.offset(dx, 0, dz)).is(block)) {
                        count++;
                    }
                }
            }
            return count;
        }

        private boolean hasAbsenceSign(BlockPos center) {
            return country.getBlockState(center.offset(1, 1, -1)).is(Blocks.OAK_SIGN)
                    && country.getBlockEntity(center.offset(1, 1, -1)) instanceof SignBlockEntity;
        }

        private boolean hasSupportedAbsenceSign(BlockPos center) {
            BlockState pedestal = country.getBlockState(center.offset(1, 0, -1));
            return hasAbsenceSign(center)
                    && pedestal.is(Blocks.SMOOTH_STONE_SLAB)
                    && pedestal.getValue(SlabBlock.TYPE) == SlabType.TOP;
        }

        private boolean hasReadableMainSign(BlockPos center, String ownerName, String stageLabel) {
            BlockPos signPos = center.offset(0, 0, -1);
            BlockState state = country.getBlockState(signPos);
            if (!state.is(Blocks.OAK_SIGN)
                    || state.getValue(StandingSignBlock.ROTATION) != 8
                    || !country.getBlockState(signPos.below()).isFaceSturdy(country, signPos.below(), Direction.UP)
                    || !country.isEmptyBlock(signPos.north())
                    || !country.isEmptyBlock(signPos.north().above())) {
                return false;
            }
            if (!(country.getBlockEntity(signPos) instanceof SignBlockEntity sign)) {
                return false;
            }
            StringBuilder text = new StringBuilder();
            for (int i = 0; i < 4; i++) {
                text.append(sign.getFrontText().getMessage(i, false).getString()).append('\n');
            }
            return text.toString().contains(ownerName) && text.toString().contains(stageLabel);
        }

        private List<SalvageObjectEntity> physicalObjectsAt(BlockPos center) {
            AABB box = new AABB(center).inflate(8.0D, 5.0D, 8.0D);
            List<SalvageObjectEntity> result = new ArrayList<>();
            for (SalvageObjectEntity entity : country.getEntitiesOfClass(SalvageObjectEntity.class, box)) {
                if (!entity.isRemoved() && entity.placementId().startsWith("discard_object:" + OWNER + ":")) {
                    result.add(entity);
                }
            }
            for (SalvageObjectEntity entity : DiscardHeapService.materializedPhysicalObjectsForTest(OWNER)) {
                if (!entity.isRemoved()
                        && !placements.isSuperseded(entity.placementId())
                        && entity.placementId().startsWith("discard_object:" + OWNER + ":")
                        && box.contains(entity.getX(), entity.getY(), entity.getZ())
                        && !result.contains(entity)) {
                    result.add(entity);
                }
            }
            return result;
        }

        private void removeGeneratedEntities(BlockPos center) {
            for (SalvageObjectEntity entity : physicalObjectsAt(center)) {
                entity.discard();
            }
        }

        private void forceChunk(BlockPos center) {
            net.minecraft.world.level.ChunkPos chunkPos = new net.minecraft.world.level.ChunkPos(center);
            country.setChunkForced(chunkPos.x, chunkPos.z, true);
        }

        private boolean isChunkForced(BlockPos center) {
            net.minecraft.world.level.ChunkPos chunkPos = new net.minecraft.world.level.ChunkPos(center);
            return country.getForcedChunks().contains(chunkPos.toLong());
        }

        private void restoreForcedChunk(BlockPos center, boolean forcedBefore) {
            net.minecraft.world.level.ChunkPos chunkPos = new net.minecraft.world.level.ChunkPos(center);
            country.setChunkForced(chunkPos.x, chunkPos.z, forcedBefore);
        }

        private void snapshotArea(BlockPos center, int radius) {
            for (int dx = -radius; dx <= radius; dx++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    for (int dy = -1; dy <= 3; dy++) {
                        BlockPos pos = center.offset(dx, dy, dz);
                        if (!blockSnapshots.containsKey(pos)) {
                            CompoundTag tag = country.getBlockEntity(pos) != null
                                    ? country.getBlockEntity(pos).saveCustomOnly(country.registryAccess())
                                    : null;
                            blockSnapshots.put(pos, new BlockSnapshot(country.getBlockState(pos), tag));
                        }
                    }
                }
            }
        }
    }

    private record BlockSnapshot(BlockState state, CompoundTag tag) {
    }

}
