package com.lingying.heying;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import javax.net.ssl.HttpsURLConnection;

/** Blocking GitHub release requests. Call from a worker thread. */
final class UpdateFeed {
    private static final String LATEST = "https://api.github.com/repos/kkskem/OneSoulCamera/releases/latest";
    private static final String DOWNLOAD = "https://github.com/kkskem/OneSoulCamera/releases/download/";
    private static final int MAX_METADATA = 512 * 1024;

    private UpdateFeed() {}

    static final class Release {
        final String version, name, digest;
        final long size;
        private final String url;

        private Release(String version, String name, String digest, long size, String url) {
            this.version = version;
            this.name = name;
            this.digest = digest;
            this.size = size;
            this.url = url;
        }
    }

    interface Progress {
        boolean update(long received, long total);
    }

    private static final class UpdateError extends IOException {
        UpdateError(String message) { super(message); }
    }

    static Release latest(boolean lite) throws IOException {
        try {
            JSONObject data = new JSONObject(readLatest());
            String tag = data.getString("tag_name");
            if (data.getBoolean("draft") || data.getBoolean("prerelease")
                    || !tag.startsWith("v") || !UpdatePolicy.valid(tag.substring(1))) {
                throw new UpdateError("未找到有效的正式版");
            }
            String version = tag.substring(1);
            String name = data.isNull("name") ? tag : data.getString("name");
            String file = UpdatePolicy.apkName(lite, version);
            String url = DOWNLOAD + tag + "/" + file;
            JSONArray assets = data.getJSONArray("assets");
            for (int i = 0; i < assets.length(); i++) {
                JSONObject asset = assets.getJSONObject(i);
                if (!file.equals(asset.getString("name"))) continue;
                if (!"uploaded".equals(asset.getString("state"))
                        || !url.equals(asset.getString("browser_download_url"))) {
                    throw new UpdateError("安装包发布信息异常，请稍后重试");
                }
                long size = asset.getLong("size");
                String digest = UpdatePolicy.sha256(asset.optString("digest"));
                if (size <= 0 || digest == null) throw new UpdateError("安装包缺少有效的大小或 SHA-256 校验值");
                return new Release(version, name, digest, size, url);
            }
            throw new UpdateError("该发布中没有对应版本的安装包");
        } catch (JSONException e) {
            throw new IOException("无法解析 GitHub 发布信息", e);
        } catch (UpdateError e) {
            throw e;
        } catch (IOException e) {
            throw new IOException("无法连接 GitHub，请检查网络后重试", e);
        }
    }

    private static String readLatest() throws IOException {
        HttpsURLConnection connection = open(LATEST, true);
        try (InputStream in = connection.getInputStream()) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int n;
            while ((n = in.read(buffer)) != -1) {
                if (out.size() + n > MAX_METADATA) throw new UpdateError("发布信息过大，已停止检查");
                out.write(buffer, 0, n);
            }
            return out.toString(StandardCharsets.UTF_8.name());
        } finally {
            connection.disconnect();
        }
    }

    // Initial URLs are built locally. Only APKs can redirect to GitHub's asset host.
    private static HttpsURLConnection open(String address, boolean metadata) throws IOException {
        URL url = new URL(address);
        for (int hop = 0; hop <= 3; hop++) {
            HttpsURLConnection connection = (HttpsURLConnection) url.openConnection();
            boolean accepted = false;
            try {
                connection.setInstanceFollowRedirects(false);
                connection.setUseCaches(false);
                connection.setConnectTimeout(10000);
                connection.setReadTimeout(metadata ? 15000 : 30000);
                connection.setRequestProperty("User-Agent", "OneSoulCamera");
                connection.setRequestProperty("Accept-Encoding", "identity");
                connection.setRequestProperty("Accept", metadata ? "application/vnd.github+json" : "application/octet-stream");
                int status = connection.getResponseCode();
                if (status == 200) {
                    accepted = true;
                    return connection;
                }
                if (!metadata && (status == 301 || status == 302 || status == 303 || status == 307 || status == 308)) {
                    String location = connection.getHeaderField("Location");
                    if (location == null) throw new UpdateError("下载地址缺失，已停止下载");
                    url = new URL(location);
                    if (!UpdatePolicy.allowsRedirect(url)) throw new UpdateError("下载地址异常，已停止下载");
                    continue;
                }
                if (status == 403 || status == 429) throw new UpdateError("GitHub 暂时限制了访问，请稍后重试");
                throw new UpdateError("GitHub 请求失败（HTTP " + status + "）");
            } finally {
                if (!accepted) connection.disconnect();
            }
        }
        throw new UpdateError("下载地址跳转次数过多");
    }

    /** The caller supplies a dedicated private temporary file, discarded on any failure. */
    static void download(Release r, File part, Progress progress) throws IOException {
        HttpsURLConnection connection = null;
        boolean complete = false;
        try {
            report(progress, 0, r.size);
            connection = open(r.url, false);
            long length = connection.getContentLengthLong();
            if (length >= 0 && length != r.size) throw new UpdateError("安装包大小与发布信息不符");
            MessageDigest sha = MessageDigest.getInstance("SHA-256");
            long total = 0;
            long last = System.nanoTime();
            try (InputStream in = connection.getInputStream();
                 FileOutputStream out = new FileOutputStream(part)) {
                byte[] buffer = new byte[64 * 1024];
                int n;
                while ((n = in.read(buffer)) != -1) {
                    if (n > r.size - total) throw new UpdateError("安装包超过预期大小");
                    out.write(buffer, 0, n);
                    sha.update(buffer, 0, n);
                    total += n;
                    long now = System.nanoTime();
                    if (now - last >= 100_000_000L) {
                        report(progress, total, r.size);
                        last = now;
                    }
                }
            }
            if (total != r.size || part.length() != r.size) throw new UpdateError("安装包下载不完整，请重试");
            if (!UpdatePolicy.matchesDigest(sha.digest(), r.digest)) {
                throw new UpdateError("安装包 SHA-256 校验失败，请重新下载");
            }
            report(progress, total, r.size);
            complete = true;
        } catch (UpdateError e) {
            throw e;
        } catch (NoSuchAlgorithmException e) {
            throw new IOException("无法校验安装包", e);
        } catch (IOException e) {
            throw new IOException("下载失败，请检查网络和剩余存储空间", e);
        } finally {
            if (connection != null) connection.disconnect();
            if (!complete) part.delete();
        }
    }

    private static void report(Progress progress, long received, long total) throws IOException {
        if (Thread.currentThread().isInterrupted() || !progress.update(received, total)) {
            throw new UpdateError("已取消下载");
        }
    }
}
