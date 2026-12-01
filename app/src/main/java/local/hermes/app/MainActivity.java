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

import java.util.ArrayList;
import java.util.List;

public class MainActivity extends Activity {

    static final String ACTION_CHANGE_SERVER = "local.hermes.app.CHANGE_SERVER";
    private static final int REQ_FILE = 1;
    private static final int REQ_PERMS = 2;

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

        // Keep content clear of the status bar, nav bar, notch and keyboard.
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.root), (v, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars()
                    | WindowInsetsCompat.Type.displayCutout());
            Insets ime = insets.getInsets(WindowInsetsCompat.Type.ime());
            v.setPadding(bars.left, bars.top, bars.right, Math.max(bars.bottom, ime.bottom));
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

    private void showSetup(String error) {
        String current = serverUrl();
        if (current != null && urlInput.getText().length() == 0) urlInput.setText(current);
        retryButton.setVisibility(current != null ? View.VISIBLE : View.GONE);
        errorText.setText(error);
        errorText.setVisibility(error != null ? View.VISIBLE : View.GONE);
        web.setVisibility(View.GONE);
        setup.setVisibility(View.VISIBLE);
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
        web.onPause();
        CookieManager.getInstance().flush();
    }

    @Override
    protected void onResume() {
        super.onResume();
        web.onResume();
    }

    @Override
    protected void onDestroy() {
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
