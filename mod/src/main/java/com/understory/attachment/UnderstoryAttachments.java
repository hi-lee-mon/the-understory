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
    public static final Supplier<AttachmentType<net.minecraft.nbt.CompoundTag>> PLAYER_NOMI = ATTACHMENTS.register("player_nomi",
            () -> AttachmentType.<net.minecraft.nbt.CompoundTag>builder(() -> new net.minecraft.nbt.CompoundTag())
                    .serialize(net.minecraft.nbt.CompoundTag.CODEC)
                    .copyOnDeath()
                    .build());

    /** VS-20：序章の小選択・命名機会・初回帰還の進行。サーバー権威のため同期しない。 */
    public static final Supplier<AttachmentType<net.minecraft.nbt.CompoundTag>> PLAYER_PROLOGUE = ATTACHMENTS.register("player_prologue",
            () -> AttachmentType.<net.minecraft.nbt.CompoundTag>builder(() -> new net.minecraft.nbt.CompoundTag())
                    .serialize(net.minecraft.nbt.CompoundTag.CODEC)
                    .copyOnDeath()
                    .build());

    /** VS-22：村初到達・手記受取の進行。サーバー権威のため同期しない。 */
    public static final Supplier<AttachmentType<net.minecraft.nbt.CompoundTag>> PLAYER_VILLAGE = ATTACHMENTS.register("player_village",
            () -> AttachmentType.<net.minecraft.nbt.CompoundTag>builder(() -> new net.minecraft.nbt.CompoundTag())
                    .serialize(net.minecraft.nbt.CompoundTag.CODEC)
                    .copyOnDeath()
                    .build());


    /** VS-23：月の林の宝箱開封と探索進行。サーバー権威のため同期しない。 */
    public static final Supplier<AttachmentType<net.minecraft.nbt.CompoundTag>> PLAYER_CHAPTER01 = ATTACHMENTS.register("player_chapter01",
            () -> AttachmentType.<net.minecraft.nbt.CompoundTag>builder(() -> new net.minecraft.nbt.CompoundTag())
                    .serialize(net.minecraft.nbt.CompoundTag.CODEC)
                    .copyOnDeath()
                    .build());

    /** VS-21：没腐の塊の小選択と未完の頁。サーバー権威のため同期しない。 */
    public static final Supplier<AttachmentType<net.minecraft.nbt.CompoundTag>> PLAYER_SMALL_ENCOUNTER = ATTACHMENTS.register("player_small_encounter",
            () -> AttachmentType.<net.minecraft.nbt.CompoundTag>builder(() -> new net.minecraft.nbt.CompoundTag())
                    .serialize(net.minecraft.nbt.CompoundTag.CODEC)
                    .copyOnDeath()
                    .build());

    /** S2-01：異物片道で届かなかった品の個別層レコード。共有ワールドへ置かず、死亡後も魂側へ残す。 */
    public static final Supplier<AttachmentType<net.minecraft.nbt.CompoundTag>> PLAYER_FOREIGN_LEFTOVERS = ATTACHMENTS.register("player_foreign_leftovers",
            () -> AttachmentType.<net.minecraft.nbt.CompoundTag>builder(() -> new net.minecraft.nbt.CompoundTag())
                    .serialize(net.minecraft.nbt.CompoundTag.CODEC)
                    .copyOnDeath()
                    .build());

    /** S2-02：没腐度経済の時計・閾値表示状態。カウンタ正本は PlayerDiscards、ここは増減の履歴用メタデータ。 */
    public static final Supplier<AttachmentType<net.minecraft.nbt.CompoundTag>> PLAYER_MOLDER = ATTACHMENTS.register("player_molder",
            () -> AttachmentType.<net.minecraft.nbt.CompoundTag>builder(() -> new net.minecraft.nbt.CompoundTag())
                    .serialize(net.minecraft.nbt.CompoundTag.CODEC)
                    .copyOnDeath()
                    .build());

    /** 非漏洩判定ロジックの単体確認用——持ち主本人にのみ送る */
    public static boolean shouldSyncTo(Object holder, ServerPlayer recipient) {
        return holder == recipient;
    }

    private UnderstoryAttachments() {
    }
}
