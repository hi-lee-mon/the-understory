package com.understory.salvage;

import com.understory.TheUnderstory;
import com.understory.content.ContentDefinitions.PlacementDefinition;
import com.understory.content.ReefLayoutDefinitions.Position;
import com.understory.content.PlacementIndex;
import com.understory.content.TestPlacementActivation;
import com.understory.content.UnderstoryContentManager;
import com.understory.chapter.ChapterGateService;
import com.understory.persistence.PersistentEntityLifecycleService;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.StandingSignBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.entity.SignText;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.event.level.ChunkEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;



/** 環境文字（看板・床刻印）の実体化と文言。ContentPlacementServiceからの責務分割（Issue #620）。 */
final class EnvironmentTextPlacement {
    private EnvironmentTextPlacement() {
    }

    static boolean materializeEnvironmentText(
            ServerLevel level,
            String placementId,
            PlacementDefinition placement,
            Position pos,
            ContentPlacementData state) {
        if (placement.text().isEmpty() || placement.text().orElseThrow().isEmpty()) {
            return false;
        }
        if (isFloorInscription(placement)) {
            return materializeFloorInscription(level, placementId, placement, pos, state);
        }
        int rotation = signRotation(placement);
        BlockPos canonical = environmentTextPosition(level, pos, placement);
        if (state.isMaterialized(placementId)) {
            Optional<Long> materialized = state.materializedPosition(placementId);
            if (materialized.isPresent()) {
                BlockPos existing = BlockPos.of(materialized.orElseThrow());
                BlockState existingState = level.getBlockState(existing);
                BlockState canonicalState = level.getBlockState(canonical);
                boolean existingSign = existingState.is(Blocks.OAK_SIGN);
                boolean canonicalPlaceable = canPlaceEnvironmentSign(level, canonical, canonicalState, placement.text().orElseThrow());
                boolean sameColumn = existing.getX() == canonical.getX() && existing.getZ() == canonical.getZ();
                boolean supportedExistingSign = existingSign && level.getBlockState(existing.below()).isSolid();
                if (existingSign && (existing.equals(canonical) || (sameColumn && supportedExistingSign))) {
                    // 同じ柱で支持のある生成看板は、上側へ後から草や低い床が残っていても動かさない。
                    // 村の環境文字は「同じ柱内で支持のある地面へ下ろす」契約であり、毎回の再評価で上下へ揺れないことが正典側の安定性である。
                    if (existingState.getValue(StandingSignBlock.ROTATION) != rotation) {
                        level.setBlock(existing, existingState.setValue(StandingSignBlock.ROTATION, rotation), 3);
                    }
                    return true;
                }
                if (canonicalPlaceable) {
                    // 配置JSON側の位置が正典。欠損・支持喪失・旧位置へ残った生成看板は、
                    // 置ける正典位置へ冪等に修復/移行する。canonicalが塞がれているときは
                    // プレイヤー構築物を壊さず、台帳だけを先へ進めもしない。
                    if (!canonicalState.is(Blocks.OAK_SIGN)) {
                        level.setBlock(canonical, Blocks.OAK_SIGN.defaultBlockState().setValue(StandingSignBlock.ROTATION, rotation), 3);
                    } else if (canonicalState.getValue(StandingSignBlock.ROTATION) != rotation) {
                        level.setBlock(canonical, canonicalState.setValue(StandingSignBlock.ROTATION, rotation), 3);
                    }
                    writeSignText(level, canonical, placement.text().orElseThrow(), "faded".equals(placement.textStyle()));
                    if (existingSign && !existing.equals(canonical)) {
                        level.setBlock(existing, Blocks.AIR.defaultBlockState(), 3);
                    }
                    state.markMaterializedAt(placementId, ContentPlacementService.PLACEMENT_SCHEMA_VERSION, canonical.asLong());
                    return true;
                }
                // 既存の生成看板がまだ読めるなら、canonicalが一時的に塞がれていても除去しない。
                // 看板自体が欠損しているときだけ修復失敗として呼び出し側へ残す。
                return existingSign;
            }
        }
        BlockState canonicalState = level.getBlockState(canonical);
        if (!canPlaceEnvironmentSign(level, canonical, canonicalState, placement.text().orElseThrow())) {
            // 解決済みの正典位置へ置けない初回実体化は、別の柱へ逃がさず失敗にする。
            // 台帳を進めないので、障害物が取り除かれた後のchunk load/materializeで同じ位置へ再試行できる。
            return false;
        }
        if (!canonicalState.is(Blocks.OAK_SIGN)) {
            level.setBlock(canonical, Blocks.OAK_SIGN.defaultBlockState().setValue(StandingSignBlock.ROTATION, rotation), 3);
        } else if (canonicalState.getValue(StandingSignBlock.ROTATION) != rotation) {
            level.setBlock(canonical, canonicalState.setValue(StandingSignBlock.ROTATION, rotation), 3);
        }
        writeSignText(level, canonical, placement.text().orElseThrow(), "faded".equals(placement.textStyle()));
        state.markMaterializedAt(placementId, ContentPlacementService.PLACEMENT_SCHEMA_VERSION, canonical.asLong());
        return true;
    }

    static boolean isFloorInscription(PlacementDefinition placement) {
        return "floor_inscription".equals(placement.subject().orElse(""));
    }

    static boolean materializeFloorInscription(
            ServerLevel level,
            String placementId,
            PlacementDefinition placement,
            Position pos,
            ContentPlacementData state) {
        BlockPos floorPos = new BlockPos(pos.x(), pos.y(), pos.z());
        String text = placement.text().orElseThrow();
        String lifecycleKey = "floor_inscription:" + placementId;
        PersistentEntityLifecycleService.SearchArea area = PersistentEntityLifecycleService.SearchArea.aroundBlock(floorPos, 2);
        PersistentEntityLifecycleService.Resolution<FloorInscriptionEntity> resolution = PersistentEntityLifecycleService.reconcile(
                level,
                FloorInscriptionEntity.class,
                area,
                entity -> placementId.equals(entity.placementId()),
                true,
                state.isMaterialized(placementId),
                () -> new FloorInscriptionEntity(com.understory.foreign.UnderstoryEntities.FLOOR_INSCRIPTION.get(), level),
                entity -> entity.configure(level, placementId, text, "faded".equals(placement.textStyle()), floorPos));
        if (resolution.action() == PersistentEntityLifecycleService.LifecycleAction.DEFERRED_UNLOADED) {
            PersistentEntityLifecycleService.defer(level, lifecycleKey, area, floorPos,
                    () -> ContentPlacementService.materialize(level, placementId, placement, pos));
            return true;
        }
        if (!resolution.presentOrDeferred()) {
            return false;
        }
        resolution.entity().ifPresent(entity -> entity.configure(level, placementId, text, "faded".equals(placement.textStyle()), floorPos));
        removeLegacyEnvironmentSign(level, placementId, text, state);
        state.markMaterializedAt(placementId, ContentPlacementService.PLACEMENT_SCHEMA_VERSION, floorPos.asLong());
        if (!resolution.scan().sectionsLoaded()) {
            PersistentEntityLifecycleService.defer(level, lifecycleKey, area, floorPos,
                    () -> ContentPlacementService.materialize(level, placementId, placement, pos));
        } else {
            PersistentEntityLifecycleService.clearDeferred(level, lifecycleKey);
        }
        return true;
    }

    static void removeLegacyEnvironmentSign(ServerLevel level, String placementId, String fullText, ContentPlacementData state) {
        state.materializedPosition(placementId)
                .map(BlockPos::of)
                .filter(pos -> level.getBlockState(pos).is(Blocks.OAK_SIGN)
                        && isEnvironmentSignWithText(level, pos, fullText))
                .ifPresent(pos -> level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3));
    }

    static boolean canPlaceEnvironmentSign(ServerLevel level, BlockPos pos, BlockState state, String fullText) {
        if (state.isAir() || state.canBeReplaced()) {
            return true;
        }
        // 生成看板だけは自分の占有として再利用する。文章の合わない看板はプレイヤー設置物とみなし、
        // 上書きも除去もしない障害物として扱う。
        return state.is(Blocks.OAK_SIGN) && isEnvironmentSignWithText(level, pos, fullText);
    }

    static boolean isEnvironmentSignWithText(ServerLevel level, BlockPos pos, String fullText) {
        if (!(level.getBlockEntity(pos) instanceof SignBlockEntity sign)) {
            return false;
        }
        List<String> lines = wrapSignText(fullText, 10);
        for (int i = 0; i < 4; i++) {
            String frontLine = i < lines.size() ? lines.get(i) : "";
            String backLine = i + 4 < lines.size() ? lines.get(i + 4) : "";
            if (!sign.getFrontText().getMessage(i, false).getString().equals(frontLine)
                    || !sign.getBackText().getMessage(i, false).getString().equals(backLine)) {
                return false;
            }
        }
        return true;
    }

    static int signRotation(PlacementDefinition placement) {
        return switch (placement.subject().orElse("sign_south")) {
            case "sign_southwest" -> 2;
            case "sign_west" -> 4;
            case "sign_northwest" -> 6;
            case "sign_north" -> 8;
            case "sign_northeast" -> 10;
            case "sign_east" -> 12;
            case "sign_southeast" -> 14;
            default -> 0;
        };
    }

    static BlockPos environmentTextPosition(ServerLevel level, Position pos, PlacementDefinition placement) {
        BlockPos base = new BlockPos(pos.x(), pos.y() + 1, pos.z());
        boolean villageNotice = placement.anchor()
                .map(anchor -> anchor.name().startsWith("village_"))
                .orElse(false);
        if (villageNotice) {
            // 村の案内看板は屋外の地面へ立てる。床高をそのまま使うと入口外の斜面で浮き、
            // 立て看板は下がsolidでないため次の隣接更新で壊れる。同じ柱だけを限定して探す。
            for (int y = base.getY() + 2; y >= base.getY() - 6; y--) {
                BlockPos candidate = new BlockPos(base.getX(), y, base.getZ());
                BlockState current = level.getBlockState(candidate);
                if ((current.isAir() || current.canBeReplaced()
                        || (current.is(Blocks.OAK_SIGN) && isEnvironmentSignWithText(level, candidate, placement.text().orElse(""))))
                        && level.getBlockState(candidate.below()).isSolid()) {
                    return candidate;
                }
            }
        }
        // 通常の環境文字は配置アンカー高さを正本にする。Heightmap は使わないが、生成順で
        // 骨格の床や梁が正典位置を塞ぐことがある。初回実体化や欠損後の再解決では同じ柱の上側8m以内へ逃がし、
        // 既に置いた看板は障害物扱いしない。これで台帳喪失後の乗り上がりと、自分回避による
        // 無限の登り逃げを分ける。
        BlockPos candidate = base;
        if (level.getBlockState(candidate).is(Blocks.OAK_SIGN)
                && isEnvironmentSignWithText(level, candidate, placement.text().orElse(""))) {
            return candidate;
        }
        for (int i = 0; i < 8 && !level.isEmptyBlock(candidate) && !level.getBlockState(candidate).canBeReplaced(); i++) {
            if (level.getBlockState(candidate).is(Blocks.OAK_SIGN)
                    && !isEnvironmentSignWithText(level, candidate, placement.text().orElse(""))) {
                // 文章の違う看板はプレイヤー設置物として硬い障害物にする。骨格の床や梁だけを
                // 上へ避け、人の書き物を踏み越えて正典位置から逃げない。
                break;
            }
            candidate = candidate.above();
        }
        return candidate;
    }

    public static Component environmentTextComponent(String text, boolean faded) {
        return faded ? com.understory.font.UnderstoryFonts.faded(text) : Component.literal(text);
    }

    static void writeSignText(ServerLevel level, BlockPos pos, String fullText, boolean faded) {
        if (!(level.getBlockEntity(pos) instanceof SignBlockEntity sign)) {
            return;
        }
        List<String> lines = wrapSignText(fullText, 10);
        SignText front = sign.getFrontText();
        SignText back = sign.getBackText();
        for (int i = 0; i < 4; i++) {
            String frontLine = i < lines.size() ? lines.get(i) : "";
            String backLine = i + 4 < lines.size() ? lines.get(i + 4) : "";
            front = front.setMessage(i, environmentTextComponent(frontLine, faded));
            back = back.setMessage(i, environmentTextComponent(backLine, faded));
        }
        sign.setText(front, true);
        sign.setText(back, false);
        sign.setChanged();
    }

    static List<String> wrapSignText(String text, int width) {
        List<String> lines = new ArrayList<>();
        for (int start = 0; start < text.length(); start += width) {
            lines.add(text.substring(start, Math.min(text.length(), start + width)));
            if (lines.size() == 8) {
                break;
            }
        }
        return lines;
    }

}
