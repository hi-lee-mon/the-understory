package com.understory.attachment;

import com.understory.TheUnderstory;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

import java.util.function.Supplier;

/**
 * VS-11：個別層プレイヤーデータの登録。
 * 非漏洩の中核——sync の送信先を「データの持ち主本人のみ」に制限する（BiPredicate）。
 * 他プレイヤーのクライアントには他人の個別層データは送られない（M-3/M-4 の成立条件）。
 * copyOnDeath＝個別層は肉体ではなく魂に紐付く正典モデル（docs/32 §2.1）に従い死亡後も引き継ぐ。
 */
public final class UnderstoryAttachments {
    public static final DeferredRegister<AttachmentType<?>> ATTACHMENTS = DeferredRegister.create(NeoForgeRegistries.Keys.ATTACHMENT_TYPES, TheUnderstory.MODID);

    public static final Supplier<AttachmentType<PlayerDiscards>> PLAYER_DISCARDS = ATTACHMENTS.register("player_discards",
            () -> AttachmentType.builder(() -> PlayerDiscards.EMPTY)
                    .serialize(PlayerDiscards.CODEC)
                    .copyOnDeath()
                    .sync((holder, recipient) -> holder == recipient, PlayerDiscards.STREAM_CODEC)
                    .build());

    /** VS-19：ノミの出会い・嗅ぎ分け・迷子リカバリ進行。サーバー権威のため同期しない。 */
    public static final Supplier<AttachmentType<PlayerNomiState>> PLAYER_NOMI = ATTACHMENTS.register("player_nomi",
            () -> AttachmentType.<PlayerNomiState>builder(() -> PlayerNomiState.EMPTY)
                    .serialize(PlayerNomiState.SERIALIZER)
                    .copyOnDeath()
                    .build());

    /** VS-20：序章の小選択・命名機会・初回帰還の進行。サーバー権威のため同期しない。 */
    public static final Supplier<AttachmentType<PlayerPrologueState>> PLAYER_PROLOGUE = ATTACHMENTS.register("player_prologue",
            () -> AttachmentType.<PlayerPrologueState>builder(() -> PlayerPrologueState.EMPTY)
                    .serialize(PlayerPrologueState.SERIALIZER)
                    .copyOnDeath()
                    .build());

    /** VS-22：村初到達・手記受取の進行。サーバー権威のため同期しない。 */
    public static final Supplier<AttachmentType<PlayerVillageState>> PLAYER_VILLAGE = ATTACHMENTS.register("player_village",
            () -> AttachmentType.<PlayerVillageState>builder(() -> PlayerVillageState.EMPTY)
                    .serialize(PlayerVillageState.SERIALIZER)
                    .copyOnDeath()
                    .build());


    /** legacy migration用に登録だけ残す旧第1章attachment。新しい読み書きはPLAYER_CHAPTER_STATESへ行う。 */
    public static final Supplier<AttachmentType<PlayerChapter01State>> PLAYER_CHAPTER01 = ATTACHMENTS.register("player_chapter01",
            () -> AttachmentType.<PlayerChapter01State>builder(() -> PlayerChapter01State.EMPTY)
                    .serialize(PlayerChapter01State.SERIALIZER)
                    .copyOnDeath()
                    .build());

    /** HG-0108b：章IDごとの個人状態と配置ID keyed interaction state。サーバー権威のため同期しない。 */
    public static final Supplier<AttachmentType<PlayerChapterStates>> PLAYER_CHAPTER_STATES = ATTACHMENTS.register("player_chapter_states",
            () -> AttachmentType.<PlayerChapterStates>builder(() -> PlayerChapterStates.EMPTY)
                    .serialize(PlayerChapterStates.SERIALIZER)
                    .copyOnDeath()
                    .build());

    /** VS-21：没腐の塊の小選択と未完の頁。サーバー権威のため同期しない。 */
    public static final Supplier<AttachmentType<PlayerSmallEncounterState>> PLAYER_SMALL_ENCOUNTER = ATTACHMENTS.register("player_small_encounter",
            () -> AttachmentType.<PlayerSmallEncounterState>builder(() -> PlayerSmallEncounterState.EMPTY)
                    .serialize(PlayerSmallEncounterState.SERIALIZER)
                    .copyOnDeath()
                    .build());

    /** S2-01：異物片道で届かなかった品の個別層レコード。共有ワールドへ置かず、死亡後も魂側へ残す。 */
    public static final Supplier<AttachmentType<PlayerForeignLeftoversState>> PLAYER_FOREIGN_LEFTOVERS = ATTACHMENTS.register("player_foreign_leftovers",
            () -> AttachmentType.<PlayerForeignLeftoversState>builder(() -> PlayerForeignLeftoversState.EMPTY)
                    .serialize(PlayerForeignLeftoversState.SERIALIZER)
                    .copyOnDeath()
                    .build());

    /** S2-02：没腐度経済の時計・閾値表示状態。カウンタ正本は PlayerDiscards、ここは増減の履歴用メタデータ。 */
    public static final Supplier<AttachmentType<PlayerMolderState>> PLAYER_MOLDER = ATTACHMENTS.register("player_molder",
            () -> AttachmentType.<PlayerMolderState>builder(() -> PlayerMolderState.EMPTY)
                    .serialize(PlayerMolderState.SERIALIZER)
                    .copyOnDeath()
                    .build());

    /** HG-0107a：計測dedup用の最小状態。server権威でclientへ同期せず、死亡後も計測連続性を保つ。 */
    public static final Supplier<AttachmentType<PlayerMeasurementState>> PLAYER_MEASUREMENT = ATTACHMENTS.register("player_measurement",
            () -> AttachmentType.<PlayerMeasurementState>builder(() -> PlayerMeasurementState.EMPTY)
                    .serialize(PlayerMeasurementState.SERIALIZER)
                    .copyOnDeath()
                    .build());

    /** 非漏洩判定ロジックの単体確認用——持ち主本人にのみ送る */
    public static boolean shouldSyncTo(Object holder, ServerPlayer recipient) {
        return holder == recipient;
    }

    private UnderstoryAttachments() {
    }
}
