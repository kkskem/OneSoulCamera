package com.lingying.heying;

import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.net.Uri;
import android.provider.Settings;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.IOException;
import java.util.Locale;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

/** Automatic checks only read release metadata. The user always chooses to download. */
final class AppUpdater {
    static final int REQ_INSTALL_ACCESS = 44;
    static final String AUTO = "auto_check_updates";
    private static final String LAST = "last_release_check";
    private static final String SKIP = "skipped_release";
    private static final String RELEASES = "https://github.com/kkskem/OneSoulCamera/releases/latest";
    private static final Executor WORKER = Executors.newSingleThreadExecutor();
    private static final int ACCENT = 0xff714897;

    private final CameraActivity activity;
    private final SharedPreferences prefs;
    private final boolean lite;
    private final PackageInfo installed;
    private final UpdateCache cache;
    private Job active;
    private AlertDialog dialog;
    private boolean resumed, closed;
    private Runnable deferred;
    private final Runnable startup = this::autoCheck;
    private long attemptedAt;
    private Job automatic;
    private Runnable reminder;

    AppUpdater(CameraActivity activity, boolean lite, SharedPreferences prefs) {
        this.activity = activity;
        this.lite = lite;
        this.prefs = prefs;
        try {
            installed = activity.getPackageManager().getPackageInfo(activity.getPackageName(), 0);
        } catch (PackageManager.NameNotFoundException impossible) {
            throw new IllegalStateException(impossible);
        }
        cache = new UpdateCache(UpdateApk.file(activity));
        WORKER.execute(() -> cache.onLaunch(installed.getLongVersionCode()));
    }

    String version() { return installed.versionName; }
    String edition() { return lite ? "轻量版" : "完整版"; }
    boolean supportsUpdates() { return !activity.getPackageName().endsWith(".trial"); }

    void resume() {
        resumed = true;
        Runnable next = deferred;
        deferred = null;
        if (next != null) next.run();
        onFocus();
    }

    void onFocus() {
        if (!resumed || closed || !supportsUpdates()) return;
        activity.getWindow().getDecorView().removeCallbacks(startup);
        activity.getWindow().getDecorView().postDelayed(startup, 1200);
    }

    void pause() {
        resumed = false;
        activity.getWindow().getDecorView().removeCallbacks(startup);
    }

    void close() {
        closed = true;
        pause();
        cancelAutomatic();
        deferred = null;
        if (active != null) active.cancelled = true;
        if (dialog != null) dialog.dismiss();
    }

    private void cancelAutomatic() {
        if (automatic != null) automatic.cancelled = true;
        automatic = null;
        reminder = null;
    }

    private void autoCheck() {
        if (closed || !resumed || !activity.canOfferUpdate() || active != null
                || automatic != null || !prefs.getBoolean(AUTO, true)) return;
        if (reminder != null) {
            Runnable prompt = reminder;
            reminder = null;
            markChecked();
            prompt.run();
            return;
        }
        long now = System.currentTimeMillis();
        if (!UpdateReminder.shouldCheck(now, attemptedAt)
                || !UpdateReminder.shouldCheck(now, prefs.getLong(LAST, 0))) return;
        attemptedAt = now;
        Job job = new Job();
        automatic = job;
        WORKER.execute(() -> {
            if (job.cancelled) return;
            try {
                UpdateFeed.Release r = UpdateFeed.latest(lite);
                boolean ready = matches(cache.pending(installed.getLongVersionCode()), r);
                activity.runOnUiThread(() -> {
                    if (automatic != job || closed) return;
                    automatic = null;
                    if (!prefs.getBoolean(AUTO, true)) return;
                    if (!UpdateReminder.shouldPrompt(r.version, version(), prefs.getString(SKIP, null))) {
                        markChecked();
                        return;
                    }
                    // The camera may be taking a photo, editing, or covered by a permission dialog.
                    reminder = () -> offerUpdate(r, ready, true);
                    autoCheck();
                });
            } catch (IOException | RuntimeException ignored) {
                // Offline starts should stay quiet. Manual checks still report errors and allow retry.
                activity.runOnUiThread(() -> { if (automatic == job) automatic = null; });
            }
        });
    }

    private void markChecked() {
        prefs.edit().putLong(LAST, System.currentTimeMillis()).apply();
    }

    private void whenVisible(Runnable next) {
        if (closed || activity.isFinishing()) return;
        if (resumed) next.run();
        else deferred = next;
    }

    private void show(AlertDialog.Builder builder) {
        dialog = builder.show();
        for (int which : new int[]{AlertDialog.BUTTON_POSITIVE, AlertDialog.BUTTON_NEGATIVE, AlertDialog.BUTTON_NEUTRAL}) {
            TextView button = dialog.getButton(which);
            if (button != null) button.setTextColor(which == AlertDialog.BUTTON_NEGATIVE ? CameraUi.INK : ACCENT);
        }
    }

    void check() {
        cancelAutomatic();
        if (!supportsUpdates()) {
            show(new AlertDialog.Builder(activity).setTitle("测试版暂不支持覆盖更新")
                    .setMessage("可从 GitHub 另行安装正式版。两版的本地数据相互独立。")
                    .setPositiveButton("查看正式版", (d, i) -> openReleases())
                    .setNegativeButton("关闭", null));
            return;
        }
        check(true);
    }

    private void check(boolean offerCached) {
        runJob("检查更新", "正在检查" + edition() + "更新…", job -> {
            UpdateCache.Pending pending = cache.pending(installed.getLongVersionCode());
            if (offerCached && pending != null) return () -> offerInstall(pending);
            UpdateFeed.Release r = UpdateFeed.latest(lite);
            return () -> {
                markChecked();
                if (UpdatePolicy.newer(r.version, version())) {
                    if (matches(pending, r)) offerInstall(pending);
                    else offerUpdate(r, false, false);
                } else show(new AlertDialog.Builder(activity)
                        .setTitle("暂无新版本").setMessage("当前为" + edition() + " v" + version())
                        .setPositiveButton("知道了", null));
            };
        });
    }

    private static boolean matches(UpdateCache.Pending p, UpdateFeed.Release r) {
        return p != null && r.version.equals(p.version) && r.digest.equals(p.digest);
    }

    private void offerUpdate(UpdateFeed.Release r, boolean ready, boolean auto) {
        String details = ready ? "安装包已下载，可直接继续安装。"
                : "安装包 " + mb(r.size) + "，建议连接 Wi-Fi 下载。下载完成后将打开系统安装界面。";
        AlertDialog.Builder builder = new AlertDialog.Builder(activity)
                .setTitle("发现新版本 v" + r.version)
                .setMessage(edition() + " v" + version() + "  →  v" + r.version
                        + "\n\n" + r.name + "\n\n" + details)
                .setPositiveButton(ready ? "继续安装" : "下载并更新", (d, i) -> {
                    if (ready) verifyAndInstall();
                    else download(r);
                })
                .setNegativeButton(auto ? "稍后提醒" : "稍后", null);
        if (auto) builder.setNeutralButton("忽略此版本", (d, i) -> {
            prefs.edit().putString(SKIP, r.version).apply();
            Toast.makeText(activity, "已忽略 v" + r.version + "，仍可在设置中手动更新", Toast.LENGTH_SHORT).show();
        });
        show(builder);
    }

    private void download(UpdateFeed.Release r) {
        runJob("正在下载" + edition() + " v" + r.version, "正在连接 GitHub…", job -> {
            cache.prepare(r.size);
            try {
                UpdateFeed.download(r, cache.incoming, (n, total) -> {
                    if (job.cancelled) return false;
                    int percent = (int) (100.0 * n / total);
                    activity.runOnUiThread(() -> {
                        if (job != active || job.cancelled) return;
                        job.bar.setIndeterminate(false);
                        job.bar.setProgress(percent);
                        job.text.setText(n == total ? "正在校验安装包和签名…"
                                : percent + "%    " + mb(n) + " / " + mb(total));
                    });
                    return !job.cancelled;
                });
                if (job.cancelled) return null;
                long code = UpdateApk.verify(activity, cache.incoming, r.version);
                if (job.cancelled) return null;
                cache.promote(new UpdateCache.Pending(r.version, code, r.size, r.digest));
                return this::install;
            } finally {
                cache.incoming.delete();
            }
        });
    }

    private static String mb(long bytes) {
        return String.format(Locale.ROOT, "%.1f MB", bytes / 1048576.0);
    }

    private void offerInstall(UpdateCache.Pending pending) {
        show(new AlertDialog.Builder(activity)
                .setTitle(edition() + " v" + pending.version + " 已下载")
                .setMessage("可以继续安装，无需再次下载。升级成功后，再次打开相机会自动清理安装包。")
                .setPositiveButton("继续安装", (d, i) -> verifyAndInstall())
                .setNeutralButton("重新检查", (d, i) -> check(false))
                .setNegativeButton("稍后", null));
    }

    private void verifyAndInstall() {
        runJob("准备安装", "正在重新校验安装包和签名…", job -> {
            UpdateCache.Pending p = cache.pending(installed.getLongVersionCode());
            if (p == null) throw new IOException("安装包已失效，请重新下载");
            cache.checkDigest(p);
            if (!job.cancelled) UpdateApk.verify(activity, cache.apk, p.version);
            return this::install;
        });
    }

    private void install() {
        try {
            if (activity.getPackageManager().canRequestPackageInstalls()) {
                UpdateApk.install(activity);
                return;
            }
            show(new AlertDialog.Builder(activity)
                    .setTitle("允许安装更新")
                    .setMessage("请在系统设置中开启「允许来自此来源的应用」，然后返回相机确认安装。"
                            + "如果暂时跳过，可在「检查更新」中继续安装。")
                    .setPositiveButton("去设置", (d, i) -> {
                        try {
                            activity.startActivityForResult(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                    Uri.parse("package:" + activity.getPackageName())), REQ_INSTALL_ACCESS);
                        } catch (RuntimeException e) {
                            failure("无法打开安装权限设置，请在系统设置中手动授权");
                        }
                    }).setNegativeButton("稍后", null));
        } catch (RuntimeException e) {
            failure("无法打开系统安装界面，可前往 GitHub 手动下载");
        }
    }

    void permissionResult() {
        whenVisible(() -> {
            if (activity.getPackageManager().canRequestPackageInstalls()) verifyAndInstall();
            else Toast.makeText(activity, "已保留安装包，可稍后继续安装", Toast.LENGTH_LONG).show();
        });
    }

    private void failure(String message) {
        show(new AlertDialog.Builder(activity).setTitle("暂时无法更新").setMessage(message)
                .setPositiveButton("重试", (d, i) -> check())
                .setNeutralButton("前往 GitHub", (d, i) -> openReleases())
                .setNegativeButton("关闭", null));
    }

    private void openReleases() {
        try {
            activity.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(RELEASES)));
        } catch (RuntimeException e) {
            show(new AlertDialog.Builder(activity).setTitle("请在浏览器中打开")
                    .setMessage(RELEASES).setPositiveButton("知道了", null));
        }
    }

    private static final class Job {
        volatile boolean cancelled;
        TextView text;
        ProgressBar bar;
    }

    private interface Task {
        Runnable run(Job job) throws IOException;
    }

    private void runJob(String title, String message, Task task) {
        Job job = new Job();
        active = job;
        int pad = Math.round(activity.getResources().getDisplayMetrics().density * 24);
        LinearLayout body = new LinearLayout(activity);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(pad, pad, pad, pad / 2);
        job.text = new TextView(activity);
        job.text.setTextSize(16);
        job.text.setTextColor(CameraUi.INK);
        job.text.setText(message);
        body.addView(job.text);
        job.bar = new ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal);
        job.bar.setProgressTintList(ColorStateList.valueOf(ACCENT));
        job.bar.setIndeterminateTintList(ColorStateList.valueOf(ACCENT));
        job.bar.setIndeterminate(true);
        body.addView(job.bar, -1, pad);
        show(new AlertDialog.Builder(activity).setTitle(title).setView(body)
                .setNegativeButton("取消", (d, i) -> cancel(job))
                .setOnCancelListener(d -> cancel(job)));
        dialog.setCanceledOnTouchOutside(false);
        WORKER.execute(() -> {
            if (job.cancelled) return;
            Runnable result;
            try {
                result = task.run(job);
            } catch (IOException e) {
                result = () -> failure(e.getMessage());
            } catch (RuntimeException e) {
                result = () -> failure("系统暂时无法完成更新，请稍后重试");
            }
            Runnable next = result;
            activity.runOnUiThread(() -> {
                if (active != job || closed || job.cancelled) return;
                active = null;
                dialog.dismiss();
                if (next != null) whenVisible(next);
            });
        });
    }

    private void cancel(Job job) {
        job.cancelled = true;
        if (active == job) active = null;
    }
}
