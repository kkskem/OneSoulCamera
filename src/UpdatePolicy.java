package com.lingying.heying;

import java.net.URL;
import java.util.Locale;
import java.util.regex.Pattern;

/** Release naming and integrity rules shared by both editions. */
final class UpdatePolicy {
    private static final Pattern VERSION = Pattern.compile("[0-9]{1,9}(?:\\.[0-9]{1,9}){2}");
    private static final Pattern DIGEST = Pattern.compile("sha256:[0-9a-fA-F]{64}");

    private UpdatePolicy() {}

    static boolean valid(String version) {
        return version != null && VERSION.matcher(version).matches();
    }

    static boolean newer(String candidate, String installed) {
        if (!valid(candidate) || !valid(installed)) return false;
        String[] next = candidate.split("\\.");
        String[] current = installed.split("\\.");
        for (int i = 0; i < 3; i++) {
            int a = Integer.parseInt(next[i]), b = Integer.parseInt(current[i]);
            if (a != b) return a > b;
        }
        return false;
    }

    static String apkName(boolean lite, String version) {
        return "OneSoulCamera-" + (lite ? "Lite-" : "Full-") + version + ".apk";
    }

    static String sha256(String digest) {
        if (digest == null || !DIGEST.matcher(digest).matches()) return null;
        return digest.substring(7).toLowerCase(Locale.ROOT);
    }

    static boolean matchesDigest(byte[] actual, String expected) {
        if (actual == null || actual.length != 32 || expected == null || expected.length() != 64) return false;
        for (int i = 0; i < actual.length; i++) {
            if (Character.forDigit((actual[i] & 255) >>> 4, 16) != expected.charAt(i * 2)
                    || Character.forDigit(actual[i] & 15, 16) != expected.charAt(i * 2 + 1)) return false;
        }
        return true;
    }

    static boolean allowsRedirect(URL url) {
        return "https".equals(url.getProtocol())
                && "release-assets.githubusercontent.com".equals(url.getAuthority())
                && url.getPath().startsWith("/github-production-release-asset/");
    }
}
