package local.hermes.app;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.net.http.SslError;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.webkit.CookieManager;
import android.webkit.PermissionRequest;
import android.webkit.SslErrorHandler;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;

import android.graphics.Color;
import android.os.Handler;
import android.os.Looper;
import android.view.ViewGroup;

import java.util.ArrayList;
import java.util.List;

public class MainActivity extends Activity {

    static final String ACTION_CHANGE_SERVER = "local.hermes.app.CHANGE_SERVER";
    private static final int REQ_FILE = 1;
    private static final int REQ_PERMS = 2;
    private static final int REQ_NOTIF = 3;

    private SharedPreferences prefs;
    private WebView web;
    private View setup;
    private ProgressBar progress;
    private EditText urlInput;
    private TextView errorText;
    private Button retryButton;

    private boolean pageLoaded = false;
    private ValueCallback<Uri[]> fileCallback;
    private PermissionRequest pendingPermission;

    private View topScrim, bottomScrim;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private boolean resumed = false;

    /** Finds the first non-transparent background at the top and bottom edge of the page. */
    private static final String SAMPLE_COLORS_JS =
            "(function(){function c(y){var e=document.elementFromPoint(innerWidth/2,y);"
            + "while(e){var b=getComputedStyle(e).backgroundColor;"
            + "if(b&&b!=='transparent'&&!/rgba\\(.*,\\s*0\\)$/.test(b))return b;e=e.parentElement;}"
            + "return getComputedStyle(document.body||document.documentElement).backgroundColor;}"
            + "return c(1)+'|'+c(innerHeight-1);})()";

    /**
     * Is Hermes working? While a task runs, the UI shows a "Stop" button; we look for a visible
     * button whose label, tooltip, test id or class says stop/interrupt/abort.
     * Returns [busy, document.title].
     */
    private static final String BUSY_JS =
            "(function(){var re=/(^|[^a-z])(stop|interrupt|abort|cancel generation|cancel run)([^a-z]|$)/i;"
            + "var els=document.querySelectorAll('button,[role=button]');"
            + "for(var i=0;i<els.length;i++){var e=els[i];"
            + "var t=(e.innerText||'').trim();"
            + "var l=[e.getAttribute('aria-label'),e.getAttribute('title'),e.getAttribute('data-testid'),"
            + "e.getAttribute('data-tooltip'),typeof e.className==='string'?e.className:'',t.length<=24?t:''].join(' ');"
            + "if(!re.test(l))continue;var r=e.getBoundingClientRect();"
            + "if(r.width>0&&r.height>0&&getComputedStyle(e).visibility!=='hidden')return [true,document.title];}"
            + "return [false,document.title];})()";

    /** Lets Hermes's own notifications (if it sends any) show up as Android notifications. */
    private static final String NOTIFICATION_SHIM_JS =
            "(function(){if(window.Notification&&window.Notification.__hermesApp)return;"
            + "function N(t,o){HermesApp.notify(String(t||''),o&&o.body?String(o.body):'');}"
            + "N.permission='granted';N.__hermesApp=true;"
            + "N.requestPermission=function(cb){if(cb)cb('granted');return Promise.resolve('granted');};"
            + "N.prototype.close=function(){};N.prototype.addEventListener=function(){};"
            + "window.Notification=N;})()";

    private static final long POLL_MS = 1500;
    private boolean busy = false;
    private int idlePolls = 0;
    private long busySince = 0;
    private long lastPageNotification = 0;
    private String pageTitle = "";

    private final Runnable poller = new Runnable() {
        @Override public void run() {
            if (resumed && web.getVisibility() == View.VISIBLE) sampleBarColors();
            if (pageLoaded && serverUrl() != null) checkBusy();
            handler.postDelayed(this, POLL_MS);
        }
    };

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        setContentView(R.layout.activity_main);
        prefs = getSharedPreferences("hermes", MODE_PRIVATE);

        web = findViewById(R.id.web);
        setup = findViewById(R.id.setup);
        progress = findViewById(R.id.progress);
        urlInput = findViewById(R.id.url);
        errorText = findViewById(R.id.error);
        retryButton = findViewById(R.id.retry);

        topScrim = findViewById(R.id.topScrim);
        bottomScrim = findViewById(R.id.bottomScrim);
        View content = findViewById(R.id.content);

        // Keep content clear of the status bar, nav bar, notch and keyboard.
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.root), (v, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars()
                    | WindowInsetsCompat.Type.displayCutout());
            Insets ime = insets.getInsets(WindowInsetsCompat.Type.ime());
            int bottom = Math.max(bars.bottom, ime.bottom);
            content.setPadding(bars.left, bars.top, bars.right, bottom);
            setHeight(topScrim, bars.top);
            setHeight(bottomScrim, bottom);
            return WindowInsetsCompat.CONSUMED;
        });

        findViewById(R.id.connect).setOnClickListener(v -> connect());
        retryButton.setOnClickListener(v -> loadServer());
        urlInput.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_GO || actionId == EditorInfo.IME_ACTION_DONE
                    || (event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER)) {
                connect();
                return true;
            }
            return false;
        });

        configureWebView();
        Notifier.ensureChannels(this);
        handler.post(poller);

        if (savedInstanceState != null && serverUrl() != null
                && web.restoreState(savedInstanceState) != null) {
            pageLoaded = true;
            showWeb();
        } else if (ACTION_CHANGE_SERVER.equals(getIntent().getAction()) || serverUrl() == null) {
            showSetup(null);
        } else {
            loadServer();
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private void configureWebView() {
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
        s.setLoadWithOverviewMode(true);
        s.setUseWideViewPort(true);
        s.setSupportZoom(false);

        // Keep the page's renderer at full priority while a task runs in the background.
        if (android.os.Build.VERSION.SDK_INT >= 26) {
            web.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, false);
        }
        web.addJavascriptInterface(new PageBridge(), "HermesApp");

        CookieManager cookies = CookieManager.getInstance();
        cookies.setAcceptCookie(true);
        cookies.setAcceptThirdPartyCookies(web, true);

        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                Uri uri = request.getUrl();
                if (isServerUri(uri)) return false;
                openExternally(uri); // other sites -> your normal browser/apps
                return true;
            }

            @Override
            public void onPageStarted(WebView view, String url, android.graphics.Bitmap favicon) {
                progress.setVisibility(View.VISIBLE);
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                progress.setVisibility(View.GONE);
                sampleBarColors();
                view.evaluateJavascript(NOTIFICATION_SHIM_JS, null);
                askNotificationPermissionOnce();
                CookieManager.getInstance().flush();
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
                if (!request.isForMainFrame()) return;
                pageLoaded = false;
                progress.setVisibility(View.GONE);
                showSetup("Could not reach " + request.getUrl() + "\n(" + error.getDescription() + ")");
            }

            @Override
            public void onReceivedSslError(WebView view, SslErrorHandler handler, SslError error) {
                // Accept a self-signed HTTPS certificate, but only for your own Hermes server.
                if (isServerUri(Uri.parse(error.getUrl()))) handler.proceed();
                else handler.cancel();
            }
        });

        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> callback,
                                             FileChooserParams params) {
                if (fileCallback != null) fileCallback.onReceiveValue(null);
                fileCallback = callback;
                try {
                    Intent pick = params.createIntent();
                    if (params.getMode() == FileChooserParams.MODE_OPEN_MULTIPLE) {
                        pick.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
                    }
                    startActivityForResult(pick, REQ_FILE);
                    return true;
                } catch (ActivityNotFoundException e) {
                    fileCallback = null;
                    return false;
                }
            }

            @Override
            public void onPermissionRequest(PermissionRequest request) {
                runOnUiThread(() -> handleWebPermission(request));
            }
        });

        // Downloads open in the phone's browser / download manager.
        web.setDownloadListener((url, ua, disposition, mime, length) -> openExternally(Uri.parse(url)));
    }

    // ---- Server address -------------------------------------------------------------

    private String serverUrl() {
        return prefs.getString("url", null);
    }

    private boolean isServerUri(Uri uri) {
        String server = serverUrl();
        if (server == null || uri == null || uri.getHost() == null) return false;
        return uri.getHost().equalsIgnoreCase(Uri.parse(server).getHost());
    }

    /** Accepts "192.168.1.50:8080", "http://host:port/path", "myserver.local", etc. */
    static String normalize(String input) {
        String s = input == null ? "" : input.trim();
        if (s.isEmpty()) throw new IllegalArgumentException("Please enter an address.");
        if (!s.matches("(?i)^https?://.*")) s = "http://" + s;
        Uri u = Uri.parse(s);
        String host = u.getHost();
        if (host == null || host.isEmpty() || host.contains(" ")) {
            throw new IllegalArgumentException("That address does not look valid.");
        }
        if (u.getPath() == null || u.getPath().isEmpty()) s = s + "/";
        return s;
    }

    private void connect() {
        try {
            String url = normalize(urlInput.getText().toString());
            prefs.edit().putString("url", url).apply();
            hideKeyboard();
            loadServer();
        } catch (IllegalArgumentException e) {
            showSetup(e.getMessage());
        }
    }

    private void loadServer() {
        String url = serverUrl();
        if (url == null) {
            showSetup(null);
            return;
        }
        showWeb();
        web.loadUrl(url);
        pageLoaded = true;
    }

    private void showWeb() {
        setup.setVisibility(View.GONE);
        web.setVisibility(View.VISIBLE);
    }

    // ---- "Task finished" notifications + keep screen on while working ---------------

    private void checkBusy() {
        web.evaluateJavascript(BUSY_JS, result -> {
            boolean nowBusy;
            try {
                org.json.JSONArray a = new org.json.JSONArray(result);
                nowBusy = a.getBoolean(0);
                pageTitle = a.optString(1, "");
            } catch (Exception e) {
                return;
            }
            if (nowBusy) {
                idlePolls = 0;
                if (!busy) {
                    busy = true;
                    busySince = System.currentTimeMillis();
                    WorkService.start(this, displayTitle(), busySince);
                    updateKeepScreenOn();
                }
            } else if (busy && ++idlePolls >= 2) { // idle for ~3s, not just between steps
                busy = false;
                WorkService.stop(this);
                updateKeepScreenOn();
                long ran = System.currentTimeMillis() - busySince;
                boolean pageAlreadyNotified = System.currentTimeMillis() - lastPageNotification < 15000;
                if (!resumed && ran > 3000 && !pageAlreadyNotified) {
                    Notifier.showDone(this, displayTitle().isEmpty()
                            ? "✓ Task done in " + formatDuration(ran)
                            : "✓ " + displayTitle() + " — done in " + formatDuration(ran));
                }
            }
        });
    }

    private String displayTitle() {
        return cleanTitle(pageTitle);
    }

    /** "● Introduce yourself · Hermes" -> "Introduce yourself" */
    static String cleanTitle(String raw) {
        String t = raw == null ? "" : raw.trim();
        t = t.replaceAll("^[\\s•●○◉⏺✱*·⋯…\\u2800-\\u28FF]+", "");               // busy dots/spinners
        t = t.replaceAll("^\\(\\d+\\)\\s*", "");                                  // "(3) " unread counts
        t = t.replaceAll("\\s*[·|\\-–—:]\\s*Hermes(\\s.*)?$", "").trim();           // " · Hermes"
        return t.equalsIgnoreCase("hermes") ? "" : t;
    }

    static String formatDuration(long ms) {
        long s = ms / 1000;
        return s < 60 ? s + "s" : (s / 60) + "m " + (s % 60) + "s";
    }

    private void updateKeepScreenOn() {
        if (busy) getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else getWindow().clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    private void askNotificationPermissionOnce() {
        if (android.os.Build.VERSION.SDK_INT < 33 || Notifier.allowed(this)
                || prefs.getBoolean("askedNotif", false)) return;
        prefs.edit().putBoolean("askedNotif", true).apply();
        requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTIF);
    }

    /** Called from the page through the Notification shim. */
    private class PageBridge {
        @android.webkit.JavascriptInterface
        public void notify(String title, String body) {
            runOnUiThread(() -> {
                String url = web.getUrl();
                if (url == null || !isServerUri(Uri.parse(url))) return;
                lastPageNotification = System.currentTimeMillis();
                if (!resumed) {
                    String line = title.isEmpty() ? body : body.isEmpty() ? title : title + ": " + body;
                    if (!line.isEmpty()) Notifier.showDone(MainActivity.this, line);
                }
            });
        }
    }

    // ---- System bar colors that follow the page ------------------------------------

    private static void setHeight(View v, int h) {
        ViewGroup.LayoutParams lp = v.getLayoutParams();
        if (lp.height != h) { lp.height = h; v.setLayoutParams(lp); }
    }

    private void sampleBarColors() {
        web.evaluateJavascript(SAMPLE_COLORS_JS, result -> {
            if (result == null || result.length() < 3) return;
            String[] parts = result.replace("\"", "").split("\\|");
            if (parts.length != 2) return;
            Integer top = parseCssColor(parts[0]), bottom = parseCssColor(parts[1]);
            if (top != null) setBarColor(topScrim, top, true);
            if (bottom != null) setBarColor(bottomScrim, bottom, false);
        });
    }

    private void setBarColor(View scrim, int color, boolean statusBar) {
        scrim.setBackgroundColor(color);
        boolean light = (0.299 * Color.red(color) + 0.587 * Color.green(color)
                + 0.114 * Color.blue(color)) > 160;
        WindowInsetsControllerCompat c = WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView());
        if (statusBar) c.setAppearanceLightStatusBars(light);
        else c.setAppearanceLightNavigationBars(light);
    }

    private void resetBarColors() {
        topScrim.setBackgroundColor(Color.TRANSPARENT);
        bottomScrim.setBackgroundColor(Color.TRANSPARENT);
        boolean night = (getResources().getConfiguration().uiMode
                & android.content.res.Configuration.UI_MODE_NIGHT_MASK)
                == android.content.res.Configuration.UI_MODE_NIGHT_YES;
        WindowInsetsControllerCompat c = WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView());
        c.setAppearanceLightStatusBars(!night);
        c.setAppearanceLightNavigationBars(!night);
    }

    /** Parses "rgb(r, g, b)" / "rgba(r, g, b, a)"; returns null for transparent or unknown. */
    static Integer parseCssColor(String css) {
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("rgba?\\(\\s*(\\d+)[,\\s]+(\\d+)[,\\s]+(\\d+)(?:[,\\s/]+([\\d.]+))?")
                .matcher(css);
        if (!m.find()) return null;
        if (m.group(4) != null && Float.parseFloat(m.group(4)) < 0.5f) return null;
        return Color.rgb(Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)), Integer.parseInt(m.group(3)));
    }

    private void showSetup(String error) {
        String current = serverUrl();
        if (current != null && urlInput.getText().length() == 0) urlInput.setText(current);
        retryButton.setVisibility(current != null ? View.VISIBLE : View.GONE);
        errorText.setText(error);
        errorText.setVisibility(error != null ? View.VISIBLE : View.GONE);
        web.setVisibility(View.GONE);
        setup.setVisibility(View.VISIBLE);
        resetBarColors();
    }

    // ---- Permissions (mic / camera for voice input etc.) ----------------------------

    private void handleWebPermission(PermissionRequest request) {
        if (!isServerUri(request.getOrigin())) {
            request.deny();
            return;
        }
        List<String> needed = new ArrayList<>();
        for (String r : request.getResources()) {
            if (PermissionRequest.RESOURCE_AUDIO_CAPTURE.equals(r)
                    && checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                needed.add(Manifest.permission.RECORD_AUDIO);
            } else if (PermissionRequest.RESOURCE_VIDEO_CAPTURE.equals(r)
                    && checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
                needed.add(Manifest.permission.CAMERA);
            }
        }
        if (needed.isEmpty()) {
            request.grant(request.getResources());
        } else {
            if (pendingPermission != null) pendingPermission.deny();
            pendingPermission = request;
            requestPermissions(needed.toArray(new String[0]), REQ_PERMS);
        }
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] results) {
        if (code != REQ_PERMS || pendingPermission == null) return;
        List<String> granted = new ArrayList<>();
        for (String r : pendingPermission.getResources()) {
            String perm = PermissionRequest.RESOURCE_AUDIO_CAPTURE.equals(r) ? Manifest.permission.RECORD_AUDIO
                    : PermissionRequest.RESOURCE_VIDEO_CAPTURE.equals(r) ? Manifest.permission.CAMERA : null;
            if (perm == null || checkSelfPermission(perm) == PackageManager.PERMISSION_GRANTED) granted.add(r);
        }
        if (granted.isEmpty()) pendingPermission.deny();
        else pendingPermission.grant(granted.toArray(new String[0]));
        pendingPermission = null;
    }

    // ---- Activity plumbing ---------------------------------------------------------

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_FILE && fileCallback != null) {
            fileCallback.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(resultCode, data));
            fileCallback = null;
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (ACTION_CHANGE_SERVER.equals(intent.getAction())) showSetup(null);
    }

    @SuppressWarnings("deprecation")
    @Override
    public void onBackPressed() {
        if (setup.getVisibility() == View.VISIBLE && pageLoaded && serverUrl() != null) {
            showWeb(); // back out of the "change server" screen
        } else if (web.getVisibility() == View.VISIBLE && web.canGoBack()) {
            web.goBack();
        } else {
            super.onBackPressed();
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        if (pageLoaded) web.saveState(outState);
    }

    @Override
    protected void onPause() {
        super.onPause();
        resumed = false;
        web.onPause();
        CookieManager.getInstance().flush();
    }

    @Override
    protected void onResume() {
        super.onResume();
        web.onResume();
        resumed = true;
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        if (busy) WorkService.stop(this);
        web.destroy();
        super.onDestroy();
    }

    private void openExternally(Uri uri) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, uri));
        } catch (ActivityNotFoundException ignored) {
        }
    }

    private void hideKeyboard() {
        InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (imm != null) imm.hideSoftInputFromWindow(urlInput.getWindowToken(), 0);
    }
}
