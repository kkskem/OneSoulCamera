package com.lingying.heying;

import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Locale;

public final class UpdatePolicyTest {
    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    public static void main(String[] args) throws Exception {
        check(UpdatePolicy.newer("1.4.1", "1.4.0"), "patch update");
        check(UpdatePolicy.newer("1.10.0", "1.9.99"), "numeric minor");
        check(UpdatePolicy.newer("2.0.0", "1.99.99"), "major update");
        check(!UpdatePolicy.newer("1.4.0", "1.4.0"), "no repeat prompt");
        check(!UpdatePolicy.newer("1.4.9", "1.5.0"), "no downgrade");
        check(!UpdatePolicy.newer("1.4.10", "2.0.0"), "higher major installed");
        String[] invalid = {null, "", "v2.0.0", "2.0", "2.0.0.1", "2.0.0-beta", "2.0.0 ",
                "2.-1.0", "2..0", "2.0.+1", "2.0.0/path", "99999999999.0.0"};
        for (String version : invalid) {
            check(!UpdatePolicy.newer(version, "1.0.0"), "invalid candidate " + version);
            check(!UpdatePolicy.newer("3.0.0", version), "invalid installed " + version);
        }

        check(UpdatePolicy.apkName(false, "1.4.0").equals("OneSoulCamera-Full-1.4.0.apk"), "Full");
        check(UpdatePolicy.apkName(true, "1.4.0").equals("OneSoulCamera-Lite-1.4.0.apk"), "Lite");
        String sha = "1de043643a61466d6de568685f5eb5c0a60d47a8834a4b1fb950963fa7077196";
        check(sha.equals(UpdatePolicy.sha256("sha256:" + sha.toUpperCase(Locale.ROOT))), "canonical hash");
        for (String bad : new String[]{null, sha, "sha1:" + sha, "sha256:" + sha.substring(1),
                "sha256:" + sha + "0", "sha256:" + sha.replace('a', 'g')}) {
            check(UpdatePolicy.sha256(bad) == null, "invalid digest");
        }
        byte[] actual = MessageDigest.getInstance("SHA-256").digest("abc".getBytes(StandardCharsets.UTF_8));
        String expected = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad";
        check(UpdatePolicy.matchesDigest(actual, expected), "SHA-256 bytes");
        check(!UpdatePolicy.matchesDigest(actual, expected.substring(1)), "incomplete digest");
        actual[31] ^= 1;
        check(!UpdatePolicy.matchesDigest(actual, expected), "wrong final byte");

        String host = "release-assets.githubusercontent.com";
        String path = "/github-production-release-asset/123/asset?sig=abc";
        check(UpdatePolicy.allowsRedirect(new URL("https://" + host + path)), "GitHub asset");
        for (String base : new String[]{"http://" + host, "https://" + host + ".example.com",
                "https://evil.example.com@" + host, "https://" + host + "@example.com",
                "https://" + host + ":9999", "https://github.com", "https://" + host + "/wrong"}) {
            check(!UpdatePolicy.allowsRedirect(new URL(base + path)), "unexpected redirect " + base);
        }
        System.out.println("UpdatePolicy tests passed");
    }
}
