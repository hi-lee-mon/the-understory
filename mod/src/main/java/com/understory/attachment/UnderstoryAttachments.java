package com.understory.attachment;

import com.understory.TheUnderstory;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

import java.util.function.Supplier;

/**
 * H-15 スパイク：個別層プレイヤーデータの登録。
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

    /** 非漏洩判定ロジックの単体確認用——持ち主本人にのみ送る */
    public static boolean shouldSyncTo(Object holder, ServerPlayer recipient) {
        return holder == recipient;
    }

    private UnderstoryAttachments() {
    }
}
