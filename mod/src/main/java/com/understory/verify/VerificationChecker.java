package com.understory.verify;

import com.understory.TheUnderstory;
import net.minecraft.server.MinecraftServer;
import net.neoforged.neoforge.server.ServerLifecycleHooks;

/** VS検証のカウントとログ形式を束ねる共通部品。従来の出力形式を変えずに置き換えられるよう style で保持する。 */
final class VerificationChecker {
    enum Style {
        LABEL_THEN_STATUS_INFO,
        LABEL_THEN_STATUS_ERROR,
        STATUS_THEN_LABEL_ERROR
    }

    private final String tag;
    private final Style style;
    int pass;
    int fail;

    VerificationChecker(String tag, Style style) {
        this.tag = tag;
        this.style = style;
    }

    void expect(boolean condition, String label) {
        pass += condition ? 1 : 0;
        fail += condition ? 0 : 1;
        switch (style) {
            case LABEL_THEN_STATUS_INFO -> TheUnderstory.LOGGER.info("[{}] {}: {}", tag, label, condition ? "PASS" : "FAIL");
            case LABEL_THEN_STATUS_ERROR -> {
                if (condition) {
                    TheUnderstory.LOGGER.info("[{}] {}: PASS", tag, label);
                } else {
                    TheUnderstory.LOGGER.error("[{}] {}: FAIL", tag, label);
                }
            }
            case STATUS_THEN_LABEL_ERROR -> {
                if (condition) {
                    TheUnderstory.LOGGER.info("[{}] PASS: {}", tag, label);
                } else {
                    TheUnderstory.LOGGER.error("[{}] FAIL: {}", tag, label);
                }
            }
        }
    }

    /** measurement catalogは登録境界内では内容を確認し、境界外では未読込であること自体を確認する。 */
    static void expectMeasurementCatalogState(VerificationChecker check, boolean allPresent, boolean anyPresent,
                                              String activeLabel, String inactiveLabel) {
        if (com.understory.MeasurementRuntime.measurementCollectionAvailable()) {
            check.expect(allPresent, activeLabel);
        } else {
            check.expect(!anyPresent, inactiveLabel);
        }
    }

    void finish(String name) {
        TheUnderstory.LOGGER.info("[UnderstoryVerify] {} verification end pass={} fail={}", name, pass, fail);
        boolean specificallyEnabled = Boolean.parseBoolean(System.getProperty("understory." + name + "halt", "true"));
        if (!specificallyEnabled) {
            return;
        }
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server != null) {
            haltServerIfGloballyEnabled(server);
        }
    }

    /** 検証サーバーを止める。対話確認や高速回帰では -Dunderstory.verificationHalt=false で無効化する。 */
    static void haltServerIfGloballyEnabled(MinecraftServer server) {
        if (Boolean.parseBoolean(System.getProperty("understory.verificationHalt", "true"))) {
            VerificationShutdownService.requestHalt(server);
        }
    }
}
