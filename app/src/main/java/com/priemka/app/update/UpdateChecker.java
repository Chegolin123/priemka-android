package com.priemka.app.update;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/**
 * Проверяет последний релиз на GitHub и сравнивает версии.
 * Работает в фоновом потоке — вызывать не из главного.
 */
public final class UpdateChecker {

    public static final class Result {
        public final boolean available;
        public final String version;
        public final String apkUrl;
        public final String notes;
        public final String error;

        private Result(boolean available, String version, String apkUrl, String notes, String error) {
            this.available = available;
            this.version = version;
            this.apkUrl = apkUrl;
            this.notes = notes;
            this.error = error;
        }

        static Result upToDate() {
            return new Result(false, null, null, null, null);
        }

        static Result available(String version, String apkUrl, String notes) {
            return new Result(true, version, apkUrl, notes, null);
        }

        static Result error(String message) {
            return new Result(false, null, null, null, message);
        }
    }

    public static Result check(String currentVersion) {
        HttpURLConnection conn = null;

        try {
            conn = (HttpURLConnection) new URL(UpdateConfig.LATEST_URL).openConnection();
            conn.setRequestMethod("GET");
            conn.setRequestProperty("Accept", "application/vnd.github+json");
            conn.setRequestProperty("User-Agent", "Priemka-Android");
            conn.setConnectTimeout(15_000);
            conn.setReadTimeout(20_000);

            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) {
                return Result.error("GitHub вернул " + code);
            }

            StringBuilder payload = new StringBuilder();
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    payload.append(line);
                }
            }

            JSONObject json = new JSONObject(payload.toString());
            String tag = json.optString("tag_name", "").replaceFirst("^v", "");
            String notes = json.optString("body", "");
            if (notes.trim().isEmpty()) {
                notes = "Без описания изменений.";
            }

            JSONArray assets = json.optJSONArray("assets");
            String apkUrl = null;

            if (assets != null) {
                for (int i = 0; i < assets.length(); i++) {
                    JSONObject asset = assets.getJSONObject(i);
                    if (UpdateConfig.APK_ASSET_NAME.equals(asset.optString("name"))) {
                        apkUrl = asset.optString("browser_download_url", null);
                        break;
                    }
                }
            }

            if (apkUrl == null || apkUrl.isEmpty()) {
                return Result.error("APK не найден в релизе " + tag);
            }

            if (isNewer(tag, currentVersion)) {
                return Result.available(tag, apkUrl, notes);
            }

            return Result.upToDate();
        } catch (Exception e) {
            return Result.error(e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName());
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    /** true, если remote новее current (major.minor.patch). */
    static boolean isNewer(String remote, String current) {
        int[] r = parse(remote);
        int[] c = parse(current);

        if (r[0] != c[0]) return r[0] > c[0];
        if (r[1] != c[1]) return r[1] > c[1];
        return r[2] > c[2];
    }

    private static int[] parse(String version) {
        String clean = version == null ? "" : version.split("-")[0];
        String[] parts = clean.split("\\.");
        int[] out = new int[3];

        for (int i = 0; i < 3; i++) {
            try {
                out[i] = i < parts.length ? Integer.parseInt(parts[i].trim()) : 0;
            } catch (NumberFormatException ignored) {
                out[i] = 0;
            }
        }

        return out;
    }

    private UpdateChecker() {
    }
}
