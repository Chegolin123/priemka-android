package com.priemka.app;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.DownloadManager;
import android.app.ProgressDialog;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.Settings;
import android.view.Gravity;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.webkit.DownloadListener;
import android.webkit.URLUtil;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.Toolbar;

import com.priemka.app.update.ApkInstaller;
import com.priemka.app.update.UpdateChecker;

/**
 * «Приёмка» — мобильный клиент площадки.
 *
 * Открывает сайт в WebView, поддерживает загрузку фото/документов,
 * скачивание актов, смену сервера и self-update через GitHub Releases.
 */
public class MainActivity extends Activity {

    private static final String PREFS = "priemka";
    private static final String KEY_BASE_URL = "base_url";

    private static final int REQ_FILE = 1001;
    private static final int REQ_WRITE = 1002;

    private WebView webView;
    private Toolbar toolbar;
    private ProgressBar progress;
    private View errorView;
    private TextView errorUrl;

    private String baseUrl;
    private ValueCallback<Uri[]> filePathCallback;

    private String pendingDownloadUrl;
    private String pendingDownloadUserAgent;
    private String pendingDownloadDisposition;
    private String pendingDownloadMime;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        setContentView(buildUi());
        setupToolbar();
        setupWebView();

        getWindow().setStatusBarColor(getColor(R.color.brand_dark));
        getWindow().setNavigationBarColor(getColor(R.color.brand_dark));

        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        Intent intent = getIntent();
        String fromIntent = intent == null ? null : intent.getStringExtra("base_url");

        if (fromIntent != null && !fromIntent.trim().isEmpty()) {
            baseUrl = normalize(fromIntent);
            prefs.edit().putString(KEY_BASE_URL, baseUrl).apply();
        } else {
            baseUrl = prefs.getString(KEY_BASE_URL, BuildConfig.BASE_URL);
        }

        if (savedInstanceState != null) {
            webView.restoreState(savedInstanceState);
        } else if (!prefs.contains(KEY_BASE_URL) && fromIntent == null) {
            showServerDialog(false);
        } else {
            load(baseUrl);
        }

        webView.postDelayed(() -> checkForUpdates(false), 2500);
    }

    private View buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        // Android 15 рисует edge-to-edge: полоса статус-бара прозрачная,
        // поэтому её фон даёт корень. Тёмно-синий = белые иконки читаются.
        root.setBackgroundColor(getColor(R.color.brand_dark));
        root.setFitsSystemWindows(true);

        toolbar = new Toolbar(this);
        toolbar.setId(View.generateViewId());
        toolbar.setBackgroundColor(getColor(R.color.brand));
        toolbar.setTitleTextColor(Color.WHITE);
        toolbar.setTitle("");
        toolbar.setNavigationIcon(R.drawable.ic_back);
        toolbar.setNavigationContentDescription("Назад");
        toolbar.setOverflowIcon(getDrawable(R.drawable.ic_more));
        toolbar.setNavigationOnClickListener(v -> onBackPressed());
        setActionBar(toolbar);

        root.addView(toolbar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(44)));

        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setMax(100);
        progress.setVisibility(View.GONE);
        progress.getProgressDrawable().setTint(getColor(R.color.brand));
        root.addView(progress, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(3)));

        FrameLayout content = new FrameLayout(this);
        root.addView(content, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        webView = new WebView(this);
        webView.setBackgroundColor(Color.WHITE);
        content.addView(webView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        errorView = buildErrorView();
        errorView.setVisibility(View.GONE);
        content.addView(errorView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        return root;
    }

    private View buildErrorView() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        box.setBackgroundColor(getColor(R.color.canvas));
        box.setPadding(dp(28), dp(28), dp(28), dp(28));

        TextView title = new TextView(this);
        title.setText("Нет связи с сервером");
        title.setTextSize(21);
        title.setTextColor(getColor(R.color.ink));
        title.setGravity(Gravity.CENTER);
        box.addView(title);

        errorUrl = new TextView(this);
        errorUrl.setTextSize(13);
        errorUrl.setTextColor(Color.rgb(90, 98, 108));
        errorUrl.setGravity(Gravity.CENTER);
        errorUrl.setPadding(0, dp(10), 0, dp(22));
        box.addView(errorUrl);

        Button retry = new Button(this);
        retry.setText("Повторить");
        retry.setOnClickListener(v -> {
            hideError();
            load(baseUrl);
        });
        box.addView(retry);

        Button server = new Button(this);
        server.setText("Сменить сервер");
        server.setOnClickListener(v -> showServerDialog(true));
        box.addView(server);

        TextView hint = new TextView(this);
        hint.setText("Адрес сервера можно поменять в меню приложения.");
        hint.setTextSize(13);
        hint.setTextColor(Color.rgb(110, 118, 126));
        hint.setGravity(Gravity.CENTER);
        hint.setPadding(0, dp(18), 0, 0);
        box.addView(hint);

        return box;
    }

    private void setupToolbar() {
        if (toolbar == null) return;

        // Меню — явная кнопка: Toolbar-as-ActionBar не показывает overflow,
        // если пункты добавлены кодом.
        ImageButton more = new ImageButton(this);
        more.setImageResource(R.drawable.ic_more);
        more.setBackgroundColor(Color.TRANSPARENT);
        more.setContentDescription("Меню");
        more.setPadding(dp(10), dp(10), dp(10), dp(10));

        Toolbar.LayoutParams lp = new Toolbar.LayoutParams(dp(44), dp(44));
        lp.gravity = Gravity.END | Gravity.CENTER_VERTICAL;
        toolbar.addView(more, lp);

        more.setOnClickListener(v -> {
            PopupMenu popup = new PopupMenu(this, v);
            popup.inflate(R.menu.main);
            popup.setOnMenuItemClickListener(item -> handleMenu(item.getItemId()));
            popup.show();
        });
    }

    private boolean handleMenu(int id) {
        if (id == R.id.action_refresh) {
            hideError();
            webView.reload();
            return true;
        }
        if (id == R.id.action_server) {
            showServerDialog(true);
            return true;
        }
        if (id == R.id.action_update) {
            checkForUpdates(true);
            return true;
        }
        if (id == R.id.action_about) {
            showAbout();
            return true;
        }

        return false;
    }

    @SuppressLint("SetJavaScriptEnabled")
    private void setupWebView() {
        WebSettings s = webView.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setLoadWithOverviewMode(true);
        s.setUseWideViewPort(true);
        s.setSupportZoom(false);
        s.setBuiltInZoomControls(false);
        s.setDisplayZoomControls(false);
        s.setMediaPlaybackRequiresUserGesture(true);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
        s.setUserAgentString(s.getUserAgentString() + " PriemkaApp/" + BuildConfig.VERSION_NAME);

        CookieManager cookies = CookieManager.getInstance();
        cookies.setAcceptCookie(true);
        cookies.setAcceptThirdPartyCookies(webView, true);

        webView.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                Uri uri = request.getUrl();
                String scheme = uri.getScheme() == null ? "" : uri.getScheme();

                if (scheme.equals("http") || scheme.equals("https")) {
                    return false;
                }

                openExternally(uri);
                return true;
            }

            @Override
            public void onPageStarted(WebView view, String url, android.graphics.Bitmap favicon) {
                progress.setVisibility(View.VISIBLE);
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                progress.setVisibility(View.GONE);
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
                if (request.isForMainFrame()) {
                    showError(request.getUrl().toString());
                }
            }
        });

        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onProgressChanged(WebView view, int newProgress) {
                progress.setVisibility(newProgress >= 100 ? View.GONE : View.VISIBLE);
                progress.setProgress(newProgress);
            }

            @Override
            public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> callback,
                                             FileChooserParams params) {
                if (filePathCallback != null) {
                    filePathCallback.onReceiveValue(null);
                }

                filePathCallback = callback;

                Intent pick = new Intent(Intent.ACTION_GET_CONTENT);
                pick.addCategory(Intent.CATEGORY_OPENABLE);
                pick.setType("*/*");
                pick.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);

                try {
                    startActivityForResult(Intent.createChooser(pick, "Выбрать файл"), REQ_FILE);
                    return true;
                } catch (ActivityNotFoundException e) {
                    filePathCallback = null;
                    Toast.makeText(MainActivity.this, "Нет приложения для выбора файла", Toast.LENGTH_LONG).show();
                    return false;
                }
            }
        });

        webView.setDownloadListener(new DownloadListener() {
            @Override
            public void onDownloadStart(String url, String userAgent, String disposition,
                                        String mimeType, long contentLength) {
                handleDownload(url, userAgent, disposition, mimeType);
            }
        });
    }

    private void load(String url) {
        hideError();
        baseUrl = normalize(url);
        webView.loadUrl(baseUrl);
    }

    private void showError(String url) {
        progress.setVisibility(View.GONE);
        errorUrl.setText(url);
        errorView.setVisibility(View.VISIBLE);
    }

    private void hideError() {
        if (errorView != null) {
            errorView.setVisibility(View.GONE);
        }
    }

    private void showServerDialog(boolean cancelable) {
        EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setText(baseUrl);
        input.setInputType(android.text.InputType.TYPE_TEXT_VARIATION_URI);
        input.setSelection(input.getText().length());

        FrameLayout wrap = new FrameLayout(this);
        wrap.setPadding(dp(20), dp(8), dp(20), 0);
        wrap.addView(input, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("Сервер «Приёмки»")
                .setMessage("Адрес, который открывает приложение. Например, http://192.168.1.10:8088 или адрес на Tailscale.")
                .setView(wrap)
                .setPositiveButton("Сохранить", (d, w) -> {
                    String url = normalize(input.getText().toString());
                    getSharedPreferences(PREFS, MODE_PRIVATE)
                            .edit().putString(KEY_BASE_URL, url).apply();
                    load(url);
                })
                .setNegativeButton("Отмена", (d, w) -> {
                    if (!cancelable) {
                        load(baseUrl);
                    }
                })
                .create();

        dialog.setCancelable(cancelable);
        dialog.show();
    }

    private void showAbout() {
        new AlertDialog.Builder(this)
                .setTitle("Приёмка")
                .setMessage("Версия " + BuildConfig.VERSION_NAME
                        + "\nСервер: " + baseUrl
                        + "\n\nОбновления: github.com/" + com.priemka.app.update.UpdateConfig.OWNER
                        + "/" + com.priemka.app.update.UpdateConfig.REPO)
                .setPositiveButton("Закрыть", null)
                .show();
    }

    private void checkForUpdates(boolean manual) {
        new Thread(() -> {
            UpdateChecker.Result result = UpdateChecker.check(BuildConfig.VERSION_NAME);

            runOnUiThread(() -> {
                if (result.error != null) {
                    if (manual) {
                        Toast.makeText(this, "Не удалось проверить: " + result.error, Toast.LENGTH_LONG).show();
                    }
                    return;
                }

                if (!result.available) {
                    if (manual) {
                        Toast.makeText(this, "Установлена последняя версия", Toast.LENGTH_SHORT).show();
                    }
                    return;
                }

                showUpdateDialog(result);
            });
        }, "priemka-check").start();
    }

    private void showUpdateDialog(UpdateChecker.Result update) {
        new AlertDialog.Builder(this)
                .setTitle("Доступна версия v" + update.version)
                .setMessage(update.notes)
                .setPositiveButton("Обновить", (d, w) -> startUpdate(update.apkUrl))
                .setNegativeButton("Позже", null)
                .show();
    }

    private void startUpdate(String apkUrl) {
        if (Build.VERSION.SDK_INT >= 26 && !getPackageManager().canRequestPackageInstalls()) {
            new AlertDialog.Builder(this)
                    .setTitle("Нужно разрешение")
                    .setMessage("Разрешите «Приёмке» устанавливать обновления: Настройки → Установка неизвестных приложений.")
                    .setPositiveButton("Открыть настройки", (d, w) -> {
                        Intent intent = new Intent(
                                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                Uri.parse("package:" + getPackageName()));
                        startActivity(intent);
                    })
                    .setNegativeButton("Отмена", null)
                    .show();
            return;
        }

        ProgressDialog dialog = new ProgressDialog(this);
        dialog.setTitle("Обновление");
        dialog.setMessage("Скачиваем новую версию…");
        dialog.setProgressStyle(ProgressDialog.STYLE_HORIZONTAL);
        dialog.setMax(100);
        dialog.setCancelable(false);
        dialog.show();

        ApkInstaller.downloadAndInstall(this, apkUrl, new ApkInstaller.Callback() {
            @Override
            public void onProgress(int percent) {
                runOnUiThread(() -> dialog.setProgress(percent));
            }

            @Override
            public void onCommitted() {
                runOnUiThread(() -> {
                    if (dialog.isShowing()) dialog.dismiss();
                    Toast.makeText(MainActivity.this,
                            "Открываем установщик…", Toast.LENGTH_SHORT).show();
                });
            }

            @Override
            public void onError(String message) {
                runOnUiThread(() -> {
                    if (dialog.isShowing()) dialog.dismiss();
                    new AlertDialog.Builder(MainActivity.this)
                            .setTitle("Не удалось обновить")
                            .setMessage(message)
                            .setPositiveButton("Закрыть", null)
                            .show();
                });
            }
        });
    }

    private void handleDownload(String url, String userAgent, String disposition, String mimeType) {
        if (Build.VERSION.SDK_INT < 29
                && checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE)
                != PackageManager.PERMISSION_GRANTED) {
            pendingDownloadUrl = url;
            pendingDownloadUserAgent = userAgent;
            pendingDownloadDisposition = disposition;
            pendingDownloadMime = mimeType;
            requestPermissions(
                    new String[]{android.Manifest.permission.WRITE_EXTERNAL_STORAGE}, REQ_WRITE);
            return;
        }

        enqueueDownload(url, userAgent, disposition, mimeType);
    }

    private void enqueueDownload(String url, String userAgent, String disposition, String mimeType) {
        try {
            DownloadManager.Request request = new DownloadManager.Request(Uri.parse(url));

            String cookie = CookieManager.getInstance().getCookie(url);
            if (cookie != null) {
                request.addRequestHeader("Cookie", cookie);
            }
            if (userAgent != null) {
                request.addRequestHeader("User-Agent", userAgent);
            }
            if (mimeType != null) {
                request.setMimeType(mimeType);
            }

            String name = URLUtil.guessFileName(url, disposition, mimeType);
            request.setTitle(name);
            request.setNotificationVisibility(
                    DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
            request.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name);

            DownloadManager manager = (DownloadManager) getSystemService(Context.DOWNLOAD_SERVICE);
            manager.enqueue(request);

            Toast.makeText(this, "Скачивание началось", Toast.LENGTH_SHORT).show();
        } catch (Exception e) {
            Toast.makeText(this,
                    "Не удалось скачать: " + (e.getMessage() == null ? "ошибка" : e.getMessage()),
                    Toast.LENGTH_LONG).show();
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);

        if (requestCode == REQ_WRITE) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                enqueueDownload(pendingDownloadUrl, pendingDownloadUserAgent,
                        pendingDownloadDisposition, pendingDownloadMime);
            } else {
                Toast.makeText(this, "Без разрешения файл не сохранить", Toast.LENGTH_LONG).show();
            }
            pendingDownloadUrl = null;
            pendingDownloadUserAgent = null;
            pendingDownloadDisposition = null;
            pendingDownloadMime = null;
        }
    }

    @Override
    @SuppressWarnings("deprecation")
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);

        if (requestCode == REQ_FILE) {
            if (filePathCallback != null) {
                filePathCallback.onReceiveValue(
                        WebChromeClient.FileChooserParams.parseResult(resultCode, data));
                filePathCallback = null;
            }
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        if (webView != null) {
            webView.saveState(outState);
        }
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        if (webView != null && webView.canGoBack()) {
            webView.goBack();
        } else {
            super.onBackPressed();
        }
    }

    @Override
    protected void onDestroy() {
        if (webView != null) {
            webView.destroy();
        }
        super.onDestroy();
    }

    private void openExternally(Uri uri) {
        try {
            Intent intent;
            if ("intent".equals(uri.getScheme())) {
                intent = Intent.parseUri(uri.toString(), Intent.URI_INTENT_SCHEME);
            } else {
                intent = new Intent(Intent.ACTION_VIEW, uri);
            }
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(intent);
        } catch (Exception e) {
            Toast.makeText(this, "Не удалось открыть ссылку", Toast.LENGTH_SHORT).show();
        }
    }

    private static String normalize(String value) {
        String url = value == null ? "" : value.trim();
        if (url.isEmpty()) {
            return com.priemka.app.BuildConfig.BASE_URL;
        }
        if (!url.startsWith("http://") && !url.startsWith("https://")) {
            url = "http://" + url;
        }
        while (url.endsWith("/")) {
            url = url.substring(0, url.length() - 1);
        }
        return url;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
