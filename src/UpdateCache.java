package com.lingying.heying;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/** All calls run on the same worker. Only the updater's three private files are managed. */
final class UpdateCache {
    final File apk, incoming;
    private final File receipt;

    UpdateCache(File apk) {
        this.apk = apk;
        this.incoming = new File(apk.getParentFile(), "pending.apk");
        this.receipt = new File(apk.getParentFile(), "verified.dat");
    }

    static final class Pending {
        final String version, digest;
        final long code, size;
        Pending(String version, long code, long size, String digest) {
            this.version = version;
            this.code = code;
            this.size = size;
            this.digest = digest;
        }
    }

    private void discard() {
        // Keep the receipt on failure, so the next launch can retry cleanup.
        if (!apk.exists() || apk.delete()) receipt.delete();
    }

    Pending pending(long installedCode) {
        if (!receipt.isFile() && !apk.exists()) return null;
        try (DataInputStream in = new DataInputStream(new FileInputStream(receipt))) {
            Pending p = new Pending(in.readUTF(), in.readLong(), in.readLong(), in.readUTF());
            if (p.code > installedCode && UpdatePolicy.valid(p.version)
                    && apk.isFile() && p.size == apk.length() && p.size > 0
                    && p.digest.matches("[a-f0-9]{64}")) return p;
        } catch (IOException ignored) {
            // Interrupted promotion, never expose an incomplete download for installation.
        }
        discard();
        return null;
    }

    void onLaunch(long installedCode) {
        incoming.delete();
        pending(installedCode);
    }

    void prepare(long bytes) throws IOException {
        File dir = apk.getParentFile();
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("无法创建更新目录");
        if (incoming.exists() && !incoming.delete()) throw new IOException("无法清理未完成的下载");
        if (dir.getUsableSpace() < bytes) throw new IOException("手机空间不足，请清理后再下载");
    }

    // Only after digest, package name, version and signature checks have succeeded.
    void promote(Pending p) throws IOException {
        if (!incoming.isFile() || incoming.length() != p.size)
            throw new IOException("安装包下载不完整，请重新下载");
        try {
            Files.move(incoming.toPath(), apk.toPath(), StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            throw new IOException("无法保存安装包，请检查剩余空间", e);
        }
        try (DataOutputStream out = new DataOutputStream(new FileOutputStream(receipt))) {
            out.writeUTF(p.version);
            out.writeLong(p.code);
            out.writeLong(p.size);
            out.writeUTF(p.digest);
        } catch (IOException e) {
            discard();
            throw e;
        }
    }

    void checkDigest(Pending p) throws IOException {
        MessageDigest md;
        try { md = MessageDigest.getInstance("SHA-256"); }
        catch (NoSuchAlgorithmException e) { throw new AssertionError(e); }
        try (FileInputStream in = new FileInputStream(apk)) {
            byte[] buffer = new byte[65536];
            int n;
            while ((n = in.read(buffer)) != -1) md.update(buffer, 0, n);
        } catch (IOException e) {
            discard();
            throw new IOException("无法读取已下载的安装包，请重新下载", e);
        }
        if (!UpdatePolicy.matchesDigest(md.digest(), p.digest)) {
            discard();
            throw new IOException("已下载的安装包损坏，请重新检查更新");
        }
    }
}
