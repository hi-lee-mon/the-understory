package com.understory.verify;

import com.understory.TheUnderstory;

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

    void finish(String name) {
        TheUnderstory.LOGGER.info("[UnderstoryVerify] {} verification end pass={} fail={}", name, pass, fail);
    }
}
