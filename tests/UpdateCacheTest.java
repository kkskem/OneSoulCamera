package com.lingying.heying;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

public final class UpdateCacheTest {
    private static final byte[] ABC = "abc".getBytes(StandardCharsets.US_ASCII);
    private static final UpdateCache.Pending NEXT = new UpdateCache.Pending("1.4.1", 22, ABC.length,
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad");

    private static void stage(UpdateCache cache, UpdateCache.Pending p, byte[] data) throws IOException {
        cache.prepare(p.size);
        Files.write(cache.incoming.toPath(), data);
        cache.promote(p);
        assert !cache.incoming.exists();
    }

    private static void expectPending(UpdateCache cache, UpdateCache.Pending expected) throws IOException {
        UpdateCache.Pending actual = cache.pending(21);
        assert actual != null && actual.code == expected.code && actual.size == expected.size;
        assert actual.version.equals(expected.version) && actual.digest.equals(expected.digest);
        cache.checkDigest(actual);
    }

    public static void main(String[] args) throws Exception {
        Path dir = Files.createTempDirectory("onesoul-cache-test-");
        Path updates = dir.resolve("updates");
        Path receipt = updates.resolve("verified.dat");
        Path apk = updates.resolve("update.apk");
        Path photo = dir.resolve("photo.jpg");
        Path unrelated = updates.resolve("other.apk");
        UpdateCache cache = new UpdateCache(apk.toFile());
        try {
            Files.write(photo, ABC);
            cache.onLaunch(21);
            assert !Files.exists(updates);
            stage(cache, NEXT, ABC);
            Files.write(unrelated, ABC);

            // The installer was cancelled. A new process can still retry offline.
            cache = new UpdateCache(apk.toFile());
            cache.onLaunch(21);
            expectPending(cache, NEXT);
            cache.onLaunch(22);
            assert !Files.exists(apk) && !Files.exists(receipt);
            cache.onLaunch(22);
            assert cache.pending(22) == null;

            // An interrupted replacement must not destroy the previously verified APK.
            stage(cache, NEXT, ABC);
            UpdateCache.Pending later = new UpdateCache.Pending("1.4.2", 23, 5,
                    "2cf24dba5fb0a30e26e83b2ac5b9e29e1b161e5c1fa7425e73043362938b9824");
            cache.prepare(later.size);
            Files.write(cache.incoming.toPath(), ABC);
            try {
                cache.promote(later);
                throw new AssertionError("accepted incomplete download");
            } catch (IOException expected) { }
            cache.onLaunch(21);
            assert !cache.incoming.exists();
            expectPending(cache, NEXT);
            stage(cache, later, "hello".getBytes(StandardCharsets.US_ASCII));
            expectPending(cache, later);
            cache.onLaunch(24);
            assert !Files.exists(apk) && !Files.exists(receipt);

            // Invalid metadata, missing files and length mismatches cannot be installed.
            stage(cache, NEXT, ABC);
            Files.write(receipt, new byte[]{1});
            assert cache.pending(21) == null && !Files.exists(apk) && !Files.exists(receipt);
            stage(cache, new UpdateCache.Pending("1.4.1", 22, ABC.length, "bad hash"), ABC);
            assert cache.pending(21) == null && !Files.exists(apk) && !Files.exists(receipt);
            stage(cache, new UpdateCache.Pending("invalid", 22, ABC.length, NEXT.digest), ABC);
            assert cache.pending(21) == null && !Files.exists(apk) && !Files.exists(receipt);
            stage(cache, NEXT, ABC);
            Files.delete(receipt);
            assert cache.pending(21) == null && !Files.exists(apk);
            stage(cache, NEXT, ABC);
            Files.delete(apk);
            assert cache.pending(21) == null && !Files.exists(receipt);
            stage(cache, NEXT, ABC);
            Files.write(apk, new byte[]{1});
            assert cache.pending(21) == null && !Files.exists(apk) && !Files.exists(receipt);

            // Same-length tampering is caught by the explicit digest recheck before retry.
            stage(cache, NEXT, ABC);
            Files.write(apk, new byte[]{1, 2, 3});
            try {
                cache.checkDigest(NEXT);
                throw new AssertionError("accepted tampered APK");
            } catch (IOException expected) { }
            assert !Files.exists(apk) && !Files.exists(receipt);
            assert Arrays.equals(Files.readAllBytes(photo), ABC);
            assert Arrays.equals(Files.readAllBytes(unrelated), ABC);
            System.out.println("UpdateCache tests passed");
        } finally {
            for (Path path : new Path[]{cache.incoming.toPath(), apk, receipt, unrelated, photo, updates, dir})
                Files.deleteIfExists(path);
        }
    }
}
