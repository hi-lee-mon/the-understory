package com.understory.verify;

import com.mojang.authlib.GameProfile;
import com.understory.TheUnderstory;
import com.understory.attachment.PlayerDiscards;
import com.understory.attachment.UnderstoryAttachments;
import com.understory.content.ContentDefinitions.PlacementDefinition;
import com.understory.content.UnderstoryContentManager;
import com.understory.item.OriginData;
import com.understory.item.UnderstoryDataComponents;
import com.understory.salvage.ContentPlacementData;
import com.understory.salvage.ContentPlacementService;
import com.understory.salvage.SalvageObjectData;
import com.understory.salvage.SalvageObjectEntity;
import com.understory.salvage.SalvagePickupService;
import com.understory.content.ReefLayoutDefinitions.Position;
import com.understory.worldgen.UnderstoryLevelStems;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.WrittenBookContent;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * VS-16 自動検証——拾得物・頁・図鑑記録骨格。
 * 実行：-Dunderstory.vs16verify=true
 */
public final class Vs16SalvageObjectVerification {
    private static final UUID PLAYER_A = UUID.fromString("16160000-0000-4000-8000-00000000000a");
    private static final UUID PLAYER_B = UUID.fromString("16160000-0000-4000-8000-00000000000b");
    private static final String WORLD_PAGE = "understory:test/vs16/world_page";
    private static final String INDIVIDUAL_A = "understory:test/vs16/individual_copy_a";
    private static final String INDIVIDUAL_B = "understory:test/vs16/individual_copy_b";
    private static final String SHARED_ORIGIN = "understory:test/vs16/shared_origin";
    private static final String PERSONAL_INSTANCE = "understory:test/vs16/personal_instance";
    private static final String LORE_ID = "understory:chapter01_fragment1";

    private Vs16SalvageObjectVerification() {
    }

    private static boolean tickStarted = false;
    private static final java.util.Map<String, Boolean> FORCED_BEFORE = new java.util.HashMap<>();

    public static void onServerStarted(ServerStartedEvent event) {
        if (!Boolean.parseBoolean(System.getProperty("understory.vs16verify", "false"))) {
            return;
        }
        MinecraftServer server = event.getServer();
        ServerLevel level = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        if (level != null) {
            for (String id : List.of(WORLD_PAGE, INDIVIDUAL_A, INDIVIDUAL_B, SHARED_ORIGIN, PERSONAL_INSTANCE)) {
                PlacementDefinition placement = placement(id);
                if (placement != null) {
                    ContentPlacementService.resolvePosition(placement)
                            .ifPresent(pos -> {
                                String key = (pos.x() >> 4) + "," + (pos.z() >> 4);
                                FORCED_BEFORE.put(key, level.getForcedChunks().contains(ChunkPos.asLong(pos.x() >> 4, pos.z() >> 4)));
                                level.setChunkForced(pos.x() >> 4, pos.z() >> 4, true);
                            });
                }
            }
        }
    }

    /** 実体問い合わせはチャンクが full になるまで visible にならないため、20 tick 後に検証する。 */
    public static void onServerTick(ServerTickEvent.Post event) {
        if (!Boolean.parseBoolean(System.getProperty("understory.vs16verify", "false")) || tickStarted) {
            return;
        }
        if (event.getServer().getTickCount() < 20) {
            return;
        }
        tickStarted = true;
        runVerification(event.getServer());
    }

    private static void runVerification(MinecraftServer server) {
        ServerLevel level = server.getLevel(UnderstoryLevelStems.THE_UNDERSTORY_LEVEL);
        VerificationChecker check = new VerificationChecker("VS-16", VerificationChecker.Style.LABEL_THEN_STATUS_INFO);
        if (level == null) {
            check.expect(false, "国次元が存在する");
            finish(server, check);
            return;
        }
        removeVerificationEntities(level);

        ContentPlacementData placements = ContentPlacementService.placementData(server);
        CompoundTag placementBefore = placements.save(new CompoundTag(), server.registryAccess());
        for (String id : List.of(WORLD_PAGE, INDIVIDUAL_A, INDIVIDUAL_B, SHARED_ORIGIN, PERSONAL_INSTANCE)) {
            placements.clearPlacement(id);
        }
        var playerA = FakePlayerFactory.get(level, new GameProfile(PLAYER_A, "vs16_owner"));
        var playerB = FakePlayerFactory.get(level, new GameProfile(PLAYER_B, "vs16_guest"));
        PlayerDiscards playerABefore = playerA.getData(UnderstoryAttachments.PLAYER_DISCARDS.get());
        PlayerDiscards playerBBefore = playerB.getData(UnderstoryAttachments.PLAYER_DISCARDS.get());
        try {
            playerA.getInventory().clearContent();
            playerB.getInventory().clearContent();
            verifySchema(check);
            verifyWorldUnique(check, server, level, playerA);
            verifyIndividualLayer(check, server, level, playerA, playerB);
            verifyPersonalInstance(check, server, level, playerA, playerB);
            verifySharedOrigin(check, server, level, playerB);
            verifyGlowDistance(check, level);
        } catch (Exception e) {
            check.fail++;
            TheUnderstory.LOGGER.error("[VS-16] 検証で例外: FAIL", e);
        } finally {
            try {
                removeVerificationEntities(level);
                placements.restoreFrom(placementBefore, server.registryAccess());
                playerA.setData(UnderstoryAttachments.PLAYER_DISCARDS.get(), playerABefore);
                playerB.setData(UnderstoryAttachments.PLAYER_DISCARDS.get(), playerBBefore);
                playerA.getInventory().clearContent();
                playerB.getInventory().clearContent();
                for (String id : List.of(WORLD_PAGE, INDIVIDUAL_A, INDIVIDUAL_B, SHARED_ORIGIN, PERSONAL_INSTANCE)) {
                    PlacementDefinition placement = placement(id);
                    if (placement != null) {
                        ContentPlacementService.resolvePosition(placement)
                                .ifPresent(pos -> {
                                    String key = (pos.x() >> 4) + "," + (pos.z() >> 4);
                                    level.setChunkForced(pos.x() >> 4, pos.z() >> 4, FORCED_BEFORE.getOrDefault(key, false));
                                });
                    }
                }
            } catch (Exception e) {
                check.fail++;
                TheUnderstory.LOGGER.error("[VS-16] 検証状態の復元で例外: FAIL", e);
            }
        }
        finish(server, check);
    }

    private static void finish(MinecraftServer server, VerificationChecker check) {
        TheUnderstory.LOGGER.info("[VS-16] verification end: pass={} fail={}", check.pass, check.fail);
        if (Boolean.parseBoolean(System.getProperty("understory.vs16halt", "true"))) {
            VerificationChecker.haltServerIfGloballyEnabled(server);
        }
    }

    private static void verifySchema(VerificationChecker check) {
        PlacementDefinition world = placement(WORLD_PAGE);
        PlacementDefinition individualA = placement(INDIVIDUAL_A);
        PlacementDefinition individualB = placement(INDIVIDUAL_B);
        PlacementDefinition origin = placement(SHARED_ORIGIN);
        PlacementDefinition personal = placement(PERSONAL_INSTANCE);
        check.expect(world != null && individualA != null && individualB != null && origin != null && personal != null,
                "配置スキーマ: 検証用salvage_object 5件をデータ駆動で読める");
        check.expect(world != null
                        && "salvage_object".equals(world.type())
                        && SalvageObjectData.WORLD_UNIQUE.equals(world.layer())
                        && world.anchor().isPresent()
                        && world.position().isEmpty()
                        && world.verificationOnly()
                        && world.verificationId().filter("vs16"::equals).isPresent(),
                "配置スキーマ: 世界一意品はtype/layer/anchor/検証限定を保持する");
        check.expect(individualA != null && individualB != null
                        && individualA.targetUuid().isPresent()
                        && individualB.targetUuid().isPresent()
                        && !individualA.targetUuid().equals(individualB.targetUuid()),
                "配置スキーマ: 個別層コピーは対象者UUIDを分けて宣言できる");
        check.expect(origin != null
                        && SalvageObjectData.SHARED_ORIGIN.equals(origin.layer())
                        && origin.ownerUuid().isPresent()
                        && !origin.ownerName().isEmpty(),
                "配置スキーマ: 由来物は実体共有で所有者情報を保持する");
        check.expect(personal != null
                        && SalvageObjectData.PERSONAL_INSTANCE.equals(personal.layer())
                        && personal.targetUuid().isEmpty(),
                "配置スキーマ: personal_instanceは対象者固定なしの1配置として宣言できる");
        check.expect(world != null && ContentPlacementService.resolvePosition(world).isPresent(),
                "配置スキーマ: 環礁アンカー+offsetから実座標を解決できる");
        check.expect(UnderstoryContentManager.lorePage(ResourceLocation.parse(LORE_ID)) != null,
                "配置スキーマ: ロア頁の安定IDを静的定義へ解決できる");
    }

    private static void verifyWorldUnique(VerificationChecker check, MinecraftServer server, ServerLevel level, net.minecraft.server.level.ServerPlayer player) {
        PlacementDefinition placement = placement(WORLD_PAGE);
        Position pos = ContentPlacementService.resolvePosition(placement).orElseThrow();
        materializeThroughChunkEvent(level, pos);
        materializeThroughChunkEvent(level, pos);
        List<SalvageObjectEntity> entities = find(level, WORLD_PAGE, pos, 3.0D);
        check.expect(entities.size() == 1, "冪等性: チャンク読込相当の実体化を繰り返しても世界一意品は1体だけ");

        SalvageObjectEntity entity = entities.getFirst();
        check.expect(!ItemEntity.class.isInstance(entity) && entity.isInvulnerable() && entity.isNoGravity(),
                "拾得実体: ItemEntityではないため自然消滅・吸収合併・ホッパー回収の対象外");
        check.expect(entity.isCurrentlyGlowing() && entity.getTeamColor() == 0xB5442C,
                "視認通知: シェーダーOFFでも朱色の発光色を実体へ付与できる");
        CompoundTag saved = entity.saveWithoutId(new CompoundTag());
        SalvageObjectEntity restored = new SalvageObjectEntity(com.understory.foreign.UnderstoryEntities.SALVAGE_OBJECT.get(), level);
        restored.load(saved);
        check.expect(WORLD_PAGE.equals(restored.placementId())
                        && restored.lorePageId().isPresent()
                        && LORE_ID.equals(restored.lorePageId().orElseThrow())
                        && !restored.carriedItem().isEmpty(),
                "冪等性: 実体NBTセーブ/ロードで配置ID・ロアID・表示品を復元できる");

        boolean picked = SalvagePickupService.tryPickup(player, entity);
        PlayerDiscards data = player.getData(UnderstoryAttachments.PLAYER_DISCARDS.get());
        ItemStack book = findStack(player, Items.WRITTEN_BOOK);
        WrittenBookContent content = book.get(DataComponents.WRITTEN_BOOK_CONTENT);
        check.expect(picked && entity.isRemoved()
                        && ContentPlacementService.placementData(server).takenBy(WORLD_PAGE).orElseThrow().equals(PLAYER_A),
                "世界一意品: 接触拾得で実体が消え共有層へ取得者が記録される");
        check.expect(data.acquiredLoreIds().contains(LORE_ID),
                "頁記録: ロア安定IDが個人層へ記録される");
        check.expect(!book.isEmpty()
                        && content != null
                        && "絵本の頁1".equals(content.title().raw())
                        && content.getPages(false).getFirst().getString().contains("満月の夜にだけ実る実の木"),
                "頁記録: 拾った頁そのものを書物として読み返せる");

        var encoded = PlayerDiscards.CODEC.encodeStart(NbtOps.INSTANCE, data).result().orElseThrow();
        PlayerDiscards reread = PlayerDiscards.CODEC.parse(NbtOps.INSTANCE, encoded).result().orElseThrow();
        check.expect(reread.acquiredLoreIds().contains(LORE_ID),
                "頁記録: 個人層NBT往復後もロア取得記録が残る");

        ContentPlacementService.materialize(level, WORLD_PAGE, placement, pos);
        check.expect(find(level, WORLD_PAGE, pos, 3.0D).isEmpty(),
                "世界一意品: 取得済みの配置は再実体化せず全員の世界から消える");
    }

    private static void verifyIndividualLayer(VerificationChecker check, MinecraftServer server, ServerLevel level,
                                               net.minecraft.server.level.ServerPlayer playerA,
                                               net.minecraft.server.level.ServerPlayer playerB) {
        PlacementDefinition placementA = placement(INDIVIDUAL_A);
        PlacementDefinition placementB = placement(INDIVIDUAL_B);
        Position pos = ContentPlacementService.resolvePosition(placementA).orElseThrow();
        materializeThroughChunkEvent(level, pos);
        List<SalvageObjectEntity> copyA = find(level, INDIVIDUAL_A, pos, 3.0D);
        List<SalvageObjectEntity> copyB = find(level, INDIVIDUAL_B, pos, 3.0D);
        check.expect(copyA.size() == 1 && copyB.size() == 1,
                "個別層: 対象者ごとのコピーを独立に実体化できる");
        if (copyA.isEmpty() || copyB.isEmpty()) {
            return;
        }
        check.expect(copyA.getFirst().broadcastToPlayer(playerA)
                        && !copyA.getFirst().broadcastToPlayer(playerB)
                        && copyB.getFirst().broadcastToPlayer(playerB)
                        && !copyB.getFirst().broadcastToPlayer(playerA),
                "個別層: spawn送信は対象者にだけ開かれる");

        boolean wrongPickup = SalvagePickupService.tryPickup(playerA, copyB.getFirst());
        fillInventory(playerA);
        boolean fullInventoryPickup = SalvagePickupService.tryPickup(playerA, copyA.getFirst());
        boolean stillThereWhenFull = copyA.getFirst().isAlive() && countStack(playerA, Items.PAPER) == 0;
        playerA.getInventory().clearContent();
        boolean pickedA = SalvagePickupService.tryPickup(playerA, copyA.getFirst());
        boolean pickedB = SalvagePickupService.tryPickup(playerB, copyB.getFirst());
        ContentPlacementData state = ContentPlacementService.placementData(server);
        check.expect(!fullInventoryPickup && stillThereWhenFull,
                "拾得処理: 持ち物が一杯なら部分喪失や重複を起こさず実体が残る");
        check.expect(!wrongPickup && pickedA && pickedB
                        && state.hasAcquired(INDIVIDUAL_A, PLAYER_A)
                        && state.hasAcquired(INDIVIDUAL_B, PLAYER_B)
                        && !state.hasAcquired(INDIVIDUAL_A, PLAYER_B),
                "個別層: 他者のコピーは拾えず対象者ごとの取得状態が残る");
        check.expect(countStack(playerA, Items.PAPER) == 1 && countStack(playerB, Items.PAPER) == 1,
                "個別層: 両者が自分のコピーを1個ずつ受け取れる");
    }

    private static void verifyPersonalInstance(VerificationChecker check, MinecraftServer server, ServerLevel level,
                                                net.minecraft.server.level.ServerPlayer playerA,
                                                net.minecraft.server.level.ServerPlayer playerB) {
        PlacementDefinition placement = placement(PERSONAL_INSTANCE);
        Position pos = ContentPlacementService.resolvePosition(placement).orElseThrow();
        ContentPlacementData state = ContentPlacementService.placementData(server);

        state.markTaken(PERSONAL_INSTANCE, PLAYER_A, 1L, ContentPlacementService.PLACEMENT_SCHEMA_VERSION);
        materializeThroughChunkEvent(level, pos);
        materializeThroughChunkEvent(level, pos);
        List<SalvageObjectEntity> entities = find(level, PERSONAL_INSTANCE, pos, 3.0D);
        check.expect(entities.size() == 1,
                "personal_instance: 旧world_uniqueのtaken行が残っても配置は再実体化され1体だけ");
        if (entities.isEmpty()) {
            return;
        }
        SalvageObjectEntity entity = entities.getFirst();
        ItemStack staleCarried = entity.carriedItem();
        staleCarried.set(UnderstoryDataComponents.SALVAGE_OBJECT.get(),
                new SalvageObjectData(PERSONAL_INSTANCE, SalvageObjectData.WORLD_UNIQUE, Optional.empty(), Optional.empty()));
        entity.configure(PERSONAL_INSTANCE, SalvageObjectData.WORLD_UNIQUE, Optional.empty(), Optional.empty(), staleCarried);
        SalvageObjectData staleFixtureData = entity.carriedItem().get(UnderstoryDataComponents.SALVAGE_OBJECT.get());
        boolean staleFixturePrepared = SalvageObjectData.WORLD_UNIQUE.equals(entity.layer())
                && staleFixtureData != null
                && SalvageObjectData.WORLD_UNIQUE.equals(staleFixtureData.layer());
        boolean legacyHiddenForTaker = !entity.broadcastToPlayer(playerA);
        boolean legacyVisibleForOthers = entity.broadcastToPlayer(playerB);
        boolean legacyPickedByOther = SalvagePickupService.tryPickup(playerB, entity);
        check.expect(legacyHiddenForTaker && legacyVisibleForOthers && legacyPickedByOther && entity.isAlive()
                        && state.hasAcquired(PERSONAL_INSTANCE, PLAYER_A)
                        && state.hasAcquired(PERSONAL_INSTANCE, PLAYER_B)
                        && state.takenBy(PERSONAL_INSTANCE).isEmpty(),
                "personal_instance: 旧taken_byをacquiredByへ移行し、未取得者は古いlayerの実体から拾える");

        ContentPlacementService.materialize(level, PERSONAL_INSTANCE, placement, pos);
        SalvageObjectData migratedCarried = entity.carriedItem().get(UnderstoryDataComponents.SALVAGE_OBJECT.get());
        check.expect(staleFixturePrepared
                        && SalvageObjectData.PERSONAL_INSTANCE.equals(entity.layer())
                        && migratedCarried != null
                        && SalvageObjectData.PERSONAL_INSTANCE.equals(migratedCarried.layer()),
                "personal_instance: 旧layerで保存された既存実体と表示品をdatapack定義へ昇格する");

        state.clearPlacement(PERSONAL_INSTANCE);
        check.expect(entity.broadcastToPlayer(playerA) && entity.broadcastToPlayer(playerB),
                "personal_instance: 未取得の全員へ同じ1実体が見える");
        CompoundTag saved = entity.saveWithoutId(new CompoundTag());
        SalvageObjectEntity restored = new SalvageObjectEntity(com.understory.foreign.UnderstoryEntities.SALVAGE_OBJECT.get(), level);
        restored.load(saved);
        check.expect(SalvageObjectData.PERSONAL_INSTANCE.equals(restored.layer())
                        && PERSONAL_INSTANCE.equals(restored.placementId()),
                "personal_instance: 実体NBT往復でlayerと配置IDが残る");

        playerA.getInventory().clearContent();
        playerB.getInventory().clearContent();
        fillInventory(playerA);
        boolean fullInventoryPickup = SalvagePickupService.tryPickup(playerA, entity);
        boolean fullInventoryUnacquired = entity.isAlive()
                && !state.hasAcquired(PERSONAL_INSTANCE, PLAYER_A)
                && countStack(playerA, Items.PAPER) == 0;
        playerA.getInventory().clearContent();
        check.expect(!fullInventoryPickup && fullInventoryUnacquired,
                "personal_instance: 持ち物が一杯なら取得済みへ進めず実体を残す");
        boolean pickedByA = SalvagePickupService.tryPickup(playerA, entity);
        boolean remainsAfterFirstPickup = entity.isAlive();
        boolean hiddenForFirstPicker = !entity.broadcastToPlayer(playerA) && entity.broadcastToPlayer(playerB);
        boolean repeatedPickup = SalvagePickupService.tryPickup(playerA, entity);
        boolean pickedByB = SalvagePickupService.tryPickup(playerB, entity);
        check.expect(pickedByA && remainsAfterFirstPickup && hiddenForFirstPicker && !repeatedPickup && pickedByB && entity.isAlive(),
                "personal_instance: 1人目の拾得で実体が消えず、本人だけ再拾得できず2人目も拾える");
        check.expect(countStack(playerA, Items.PAPER) == 1 && countStack(playerB, Items.PAPER) == 1
                        && state.hasAcquired(PERSONAL_INSTANCE, PLAYER_A)
                        && state.hasAcquired(PERSONAL_INSTANCE, PLAYER_B)
                        && state.takenBy(PERSONAL_INSTANCE).isEmpty(),
                "personal_instance: 両者が1個ずつ受け取り、shared terminalではなくacquiredByへ残る");
        CompoundTag placementsSaved = state.save(new CompoundTag(), server.registryAccess());
        ContentPlacementData placementsReread = ContentPlacementData.load(placementsSaved, server.registryAccess());
        check.expect(placementsReread.hasAcquired(PERSONAL_INSTANCE, PLAYER_A)
                        && placementsReread.hasAcquired(PERSONAL_INSTANCE, PLAYER_B),
                "personal_instance: acquiredByは配置台帳NBT往復後も両者分残る");

        UUID lateJoinerId = UUID.fromString("16160000-0000-4000-8000-00000000000c");
        var lateJoiner = FakePlayerFactory.get(level, new GameProfile(lateJoinerId, "vs16_late_joiner"));
        check.expect(entity.broadcastToPlayer(lateJoiner),
                "personal_instance: 未取得の後参加プレイヤーには同じ実体が見える");

        SalvageObjectEntity duplicate = new SalvageObjectEntity(com.understory.foreign.UnderstoryEntities.SALVAGE_OBJECT.get(), level);
        duplicate.configure(PERSONAL_INSTANCE, SalvageObjectData.PERSONAL_INSTANCE, Optional.empty(), Optional.empty(), entity.carriedItem());
        duplicate.setPos(entity.getX(), entity.getY(), entity.getZ());
        level.addFreshEntity(duplicate);
        check.expect(find(level, PERSONAL_INSTANCE, pos, 3.0D).size() == 2,
                "personal_instance: hidden chunk相当の残余を再現するため同IDの重複表示を作れる");
        ContentPlacementService.materialize(level, PERSONAL_INSTANCE, placement, pos);
        check.expect(find(level, PERSONAL_INSTANCE, pos, 3.0D).size() == 1,
                "personal_instance: 拾得後もcanonical materializeが同IDの重複表示を1体へ畳む");
    }

    private static void verifyGlowDistance(VerificationChecker check, ServerLevel level) {
        check.expect(SalvageObjectEntity.shouldGlow(false, 23.9D) && SalvageObjectEntity.shouldGlow(false, 24.0D),
                "発見補助: 発光していない実体は半径24以内で光り始める（#561）");
        check.expect(!SalvageObjectEntity.shouldGlow(false, 25.0D),
                "発見補助: ヒステリシス帯は光っている実体だけへ効き、消えた実体は24を超えると光らない");
        check.expect(SalvageObjectEntity.shouldGlow(true, 29.9D) && !SalvageObjectEntity.shouldGlow(true, 30.1D),
                "発見補助: 光っている実体は30まで光り続け境界でちらつかない");
        SalvageObjectEntity lone = new SalvageObjectEntity(com.understory.foreign.UnderstoryEntities.SALVAGE_OBJECT.get(), level);
        lone.setPos(0, 80, 0);
        level.addFreshEntity(lone);
        lone.updateGlowByPlayerDistance();
        check.expect(!lone.isCurrentlyGlowing(),
                "発見補助: プレイヤー不在の検証worldでは実体の発光が落ちる（無制限の壁透過をやめる）");
        lone.discard();
    }

    private static void verifySharedOrigin(VerificationChecker check, MinecraftServer server, ServerLevel level, net.minecraft.server.level.ServerPlayer picker) {
        PlacementDefinition placement = placement(SHARED_ORIGIN);
        Position pos = ContentPlacementService.resolvePosition(placement).orElseThrow();
        materializeThroughChunkEvent(level, pos);
        List<SalvageObjectEntity> entities = find(level, SHARED_ORIGIN, pos, 3.0D);
        check.expect(entities.size() == 1,
                "由来物: 実体は1つの共有実体として配置される");
        if (entities.isEmpty()) {
            return;
        }
        ItemStack carried = entities.getFirst().carriedItem();
        SalvageObjectData salvage = carried.get(UnderstoryDataComponents.SALVAGE_OBJECT.get());
        OriginData origin = carried.get(UnderstoryDataComponents.ORIGIN.get());
        check.expect(salvage != null
                        && SalvageObjectData.SHARED_ORIGIN.equals(salvage.layer())
                        && origin != null
                        && origin.ownerUuid().isPresent()
                        && PLAYER_A.equals(origin.ownerUuid().orElseThrow())
                        && "vs16_owner".equals(origin.ownerName()),
                "由来物: 実体共有・由来情報はアイテムコンポーネントへ載る");

        boolean picked = SalvagePickupService.tryPickup(picker, entities.getFirst());
        check.expect(picked && ContentPlacementService.placementData(server).takenBy(SHARED_ORIGIN).orElseThrow().equals(PLAYER_B),
                "由来物: 所有者以外も拾えるが世界からは一度だけ消える");
    }

    private static PlacementDefinition placement(String id) {
        return UnderstoryContentManager.placements().get(ResourceLocation.parse(id));
    }

    private static void materializeThroughChunkEvent(ServerLevel level, Position pos) {
        ChunkAccess chunk = level.getChunk(pos.x() >> 4, pos.z() >> 4);
        ContentPlacementService.onChunkLoad(new ChunkEvent.Load(chunk, false));
        ContentPlacementService.processPending(level.getServer());
    }

    private static List<SalvageObjectEntity> find(ServerLevel level, String placementId, Position pos, double radius) {
        AABB box = new AABB(
                pos.x() + 0.5D - radius, pos.y() - radius, pos.z() + 0.5D - radius,
                pos.x() + 0.5D + radius, pos.y() + radius, pos.z() + 0.5D + radius);
        return level.getEntitiesOfClass(SalvageObjectEntity.class, box,
                entity -> placementId.equals(entity.placementId()) && !entity.isRemoved());
    }

    private static void removeVerificationEntities(ServerLevel level) {
        for (String id : List.of(WORLD_PAGE, INDIVIDUAL_A, INDIVIDUAL_B, SHARED_ORIGIN, PERSONAL_INSTANCE)) {
            PlacementDefinition placement = placement(id);
            if (placement == null) {
                continue;
            }
            Optional<Position> pos = ContentPlacementService.resolvePosition(placement);
            pos.ifPresent(position -> find(level, id, position, 4.0D).forEach(SalvageObjectEntity::discard));
        }
    }

    private static ItemStack findStack(net.minecraft.server.level.ServerPlayer player, net.minecraft.world.item.Item item) {
        for (ItemStack stack : player.getInventory().items) {
            if (stack.is(item)) {
                return stack;
            }
        }
        return ItemStack.EMPTY;
    }

    private static void fillInventory(net.minecraft.server.level.ServerPlayer player) {
        for (int i = 0; i < player.getInventory().items.size(); i++) {
            player.getInventory().items.set(i, new ItemStack(Items.STONE, 64));
        }
    }

    private static int countStack(net.minecraft.server.level.ServerPlayer player, net.minecraft.world.item.Item item) {
        int count = 0;
        for (ItemStack stack : player.getInventory().items) {
            if (stack.is(item)) {
                count += stack.getCount();
            }
        }
        return count;
    }

}
