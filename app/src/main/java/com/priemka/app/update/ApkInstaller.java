package com.priemka.app.update;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.os.Build;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * Скачивает APK и ставит его через PackageInstaller — без FileProvider
 * и без хранения файла во внешнем хранилище.
 */
public final class ApkInstaller {

    public interface Callback {
        void onProgress(int percent);

        void onCommitted();

        void onError(String message);
    }

    public static void downloadAndInstall(Context context, String url, Callback callback) {
        new Thread(() -> {
            try {
                File apk = download(context, url, callback);
                install(context, apk);
                callback.onCommitted();
            } catch (Exception e) {
                callback.onError(e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName());
            }
        }, "priemka-update").start();
    }

    private static File download(Context context, String url, Callback callback) throws Exception {
        File dir = new File(context.getCacheDir(), "updates");
        if (!dir.exists() && !dir.mkdirs()) {
            throw new Exception("Не удалось создать папку обновления");
        }

        File out = new File(dir, "priemka.apk");
        if (out.exists() && !out.delete()) {
            throw new Exception("Не удалось заменить старый APK");
        }

        HttpURLConnection conn = null;

        try {
            conn = (HttpURLConnection) new URL(url).openConnection();
            conn.setInstanceFollowRedirects(true);
            conn.setConnectTimeout(30_000);
            conn.setReadTimeout(120_000);

            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) {
                throw new Exception("Сервер вернул " + code);
            }

            int total = conn.getContentLength();
            long read = 0;
            byte[] buffer = new byte[16 * 1024];

            try (InputStream in = conn.getInputStream();
                 OutputStream os = new java.io.FileOutputStream(out)) {
                int n;
                while ((n = in.read(buffer)) > 0) {
                    os.write(buffer, 0, n);
                    read += n;
                    if (total > 0) {
                        callback.onProgress((int) Math.min(100, read * 100 / total));
                    }
                }
                os.flush();
            }
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }

        return out;
    }

    private static void install(Context context, File apk) throws Exception {
        if (Build.VERSION.SDK_INT >= 26
                && !context.getPackageManager().canRequestPackageInstalls()) {
            throw new SecurityException("Разрешите установку из этого источника в настройках");
        }

        PackageInstaller installer = context.getPackageManager().getPackageInstaller();
        PackageInstaller.SessionParams params =
                new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        params.setAppPackageName(context.getPackageName());

        int sessionId = installer.createSession(params);

        try (PackageInstaller.Session session = installer.openSession(sessionId)) {
            try (OutputStream os = session.openWrite("priemka.apk", 0, apk.length());
                 InputStream in = new FileInputStream(apk)) {
                byte[] buffer = new byte[16 * 1024];
                int n;
                while ((n = in.read(buffer)) > 0) {
                    os.write(buffer, 0, n);
                }
                os.flush();
                session.fsync(os);
            }

            Intent intent = new Intent(context, InstallResultReceiver.class);
            intent.setPackage(context.getPackageName());

            int flags = PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= 31) {
                flags |= PendingIntent.FLAG_MUTABLE;
            }

            PendingIntent pending = PendingIntent.getBroadcast(context, sessionId, intent, flags);
            session.commit(pending.getIntentSender());
        }
    }

    private ApkInstaller() {
    }
}
