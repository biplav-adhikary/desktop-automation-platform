package com.desktopautomation.orchestrator.engine.domain;

import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

/**
 * Security policy enforcing hard exclusion of the platform host & password managers and soft
 * flagging of potentially sensitive banking, payment, or authentication window titles.
 */
public final class WindowObservationPolicy {

    private static final Set<String> HARD_EXCLUDED_EXACT_BUNDLES =
            Set.of(
                    "com.apple.securityagent",
                    "com.apple.keychainaccess",
                    "com.apple.localauthentication.uiagent",
                    "com.apple.loginwindow",
                    "com.apple.passwords",
                    "consent.exe",
                    "credentialuibroker.exe",
                    "logonui.exe",
                    "lockapp.exe",
                    "1password.exe",
                    "bitwarden.exe",
                    "keepassxc.exe",
                    "keepass.exe",
                    "dashlane.exe",
                    "lastpass.exe",
                    "nordpass.exe",
                    "enpass.exe",
                    "roboform.exe");

    private static final List<String> HARD_EXCLUDED_BUNDLE_PREFIXES =
            List.of(
                    "com.desktopautomation.",
                    "com.1password.",
                    "com.agilebits.",
                    "com.bitwarden.",
                    "org.keepassxc.",
                    "com.dashlane.",
                    "com.lastpass.",
                    "com.nordpass.");

    private static final List<SensitiveKeywordRule> SENSITIVE_TITLE_RULES =
            List.of(
                    new SensitiveKeywordRule("bank", "Title suggests a banking portal."),
                    new SensitiveKeywordRule("checkout", "Title suggests an active checkout page."),
                    new SensitiveKeywordRule("payment", "Title suggests payment or card entry."),
                    new SensitiveKeywordRule("credit card", "Title suggests credit card details."),
                    new SensitiveKeywordRule("billing", "Title suggests billing or card settings."),
                    new SensitiveKeywordRule("sign in", "Title suggests an authentication screen."),
                    new SensitiveKeywordRule("log in", "Title suggests an authentication screen."),
                    new SensitiveKeywordRule("2fa", "Title suggests two-factor authentication."),
                    new SensitiveKeywordRule("authenticator", "Title suggests 2FA codes."),
                    new SensitiveKeywordRule("paypal", "Title suggests a PayPal session."),
                    new SensitiveKeywordRule("stripe checkout", "Title suggests Stripe checkout."),
                    new SensitiveKeywordRule("venmo", "Title suggests a Venmo session."),
                    new SensitiveKeywordRule("tax return", "Title suggests tax filing records."));

    private WindowObservationPolicy() {}

    public static boolean isSelfOrProtectedApp(String bundleId, String appName) {
        if (isHardExcludedBundle(bundleId)) {
            return true;
        }
        String lowerName = appName == null ? "" : appName.trim().toLowerCase(Locale.ROOT);
        if (lowerName.equals("deskflow")
                || lowerName.contains("desktop automation platform")
                || lowerName.equals("1password")
                || lowerName.equals("bitwarden")
                || lowerName.equals("keepassxc")
                || lowerName.equals("keepass")
                || lowerName.equals("keychain access")
                || lowerName.equals("passwords")
                || lowerName.equals("windows security")
                || lowerName.equals("user account control")
                || lowerName.equals("credential manager")) {
            return true;
        }
        return false;
    }

    public static boolean isHardExcludedBundle(String bundleId) {
        if (bundleId == null || bundleId.isBlank()) {
            return false;
        }
        String lower = bundleId.trim().toLowerCase(Locale.ROOT);
        if (HARD_EXCLUDED_EXACT_BUNDLES.contains(lower)) {
            return true;
        }
        for (String prefix : HARD_EXCLUDED_BUNDLE_PREFIXES) {
            if (lower.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }

    public static Optional<String> detectSensitiveTitle(String title) {
        if (title == null || title.isBlank()) {
            return Optional.empty();
        }
        String lower = title.toLowerCase(Locale.ROOT);
        for (SensitiveKeywordRule rule : SENSITIVE_TITLE_RULES) {
            if (lower.contains(rule.keyword())) {
                return Optional.of(rule.reason());
            }
        }
        return Optional.empty();
    }

    private record SensitiveKeywordRule(String keyword, String reason) {}
}
