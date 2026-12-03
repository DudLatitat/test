package local.antigravity.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputType;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.Toast;

import androidx.browser.customtabs.CustomTabColorSchemeParams;
import androidx.browser.customtabs.CustomTabsClient;
import androidx.browser.customtabs.CustomTabsIntent;
import androidx.browser.customtabs.CustomTabsServiceConnection;
import androidx.browser.customtabs.CustomTabsSession;
import androidx.browser.trusted.TrustedWebActivityDisplayMode;
import androidx.browser.trusted.TrustedWebActivityIntentBuilder;

import android.content.ComponentName;

import java.util.Arrays;

/**
 * Opens Antigravity in Chrome as a Trusted Web Activity (full screen, no address bar).
 * Using Chrome's engine (not a WebView) is what lets Google sign-in work, and it shares the
 * Google accounts you're already signed into in Chrome.
 *
 * Chrome only hides the address bar once it has verified the site approves this app. Google's
 * site can't approve it, so on your phone you tell Chrome to skip that check for
 * antigravity.google.com (see README). Without that, Chrome still opens it, just with the bar.
 */
public class LauncherActivity extends Activity {

    static final String DEFAULT_URL =
            "https://antigravity.google.com/u/1/r/7e06c8f6-3a4f-4084-af46-845a96dbbf39-v2"
            + "?p=c%2F66e410c3-e6a1-4ee2-ad97-ac9b55ff8cbd%3Fproject%3Doutside-of-project";
    static final String HOME_URL = "https://antigravity.google.com/";
    private static final String ACTION_CHANGE_PAGE = "local.antigravity.app.CHANGE_PAGE";
    private static final String ACTION_OPEN_HOME = "local.antigravity.app.OPEN_HOME";
    private static final int DARK = Color.parseColor("#1F1F1F");

    private SharedPreferences prefs;
    private boolean tabOpened = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = getSharedPreferences("antigravity", MODE_PRIVATE);
        if (savedInstanceState != null) tabOpened = savedInstanceState.getBoolean("tabOpened");
        if (!tabOpened) handle(getIntent());
    }

    // Lifecycle when coming back: onRestart -> (onNewIntent if a shortcut was used) -> onResume.
    private boolean returnedFromTab = false;

    @Override
    protected void onRestart() {
        super.onRestart();
        returnedFromTab = tabOpened;
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        returnedFromTab = false; // a shortcut brought us back, not closing the tab
        handle(intent);
    }

    @Override
    protected void onResume() {
        super.onResume();
        // The tab was closed (back button): leave the app instead of showing a blank screen.
        if (returnedFromTab && !changing) finish();
        returnedFromTab = false;
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putBoolean("tabOpened", tabOpened);
    }

    private boolean changing = false;

    private void handle(Intent intent) {
        String action = intent != null ? intent.getAction() : null;
        if (ACTION_CHANGE_PAGE.equals(action)) {
            askForPage();
        } else if (ACTION_OPEN_HOME.equals(action)) {
            open(HOME_URL);
        } else {
            open(prefs.getString("url", DEFAULT_URL));
        }
    }

    private void askForPage() {
        changing = true;
        EditText input = new EditText(this);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        input.setText(prefs.getString("url", DEFAULT_URL));
        input.setSelectAllOnFocus(true);
        FrameLayout box = new FrameLayout(this);
        int pad = (int) (20 * getResources().getDisplayMetrics().density);
        box.setPadding(pad, pad / 2, pad, 0);
        box.addView(input);

        new AlertDialog.Builder(this)
                .setTitle("Start page")
                .setMessage("The page Antigravity opens to. Tip: open the project in Antigravity, "
                        + "copy its link (⋮ → Share or copy link), and paste it here.")
                .setView(box)
                .setPositiveButton("Save", (d, w) -> {
                    String url = normalize(input.getText().toString());
                    prefs.edit().putString("url", url).apply();
                    changing = false;
                    open(url);
                })
                .setNeutralButton("Reset", (d, w) -> {
                    prefs.edit().remove("url").apply();
                    changing = false;
                    open(DEFAULT_URL);
                })
                .setNegativeButton("Cancel", (d, w) -> {
                    changing = false;
                    if (tabOpened) finish(); else open(prefs.getString("url", DEFAULT_URL));
                })
                .setOnCancelListener(d -> {
                    changing = false;
                    finish();
                })
                .show();
    }

    static String normalize(String s) {
        s = s == null ? "" : s.trim();
        if (s.isEmpty()) return DEFAULT_URL;
        if (!s.matches("(?i)^https?://.*")) s = "https://" + s;
        return s;
    }

    private CustomTabsServiceConnection connection;

    private void open(String url) {
        String pkg = chromePackage();
        if (pkg == null) {
            openCustomTab(url, null);
            return;
        }
        unbind();
        connection = new CustomTabsServiceConnection() {
            @Override
            public void onCustomTabsServiceConnected(ComponentName name, CustomTabsClient client) {
                client.warmup(0);
                CustomTabsSession session = client.newSession(null);
                if (session == null) {
                    openCustomTab(url, pkg);
                    return;
                }
                try {
                    new TrustedWebActivityIntentBuilder(Uri.parse(url))
                            .setColorScheme(CustomTabsIntent.COLOR_SCHEME_DARK)
                            .setDefaultColorSchemeParams(darkColors())
                            .setColorSchemeParams(CustomTabsIntent.COLOR_SCHEME_DARK, darkColors())
                            .setDisplayMode(new TrustedWebActivityDisplayMode.DefaultMode())
                            .build(session)
                            .launchTrustedWebActivity(LauncherActivity.this);
                    tabOpened = true;
                } catch (RuntimeException e) {
                    openCustomTab(url, pkg);
                }
            }

            @Override
            public void onServiceDisconnected(ComponentName name) {
            }
        };
        if (!CustomTabsClient.bindCustomTabsService(this, pkg, connection)) {
            connection = null;
            openCustomTab(url, pkg);
        }
    }

    private void unbind() {
        if (connection != null) {
            try {
                unbindService(connection);
            } catch (RuntimeException ignored) {
            }
            connection = null;
        }
    }

    @Override
    protected void onDestroy() {
        unbind();
        super.onDestroy();
    }

    /** Prefer Chrome (where your Google sign-in lives), whatever the default browser is. */
    private String chromePackage() {
        return CustomTabsClient.getPackageName(this,
                Arrays.asList("com.android.chrome", "com.chrome.beta", "com.chrome.dev"), true);
    }

    private static CustomTabColorSchemeParams darkColors() {
        return new CustomTabColorSchemeParams.Builder()
                .setToolbarColor(DARK)
                .setNavigationBarColor(DARK)
                .setNavigationBarDividerColor(DARK)
                .build();
    }

    /** Fallback: a regular Custom Tab (has an address bar). */
    private void openCustomTab(String url, String pkg) {
        CustomTabColorSchemeParams dark = new CustomTabColorSchemeParams.Builder()
                .setToolbarColor(DARK)
                .setNavigationBarColor(DARK)
                .setNavigationBarDividerColor(DARK)
                .build();
        CustomTabsIntent tab = new CustomTabsIntent.Builder()
                .setColorScheme(CustomTabsIntent.COLOR_SCHEME_DARK)
                .setDefaultColorSchemeParams(dark)
                .setColorSchemeParams(CustomTabsIntent.COLOR_SCHEME_DARK, dark)
                .setShowTitle(false)
                .setUrlBarHidingEnabled(true)   // the address bar slides away as you scroll
                .setShareState(CustomTabsIntent.SHARE_STATE_OFF)
                .setBookmarksButtonEnabled(false)
                .setDownloadButtonEnabled(false)
                .setInstantAppsEnabled(false)
                .build();

        if (pkg != null) tab.intent.setPackage(pkg);

        try {
            tab.launchUrl(this, Uri.parse(url));
            tabOpened = true;
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, "Install Google Chrome to use Antigravity.", Toast.LENGTH_LONG).show();
            finish();
        }
    }
}
