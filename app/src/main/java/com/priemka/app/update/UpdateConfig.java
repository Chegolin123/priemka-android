package com.priemka.app.update;

/** Репозиторий GitHub Releases, откуда приложение обновляется. */
public final class UpdateConfig {
    public static final String OWNER = "Chegolin123";
    public static final String REPO = "priemka-android";

    /** GitHub API: последний релиз. Репозиторий публичный — токен не нужен. */
    public static final String LATEST_URL =
            "https://api.github.com/repos/" + OWNER + "/" + REPO + "/releases/latest";

    /** Имя APK-ассета внутри релиза (фиксированное). */
    public static final String APK_ASSET_NAME = "priemka.apk";

    private UpdateConfig() {
    }
}
