package com.understory;

/** 公開jarに検証harnessが入っているかを、class resourceの実在だけで判定する。 */
public final class VerificationRuntime {
    private static final String VERIFICATION_MARKER_RESOURCE = "com/understory/verify/VerificationChecker.class";

    private VerificationRuntime() {
    }

    public static boolean verificationClassesPresent() {
        return VerificationRuntime.class.getClassLoader().getResource(VERIFICATION_MARKER_RESOURCE) != null;
    }
}
