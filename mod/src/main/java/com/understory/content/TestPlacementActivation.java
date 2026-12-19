package com.understory.content;

import com.understory.content.ContentDefinitions.PlacementDefinition;

import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;

/**
 * 検証配置のsuite選択。system propertyは起動時設定なので、実行中の黙った切替えはサポートしない。
 * 優先順は explicit suite → VERIFY相当 → explicit all → legacy vs16placements。
 */
public final class TestPlacementActivation {
    public static final String SUITE_PROPERTY = "understory.testPlacementSuite";
    public static final String VERIFY_SUITE_PROPERTY = "understory.verifySuite";
    public static final String ALL_PROPERTY = "understory.testPlacements";
    public static final String LEGACY_VS16_PROPERTY = "understory.vs16placements";

    private static final Pattern SUITE_NAME = Pattern.compile("[a-z0-9_-]+");
    private static final Pattern VERIFY_PROPERTY = Pattern.compile("^understory\\.([a-z0-9_-]+)verify$");
    private static final Object LEGACY_SCAN_LOCK = new Object();
    private static volatile boolean legacyVerifyScanned;
    private static volatile Optional<String> legacyVerifySuite = Optional.empty();

    private TestPlacementActivation() {
    }

    public static boolean testRootIncluded() {
        return activeSuite().isPresent();
    }

    /** 公開jarへVERIFY propertyを付けても、検証classがない限りtest rootを有効化しない。 */
    public static Optional<String> activeSuite() {
        if (!com.understory.VerificationRuntime.verificationClassesPresent()) {
            return Optional.empty();
        }
        return selectedSuite();
    }

    /**
     * 検証harness本体のlistenerを登録してよいか。
     * testPlacementSuite/testPlacementsはtest content選択であってVERIFY起動ではないため、ここでは数えない。
     */
    public static boolean verificationSuiteActive() {
        if (!com.understory.VerificationRuntime.verificationClassesPresent()) {
            return false;
        }
        String verifySuite = System.getProperty(VERIFY_SUITE_PROPERTY);
        if (verifySuite != null) {
            normalizeSuite(verifySuite, VERIFY_SUITE_PROPERTY, false);
            return true;
        }
        return legacyVerifySuite().isPresent();
    }

    public static boolean isActive(PlacementDefinition placement) {
        if (!placement.verificationOnly()) {
            return true;
        }
        if (placement.verificationId().isEmpty()) {
            return false;
        }
        Optional<String> selected = activeSuite();
        return selected.isPresent()
                && ("all".equals(selected.orElseThrow()) || placement.verificationId().orElseThrow().equals(selected.orElseThrow()));
    }

    public static Optional<String> selectedSuite() {
        String explicit = System.getProperty(SUITE_PROPERTY);
        if (explicit != null) {
            return Optional.of(normalizeSuite(explicit, SUITE_PROPERTY, true));
        }
        String verifySuite = System.getProperty(VERIFY_SUITE_PROPERTY);
        if (verifySuite != null) {
            return Optional.of(normalizeSuite(verifySuite, VERIFY_SUITE_PROPERTY, false));
        }
        Optional<String> legacyVerify = legacyVerifySuite();
        if (legacyVerify.isPresent()) {
            return legacyVerify;
        }
        if (Boolean.parseBoolean(System.getProperty(ALL_PROPERTY, "false"))) {
            return Optional.of("all");
        }
        if (Boolean.parseBoolean(System.getProperty(LEGACY_VS16_PROPERTY, "false"))) {
            return Optional.of("vs16");
        }
        return Optional.empty();
    }

    /** VS検証だけがsystem propertyを一時的に変えた後、legacy VERIFY検出cacheを読み直すための入口。 */
    public static void resetLegacyVerifyScanForVerification() {
        synchronized (LEGACY_SCAN_LOCK) {
            legacyVerifyScanned = false;
            legacyVerifySuite = Optional.empty();
        }
    }

    private static Optional<String> legacyVerifySuite() {
        if (legacyVerifyScanned) {
            return legacyVerifySuite;
        }
        synchronized (LEGACY_SCAN_LOCK) {
            if (legacyVerifyScanned) {
                return legacyVerifySuite;
            }
            Set<String> suites = new TreeSet<>();
            for (String key : System.getProperties().stringPropertyNames()) {
                var matcher = VERIFY_PROPERTY.matcher(key);
                if (matcher.matches() && Boolean.parseBoolean(System.getProperty(key, "false"))) {
                    suites.add(matcher.group(1));
                }
            }
            if (suites.size() > 1) {
                throw new IllegalStateException("複数のVERIFY suiteが同時有効です: " + String.join(",", suites));
            }
            legacyVerifySuite = suites.stream().findFirst()
                    .map(suite -> normalizeSuite(suite, "legacy VERIFY property", false));
            legacyVerifyScanned = true;
            return legacyVerifySuite;
        }
    }

    private static String normalizeSuite(String value, String source, boolean allowAll) {
        String normalized = value.trim().toLowerCase(Locale.ROOT);
        if ("all".equals(normalized)) {
            if (allowAll) {
                return normalized;
            }
            throw new IllegalStateException(source + " では all は使えません。検証suite名を指定してください: " + value);
        }
        if (!SUITE_NAME.matcher(normalized).matches()) {
            throw new IllegalStateException(source + " のsuite名が不正です: " + value);
        }
        return normalized;
    }
}
