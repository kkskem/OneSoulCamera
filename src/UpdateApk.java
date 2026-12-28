package com.lingying.heying;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.net.Uri;
import android.os.Build;

import java.io.File;
import java.io.IOException;
import java.util.HashSet;
import java.util.Set;

final class UpdateApk {
    static final String MIME_TYPE = "application/vnd.android.package-archive";
    private static final String NAME = "update.apk";

    private UpdateApk() {}

    static File file(Context ctx) {
        return new File(new File(ctx.getFilesDir(), "updates"), NAME);
    }

    static Uri uri(Context ctx) {
        return Uri.parse("content://" + ctx.getPackageName() + ".updates/" + NAME);
    }

    static long verify(Context ctx, File apk, String version) throws IOException {
        if (!apk.isFile() || !apk.canRead() || apk.length() == 0) {
            throw new IOException("更新包丢失或无法读取，请重新下载");
        }
        PackageManager pm = ctx.getPackageManager();
        String packageName = ctx.getPackageName();
        try {
            PackageInfo installed = pm.getPackageInfo(packageName, PackageManager.GET_SIGNING_CERTIFICATES);
            PackageInfo update = pm.getPackageArchiveInfo(apk.getAbsolutePath(),
                    PackageManager.GET_SIGNING_CERTIFICATES);
            if (update == null || update.applicationInfo == null) {
                throw new IOException("无法解析更新包，请检查文件是否完整或系统版本是否兼容");
            }
            if (!packageName.equals(update.packageName)) {
                throw new IOException("更新包与当前应用的包名不符，请检查是否选对了完整版或轻量版");
            }
            if (update.applicationInfo.minSdkVersion > Build.VERSION.SDK_INT) {
                throw new IOException("当前 Android 系统版本过低，无法安装此更新");
            }
            if (version == null || version.isEmpty() || !version.equals(update.versionName)) {
                throw new IOException("更新包版本与发布版本不符，请重新检查更新");
            }
            long code = update.getLongVersionCode();
            if (code <= installed.getLongVersionCode()) {
                throw new IOException("更新包版本未高于当前版本，已取消安装");
            }
            if (!signers(installed).equals(signers(update))) {
                throw new IOException("更新包签名与当前应用不一致，已拒绝安装");
            }
            return code;
        } catch (PackageManager.NameNotFoundException e) {
            throw new IOException("无法读取当前应用的版本和签名", e);
        } catch (RuntimeException e) {
            throw new IOException("系统无法校验更新包，已取消安装", e);
        }
    }

    private static Set<Signature> signers(PackageInfo info) throws IOException {
        // Require the same current signers, regardless of order. Never accept a historical signer.
        Signature[] certificates = info.signingInfo == null ? null : info.signingInfo.getApkContentsSigners();
        if (certificates == null || certificates.length == 0) {
            throw new IOException("无法获取应用签名，已拒绝安装");
        }
        Set<Signature> result = new HashSet<>();
        for (Signature certificate : certificates) {
            if (certificate == null || !result.add(certificate)) {
                throw new IOException("应用签名信息异常，已拒绝安装");
            }
        }
        return result;
    }

    static void install(Activity activity) {
        Intent intent = new Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri(activity), MIME_TYPE)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        activity.startActivity(intent);
    }
}
