package com.understory.verify;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.understory.TheUnderstory;
import com.understory.attachment.PlayerChapterStates;
import com.understory.attachment.UnderstoryAttachments;
import com.understory.chapter.ChapterProgressData;
import com.understory.chapter.UnreadShipChapterAdapter;
import com.understory.content.ReefLayoutDefinitions.LayoutAnchor;
import com.understory.content.UnderstoryContentManager;
import com.understory.discard.AffinityDeliveryCompassService;
import com.understory.discard.OriginDeliveryData;
import com.understory.discard.OriginDeliveryService;
import com.understory.encounter.UnreadShipEncounterService;
import com.understory.foreign.ForeignChunkService;
import com.understory.foreign.ForeignWorldData;
import com.understory.item.OriginData;
import com.understory.item.UnderstoryDataComponents;
import com.understory.item.UnderstoryItems;
import com.understory.letter.LetterReplyData;
import com.understory.letter.LetterReplyService;
import com.understory.measurement.MeasurementContent;
import com.understory.measurement.MeasurementService;
import com.understory.network.EdgeCompassTargetPayload;
import com.understory.salvage.SalvageObjectEntity;
import com.understory.salvage.SalvagePickupService;
import com.understory.trashbin.L1TrashBinService;
import com.understory.discard.DiscardSiteService;
import com.understory.worldgen.UnderstoryLevelStems;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.event.server.ServerStartedEvent;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * VS-59：boss報酬素材・chapter02_compass_attunement・国内affinity配達compass・羅針盤再取得。
 * 実行：-Dunderstory.vs59verify=true
 */
public final class Vs59CompassAttunementVerification {
    private static final String CH02 = AffinityDeliveryCompassService.CHAPTER_ID;
    private static final String ATTUNED_MESSAGE = "縁の羅針盤が、港に届いた自分の物を指すようになった。";
    private static final UUID PARTICIPANT = UUID.fromString("59595959-5959-4959-8959-595959595901");
    private static final UUID WITNESS = UUID.fromString("59595959-5959-4959-8959-595959595902");
    private static final UUID LATECOMER = UUID.fromString("59595959-5959-4959-8959-595959595903");
    private static final UUID OWNER = UUID.fromString("59595959-5959-4959-8959-595959595904");
    private static final UUID TIE_OWNER = UUID.fromString("59595959-5959-4959-8959-595959595905");
    private static final UUID REOFFER_OWNER = UUID.fromString("59595959-5959-4959-8959-595959595906");
    private static final UUID REWARD_OWNER = UUID.fromString("59595959-5959-4959-8959-595959595907");
    private static final UUID RESTART_OWNER = UUID.fromString("59595959-5959-4959-8959-595959595908");
    private static final UUID UNATTUNED_OWNER = UUID.fromString("59595959-5959-4959-8959-595959595909");
    private static final UUID FAR_OWNER = UUID.fromString("59595959-5959-4959-8959-595959595910");
    private static ServerPlayer pendingShutdownSavePlayer;

    private Vs59CompassAttunementVerification() {
    }

    public static void onServerStarted(ServerStartedEvent event) {
        if (!Boolean.parseBoolean(System.getProperty("understory.vs59verify", "false"))) {
            return;
        }
        MinecraftServer server = event.getServer();
        VerificationServerContinuation.run(server, () -> new Run(server).run());
    }

    private static final class Run {
        private final MinecraftServer server;
        private final ServerLevel level;
        private final ServerLevel overworld;
        private final VerificationChecker check = new VerificationChecker("VS-59", VerificationChecker.Style.LABEL_THEN_STATUS_ERROR);
        private final boolean restartPhase;
        private final boolean restartFirstPhase;

        private Run(MinecraftServer server) {
            this.server = server;
            this.level = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
            this.overworld = server.overworld();
            this.restartPhase = "restart".equals(System.getProperty("understory.restartRegressionPhase", ""));
            this.restartFirstPhase = "first".equals(System.getProperty("understory.restartRegressionPhase", ""));
        }

        private void run() {
            try {
                if (level == null) {
                    check.expect(false, "国次元がVS-59へ登録される");
                } else if (restartPhase) {
                    verifyRestartPersistence();
                } else if (restartFirstPhase) {
                    writeRestartFixture();
                } else {
                    verifyNormal();
                }
            } catch (Exception exception) {
                check.fail++;
                TheUnderstory.LOGGER.error("[VS-59] 検証で例外: FAIL", exception);
            }
            check.finish("vs59");
        }

        private void verifyNormal() {
            verifyStaticDefinitionsAndAssets();
            verifyRewardAndReplyComponents();
            verifyRewardInventoryCapacity();
            verifyAttunementGrant();
            verifyAffinityCompassTargets();
            verifyCompassReoffer();
        }

        private void verifyStaticDefinitionsAndAssets() {
            MeasurementContent.MomentTrigger trigger = MeasurementContent.trigger("M-02-17").orElse(null);
            VerificationChecker.expectMeasurementCatalogState(check,
                    trigger != null
                            && "domain_hook".equals(trigger.type())
                            && "chapter02_compass_attuned".equals(trigger.hook())
                            && "individual".equals(trigger.layer())
                            && "c208".equals(trigger.owner())
                            && MeasurementContent.implementedTriggers().contains(trigger),
                    trigger != null,
                    "M-02-17がc208 ownerのindividual domain hookとしてruntimeへ接続される",
                    "measurement登録境界外ではM-02-17 trigger catalogを読み込まない");
            check.expect(EdgeCompassTargetPayload.TYPE_DEATH_LEFTOVER == 2
                            && EdgeCompassTargetPayload.TYPE_AFFINITY_DELIVERY == 3
                            && EdgeCompassTargetPayload.dimensionForTargetType(EdgeCompassTargetPayload.TYPE_EDGE_LAND).equals(Level.OVERWORLD)
                            && EdgeCompassTargetPayload.dimensionForTargetType(EdgeCompassTargetPayload.TYPE_FOREIGN).equals(Level.OVERWORLD)
                            && EdgeCompassTargetPayload.dimensionForTargetType(EdgeCompassTargetPayload.TYPE_DEATH_LEFTOVER).equals(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL)
                            && EdgeCompassTargetPayload.dimensionForTargetType(EdgeCompassTargetPayload.TYPE_AFFINITY_DELIVERY).equals(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL),
                    "compass target typeはdeath=2を予約しaffinity=3がUnderstory dimensionへ解決される");

            JsonObject chapter = resourceJson("/data/understory/understory_content/chapters/chapter02_unread_harbor.json");
            List<String> suites = new ArrayList<>();
            if (chapter != null && chapter.has("verification")) {
                for (var row : chapter.getAsJsonObject("verification").getAsJsonArray("suites")) {
                    suites.add(row.getAsString());
                }
            }
            check.expect(suites.contains("vs58") && suites.contains("vs59"),
                    "chapter02 metadataへVS-58/VS-59が登録される suites=" + suites);

            JsonObject model = resourceJson("/assets/understory/models/item/edge_compass.json");
            boolean modelShape = false;
            int type3Count = 0;
            int lastPlain = -1;
            int lastType1 = -1;
            int firstType3 = -1;
            if (model != null) {
                JsonArray overrides = model.getAsJsonArray("overrides");
                for (int i = 0; i < overrides.size(); i++) {
                    JsonObject row = overrides.get(i).getAsJsonObject();
                    JsonObject predicate = row.getAsJsonObject("predicate");
                    if (!predicate.has("understory:target_type")) {
                        lastPlain = Math.max(lastPlain, i);
                    } else if (predicate.get("understory:target_type").getAsDouble() == 1.0D) {
                        lastType1 = Math.max(lastType1, i);
                    } else if (predicate.get("understory:target_type").getAsDouble() == 3.0D) {
                        firstType3 = firstType3 < 0 ? i : firstType3;
                        type3Count++;
                        if (!row.get("model").getAsString().contains("affinity_compass")) {
                            type3Count = -100;
                        }
                    }
                }
                modelShape = type3Count == 33 && lastPlain >= 0 && lastType1 > lastPlain && firstType3 > lastType1;
            }
            check.expect(modelShape,
                    "affinity compass overrideが33角度分ありtype1 recovery overrideより後で勝つ");

            boolean resources = resourceExists("/assets/understory/models/item/affinity_compass.json");
            for (int i = 0; i < 32; i++) {
                String suffix = String.format("%02d", i);
                resources &= resourceExists("/assets/understory/models/item/affinity_compass_" + suffix + ".json");
                resources &= resourceExists("/assets/understory/textures/item/affinity_compass_" + suffix + ".png");
            }
            check.expect(resources, "affinity compassのmodel/textureが32方向分そろう");
            check.expect(affinityTextureHasDistinctNeedle(),
                    "affinity compass textureは金色の前方針と薄い後方針を持ち既存2系統と見分けられる");
        }

        private void verifyRewardAndReplyComponents() {
            ItemStack reward = UnreadShipEncounterService.bossRewardStack();
            OriginData origin = reward.get(UnderstoryDataComponents.ORIGIN.get());
            check.expect(reward.is(UnderstoryItems.DELIVERED_LETTER.get()) && reward.getCount() == 2
                            && origin != null
                            && "読まれなかった港".equals(origin.discardedLocation())
                            && "origin_object".equals(origin.originType())
                            && origin.flavor().contains("読まれた跡"),
                    "boss報酬の届いた手紙2通が開封素材と同じORIGIN/flavorを持つ");
            DiscardSiteService.DiscardObjectKind kind = L1TrashBinService.classify(reward);
            check.expect(kind == DiscardSiteService.DiscardObjectKind.ORIGIN_OBJECT
                            && CH02.equals(L1TrashBinService.chapterAffinity(reward, kind)),
                    "boss報酬を捨てるとORIGIN_OBJECTとして第2章アフィニティ配達へ戻る");

            LetterReplyData.ReplyRecord normalRecord = new LetterReplyData.ReplyRecord();
            normalRecord.owner = OWNER;
            normalRecord.quote = "返信素材";
            ItemStack normalReply = LetterReplyService.createReplyItem(normalRecord, 0);
            normalRecord.misdeliveryVariant = 0;
            ItemStack misdeliveredReply = LetterReplyService.createReplyItem(normalRecord, 0);
            ItemStack arbitraryWrittenBook = new ItemStack(Items.WRITTEN_BOOK);
            check.expect(Boolean.TRUE.equals(normalReply.get(UnderstoryDataComponents.REPLY_LETTER.get()))
                            && !normalReply.has(UnderstoryDataComponents.MISDELIVERED_LETTER.get())
                            && Boolean.TRUE.equals(misdeliveredReply.get(UnderstoryDataComponents.REPLY_LETTER.get()))
                            && Boolean.TRUE.equals(misdeliveredReply.get(UnderstoryDataComponents.MISDELIVERED_LETTER.get()))
                            && !arbitraryWrittenBook.has(UnderstoryDataComponents.REPLY_LETTER.get()),
                    "返信・誤配written bookだけがREPLY_LETTERを持ち誤配印と分離される");
        }

        private void verifyRewardInventoryCapacity() {
            ServerPlayer player = player(REWARD_OWNER, "vs59_reward");
            level.addNewPlayer(player);
            for (int slot = 0; slot < player.getInventory().items.size(); slot++) {
                player.getInventory().items.set(slot, new ItemStack(UnderstoryItems.DELIVERED_LETTER.get(), 8));
            }
            var data = UnreadShipEncounterService.data(server);
            data.addPendingReward(REWARD_OWNER);
            UnreadShipEncounterService.tickEncounter(server);
            check.expect(data.pendingRewards().contains(REWARD_OWNER) && !data.isRewarded(REWARD_OWNER),
                    "無componentの旧届いた手紙で満杯なinventoryをcomponent不一致な空きへ数えない");
            player.getInventory().items.set(0, ItemStack.EMPTY);
            UnreadShipEncounterService.tickEncounter(server);
            ItemStack granted = player.getInventory().items.get(0);
            check.expect(!data.pendingRewards().contains(REWARD_OWNER) && data.isRewarded(REWARD_OWNER)
                            && granted.is(UnderstoryItems.DELIVERED_LETTER.get()) && granted.getCount() == 2
                            && granted.has(UnderstoryDataComponents.ORIGIN.get()),
                    "空きができたpending rewardはORIGIN付き2通を部分挿入せず付与する");
        }

        private void verifyAttunementGrant() {
            UnreadShipEncounterService.data(server).addParticipant(PARTICIPANT);
            ServerPlayer participant = player(PARTICIPANT, "vs59_participant");
            ServerPlayer witness = player(WITNESS, "vs59_witness");
            ServerPlayer latecomer = player(LATECOMER, "vs59_latecomer");
            PlayerChapterStates.update(witness, state -> state.updateChapter(CH02,
                    chapter -> chapter.withPersonalRecord("witness", "read_and_deliver")));
            startMeasurementSession(participant);

            evaluatePostClear(participant);
            evaluatePostClear(participant);
            evaluatePostClear(witness);
            evaluatePostClear(latecomer);

            check.expect(PlayerChapterStates.get(participant).chapter(CH02).hookFlag(AffinityDeliveryCompassService.ATTUNEMENT_HOOK)
                            && packets(participant).systemChatCount(ATTUNED_MESSAGE) == 1,
                    "boss参加者へattunementと機構通知が1回だけ付く");
            check.expect(PlayerChapterStates.get(witness).chapter(CH02).hookFlag(AffinityDeliveryCompassService.ATTUNEMENT_HOOK),
                    "結末witnessの個別record保持者へもattunementが付く");
            check.expect(!PlayerChapterStates.get(latecomer).chapter(CH02).hookFlag(AffinityDeliveryCompassService.ATTUNEMENT_HOOK),
                    "participantでもrecord holderでもない後発加入者へattunementを付けない");
            verifyMeasurementRows(participant);
        }

        private void verifyAffinityCompassTargets() {
            ServerPlayer owner = player(OWNER, "vs59_owner");
            level.addNewPlayer(owner);
            grantAttunement(owner);
            OriginDeliveryData data = OriginDeliveryService.deliveryData(server);
            data.clearOwnerRecords(OWNER);

            BlockPos warehouse = anchorPosition("harbor_warehouse");
            BlockPos rear = anchorPosition("warehouse_rear_personal_display");
            BlockPos cargo = anchorPosition("cargo_personal_display");
            check.expect(!AffinityDeliveryCompassService.resolveTarget(owner).isPresent()
                            && !ForeignChunkService.resolveCompassTarget(owner).isPresent(),
                    "compassを持たないattunement済みplayerへはtargetを出さない");
            giveCompass(owner);
            owner.moveTo(warehouse.getX() + 0.5D, warehouse.getY() + 1.0D, warehouse.getZ() + 0.5D, 0.0F, 0.0F);
            check.expect(!AffinityDeliveryCompassService.resolveTarget(owner).isPresent(),
                    "activeな第2章配達recordがなければ港内でもtargetを出さない");
            owner.moveTo(warehouse.getX() - 220.0D, warehouse.getY() + 1.0D, warehouse.getZ() + 160.0D, 0.0F, 0.0F);
            check.expect(!AffinityDeliveryCompassService.resolveTarget(owner).isPresent(),
                    "activeな第2章配達recordがなければ港外へ倉庫fallbackを出さない");

            ServerPlayer unattuned = player(UNATTUNED_OWNER, "vs59_unattuned");
            giveCompass(unattuned);
            addDelivery(UNATTUNED_OWNER, "vs59_unattuned", "warehouse_rear",
                    OriginDeliveryData.STATUS_MATERIALIZED, warehouse.east(1));
            unattuned.moveTo(warehouse.getX() + 0.5D, warehouse.getY() + 1.0D, warehouse.getZ() + 0.5D, 0.0F, 0.0F);
            check.expect(!AffinityDeliveryCompassService.resolveTarget(unattuned).isPresent()
                            && !ForeignChunkService.resolveCompassTarget(unattuned).isPresent(),
                    "compassを持っていてもattunementがないplayerへはaffinity targetを出さない");
            owner.moveTo(warehouse.getX() + 0.5D, warehouse.getY() + 1.0D, warehouse.getZ() + 0.5D, 0.0F, 0.0F);
            check.expect(!AffinityDeliveryCompassService.resolveTarget(owner).isPresent(),
                    "他人所有のactive配達物が近くても自分のtargetへ混ぜない");

            boolean rearInitiallyUnloaded = !level.hasChunk(rear.getX() >> 4, rear.getZ() >> 4);
            OriginDeliveryData.DeliveryRecord undelivered = addDelivery(OWNER, "vs59_owner", "warehouse_rear",
                    OriginDeliveryData.STATUS_UNDELIVERED, null);
            owner.moveTo(warehouse.getX() + 0.5D, warehouse.getY() + 1.0D, warehouse.getZ() + 0.5D, 0.0F, 0.0F);
            AffinityDeliveryCompassService.Target undeliveredTarget = AffinityDeliveryCompassService.resolveTarget(owner).orElseThrow();
            check.expect(undeliveredTarget.pos().equals(rear) && !undeliveredTarget.exactPosition()
                            && rearInitiallyUnloaded && !level.hasChunk(rear.getX() >> 4, rear.getZ() >> 4)
                            && undeliveredTarget.deliveryId().equals(undelivered.id),
                    "undelivered配達物はslot anchor近似を指し休眠chunkを読まない");

            owner.moveTo(warehouse.getX() - 220.0D, warehouse.getY() + 1.0D, warehouse.getZ() + 160.0D, 0.0F, 0.0F);
            AffinityDeliveryCompassService.Target outside = AffinityDeliveryCompassService.resolveTarget(owner).orElseThrow();
            check.expect(outside.pos().equals(warehouse) && !outside.exactPosition()
                            && ForeignChunkService.resolveCompassTarget(owner)
                            .map(target -> target.targetType() == EdgeCompassTargetPayload.TYPE_AFFINITY_DELIVERY
                                    && target.pos().equals(warehouse)).orElse(false),
                    "港外160Bより外では倉庫anchor方向をtype3で指す");

            BlockPos exactCargo = cargo.east(2);
            addDelivery(OWNER, "vs59_owner", "cargo_mountain", OriginDeliveryData.STATUS_MATERIALIZED, exactCargo);
            owner.moveTo(cargo.getX() + 0.5D, cargo.getY() + 1.0D, cargo.getZ() + 0.5D, 0.0F, 0.0F);
            AffinityDeliveryCompassService.Target exact = AffinityDeliveryCompassService.resolveTarget(owner).orElseThrow();
            check.expect(exact.pos().equals(exactCargo) && exact.exactPosition(),
                    "港内ではmaterialized配達物の正確位置を最寄りtargetへ使う");

            ForeignChunkService.syncCompassTarget(owner);
            EdgeCompassTargetPayload payload = packets(owner).lastEdgeCompassTarget();
            check.expect(payload != null && payload.hasTarget()
                            && payload.targetType() == EdgeCompassTargetPayload.TYPE_AFFINITY_DELIVERY
                            && payload.target().equals(exactCargo),
                    "国内playerへtype3のaffinity target payloadが同期される");
            EdgeCompassTargetPayload clientProbe = new EdgeCompassTargetPayload(true, exactCargo, EdgeCompassTargetPayload.TYPE_AFFINITY_DELIVERY);
            com.understory.client.EdgeCompassClientState.handlePayload(clientProbe);
            GlobalPos affinityGlobalPos = com.understory.client.EdgeCompassClientState.targetGlobalPos();
            com.understory.client.EdgeCompassClientState.handlePayload(
                    new EdgeCompassTargetPayload(true, exactCargo, EdgeCompassTargetPayload.TYPE_FOREIGN));
            GlobalPos foreignGlobalPos = com.understory.client.EdgeCompassClientState.targetGlobalPos();
            com.understory.client.EdgeCompassClientState.clear();
            check.expect(affinityGlobalPos != null
                            && affinityGlobalPos.dimension().equals(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL)
                            && affinityGlobalPos.pos().equals(exactCargo)
                            && foreignGlobalPos != null
                            && foreignGlobalPos.dimension().equals(Level.OVERWORLD),
                    "EdgeCompassClientStateがtype3をUnderstory・edge/foreignをoverworldのGlobalPosへ返す");

            verifyDeterministicTieAndCustody();
            verifyFarFallback(warehouse);

            clearCompasses(owner);
            check.expect(!ForeignChunkService.resolveCompassTarget(owner).isPresent(),
                    "compass喪失中はtargetを出さない");
            giveCompass(owner);
            check.expect(ForeignChunkService.resolveCompassTarget(owner)
                            .map(target -> target.targetType() == EdgeCompassTargetPayload.TYPE_AFFINITY_DELIVERY).orElse(false),
                    "replacementの縁の羅針盤でも同じattunement案内が効く");
        }

        private void verifyDeterministicTieAndCustody() {
            ServerPlayer owner = player(TIE_OWNER, "vs59_tie");
            grantAttunement(owner);
            giveCompass(owner);
            OriginDeliveryData data = OriginDeliveryService.deliveryData(server);
            data.clearOwnerRecords(TIE_OWNER);
            BlockPos center = anchorPosition("harbor_warehouse");
            BlockPos west = center.west(10);
            BlockPos east = center.east(10);
            OriginDeliveryData.DeliveryRecord westRecord = addDelivery(TIE_OWNER, "vs59_tie", "warehouse_rear",
                    OriginDeliveryData.STATUS_MATERIALIZED, west);
            OriginDeliveryData.DeliveryRecord eastRecord = addDelivery(TIE_OWNER, "vs59_tie", "cargo_mountain",
                    OriginDeliveryData.STATUS_MATERIALIZED, east);
            owner.moveTo(center.getX() + 0.5D, center.getY() + 1.0D, center.getZ() + 0.5D, 0.0F, 0.0F);
            AffinityDeliveryCompassService.Target first = AffinityDeliveryCompassService.resolveTarget(owner).orElseThrow();
            check.expect(first.pos().equals(west) && first.deliveryId().equals(westRecord.id),
                    "同距離targetはsequence/id順でdeterministicに決まる");
            data.markPicked(westRecord.id, TIE_OWNER, true);
            AffinityDeliveryCompassService.Target second = AffinityDeliveryCompassService.resolveTarget(owner).orElseThrow();
            check.expect(second.pos().equals(east) && !second.deliveryId().equals(westRecord.id),
                    "拾得でcustodyへ進んだtargetを指し続けず次のactive targetへ切り替わる");
            data.markPicked(eastRecord.id, TIE_OWNER, true);
            check.expect(!AffinityDeliveryCompassService.resolveTarget(owner).isPresent(),
                    "すべてのactive targetがcustodyへ進んだら倉庫fallbackへ戻らずtargetを消す");
        }

        private void verifyFarFallback(BlockPos warehouse) {
            ServerPlayer owner = player(FAR_OWNER, "vs59_far");
            grantAttunement(owner);
            giveCompass(owner);
            OriginDeliveryData data = OriginDeliveryService.deliveryData(server);
            data.clearOwnerRecords(FAR_OWNER);
            addDelivery(FAR_OWNER, "vs59_far", "warehouse_rear", OriginDeliveryData.STATUS_MATERIALIZED, warehouse.east(300));
            owner.moveTo(warehouse.getX() + 0.5D, warehouse.getY() + 1.0D, warehouse.getZ() + 0.5D, 0.0F, 0.0F);
            AffinityDeliveryCompassService.Target fallback = AffinityDeliveryCompassService.resolveTarget(owner).orElseThrow();
            check.expect(fallback.pos().equals(warehouse) && !fallback.exactPosition() && fallback.deliveryId().isEmpty(),
                    "港内でも160B内にactive targetがなければ倉庫anchor fallbackへ落とす");
        }

        private void verifyCompassReoffer() {
            ForeignChunkService.ensureSharedSites(server);
            for (int i = 0; i < 80; i++) {
                ForeignChunkService.processWorldgenStaging(server);
            }
            ForeignWorldData.ForeignSite edge = ForeignChunkService.sharedEdgeLand(server).orElseThrow();
            ServerPlayer player = VerificationPlayers.realPlayer(overworld, REOFFER_OWNER, "vs59_reoffer");
            BlockPos center = edge.centerPos();
            player.moveTo(center.getX() + 0.5D, center.getY() + 1.0D, center.getZ() + 0.5D, 0.0F, 0.0F);
            loadEntityChunksAround(overworld, center, 1);
            String placementId = com.understory.salvage.ContentPlacementIds.edgeCompass(edge.id, REOFFER_OWNER);

            ForeignChunkService.ensureEdgeCompassOffer(player);
            List<SalvageObjectEntity> firstOffers = compassOffers(placementId, center);
            check.expect(firstOffers.size() == 1, "初回の縁の地探索でcompass offerが1件出る");
            boolean picked = !firstOffers.isEmpty() && SalvagePickupService.tryPickup(player, firstOffers.getFirst());
            check.expect(picked && countCompasses(player) == 1, "初回compassを拾得できる");

            clearCompasses(player);
            ForeignChunkService.ensureEdgeCompassOffer(player);
            List<SalvageObjectEntity> reoffers = compassOffers(placementId, center);
            check.expect(reoffers.size() == 1, "取得済みでもcompass喪失後は同じ個別offerを再提示する");
            ForeignChunkService.ensureEdgeCompassOffer(player);
            check.expect(compassOffers(placementId, center).size() == 1,
                    "喪失後の再提示は既存offerを採用して重複生成しない");
            boolean repicked = !reoffers.isEmpty() && SalvagePickupService.tryPickup(player, reoffers.getFirst());
            ForeignChunkService.ensureEdgeCompassOffer(player);
            check.expect(repicked && countCompasses(player) == 1 && compassOffers(placementId, center).isEmpty(),
                    "compass所持中は再提示せず二重化しない");
        }

        private void writeRestartFixture() {
            ServerPlayer player = player(RESTART_OWNER, "vs59_restart");
            grantAttunement(player);
            UnreadShipEncounterService.data(server).addParticipant(RESTART_OWNER);
            BlockPos pos = anchorPosition("warehouse_rear_personal_display");
            OriginDeliveryData.DeliveryRecord record = addDelivery(RESTART_OWNER, "vs59_restart", "warehouse_rear",
                    OriginDeliveryData.STATUS_MATERIALIZED, pos);
            pendingShutdownSavePlayer = player;
            check.expect(registerPlayerForShutdownSave(server),
                    "restart fixture playerを正常停止時のplayerdata保存対象へ登録する");
            check.expect(PlayerChapterStates.get(player).chapter(CH02).hookFlag(AffinityDeliveryCompassService.ATTUNEMENT_HOOK)
                            && record.hasPosition,
                    "restart fixtureへattunementとmaterialized配達recordを書く");
        }

        private void verifyRestartPersistence() throws Exception {
            Path path = server.getWorldPath(LevelResource.PLAYER_DATA_DIR).resolve(RESTART_OWNER + ".dat");
            check.expect(Files.exists(path), "restart後もVS-59のplayerdataが残る");
            if (!Files.exists(path)) {
                return;
            }
            CompoundTag root = NbtIo.readCompressed(path, NbtAccounter.unlimitedHeap());
            CompoundTag attachments = root.getCompound("neoforge:attachments");
            String key = TheUnderstory.MODID + ":player_chapter_states";
            check.expect(attachments.contains(key, Tag.TAG_COMPOUND),
                    "restart後のplayerdataへplayer_chapter_states attachmentが残る");
            PlayerChapterStates states = PlayerChapterStates.fromTag(attachments.getCompound(key));
            check.expect(states.chapter(CH02).hookFlag(AffinityDeliveryCompassService.ATTUNEMENT_HOOK),
                    "chapter02_compass_attunementがrestart後もhook stateへ残る");

            ServerPlayer player = player(RESTART_OWNER, "vs59_restart");
            player.setData(UnderstoryAttachments.PLAYER_CHAPTER_STATES.get(), states);
            giveCompass(player);
            List<OriginDeliveryData.DeliveryRecord> records = new ArrayList<>();
            for (OriginDeliveryData.DeliveryRecord record : OriginDeliveryService.deliveryData(server).recordsForOwner(RESTART_OWNER)) {
                if (OriginDeliveryData.STATUS_MATERIALIZED.equals(record.status) && record.hasPosition) {
                    records.add(record);
                }
            }
            check.expect(records.size() == 1, "restart後もmaterialized配達recordと位置が残る");
            if (records.isEmpty()) {
                return;
            }
            BlockPos pos = BlockPos.of(records.getFirst().position);
            player.moveTo(pos.getX() + 0.5D, pos.getY() + 1.0D, pos.getZ() + 0.5D, 0.0F, 0.0F);
            AffinityDeliveryCompassService.Target target = AffinityDeliveryCompassService.resolveTarget(player).orElse(null);
            check.expect(target != null && target.pos().equals(pos) && target.exactPosition(),
                    "restart後もattunement・配達位置・target解決が同じ結果へ戻る");
            evaluatePostClear(player);
            check.expect(packets(player).systemChatCount(ATTUNED_MESSAGE) == 0,
                    "restart後にattunement通知を再発火しない");
        }

        private void evaluatePostClear(ServerPlayer player) {
            ChapterProgressData.ChapterRecord record = new ChapterProgressData.ChapterRecord();
            record.worldEffectsApplied = true;
            new UnreadShipChapterAdapter().evaluatePlayer(player, record);
        }

        private void grantAttunement(ServerPlayer player) {
            PlayerChapterStates.update(player, state -> state.updateChapter(CH02,
                    chapter -> chapter.withHookFlag(AffinityDeliveryCompassService.ATTUNEMENT_HOOK, true)));
        }

        private OriginDeliveryData.DeliveryRecord addDelivery(UUID owner, String ownerKey, String slot, String status, BlockPos pos) {
            OriginDeliveryData data = OriginDeliveryService.deliveryData(server);
            OriginDeliveryData.DeliveryRecord record = data.createRecord(ownerKey);
            record.ownerUuid = owner;
            record.ownerName = "vs59";
            record.destination = CH02 + "/" + slot;
            record.status = status;
            record.itemId = "minecraft:written_book";
            record.memoryCount = 1;
            if (pos != null) {
                record.hasPosition = true;
                record.position = pos.asLong();
            }
            data.put(record);
            return data.recordMetadata(record.id).orElseThrow();
        }

        private ServerPlayer player(UUID uuid, String name) {
            return VerificationPlayers.realPlayer(level, uuid, name);
        }

        private BlockPos anchorPosition(String name) {
            LayoutAnchor anchor = UnderstoryContentManager.reefLayout(
                    net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("understory", "unread_harbor")).anchor(name);
            return new BlockPos(anchor.position().x(), anchor.position().y(), anchor.position().z());
        }

        private void giveCompass(ServerPlayer player) {
            player.getInventory().items.set(0, new ItemStack(UnderstoryItems.EDGE_COMPASS.get(), 1));
        }

        private void clearCompasses(ServerPlayer player) {
            for (int slot = 0; slot < player.getInventory().items.size(); slot++) {
                if (player.getInventory().items.get(slot).is(UnderstoryItems.EDGE_COMPASS.get())) {
                    player.getInventory().items.set(slot, ItemStack.EMPTY);
                }
            }
            for (int slot = 0; slot < player.getInventory().offhand.size(); slot++) {
                if (player.getInventory().offhand.get(slot).is(UnderstoryItems.EDGE_COMPASS.get())) {
                    player.getInventory().offhand.set(slot, ItemStack.EMPTY);
                }
            }
        }

        private int countCompasses(ServerPlayer player) {
            int count = 0;
            for (ItemStack stack : player.getInventory().items) {
                if (stack.is(UnderstoryItems.EDGE_COMPASS.get())) {
                    count += stack.getCount();
                }
            }
            for (ItemStack stack : player.getInventory().offhand) {
                if (stack.is(UnderstoryItems.EDGE_COMPASS.get())) {
                    count += stack.getCount();
                }
            }
            return count;
        }

        private List<SalvageObjectEntity> compassOffers(String placementId, BlockPos center) {
            return overworld.getEntitiesOfClass(SalvageObjectEntity.class, new AABB(center).inflate(8.0D),
                    entity -> placementId.equals(entity.placementId()) && !entity.isRemoved());
        }

        private VerificationPlayers.CapturingPackets packets(ServerPlayer player) {
            return (VerificationPlayers.CapturingPackets) player.connection;
        }

        private void startMeasurementSession(ServerPlayer player) {
            MeasurementService service = MeasurementService.of(server);
            if (!service.isActive()) {
                return;
            }
            net.neoforged.neoforge.network.registration.ChannelAttributes.getOrCreateAdHocChannels(player.connection.getConnection())
                    .add(com.understory.network.MeasurementControlPayload.TYPE.id());
            service.handlePlayerLogin(player);
            service.handleClientHello(player,
                    new com.understory.network.MeasurementClientHelloPayload("unknown", "", 8, false, "not_implemented", false));
        }

        private void verifyMeasurementRows(ServerPlayer player) {
            MeasurementService service = MeasurementService.of(server);
            if (!service.isActive()) {
                check.expect(true, "measurement無効buildではC2-08 measurement行検査をskipする");
                return;
            }
            check.expect(service.awaitQuiescence(5000), "measurement writerがquiescentになる");
            Path path = service.outputDirectory().resolve(service.sessionFileName(player));
            List<JsonObject> rows = new ArrayList<>();
            try {
                for (String line : Files.readAllLines(path)) {
                    if (!line.isBlank()) {
                        rows.add(JsonParser.parseString(line).getAsJsonObject());
                    }
                }
            } catch (java.io.IOException exception) {
                check.expect(false, "VS-59 measurement JSONLを読める");
                return;
            }
            long count = rows.stream()
                    .filter(row -> "moment.fired".equals(row.get("event").getAsString())
                            && "M-02-17".equals(row.getAsJsonObject("data").get("moment_id").getAsString()))
                    .count();
            check.expect(count == 1, "M-02-17 compass attunement measurementが個人へ1度だけ発火する count=" + count);
            boolean leaked = rows.stream().anyMatch(row -> row.toString().contains(PARTICIPANT.toString()));
            check.expect(!leaked, "M-02-17 measurement JSONLへowner UUIDを書かない");
        }
    }

    private static boolean registerPlayerForShutdownSave(MinecraftServer server) {
        if (pendingShutdownSavePlayer == null) {
            return false;
        }
        try {
            Field playersField = net.minecraft.server.players.PlayerList.class.getDeclaredField("players");
            playersField.setAccessible(true);
            Field playersByUuidField = net.minecraft.server.players.PlayerList.class.getDeclaredField("playersByUUID");
            playersByUuidField.setAccessible(true);
            @SuppressWarnings("unchecked")
            List<ServerPlayer> players = (List<ServerPlayer>) playersField.get(server.getPlayerList());
            @SuppressWarnings("unchecked")
            Map<UUID, ServerPlayer> playersByUuid = (Map<UUID, ServerPlayer>) playersByUuidField.get(server.getPlayerList());
            if (!players.contains(pendingShutdownSavePlayer)) {
                players.add(pendingShutdownSavePlayer);
            }
            playersByUuid.putIfAbsent(pendingShutdownSavePlayer.getUUID(), pendingShutdownSavePlayer);
            return true;
        } catch (ReflectiveOperationException | RuntimeException exception) {
            TheUnderstory.LOGGER.error("[VS-59] playerdata autosave fixture registration failed", exception);
            return false;
        }
    }

    private static JsonObject resourceJson(String path) {
        try (InputStream input = Vs59CompassAttunementVerification.class.getResourceAsStream(path)) {
            if (input == null) {
                return null;
            }
            return JsonParser.parseString(new String(input.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
        } catch (java.io.IOException | RuntimeException exception) {
            return null;
        }
    }

    private static boolean resourceExists(String path) {
        try (InputStream input = Vs59CompassAttunementVerification.class.getResourceAsStream(path)) {
            return input != null;
        } catch (java.io.IOException exception) {
            return false;
        }
    }

    private static boolean affinityTextureHasDistinctNeedle() {
        try (InputStream input = Vs59CompassAttunementVerification.class.getResourceAsStream(
                "/assets/understory/textures/item/affinity_compass_16.png")) {
            if (input == null) {
                return false;
            }
            BufferedImage image = ImageIO.read(input);
            int goldUpper = 0;
            int paleLower = 0;
            for (int y = 0; y < image.getHeight(); y++) {
                for (int x = 0; x < image.getWidth(); x++) {
                    int rgba = image.getRGB(x, y);
                    int alpha = (rgba >>> 24) & 0xff;
                    int red = (rgba >>> 16) & 0xff;
                    int green = (rgba >>> 8) & 0xff;
                    int blue = rgba & 0xff;
                    if (alpha < 32) {
                        continue;
                    }
                    if (y < 8 && red > 100 && red > green && green > blue) {
                        goldUpper++;
                    }
                    if (y > 8 && red > 55 && Math.abs(red - green) < 35 && Math.abs(green - blue) < 50) {
                        paleLower++;
                    }
                }
            }
            return goldUpper > 0 && paleLower > 0;
        } catch (java.io.IOException | RuntimeException exception) {
            return false;
        }
    }

    private static void loadEntityChunksAround(ServerLevel level, BlockPos center, int chunkRadius) {
        int centerX = center.getX() >> 4;
        int centerZ = center.getZ() >> 4;
        for (int x = centerX - chunkRadius; x <= centerX + chunkRadius; x++) {
            for (int z = centerZ - chunkRadius; z <= centerZ + chunkRadius; z++) {
                level.getChunkSource().getChunk(x, z, true);
                level.entityManager.updateChunkStatus(new ChunkPos(x, z), net.minecraft.world.level.entity.Visibility.TICKING);
                markChunkEntitiesLoaded(level, ChunkPos.asLong(x, z));
            }
        }
        processPendingEntityLoads(level);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static void markChunkEntitiesLoaded(ServerLevel level, long chunkKey) {
        try {
            Field statusesField = level.entityManager.getClass().getDeclaredField("chunkLoadStatuses");
            statusesField.setAccessible(true);
            Map<Long, Object> statuses = (Map<Long, Object>) statusesField.get(level.entityManager);
            Class<?> statusClass = Class.forName("net.minecraft.world.level.entity.PersistentEntitySectionManager$ChunkLoadStatus");
            statuses.put(chunkKey, Enum.valueOf((Class<? extends Enum>) statusClass, "LOADED"));
        } catch (ReflectiveOperationException exception) {
            throw new IllegalStateException("検証用にentity chunk読込完了状態を作れませんでした", exception);
        }
    }

    private static void processPendingEntityLoads(ServerLevel level) {
        try {
            java.lang.reflect.Method process = level.entityManager.getClass().getDeclaredMethod("processPendingLoads");
            process.setAccessible(true);
            process.invoke(level.entityManager);
        } catch (ReflectiveOperationException exception) {
            throw new IllegalStateException("検証用にentity pending loadを進められませんでした", exception);
        }
    }
}
