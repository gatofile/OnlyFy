package app.onlyfy;

import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Color;
import android.net.Uri;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.lang.ref.WeakReference;
import java.util.List;
import org.mozilla.geckoview.*;

public final class MainActivity extends Activity {
    private FyApp app;
    private GeckoView view;
    private FrameLayout root;
    private LinearLayout startup;
    private TextView startupStatus;
    private ProgressBar startupProgress;
    private int startupPageProgress=-1;
    private ImageView startupLogo, startupWordmark;
    private TextView startupBrandName;
    private boolean fullscreen, mobileLayout;
    private boolean phoneVisible, viewAttached, startupSlow;
    private boolean viewComposited, startupRetried, foreground, documentLoaded, loadFailed;
    // A page gets this long after its last sign of progress, and this long to
    // report that it is ready once it can be seen. Then it opens anyway.
    private static final long LOAD_WAIT_MS = 18_000L, READY_WAIT_MS = 5_000L;
    private android.net.ConnectivityManager.NetworkCallback networkBack;
    private AlertDialog playbackRecovery;
    private String lastWebDocument;
    // A page kept from before goes to Home behind the loading screen, and proves that it still answers.
    private static final long HOME_WAIT_MS = 1_500L, KEPT_PAGE_WAIT_MS = 2_500L;
    private boolean waitingForHome, keptPage;
    private final Runnable homeTimeout = this::homeOpened;
    private int webProbe, missedWebProbes;
    private final Runnable startupWatchdog = this::checkStartup;
    private final Runnable webMonitor = this::checkWebView;
    private final Runnable webProbeTimeout = this::checkWebProbe;
    private LinearLayout miniPlayer;
    private TextView miniTitle, miniArtist, miniPlay;
    private final Handler ui = new Handler(Looper.getMainLooper());
    // uBlock's settings open over the player, which goes on behind them.
    private GeckoView optionsView;
    UpdateChecker updates;
    AlertDialog onlyFySettingsDialog, moreSettingsDialog, openedDialog;
    private Runnable optionsBack;
    private android.window.OnBackInvokedCallback backCallback;
    private Switch bluetoothSwitch;
    private View autostartNotice;
    AlertDialog linkSetupDialog, nearbyDialog, autostartDialog, conflictDialog, problemDialog;
    static final String KOFI = "https://ko-fi.com/gatofile";
    static final String GITHUB = "https://github.com/gatofile/OnlyFy", PROJECTS = "https://github.com/gatofile";
    static final String LINK_SETUP_SHOWN = "spotify_link_setup_shown";
    static final String NEARBY_ASKED = "nearby_devices_asked", AUTOSTART_ASKED = "autostart_asked";
    private static final int NEARBY_FIRST = 31, NEARBY_FROM_SETTINGS = 32, SAVE_REPORT = 33;
    /** Waits for the place that the phone asks for. */
    private String reportText;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        if (Build.VERSION.SDK_INT >= 33) {
            backCallback = this::onBackPressed;
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, backCallback);
        }
        updates = new UpdateChecker(this);
        if (isPhoneDisplay()) updates.prepare();
        app = (FyApp)getApplication();
        // Android opens the icon's shortcuts in a new screen, and the one before can still be there.
        MainActivity before = app.activity.get();
        if (before != null) {
            if (before.fullscreen) app.session.exitFullScreen();
            if (before.viewAttached) { before.view.releaseSession(); before.viewAttached = false; }
        }
        app.activity = new WeakReference<>(this);
        mobileLayout = false;
        useThemeInWindow();
        root = new FrameLayout(this); root.setBackgroundColor(Theme.page);
        view = new GeckoView(this);
        view.setBackgroundColor(Theme.page);
        FrameLayout.LayoutParams webParams = new FrameLayout.LayoutParams(-1,-1);
        
        root.addView(view, webParams);
        if (mobileLayout) createMiniPlayer();
        startup = new LinearLayout(this);
        startup.setOrientation(LinearLayout.VERTICAL);
        startup.setGravity(Gravity.CENTER);
        startup.setPadding(dp(24), dp(24), dp(24), dp(24));
        startup.setBackgroundColor(Theme.page);
        startupLogo = new ImageView(this);
        startupLogo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        LinearLayout.LayoutParams logoSize = new LinearLayout.LayoutParams(dp(96), dp(96));
        logoSize.bottomMargin = dp(20);
        startup.addView(startupLogo, logoSize);
        startupWordmark = new ImageView(this);
        startupWordmark.setImageResource(R.drawable.onlyfy_wordmark);
        startupWordmark.setScaleType(ImageView.ScaleType.FIT_CENTER);
        startupWordmark.setContentDescription("OnlyFy");
        startup.addView(startupWordmark, new LinearLayout.LayoutParams(dp(240), dp(64)));
        startupBrandName = new TextView(this);
        startupBrandName.setText(R.string.yeatify_name);
        startupBrandName.setTextColor(Color.WHITE);
        startupBrandName.setTextSize(34);
        startupBrandName.setGravity(Gravity.CENTER);
        startupBrandName.setTypeface(null, android.graphics.Typeface.BOLD);
        startup.addView(startupBrandName, new LinearLayout.LayoutParams(-1, dp(64)));
        applyBranding(isYeatFy());
        startupProgress = new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);
        startupProgress.setTag("onlyfy-startup-progress");
        startupProgress.setContentDescription(Texts.t("Spotify page loading progress"));
        startupProgress.setProgressTintList(android.content.res.ColorStateList.valueOf(Theme.accent));
        startupProgress.setIndeterminateTintList(android.content.res.ColorStateList.valueOf(Theme.accent));
        startupProgress.setProgressBackgroundTintList(android.content.res.ColorStateList.valueOf(0xff303840));
        startupProgress.setIndeterminate(true);
        LinearLayout.LayoutParams progressSize = new LinearLayout.LayoutParams(dp(220),dp(8));
        progressSize.topMargin=dp(22);
        startup.addView(startupProgress,progressSize);
        startupStatus = new TextView(this);
        startupStatus.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        startupStatus.setTextColor(Color.rgb(148,158,168));
        startupStatus.setTextSize(14);
        startupStatus.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams statusSize = new LinearLayout.LayoutParams(-1, -2);
        statusSize.topMargin = dp(10);
        startup.addView(startupStatus, statusSize);
        startup.setOnClickListener(v -> retryStartup());
        root.addView(startup, new FrameLayout.LayoutParams(-1,-1));
        setContentView(root);
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            v.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(), insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
            return insets.consumeSystemWindowInsets();
        });
        app.initialize();
        app.session.setNavigationDelegate(new GeckoSession.NavigationDelegate() {
            @Override public void onLocationChange(GeckoSession s, String url, List<GeckoSession.PermissionDelegate.ContentPermission> permissions, Boolean hasGesture) {
                if (url != null && allowed(url)) {
                    Uri uri = Uri.parse(url);
                    if ("https".equals(uri.getScheme()) && "open.spotify.com".equals(uri.getHost()))
                        lastWebDocument = url;
                    // Signing in or out: the lists saved for the car can be of another account.
                    else if ("accounts.spotify.com".equals(uri.getHost())) CarForYou.clear(app);
                }
            }
            @Override public void onCanGoBack(GeckoSession s, boolean value) { app.canGoBack = value; }
            @Override public GeckoResult<AllowOrDeny> onLoadRequest(GeckoSession s, LoadRequest request) {
                String spotifyTarget = SpotifyLink.webUrl(request.uri);
                if (spotifyTarget != null && !allowed(request.uri)) {
                    // A shared short link may redirect to a spotify: URI instead of a web URL.
                    ui.post(() -> app.openSpotifyLink(spotifyTarget));
                    return GeckoResult.fromValue(AllowOrDeny.DENY);
                }
                if (allowed(request.uri) || app.isCarFixture(Uri.parse(request.uri))) return GeckoResult.fromValue(AllowOrDeny.ALLOW);
                if (request.hasUserGesture) openExternal(request.uri);
                return GeckoResult.fromValue(AllowOrDeny.DENY);
            }
            @Override public GeckoResult<GeckoSession> onNewSession(GeckoSession s, String uri) {
                // Google sign-in links and Spotify links stay in this single persistent session.
                String spotifyTarget = SpotifyLink.webUrl(uri);
                if (spotifyTarget != null) ui.post(() -> app.followLink(spotifyTarget));
                else if (allowed(uri)) ui.post(() -> app.session.loadUri(uri));
                else openExternal(uri);
                return null;
            }
            @Override public GeckoResult<String> onLoadError(GeckoSession s, String uri, WebRequestError error) {
                if (phoneVisible) ui.post(() -> {
                    startupSlow=true;
                    loadFailed=true;
                    showStartupState();
                    if(!app.playing&&!startupRetried) watchStartup(900L);
                });
                else app.pageNotLoaded(uri,error);
                return null;
            }
        });
        app.session.setContentDelegate(new GeckoSession.ContentDelegate() {
            @Override public void onFirstComposite(GeckoSession s) {
                if (viewAttached && s == view.getSession()) {
                    viewComposited = true;
                    showStartupState();
                    if (app.pagePainted) watchStartup(READY_WAIT_MS);
                }
            }
            @Override public void onFirstContentfulPaint(GeckoSession s) {
                app.pagePainted = true; showStartupState();
                if (viewComposited) watchStartup(READY_WAIT_MS);
            }
            @Override public void onPaintStatusReset(GeckoSession s) {
                if (!app.pagePainted) showStartupState();
            }
            @Override public void onFullScreen(GeckoSession s, boolean enabled) {
                // A video or a double tap must not rotate a phone or hide transport controls.
                if (enabled && s.getSettings().getViewportMode() == GeckoSessionSettings.VIEWPORT_MODE_MOBILE) {
                    s.exitFullScreen();
                    return;
                }
                fullscreen = enabled;
                if (enabled) {
                    getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
                    setRequestedOrientation(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
                } else {
                    getWindow().getDecorView().setSystemUiVisibility(0);
                    setRequestedOrientation(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED);
                }
            }
            @Override public void onCrash(GeckoSession s) { EventLog.e("OnlyFy", "The web page crashed"); recoverClosedBrowser(); }
            @Override public void onKill(GeckoSession s) { EventLog.w("OnlyFy", "Android ended the web page"); recoverClosedBrowser(); }
        });
        app.session.setProgressDelegate(new GeckoSession.ProgressDelegate() {
            private boolean standaloneDocument, blankDocument;
            @Override public void onPageStart(GeckoSession s, String url) {
                Uri uri = Uri.parse(url == null ? "" : url);
                // The browser's own empty first page says nothing about Spotify.
                blankDocument = "about:blank".equals(url);
                if (blankDocument) return;
                EventLog.add("Page", "loading " + uri.getHost());
                app.pageStarted();
                documentLoaded=false;
                loadFailed=false;
                app.pagePainted=false;
                startupPageProgress=0;
                startupSlow=false;
                standaloneDocument = "data".equals(uri.getScheme()) ||
                    ("https".equals(uri.getScheme()) && "accounts.spotify.com".equals(uri.getHost()));
                if(startup.isShown())showStartupState();
                watchStartup(LOAD_WAIT_MS);
            }
            @Override public void onProgressChange(GeckoSession s,int progress) {
                if (blankDocument) return;
                if (progress>startupPageProgress && !app.pagePainted) watchStartup(LOAD_WAIT_MS);
                startupPageProgress=Math.max(startupPageProgress,Math.min(100,progress));
                if(startup.isShown())showStartupState();
            }
            @Override public void onPageStop(GeckoSession s, boolean success) {
                if (blankDocument) return;
                documentLoaded=success;
                EventLog.add("Page", success ? "loaded" : "NOT loaded, at " + startupPageProgress + "%");
                if (success && standaloneDocument) app.phonePageReady = true;
                if (!success && !app.phonePageReady) startupSlow = true;
                showStartupState();
            }
        });
        app.session.setPromptDelegate(new GeckoSession.PromptDelegate() {
            @Override public GeckoResult<PromptResponse> onBeforeUnloadPrompt(GeckoSession s, BeforeUnloadPrompt p) {
                return FyApp.LEAVE_PAGE.onBeforeUnloadPrompt(s, p);
            }
            @Override public GeckoResult<PromptResponse> onAlertPrompt(GeckoSession s, AlertPrompt p) {
                GeckoResult<PromptResponse> result = new GeckoResult<>();
                new OnlyFyDialog.Builder(MainActivity.this).setTitle(p.title).setMessage(p.message)
                    .setPositiveButton("OK", (d,w) -> result.complete(p.dismiss()))
                    .setOnCancelListener(d -> result.complete(p.dismiss())).show();
                return result;
            }
            @Override public GeckoResult<PromptResponse> onButtonPrompt(GeckoSession s, ButtonPrompt p) {
                GeckoResult<PromptResponse> result = new GeckoResult<>();
                new OnlyFyDialog.Builder(MainActivity.this).setTitle(p.title).setMessage(p.message)
                    .setPositiveButton("OK", (d,w) -> result.complete(p.confirm(ButtonPrompt.Type.POSITIVE)))
                    .setNegativeButton("Cancel", (d,w) -> result.complete(p.dismiss()))
                    .setOnCancelListener(d -> result.complete(p.dismiss())).show();
                return result;
            }
            @Override public GeckoResult<PromptResponse> onTextPrompt(GeckoSession s, TextPrompt p) {
                GeckoResult<PromptResponse> result = new GeckoResult<>();
                if (!phoneVisible && !"__ONLYFY_DISPLAY_MODE__".equals(p.message)) {
                    result.complete(p.dismiss()); return result;
                }
                if ("__ONLYFY_SETTINGS__".equals(p.message)) {
                    showOnlyFySettings("mobile".equals(p.defaultValue),
                        enabled -> result.complete(p.confirm(enabled ? "mobile" : "desktop")));
                    return result;
                }
                if ("__ONLYFY_DISPLAY_MODE__".equals(p.message)) {
                    // Always request Spotify's desktop website. The toggle changes only
                    // the CSS viewport so the desktop UI can reflow for a phone screen.
                    GeckoSessionSettings settings = s.getSettings();
                    int userAgent = GeckoSessionSettings.USER_AGENT_MODE_DESKTOP;
                    int viewport = "mobile".equals(p.defaultValue)
                        ? GeckoSessionSettings.VIEWPORT_MODE_MOBILE
                        : GeckoSessionSettings.VIEWPORT_MODE_DESKTOP;
                    boolean changed = settings.getUserAgentMode() != userAgent || settings.getViewportMode() != viewport;
                    if (fullscreen && viewport == GeckoSessionSettings.VIEWPORT_MODE_MOBILE)
                        s.exitFullScreen();
                    settings.setUserAgentMode(userAgent);
                    settings.setViewportMode(viewport);
                    boolean mobile = viewport==GeckoSessionSettings.VIEWPORT_MODE_MOBILE;
                    app.saveMobileLayout(mobile);
                    app.phoneUi.layoutApplied(mobile);
                    result.complete(p.dismiss());
                    if (changed) ui.post(()->{if(!app.closing){EventLog.i("OnlyFy","Reload: the page layout changed");s.reload();}});
                    return result;
                }
                EditText text = new EditText(MainActivity.this); text.setText(p.defaultValue);
                new OnlyFyDialog.Builder(MainActivity.this).setTitle(p.title).setMessage(p.message).setView(text)
                    .setPositiveButton("OK", (d,w) -> result.complete(p.confirm(text.getText().toString())))
                    .setNegativeButton("Cancel", (d,w) -> result.complete(p.dismiss()))
                    .setOnCancelListener(d -> result.complete(p.dismiss())).show();
                return result;
            }
            @Override public GeckoResult<PromptResponse> onChoicePrompt(GeckoSession s, ChoicePrompt p) {
                GeckoResult<PromptResponse> result = new GeckoResult<>();
                java.util.ArrayList<ChoicePrompt.Choice> choices = new java.util.ArrayList<>();
                flatten(p.choices, choices);
                String[] labels = new String[choices.size()];
                for (int i=0;i<labels.length;i++) labels[i] = choices.get(i).label;
                new OnlyFyDialog.Builder(MainActivity.this).setTitle(p.title).setItems(labels, (d,w) -> {
                    if (choices.get(w).disabled) result.complete(p.dismiss());
                    else result.complete(p.confirm(choices.get(w)));
                }).setOnCancelListener(d -> result.complete(p.dismiss())).show();
                return result;
            }
        });
        Intent launch = getIntent();
        String action = launch == null ? null : launch.getAction();
        if (state == null && isPhoneDisplay() && app.navigationStarted &&
                (action == null || Intent.ACTION_MAIN.equals(action))) {
            if (!app.session.isOpen()) lastWebDocument = "https://open.spotify.com/";
            else if (app.carRequested || app.playing) app.phoneUi.requestHome();
            else if (app.canKeepPage()) {
                keptPage = waitingForHome = true;
                app.phoneUi.requestHome();
                ui.postDelayed(homeTimeout, HOME_WAIT_MS);
            } else loadHome();
        }
        showStartupState();
        handleIntent(launch);

    }

    private void loadHome() {
        app.phonePageReady = false;
        app.pagePainted = false;
        app.openSpotifyLink("https://open.spotify.com/");
    }

    void homeOpened() {
        ui.removeCallbacks(homeTimeout);
        if (!waitingForHome) return;
        waitingForHome = false;
        showStartupState();
    }

    private void checkKeptPage(int probe) {
        if (!keptPage) return;
        keptPage = false;
        Runnable check = () -> {
            if (!foreground || app.closing || app.playing || showingOptions() || probe != 0 && app.phoneUi.responded(probe)) return;
            loadHome();
            showStartupState();
            watchStartup(LOAD_WAIT_MS);
        };
        if (probe == 0) check.run(); else ui.postDelayed(check, KEPT_PAGE_WAIT_MS);
    }

    private void createMiniPlayer() {
        miniPlayer = new LinearLayout(this);
        miniPlayer.setOrientation(LinearLayout.HORIZONTAL);
        miniPlayer.setGravity(Gravity.CENTER_VERTICAL);
        miniPlayer.setPadding(dp(12), dp(8), dp(8), dp(8));
        miniPlayer.setBackgroundColor(Color.rgb(32,32,32));
        FrameLayout.LayoutParams barParams = new FrameLayout.LayoutParams(-1, dp(68), Gravity.BOTTOM);
        root.addView(miniPlayer, barParams);

        LinearLayout labels = new LinearLayout(this);
        labels.setOrientation(LinearLayout.VERTICAL);
        labels.setGravity(Gravity.CENTER_VERTICAL);
        miniTitle = new TextView(this); miniTitle.setText(Texts.t("Not playing"));
        miniTitle.setTextColor(Color.WHITE); miniTitle.setTextSize(14); miniTitle.setSingleLine(true); miniTitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
        miniArtist = new TextView(this); miniArtist.setText(Texts.t("Choose a track in Spotify"));
        miniArtist.setTextColor(Color.LTGRAY); miniArtist.setTextSize(11); miniArtist.setSingleLine(true); miniArtist.setEllipsize(android.text.TextUtils.TruncateAt.END);
        labels.addView(miniTitle, new LinearLayout.LayoutParams(-1, -2));
        labels.addView(miniArtist, new LinearLayout.LayoutParams(-1, -2));
        miniPlayer.addView(labels, new LinearLayout.LayoutParams(0, -1, 1));

        Button previous = miniButton("|◀");
        previous.setOnClickListener(v -> { if (app.media != null) app.media.previousTrack(); });
        miniPlayer.addView(previous, new LinearLayout.LayoutParams(dp(42), dp(48)));
        miniPlay = miniButton("▶");
        miniPlay.setOnClickListener(v -> {
            if (app.media == null) return;
            if (app.playing) { app.cancelFocusResume(); app.media.pause(); } else app.media.play();
        });
        miniPlayer.addView(miniPlay, new LinearLayout.LayoutParams(dp(48), dp(48)));
        Button next = miniButton("▶|");
        next.setOnClickListener(v -> { if (app.media != null) app.media.nextTrack(); });
        miniPlayer.addView(next, new LinearLayout.LayoutParams(dp(42), dp(48)));
        updateMiniPlayer();
    }

    private Button miniButton(String label) {
        Button button = new Button(this);
        button.setText(label); button.setTextSize(14); button.setAllCaps(false);
        button.setTextColor(Color.WHITE); button.setMinWidth(0); button.setMinimumWidth(0);
        button.setPadding(0, 0, 0, 0);
        return button;
    }

    void updateMiniPlayer() {
        if (!mobileLayout || miniPlayer == null) return;
        miniTitle.setText(app.title == null || app.title.isEmpty() ? Texts.t("Not playing") : app.title);
        miniArtist.setText(app.artist == null || app.artist.isEmpty() ? Texts.t("Choose a track in Spotify") : app.artist);
        miniPlay.setText(app.playing ? "Ⅱ" : "▶");
        miniPlay.setContentDescription(Texts.t(app.playing ? "Pause" : "Play"));
    }

    private static void flatten(GeckoSession.PromptDelegate.ChoicePrompt.Choice[] input, java.util.ArrayList<GeckoSession.PromptDelegate.ChoicePrompt.Choice> out) {
        for (GeckoSession.PromptDelegate.ChoicePrompt.Choice c : input) {
            if (c.items != null) flatten(c.items, out); else if (!c.separator) out.add(c);
        }
    }

    static boolean allowed(String url) {
        if (url == null) return false;
        Uri uri = Uri.parse(url);
        if ("about:blank".equals(url)) return true;
        String host = uri.getHost();
        if (!"https".equalsIgnoreCase(uri.getScheme()) || host == null) return false;
        host = host.toLowerCase(java.util.Locale.ROOT);
        return host.equals("spotify.com") || host.endsWith(".spotify.com")
            || (SpotifyLink.isShortHost(host) && SpotifyLink.webUrl(url) != null)
            || SpotifyLink.isGoogleSignIn(host)
            || host.equals("appleid.apple.com") || host.equals("www.facebook.com");
    }

    private void openExternal(String url) {
        Uri uri = Uri.parse(url);
        if (!"https".equalsIgnoreCase(uri.getScheme()) && !"http".equalsIgnoreCase(uri.getScheme())) return;
        try { startActivity(new Intent(Intent.ACTION_VIEW, uri).addCategory(Intent.CATEGORY_BROWSABLE)); }
        catch (ActivityNotFoundException e) { Toast.makeText(this, Texts.t("No browser available for this link"), Toast.LENGTH_SHORT).show(); }
    }

    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }

    private boolean isYeatFy() {
        return app.yeatFy();
    }

    private void applyBranding(boolean yeat) {
        String name = yeat ? getString(R.string.yeatify_name) : "OnlyFy";
        startupLogo.setImageResource(yeat ? R.drawable.yeat_photo : R.drawable.loading_logo);
        startupLogo.setContentDescription(yeat ? Texts.t("Photo of Yeat") : Texts.t("OnlyFy logo"));
        startupBrandName.setVisibility(yeat ? View.VISIBLE : View.GONE);
        startupWordmark.setVisibility(yeat ? View.GONE : View.VISIBLE);
        setTitle(name);
        if (Build.VERSION.SDK_INT >= 31) {
            getSplashScreen().setSplashScreenTheme(yeat ? R.style.YeatFySplashTheme : 0);
        }
        if (Build.VERSION.SDK_INT >= 28) {
            setTaskDescription(new android.app.ActivityManager.TaskDescription(
                name, yeat ? R.drawable.yeat_photo : R.mipmap.ic_launcher, Theme.page));
        }
    }

    private void setYeatFy(boolean enabled) {
        var manager = getPackageManager();
        var onlyFy = new ComponentName(getPackageName(), MainActivity.class.getPackage().getName() + ".OnlyFyLauncher");
        var yeatFy = new ComponentName(getPackageName(), MainActivity.class.getPackage().getName() + ".YeatFyLauncher");
        var stateOn = android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_ENABLED;
        var stateOff = android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED;
        var keepProcess = android.content.pm.PackageManager.DONT_KILL_APP;
        if (Build.VERSION.SDK_INT >= 33) {
            manager.setComponentEnabledSettings(java.util.List.of(
                new android.content.pm.PackageManager.ComponentEnabledSetting(onlyFy, enabled ? stateOff : stateOn, keepProcess),
                new android.content.pm.PackageManager.ComponentEnabledSetting(yeatFy, enabled ? stateOn : stateOff, keepProcess)));
        } else {
            manager.setComponentEnabledSetting(enabled ? yeatFy : onlyFy, stateOn, keepProcess);
            manager.setComponentEnabledSetting(enabled ? onlyFy : yeatFy, stateOff, keepProcess);
        }
        getSharedPreferences("onlyfy", MODE_PRIVATE).edit().putBoolean(FyApp.YEAT_FY, enabled).apply();
        applyBranding(enabled);
        PlayerWidget.refresh(app);
    }

    private boolean webPageVisible() {
        return !waitingForHome && app.navigationStarted && app.phonePageReady && viewComposited && app.error == null;
    }

    private void activatePhoneBrowser() {
        if (!foreground || !viewAttached || !app.session.isOpen()) return;
        app.session.setActive(true);
        app.session.setFocused(!showingOptions());
        if (app.navigationStarted) app.runtime.getWebExtensionController().setTabActive(app.session, true);
    }

    private void watchStartup(long delay) {
        ui.removeCallbacks(startupWatchdog);
        if (foreground && !webPageVisible()) ui.postDelayed(startupWatchdog, delay);
    }

    void checkStartup() {
        // An error page is already waiting for its next try.
        if (!foreground || isFinishing() || webPageVisible() || app.pageFailed) return;
        // The content script can miss a web layout variant or be late. A page
        // that can be seen, or that already plays, must not stay hidden.
        if (app.navigationStarted && viewComposited && app.error==null && !loadFailed && (app.pagePainted || app.playing)) {
            app.phonePageReady=true;
            showStartupState();
            return;
        }
        if (app.navigationStarted && !app.playing && !startupRetried) {
            startupRetried = true;
            reloadBrowser("nothing showed on the screen in time");
        } else {
            startupSlow = true;
            showStartupState();
            // Playing music rules out a reload, but the view can be attached again.
            if (app.playing && viewAttached && !viewComposited) {
                view.releaseSession();
                view.setSession(app.session);
                activatePhoneBrowser();
                watchStartup(LOAD_WAIT_MS);
            }
        }
    }

    /** A page that failed without a connection loads again when the connection is back. */
    private void watchNetwork(boolean watch) {
        var manager = getSystemService(android.net.ConnectivityManager.class);
        try {
            if (networkBack != null) manager.unregisterNetworkCallback(networkBack);
            networkBack = null;
            if (!watch) return;
            networkBack = new android.net.ConnectivityManager.NetworkCallback() {
                @Override public void onAvailable(android.net.Network network) {
                    ui.postDelayed(() -> {
                        if (!foreground || !loadFailed || !startupSlow || app.playing || webPageVisible()) return;
                        startupRetried = false;
                        reloadBrowser("the connection is back");
                    }, 1500L);
                }
            };
            manager.registerDefaultNetworkCallback(networkBack);
        } catch (RuntimeException error) {
            networkBack = null;
            EventLog.w("OnlyFy", "Cannot watch the connection",error);
        }
    }

    /** False while OnlyFy is not in front. */
    boolean retryFailedPage() {
        if (!foreground || isFinishing()) return false;
        reloadBrowser("the page failed to load");
        return true;
    }

    /** False when the phone does not show the page, and the page has to load without it. */
    boolean reloadForMusic() {
        if (!foreground || !phoneVisible || isFinishing() || isDestroyed()) return false;
        reloadBrowser("the music had stopped by itself");
        return true;
    }

    /** The reason goes in the log: a page that loads again for no visible reason is hard to explain later. */
    private void reloadBrowser(String why) {
        EventLog.i("OnlyFy", "Reload: " + why);
        app.pageStarted();
        startupSlow = false;
        startupPageProgress=-1;
        documentLoaded=false;
        app.phonePageReady = false;
        app.pagePainted = false;
        missedWebProbes = 0;
        webProbe = 0;
        if (viewAttached && !viewComposited) {
            view.releaseSession();
            view.setSession(app.session);
        }
        if (!app.session.isOpen()) {
            app.session.open(app.runtime);
            String url = lastWebDocument != null ? lastWebDocument : app.lastSpotifyNavigation;
            app.openSpotifyLink(url != null ? url : "https://open.spotify.com/");
        } else {
            app.session.reload();
        }
        activatePhoneBrowser();
        showStartupState();
        watchStartup(LOAD_WAIT_MS);
    }

    private void recoverClosedBrowser() {
        app.browserProcessStopped();
        app.phonePageReady = false;
        app.pagePainted = false;
        viewComposited = false;
        startupPageProgress=-1;
        startupSlow = true;
        showStartupState();
        if (foreground && !startupRetried) {
            startupRetried = true;
            ui.post(() -> {
                if (foreground && !app.closing && !app.session.isOpen()) reloadBrowser("the browser had stopped");
            });
        }
    }

    private void checkWebView() {
        if (!foreground || app.closing) return;
        webProbe = webPageVisible() && !showingOptions() ? app.phoneUi.probe(false) : 0;
        if (webProbe != 0) ui.postDelayed(webProbeTimeout, 3500L);
        ui.postDelayed(webMonitor, 15_000L);
    }

    private void checkWebProbe() {
        if (!foreground || webProbe == 0 || !webPageVisible()) return;
        if (app.phoneUi.responded(webProbe)) {
            missedWebProbes = 0;
        } else {
            activatePhoneBrowser();
            if (++missedWebProbes >= 2 && !app.playing && !startupRetried && !showingOptions()) {
                startupRetried = true;
                reloadBrowser("the page did not answer");
            }
        }
        webProbe = 0;
    }

    private long lastIdlePlaybackRecovery;

    boolean recoverIdlePlayback() {
        long now = android.os.SystemClock.elapsedRealtime();
        if (!foreground || !webPageVisible() || showingOptions() || !hasWindowFocus() ||
                isFinishing() || isDestroyed() || app.playing || app.carRequested ||
                (lastIdlePlaybackRecovery != 0 && now - lastIdlePlaybackRecovery < 60_000L)) return false;
        lastIdlePlaybackRecovery = now;
        ui.post(() -> reloadBrowser("play was asked for on an idle page"));
        return true;
    }

    private void reloadSilentPlayer() { reloadBrowser("asked for after playback did not start"); }

    void offerPlaybackRecovery() {
        if(!foreground||!webPageVisible()||showingOptions()||isFinishing()||isDestroyed()||
            !hasWindowFocus()||playbackRecovery!=null&&playbackRecovery.isShowing())return;
        playbackRecovery=new OnlyFyDialog.Builder(this).setTitle("Playback didn’t start")
            .setMessage("You can reload the player and try again. Your sign-in is kept.")
            .setPositiveButton("Reload player",(dialog,which)->reloadSilentPlayer())
            .setNegativeButton("Cancel",null).show();
    }

    void showStartupState() {
        if (startup == null) return;
        boolean loaded=webPageVisible();
        startup.setVisibility(loaded ? View.GONE : View.VISIBLE);
        if(loaded) {
            if(foreground && isPhoneDisplay())
                updates.finishStartup(!showing(linkSetupDialog) && !showing(nearbyDialog) && !showing(autostartDialog));
            return;
        }

        boolean retry=app.error!=null&&!app.loading || (startupSlow||app.pageFailed)&&app.navigationStarted&&!app.playing;
        startup.setClickable(retry);
        startup.setFocusable(retry);
        boolean finishingPage=documentLoaded||startupPageProgress>=100;
        boolean waiting=app.error==null&&!startupSlow;
        startupProgress.setIndeterminate(waiting&&(startupPageProgress<0||finishingPage));
        if(!startupProgress.isIndeterminate())
            startupProgress.setProgress(Math.max(0,startupPageProgress));
        String status=Texts.t(app.error!=null?app.error:app.pageFailed?"Spotify isn’t responding. Trying again…":startupSlow?"Spotify is taking longer to load.":
            !app.navigationStarted?"Starting OnlyFy…":finishingPage?"Getting the player ready…":"Loading Spotify…");
        if(retry)status += "\n" + Texts.t("Tap to retry");
        if(!android.text.TextUtils.equals(startupStatus.getText(),status))startupStatus.setText(status);
    }

    private void retryStartup() {
        if(app.error!=null&&!app.loading) {
            startupSlow=false;
            startupRetried=false;
            startupPageProgress=-1;
            app.installExtensions();
            showStartupState();
            watchStartup(LOAD_WAIT_MS);
        } else if((startupSlow||app.pageFailed)&&app.navigationStarted&&!app.playing) {
            reloadBrowser("asked for on the loading screen");
        }
    }

    @Override protected void onNewIntent(Intent intent) { super.onNewIntent(intent); setIntent(intent); handleIntent(intent); }
    private void handleIntent(Intent intent) {
        if (intent == null) return;
        if (Intent.ACTION_VIEW.equals(intent.getAction())) {
            String target = SpotifyLink.webUrl(intent.getDataString());
            if (target != null) {
                closeMenus();
                if (fullscreen) app.session.exitFullScreen();
                app.followLink(target);
            }
            // Consume the launch link so recreation or a launcher tap cannot replay it.
            intent.setData(null);
        }
        if ("app.onlyfy.SETTINGS".equals(intent.getAction())) root.post(this::settings);
        if ("app.onlyfy.HOME".equals(intent.getAction())) openPage("/");
        if ("app.onlyfy.SEARCH".equals(intent.getAction())) {
            closeMenus();
            if (fullscreen) app.session.exitFullScreen();
            if (!app.phoneUi.openSearch(app.phonePageReady)) app.openSpotifyLink("https://open.spotify.com/search");
        }
        if ("app.onlyfy.LIKED".equals(intent.getAction())) openPage("/collection/tracks");
        if ("app.onlyfy.LIBRARY".equals(intent.getAction())) { closeMenus(); app.phoneUi.openLibrary(); }
        if ("app.onlyfy.PLAY".equals(intent.getAction()) && !app.playing) {
            // The same way as from a widget: it also starts a player that has no song yet.
            try { startForegroundService(new Intent(this, PlaybackService.class).setAction("play")); }
            catch (RuntimeException error) { EventLog.w("OnlyFy", "Playback service start restricted", error); }
        }
        intent.setAction(Intent.ACTION_MAIN);
    }

    private void openPage(String path) {
        closeMenus();
        if (fullscreen) app.session.exitFullScreen();
        if (!app.phonePageReady || !app.phoneUi.openPage(path)) app.openSpotifyLink("https://open.spotify.com" + path);
    }

    /** Whatever is open over the page, when something else asks for a place in it. */
    private void closeMenus() {
        closeOptions();
        optionsBack = null;
        // The page waits for this menu's answer, so it closes as with Done.
        if (onlyFySettingsDialog != null) onlyFySettingsDialog.dismiss();
        for (AlertDialog menu : new AlertDialog[]{moreSettingsDialog, openedDialog, problemDialog, linkSetupDialog, nearbyDialog, autostartDialog, conflictDialog, playbackRecovery})
            dismissSilently(menu);
    }

    private static final long[] KEYBOARD_WAITS = {0, 200, 500, 1_000, 2_000};
    private int keyboardAsked;
    /** The page put the cursor in a field by itself, for which the browser opens no keyboard. */
    void showKeyboard() {
        int asked = ++keyboardAsked;
        view.requestFocus();
        activatePhoneBrowser();
        // The keyboard only opens once the browser has told Android about the field.
        for (long wait : KEYBOARD_WAITS) ui.postDelayed(() -> {
            if (asked != keyboardAsked || !foreground || keyboardShown()) return;
            getSystemService(android.view.inputmethod.InputMethodManager.class).showSoftInput(view, 0);
        }, wait);
    }

    boolean keyboardShown() {
        android.view.WindowInsets insets = root.getRootWindowInsets();
        if (insets == null) return false;
        if (Build.VERSION.SDK_INT >= 30) return insets.isVisible(android.view.WindowInsets.Type.ime());
        return insets.getSystemWindowInsetBottom() > dp(120);
    }

    /** The parts that stay; menus take the colors when they open. */
    void themeChanged() {
        for (View part : new View[]{root, view, startup}) part.setBackgroundColor(Theme.page);
        startupProgress.setProgressTintList(android.content.res.ColorStateList.valueOf(Theme.accent));
        startupProgress.setIndeterminateTintList(android.content.res.ColorStateList.valueOf(Theme.accent));
        useThemeInWindow();
        app.phoneUi.sendTheme();
    }

    private void useThemeInWindow() {
        getWindow().setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(Theme.page));
        getWindow().setStatusBarColor(Theme.page);
        getWindow().setNavigationBarColor(Theme.page);
    }

    private void styleSettingsButton(Button button, boolean primary) {
        OnlyFyDialog.button(button,primary);
    }
    private void styleSettingsSwitch(Switch toggle) {
        toggle.setTextColor(Color.WHITE);
        toggle.setTextSize(16);
        toggle.setPadding(dp(12), dp(6), dp(12), dp(6));
        toggle.setBackground(OnlyFyDialog.shape(this,Theme.secondary,Theme.secondaryBorder,14));
        toggle.setThumbTintList(new android.content.res.ColorStateList(
            new int[][]{new int[]{android.R.attr.state_checked}, new int[]{}},
            new int[]{Theme.accent, 0xffb0b7c0}));
    }
    private void addSettingsRow(LinearLayout content, View row) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1,-2);
        lp.bottomMargin = dp(10);
        content.addView(row, lp);
    }

    /** Leaving this menu goes back to the one it was opened from, unless a button in it leads elsewhere. */
    private void goesBack(AlertDialog menu, Runnable back) {
        openedDialog = menu;
        for (int which : new int[]{AlertDialog.BUTTON_POSITIVE, AlertDialog.BUTTON_NEGATIVE}) {
            Button button = menu.getButton(which);
            String text = button == null ? "" : button.getText().toString();
            if (text.equals(Texts.t("Close")) || text.equals(Texts.t("Done"))) button.setText(Texts.t("Back"));
        }
        menu.setOnDismissListener(closed -> { if (!isFinishing() && !isDestroyed()) back.run(); });
    }

    /** A button that leads out of the menus. */
    private static android.content.DialogInterface.OnClickListener leaves(Runnable action) {
        return (menu, which) -> {
            ((AlertDialog)menu).setOnDismissListener(null);
            action.run();
        };
    }

    /** Native settings sheet, shared with the web account menu via its prompt bridge. */
    AlertDialog showOnlyFySettings(boolean mobile, java.util.function.Consumer<Boolean> applied) {
        if (onlyFySettingsDialog != null && onlyFySettingsDialog.isShowing()) {
            applied.accept(mobile);
            return onlyFySettingsDialog;
        }
        AlertDialog[] menu = new AlertDialog[1];
        boolean[] chosen = {mobile};
        // The page has had its answer by the time this menu comes back, so it is told of a later change.
        Runnable back = () -> showOnlyFySettings(chosen[0],wanted -> { if (wanted != chosen[0]) app.phoneUi.changeLayout(wanted); });
        java.util.function.Function<Runnable,Runnable> leave = action -> () -> { menu[0].dismiss(); ui.post(action); };
        java.util.function.Function<java.util.function.Supplier<AlertDialog>,Runnable> open = next -> leave.apply(() -> goesBack(next.get(),back));
        SettingsList list = new SettingsList(this);
        UpdateInfo update = updates.waiting();
        if (update != null) {
            list.group(null);
            list.entry(R.drawable.ic_settings_download, "Update available", Texts.t("Version %s", update.versionName),
                "onlyfy-update", leave.apply(() -> updates.offer(update,true)));
        }
        list.group(null);
        Switch layout = list.toggle(R.drawable.ic_settings_phone, "Mobile layout", "Fit Spotify to the phone\u2019s screen", "onlyfy-layout", mobile);
        list.entry(R.drawable.ic_settings_car, "Android Auto", "List size, and closing after a drive", "onlyfy-android-auto", open.apply(this::androidAutoSettings));
        list.entry(R.drawable.ic_settings_link, "Configure links", "Open Spotify links in OnlyFy", "onlyfy-links", open.apply(() -> { openLinkSettings(); return linkSetupDialog; }));
        list.group(null);
        list.entry(R.drawable.ic_settings_news, "What's new", "What every version added", "onlyfy-whats-new", open.apply(this::whatsNew));
        list.entry(R.drawable.ic_settings_more, "More settings", "Updates, playback, look and tools", "onlyfy-more", leave.apply(() -> settings(back,0)));
        list.entry(R.drawable.ic_settings_report, "Report a problem", "Tell us what went wrong", "onlyfy-report", leave.apply(() -> reportProblem(back)));
        Button support = settingsButton("\u2665  Support OnlyFy on Ko-fi","onlyfy-kofi",true);
        support.setContentDescription(Texts.t("Support OnlyFy on Ko-fi"));
        support.setOnClickListener(v -> { menu[0].dismiss(); openExternal(KOFI); });
        list.add(support);
        Button github = settingsButton("OnlyFy GitHub","onlyfy-github",false);
        github.setOnClickListener(v -> { menu[0].dismiss(); openExternal(GITHUB); });
        Button projects = settingsButton("Other projects","onlyfy-projects",false);
        projects.setOnClickListener(v -> { menu[0].dismiss(); openExternal(PROJECTS); });
        list.add(sideBySide(github,projects));
        AlertDialog dialog = menu[0] = new OnlyFyDialog.Builder(this).setTitle("OnlyFy settings")
            .setSubtitle(Texts.t("Version %s", installedVersion())).setView(list.view()).setPositiveButton("Done",null).create();
        dialog.setOnDismissListener(d -> {
            onlyFySettingsDialog=null;
            chosen[0] = layout.isChecked();
            // The page saves the layout and reloads once, when the menu closes.
            applied.accept(layout.isChecked());
        });
        onlyFySettingsDialog=dialog;
        dialog.show();
        return dialog;
    }

    private Switch settingsSwitch(String text, String tag, boolean checked) {
        Switch toggle = new Switch(this);
        toggle.setText(Texts.t(text));
        toggle.setTag(tag);
        toggle.setChecked(checked);
        toggle.setMinHeight(dp(56));
        styleSettingsSwitch(toggle);
        return toggle;
    }

    private Button settingsButton(String text, String tag, boolean primary) {
        Button button = new Button(this);
        button.setText(Texts.t(text));
        button.setAllCaps(false);
        button.setTag(tag);
        button.setMinHeight(dp(48));
        styleSettingsButton(button,primary);
        return button;
    }

    /** Two buttons of the same width in one row; a long text gets smaller instead of taking a second line. */
    private LinearLayout sideBySide(Button first, Button second) {
        LinearLayout row = new LinearLayout(this);
        for (Button button : new Button[]{first, second}) {
            button.setMaxLines(1);
            button.setPadding(dp(8),0,dp(8),0);
            button.setAutoSizeTextTypeUniformWithConfiguration(9,14,1,android.util.TypedValue.COMPLEX_UNIT_SP);
            LinearLayout.LayoutParams place = new LinearLayout.LayoutParams(0,dp(48),1);
            if (button == second) place.setMarginStart(dp(8));
            row.addView(button,place);
        }
        return row;
    }

    private static String listSizeText(int size) {
        return size == CatalogPagination.WHOLE_LIST ? Texts.t("Infinite (whole list)") : Texts.t("%s songs per page", size);
    }

    AlertDialog androidAutoSettings() {
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(20),dp(12),dp(20),dp(8));
        // First, since nothing below helps while the phone does not let OnlyFy start.
        LinearLayout notice = new LinearLayout(this);
        notice.setTag("onlyfy-autostart-notice");
        notice.setOrientation(LinearLayout.VERTICAL);
        notice.setPadding(dp(12),dp(10),dp(12),dp(12));
        notice.setBackground(OnlyFyDialog.shape(this,Theme.secondary,Theme.accent,14));
        TextView reason = settingsText("Autostart is off for OnlyFy, so this phone can stop it from opening in the car. On the next page, switch on Autostart for OnlyFy.");
        reason.setPadding(0,0,0,dp(10));
        notice.addView(reason,new LinearLayout.LayoutParams(-1,-2));
        Button turnOn = settingsButton("Turn on Autostart","onlyfy-autostart",true);
        turnOn.setOnClickListener(button -> openAutostart());
        notice.addView(turnOn,new LinearLayout.LayoutParams(-1,-2));
        addSettingsRow(content,notice);
        autostartNotice = notice;
        showAutostart();
        bluetoothSwitch = settingsSwitch("Wake up with your car’s Bluetooth","onlyfy-bluetooth-wake",app.bluetoothWake());
        bluetoothSwitch.setOnCheckedChangeListener((button, checked) -> {
            if (checked == app.bluetoothWake()) return; // Only shows what Android answered.
            app.saveBluetoothWake(checked);
            if (checked && !app.nearbyAllowed()) askNearby(NEARBY_FROM_SETTINGS);
        });
        addSettingsRow(content,bluetoothSwitch);
        Switch sleepAfterCar = settingsSwitch("Sleep when Android Auto ends","onlyfy-sleep-after-car",app.sleepAfterCar());
        Switch closeAfterCar = settingsSwitch("Close app when Android Auto ends","onlyfy-close-after-car",app.closeAfterCar());
        // One or the other, or neither.
        sleepAfterCar.setOnCheckedChangeListener((button, checked) -> { app.saveSleepAfterCar(checked); if (checked) closeAfterCar.setChecked(false); });
        closeAfterCar.setOnCheckedChangeListener((button, checked) -> {
            app.saveCloseAfterCar(checked);
            if (!checked) return;
            sleepAfterCar.setChecked(false);
            // Without it, nothing may start OnlyFy again for the next drive.
            if (app.autostartOff.getAsBoolean()) explainAutostart(Texts.t("After it closes, OnlyFy has to start again for every drive."));
        });
        addSettingsRow(content,sleepAfterCar);
        addSettingsRow(content,closeAfterCar);
        TextView sizeLabel = new TextView(this);
        sizeLabel.setTag("onlyfy-list-size-text");
        sizeLabel.setTextColor(Color.WHITE);
        sizeLabel.setTextSize(16);
        sizeLabel.setPadding(dp(4),dp(6),dp(4),0);
        sizeLabel.setText(Texts.t("List size: %s", listSizeText(app.carListSize())));
        content.addView(sizeLabel,new LinearLayout.LayoutParams(-1,-2));
        SeekBar size = new SeekBar(this);
        size.setTag("onlyfy-list-size");
        size.setContentDescription(Texts.t("List size"));
        size.setMax(CatalogPagination.LAST_POSITION);
        size.setProgress(CatalogPagination.positionOf(app.carListSize()));
        size.setMinimumHeight(dp(48));
        size.setProgressTintList(android.content.res.ColorStateList.valueOf(Theme.accent));
        size.setThumbTintList(android.content.res.ColorStateList.valueOf(Theme.accent));
        if (Build.VERSION.SDK_INT >= 30) size.setStateDescription(listSizeText(app.carListSize()));
        size.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int position, boolean fromUser) {
                int songs = CatalogPagination.sizeAt(position);
                app.saveCarListSize(songs);
                sizeLabel.setText(Texts.t("List size: %s", listSizeText(songs)));
                if (Build.VERSION.SDK_INT >= 30) bar.setStateDescription(listSizeText(songs));
            }
            @Override public void onStartTrackingTouch(SeekBar bar) {}
            @Override public void onStopTrackingTouch(SeekBar bar) {}
        });
        addSettingsRow(content,size);
        TextView help = new TextView(this);
        help.setText(Texts.t("List size is how many songs load before a playlist or album opens in the car. Infinite loads every song before the list opens. A new size is used the next time you open a list.\n\nWhen Close app is on, OnlyFy closes and its player goes away shortly after you leave the car.\n\nSign in to Spotify in OnlyFy on your phone while parked. In Android Auto, use Home, Library and Queue, or tap the search icon to find music. Open Now Playing for artwork and playback controls, including Shuffle and Loop when your car supports them. The phone app can stay closed while you use OnlyFy in Android Auto."));
        help.append("\n\n" + Texts.t("The rest of the songs join the same page a little later."));
        help.append("\n\n" + Texts.t("Allow Nearby devices, so that OnlyFy wakes up when your car’s Bluetooth connects and is ready for Android Auto. OnlyFy does not search for devices."));
        help.append("\n\n" + Texts.t("With Sleep, the music stops and OnlyFy leaves the screen after a drive, but it stays ready and starts fast the next time. Close app ends it completely: it uses no battery, but starts slower. With both off, OnlyFy stays open."));
        help.setTextColor(0xffaeb9c4);
        help.setTextSize(15);
        help.setPadding(dp(4),dp(6),dp(4),dp(4));
        content.addView(help,new LinearLayout.LayoutParams(-1,-2));
        // The last thing in the list: OnlyFy should start without it.
        Button battery = settingsButton("If OnlyFy still doesn’t start","onlyfy-battery",false);
        battery.setOnClickListener(button -> batteryHelp());
        addSettingsRow(content,battery);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(content);
        return new OnlyFyDialog.Builder(this).setTitle("Android Auto").setView(scroll).setPositiveButton("Close",null).show();
    }

    /** Reads the recent errors first: a pop-up that fills in later would jump. */
    private void reportProblem(Runnable back) {
        new Thread(() -> {
            String errors = ProblemReport.recentErrors();
            ui.post(() -> {
                if (!isFinishing() && !isDestroyed()) goesBack(showProblemReport(errors),back);
            });
        },"onlyfy-report").start();
    }

    AlertDialog showProblemReport(String errors) {
        if (problemDialog != null && problemDialog.isShowing()) return problemDialog;
        String version = installedVersion();
        String details = ProblemReport.details(app,version,updates.betaUpdatesEnabled(),errors);
        EditText description = new EditText(this);
        description.setTag("onlyfy-report-text");
        description.setHint(Texts.t("What went wrong, and what were you doing?"));
        description.setHintTextColor(0xffaeb9c4);
        description.setTextColor(Color.WHITE);
        description.setTextSize(16);
        description.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE |
            android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        description.setGravity(Gravity.TOP | Gravity.START);
        description.setMinLines(3);
        description.setMaxLines(6);
        description.setPadding(dp(12),dp(10),dp(12),dp(10));
        description.setBackground(OnlyFyDialog.shape(this,Theme.secondary,Theme.secondaryBorder,14));
        SettingsList list = new SettingsList(this);
        list.add(description);
        ((LinearLayout.LayoutParams)description.getLayoutParams()).bottomMargin = dp(14);
        AlertDialog[] menu = new AlertDialog[1];
        java.util.function.Function<Runnable,Runnable> leave = action -> () -> {
            menu[0].setOnDismissListener(null);
            menu[0].dismiss();
            action.run();
        };
        list.group(null);
        // First, because sharing and GitHub have a limit for the length of a text, and a file has none.
        list.entry(R.drawable.ic_settings_download, "Save to Downloads", "A .txt file with the whole log", "onlyfy-report-save",
            () -> saveReport(description.getText().toString(),version,errors));
        list.entry(R.drawable.ic_settings_share, "Share", "Send it with another app", "onlyfy-report-share",
            leave.apply(() -> startActivity(Intent.createChooser(new Intent(Intent.ACTION_SEND).setType("text/plain")
                .putExtra(Intent.EXTRA_SUBJECT,"Problem in OnlyFy " + version)
                .putExtra(Intent.EXTRA_TEXT,ProblemReport.text(description.getText().toString(),details)),Texts.t("Share report")))));
        list.entry(R.drawable.ic_settings_link, "Open GitHub", "Public, and needs a free account", "onlyfy-report-github",
            leave.apply(() -> openExternal(ProblemReport.issueUrl(description.getText().toString(),version,details))));
        list.group(null);
        TextView added = settingsText(details);
        added.setTag("onlyfy-report-details");
        added.setTextSize(13);
        added.setTextIsSelectable(true);
        added.setPadding(dp(14),dp(4),dp(14),dp(14));
        list.expands(R.drawable.ic_settings_info, "What is in the report", "Your phone, settings and the log", "onlyfy-report-show", added);
        problemDialog = menu[0] = new OnlyFyDialog.Builder(this).setTitle("Report a problem").setSubtitle("Nothing is sent until you choose where")
            .setView(list.view()).setPositiveButton("Close",null).show();
        return problemDialog;
    }

    private void saveReport(String description, String version, String errors) {
        String name = ProblemReport.fileName(version), about = ProblemReport.about(app,version,updates.betaUpdatesEnabled(),errors);
        new Thread(() -> {
            String text = ProblemReport.wholeText(description,about);
            if (android.os.Build.VERSION.SDK_INT >= 29) {
                writeReport(name,() -> ProblemReport.saveToDownloads(app,name,text));
                return;
            }
            // Before Android 10, the phone's own file picker asks where it goes.
            ui.post(() -> {
                if (isFinishing() || isDestroyed()) return;
                reportText = text;
                try {
                    startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                        .setType("text/plain").putExtra(Intent.EXTRA_TITLE,name),SAVE_REPORT);
                } catch (ActivityNotFoundException none) { reportSaved(name,none); }
            });
        },"onlyfy-report").start();
    }

    private interface Saving { void run() throws java.io.IOException; }

    private void writeReport(String name, Saving saving) {
        Exception problem = null;
        try { saving.run(); } catch (java.io.IOException | RuntimeException failed) { problem = failed; }
        Exception result = problem;
        ui.post(() -> reportSaved(name,result));
    }

    private void reportSaved(String name, Exception problem) {
        if (problem != null) EventLog.w("OnlyFy","The report was not saved",problem);
        if (isFinishing() || isDestroyed()) return;
        Toast.makeText(this,problem == null ? String.format(Texts.t("Report saved as %s"),name) : Texts.t("Couldn't save the report"),Toast.LENGTH_LONG).show();
    }

    @Override protected void onActivityResult(int from, int result, Intent data) {
        super.onActivityResult(from,result,data);
        if (from != SAVE_REPORT) return;
        String text = reportText;
        reportText = null;
        if (result != RESULT_OK || data == null || data.getData() == null || text == null) return;
        Uri file = data.getData();
        new Thread(() -> writeReport("OnlyFy-report.txt",() -> ProblemReport.write(app,file,text)),"onlyfy-report").start();
    }

    private TextView settingsText(String text) {
        TextView view = new TextView(this);
        view.setText(Texts.t(text));
        view.setTextColor(Theme.BODY);
        view.setTextSize(15);
        view.setLineSpacing(dp(3),1f);
        view.setPadding(dp(4),dp(2),dp(4),dp(2));
        return view;
    }

    AlertDialog whatsNew() {
        LinearLayout content = new LinearLayout(this);
        content.setTag("onlyfy-whats-new");
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(20),dp(4),dp(20),dp(8));
        ScrollView scroll = new ScrollView(this);
        scroll.addView(content);
        // One height from the start, so that the pop-up stays still when the list arrives.
        LinearLayout frame = new LinearLayout(this);
        frame.setOrientation(LinearLayout.VERTICAL);
        java.util.List<ReleaseNotes> saved = savedNotes();
        java.util.concurrent.atomic.AtomicReference<java.util.List<ReleaseNotes>> releases = new java.util.concurrent.atomic.AtomicReference<>(saved);
        boolean betas = updates.betaUpdatesEnabled();
        String installed = installedVersion();
        boolean[] beta = {betas && saved.stream().anyMatch(release -> release.beta() && release.version().equals(installed))};
        if (betas) {
            LinearLayout tabs = new LinearLayout(this);
            tabs.setPadding(dp(20),dp(4),dp(20),dp(8));
            Button stableTab = settingsButton("Stable","onlyfy-whats-new-stable",!beta[0]);
            Button betaTab = settingsButton("Betas","onlyfy-whats-new-betas",beta[0]);
            java.util.function.Consumer<Boolean> select = chosen -> {
                beta[0] = chosen;
                styleSettingsButton(stableTab,!chosen);
                styleSettingsButton(betaTab,chosen);
                stableTab.setSelected(!chosen);
                betaTab.setSelected(chosen);
                showWhatsNew(content,releases.get(),chosen);
                scroll.scrollTo(0,0);
            };
            stableTab.setSelected(!beta[0]);
            betaTab.setSelected(beta[0]);
            stableTab.setOnClickListener(v -> select.accept(false));
            betaTab.setOnClickListener(v -> select.accept(true));
            tabs.addView(stableTab,new LinearLayout.LayoutParams(0,-2,1));
            LinearLayout.LayoutParams second = new LinearLayout.LayoutParams(0,-2,1);
            second.setMarginStart(dp(8));
            tabs.addView(betaTab,second);
            frame.addView(tabs,new LinearLayout.LayoutParams(-1,-2));
        }
        frame.addView(scroll,new LinearLayout.LayoutParams(-1,Math.round(getResources().getDisplayMetrics().heightPixels*.5f)));
        AlertDialog dialog = new OnlyFyDialog.Builder(this).setTitle("What's new").setView(frame).setPositiveButton("Close",null).show();
        // The versions saved in the app show at once; GitHub only adds newer ones.
        showWhatsNew(content,saved,beta[0]);
        updates.releaseNotes(published -> {
            releases.set(ReleaseNotes.merged(saved,published));
            if (dialog.isShowing() && !releases.get().equals(saved)) showWhatsNew(content,releases.get(),beta[0]);
        });
        return dialog;
    }

    java.util.List<ReleaseNotes> savedNotes() {
        try (java.io.InputStream input = getAssets().open("whats-new.json"); java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            for (int count; (count = input.read(buffer)) != -1;) bytes.write(buffer,0,count);
            return ReleaseNotes.parse(bytes.toString("UTF-8"));
        } catch (java.io.IOException | org.json.JSONException error) {
            EventLog.w("OnlyFy", "Cannot read the saved release notes",error);
            return java.util.List.of();
        }
    }

    /** One tab: the stable versions, or the betas. */
    void showWhatsNew(LinearLayout content, java.util.List<ReleaseNotes> releases, boolean betas) {
        content.removeAllViews();
        String installed = installedVersion();
        for (ReleaseNotes release : ReleaseNotes.only(releases,betas)) {
            TextView name = settingsText(release.version() +
                (release.version().equals(installed) ? " · " + Texts.t("Installed") : ""));
            name.setTextColor(Color.WHITE);
            name.setTextSize(17);
            name.setTypeface(null,android.graphics.Typeface.BOLD);
            if (Build.VERSION.SDK_INT >= 28) name.setAccessibilityHeading(true);
            content.addView(name,new LinearLayout.LayoutParams(-1,-2));
            if (!release.date().isEmpty()) {
                TextView date = settingsText(java.time.LocalDate.parse(release.date())
                    .format(java.time.format.DateTimeFormatter.ofLocalizedDate(java.time.format.FormatStyle.MEDIUM).withLocale(Texts.locale())));
                date.setTextColor(0xffaeb9c4);
                date.setTextSize(13);
                content.addView(date,new LinearLayout.LayoutParams(-1,-2));
            }
            TextView text = settingsText(release.text());
            text.setPadding(dp(4),dp(2),dp(4),dp(14));
            content.addView(text,new LinearLayout.LayoutParams(-1,-2));
        }
        if (!updates.betaUpdatesEnabled()) addSettingsRow(content,settingsText("Betas get their own tab here when Beta updates is on."));
    }

    AlertDialog settings() { return settings(null,0); }

    /** More settings: where leaving it goes back to, if anywhere, and how far down its list to start. */
    private AlertDialog settings(Runnable back, int scrolled) {
        AlertDialog[] dialog = new AlertDialog[1];
        ScrollView[] rows = new ScrollView[1];
        java.util.function.Function<Runnable,Runnable> leave = action -> () -> {
            dialog[0].setOnDismissListener(null);
            dialog[0].dismiss();
            action.run();
        };
        java.util.function.Function<java.util.function.Supplier<AlertDialog>,Runnable> open = next -> leave.apply(() -> {
            int place = rows[0].getScrollY();
            goesBack(next.get(),() -> settings(back,place));
        });
        SettingsList list = new SettingsList(this);
        list.group("Updates");
        list.entry(R.drawable.ic_settings_download, "Check for updates", "Look for a new version now", "onlyfy-check", leave.apply(() -> ui.post(() -> updates.check(true))));
        Switch automatic = list.toggle(R.drawable.ic_settings_refresh, "Automatic check", "Look for updates when OnlyFy opens", "onlyfy-automatic", updates.automaticUpdatesEnabled());
        automatic.setOnCheckedChangeListener((button, checked) -> updates.setAutomaticUpdates(checked));
        Switch betas = list.toggle(R.drawable.ic_settings_beta, "Beta updates", "Get new things early, with more bugs", "onlyfy-beta-updates", updates.betaUpdatesEnabled());
        betas.setOnCheckedChangeListener((button, checked) -> updates.setBetaUpdates(checked));
        list.group("Playback");
        list.entry(R.drawable.ic_settings_background, "Background playback", "How music keeps playing", "onlyfy-background", open.apply(() -> new OnlyFyDialog.Builder(this).setTitle("Background playback")
            .setMessage("A silent media player appears on the lock screen and in the notification shade during playback. You can pause and resume there. Paused controls remain available until the session ends. Swiping OnlyFy away from Recents stops playback and closes the app.")
            .setPositiveButton("App settings", leaves(this::openAppSettings))
            .setNegativeButton("Close", null).show()));
        list.entry(R.drawable.ic_settings_equalizer, "Equalizer", "Ten bars and presets", "onlyfy-equalizer", open.apply(() -> EqualizerMenu.show(this, app.equalizer)));
        list.entry(R.drawable.ic_settings_audio, "Audio quality", "What the web player allows", "onlyfy-audio", open.apply(() -> new OnlyFyDialog.Builder(this).setTitle("Spotify audio quality")
            .setMessage("OnlyFy uses Spotify's web player. Spotify currently limits web playback to 128 kbps AAC on Free and 256 kbps AAC on Premium. The web player does not expose Spotify's 320 kbps Very High or Lossless options. Browser extensions cannot unlock a higher-quality source stream; an equalizer can only change the sound after decoding.")
            .setPositiveButton("Close", null).show()));
        list.entry(R.drawable.ic_settings_conflict, "Spotify app conflict", "If the Spotify app stops the music", "onlyfy-conflict", open.apply(() -> { showSpotifyConflict(); return conflictDialog; }));
        list.group("Look");
        int language = Texts.CODES.indexOf(Texts.chosen(this));
        list.entry(R.drawable.ic_settings_language, "Language", language < 0 ? "Same as Spotify" : Texts.NAMES.get(language), "onlyfy-language", open.apply(this::languageSettings));
        // These menus have the colors too, so they open again with the new ones.
        java.util.function.Consumer<Runnable> recolor = change -> leave.apply(() -> {
            int place = rows[0].getScrollY();
            change.run();
            themeChanged();
            settings(back,place);
        }).run();
        Switch black = list.toggle(R.drawable.ic_settings_black, "Black theme", "Full black, for OLED screens", "onlyfy-black", Theme.black());
        black.setOnCheckedChangeListener((button, checked) -> recolor.accept(() -> Theme.saveBlack(this,checked)));
        list.entry(R.drawable.ic_settings_color, "Accent color", Theme.NAMES[Theme.choice()], "onlyfy-accent", open.apply(this::colorSettings));
        Switch animation = list.toggle(R.drawable.ic_settings_animation, "Animations", "Movement in menus and the player", "onlyfy-animations", app.animations());
        animation.setOnCheckedChangeListener((button, checked) -> {
            app.saveAnimations(checked);
            app.phoneUi.sendAnimations();
            OnlyFyDialog.animate(dialog[0].getWindow());
        });
        Switch yeatFy = list.toggle(R.drawable.ic_settings_face, getString(R.string.yeatify_name), "Another name, icon and start screen", "onlyfy-yeat-fy", isYeatFy());
        yeatFy.setOnCheckedChangeListener((button,enabled) -> setYeatFy(enabled));
        list.group("Tools");
        Switch blocker = list.toggle(R.drawable.ic_settings_shield, "Ad blocker", "Turning it on or off reloads the player", "onlyfy-ad-blocker", app.adBlocker());
        blocker.setOnCheckedChangeListener((button, checked) -> app.saveAdBlocker(checked));
        list.entry(R.drawable.ic_settings_shield, "uBlock Origin settings", "The built-in blocker", "onlyfy-ublock", () -> {
            // It has no settings page while it is off.
            if (!app.adBlocker()) Toast.makeText(this, Texts.t("Turn on the ad blocker first."), Toast.LENGTH_SHORT).show();
            else leave.apply(() -> {
            int place = rows[0].getScrollY();
            optionsBack = () -> settings(back,place);
            if (app.ready) showExtension("ublock");
            else Toast.makeText(this, Texts.t("Still loading. Try again in a moment."), Toast.LENGTH_SHORT).show();
            }).run();
        });
        list.entry(R.drawable.ic_settings_storage, "Free up space", "Delete temporary files", "onlyfy-storage", leave.apply(() -> StorageMaintenance.manual(app, this)));
        list.entry(R.drawable.ic_settings_refresh, "Reload player", "If the page gets stuck", "onlyfy-reload", open.apply(() -> new OnlyFyDialog.Builder(this).setTitle("Reload player?")
            .setMessage("Reload the music page without closing OnlyFy. Playback may stop, but your sign-in is preserved.")
            .setPositiveButton("Reload", leaves(() -> { if (app.ready && app.session != null) { EventLog.i("OnlyFy", "Reload: asked for in settings"); app.session.reload(); } }))
            .setNegativeButton("Cancel",null).show()));
        list.entry(R.drawable.ic_settings_restore, "Restore defaults", "Put every setting back", "onlyfy-restore", open.apply(this::confirmRestore));
        list.entry(R.drawable.ic_settings_info, "About OnlyFy", "Version and licenses", "onlyfy-about", open.apply(() -> new OnlyFyDialog.Builder(this).setTitle("OnlyFy " + installedVersion())
            .setMessage("An independent Spotify web player for Android. Not affiliated with Spotify.\n\nGeckoView — Mozilla Public License 2.0\nuBlock Origin — GPLv3\n\nProtected Spotify playback uses the phone's Widevine DRM support. This app does not unlock Premium, offline downloads or bypass Spotify account restrictions.\n\nOnlyFy checks for updates on launch when enabled and asks before downloading. Manual checks are always available. Turn on Beta updates in More settings to also check prereleases. Installation is confirmed by Android. uBlock filter lists update through uBlock itself. Source and license notices are provided with this app.")
            .setPositiveButton("Close", null).show()));
        AlertDialog menu = moreSettingsDialog = dialog[0] = new OnlyFyDialog.Builder(this).setTitle("More settings")
            .setSubtitle("OnlyFy " + installedVersion()).setView(rows[0] = list.view()).setPositiveButton("Done",null).create();
        menu.show();
        if (back != null) goesBack(menu,back);
        // Back in the list where it was left, before it is first drawn.
        if (scrolled > 0) rows[0].getViewTreeObserver().addOnPreDrawListener(new android.view.ViewTreeObserver.OnPreDrawListener() {
            @Override public boolean onPreDraw() {
                rows[0].getViewTreeObserver().removeOnPreDrawListener(this);
                rows[0].scrollTo(0,scrolled);
                return true;
            }
        });
        return menu;
    }


    AlertDialog confirmRestore() {
        String message = Texts.t("All settings of OnlyFy go back to how they were when it was installed, such as the layout, colors, language, equalizer and Android Auto. You stay signed in to Spotify, and uBlock Origin keeps its own settings.");
        if (updates.betaUpdatesEnabled()) message += "\n\n" + Texts.t("Beta updates will stay on. To go back to the normal version, uninstall OnlyFy and install a stable release.");
        return new OnlyFyDialog.Builder(this).setTitle("Restore all defaults?").setMessage(message)
            .setPositiveButton("Restore", leaves(this::restoreDefaults))
            .setNegativeButton("Cancel",null).show();
    }

    // Not choices of the person, except beta updates: an installed beta has no normal version to go back to.
    private static final java.util.Set<String> KEPT = java.util.Set.of("betaUpdates", "updateOfferWithBeta", "updateOfferStable",
        "spotify_language", "spotify_conflict_notice_shown", LINK_SETUP_SHOWN, NEARBY_ASKED, AUTOSTART_ASKED);

    void restoreDefaults() {
        if (isYeatFy()) setYeatFy(false);
        android.content.SharedPreferences prefs = getSharedPreferences("onlyfy", MODE_PRIVATE);
        boolean checked = updates.automaticUpdatesEnabled();
        app.saveAdBlocker(true);
        app.saveBluetoothWake(true);
        android.content.SharedPreferences.Editor edit = prefs.edit();
        for (String name : prefs.getAll().keySet()) if (!KEPT.contains(name)) edit.remove(name);
        edit.apply();
        if (!checked) updates.setAutomaticUpdates(true);
        app.equalizer.reload();
        Theme.load(this);
        themeChanged();
        app.phoneUi.sendAnimations();
        app.phoneUi.sendSleepTimer();
        if (Texts.load(this)) app.languageChanged();
        // Last, since the page loads again when its layout changes.
        app.phoneUi.changeLayout(true);
        Toast.makeText(this, Texts.t("All settings are back to their defaults"), Toast.LENGTH_LONG).show();
    }

    /** Each color beside its name. */
    AlertDialog colorSettings() {
        String[] names = new String[Theme.NAMES.length];
        for (int i = 0; i < names.length; i++) names[i] = Texts.t(Theme.NAMES[i]);
        android.widget.ArrayAdapter<String> colors = new android.widget.ArrayAdapter<>(this, android.R.layout.simple_list_item_single_choice, names) {
            @Override public View getView(int position, View old, android.view.ViewGroup parent) {
                TextView row = (TextView)super.getView(position, old, parent);
                row.setTextColor(Color.WHITE);
                android.graphics.drawable.GradientDrawable dot = OnlyFyDialog.shape(MainActivity.this, Theme.swatch(position), 0x40ffffff, 14);
                dot.setSize(dp(28), dp(28));
                row.setCompoundDrawablesRelativeWithIntrinsicBounds(dot, null, row.getCompoundDrawablesRelative()[2], null);
                row.setCompoundDrawablePadding(dp(16));
                return row;
            }
        };
        AlertDialog dialog = new OnlyFyDialog.Builder(this).setTitle("Accent color")
            .setSingleChoiceItems(colors, Theme.choice(), (choice,which) -> {
                Theme.saveChoice(this,which);
                themeChanged();
                choice.dismiss();
            }).setNegativeButton("Cancel",null).create();
        dialog.show();
        return dialog;
    }

    AlertDialog languageSettings() {
        java.util.ArrayList<String> names = new java.util.ArrayList<>(Texts.NAMES);
        names.add(0, Texts.t("Same as Spotify"));
        AlertDialog dialog = new OnlyFyDialog.Builder(this).setTitle("Language")
            .setSingleChoiceItems(names.toArray(new String[0]), Texts.CODES.indexOf(Texts.chosen(this)) + 1, (choice,which) -> {
                choice.dismiss();
                if (Texts.choose(this, which == 0 ? Texts.SAME_AS_SPOTIFY : Texts.CODES.get(which - 1))) app.languageChanged();
            }).setNegativeButton("Cancel",null).create();
        dialog.show();
        return dialog;
    }

    void languageChanged() {
        startupProgress.setContentDescription(Texts.t("Spotify page loading progress"));
        updateMiniPlayer();
        showStartupState();
    }

    private boolean spotifyInstalled() {
        try {
            getPackageManager().getPackageInfo("com.spotify.music", 0);
            return true;
        } catch (PackageManager.NameNotFoundException notInstalled) {
            return false;
        }
    }

    /** Explains the conflict first. Without the Spotify app, its settings screen would close at once. */
    void showSpotifyConflict() {
        OnlyFyDialog.Builder dialog = new OnlyFyDialog.Builder(this).setTitle("Spotify app conflict");
        if (!spotifyInstalled())
            conflictDialog = dialog.setMessage("The official Spotify app is not installed on this phone, so it cannot interrupt OnlyFy. There is nothing to fix.")
                .setPositiveButton("Close", null).show();
        else
            conflictDialog = dialog.setMessage("The official Spotify app is installed. If it is open in the background, it can take over playback and stop the music in OnlyFy.\n\nTo stop it, open its settings, tap Force stop, then return to OnlyFy. Android does not let OnlyFy do this for you.")
                .setPositiveButton("Open Spotify app settings", leaves(this::openSpotifyAppSettings))
                .setNegativeButton("Close", null).show();
    }

    void showSpotifyConflictWarning() {
        if (isFinishing() || isDestroyed() || !phoneVisible) return;
        android.content.SharedPreferences prefs = getSharedPreferences("onlyfy", MODE_PRIVATE);
        if (prefs.getBoolean("spotify_conflict_notice_shown", false)) return;
        if (!spotifyInstalled()) return;
        prefs.edit().putBoolean("spotify_conflict_notice_shown", true).apply();
        new OnlyFyDialog.Builder(this)
            .setTitle("Spotify app may interrupt playback")
            .setMessage("The official Spotify app is installed. If it is open in the background, it may compete with OnlyFy for audio playback. Android does not allow OnlyFy to force-stop another app automatically. If playback stops, open Spotify's App info and tap Force stop, then return to OnlyFy.")
            .setPositiveButton("Open Spotify app settings", (d, w) -> openSpotifyAppSettings())
            .setNegativeButton("Not now", null)
            .show();
    }

    private boolean spotifyLinksEnabled() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return false;
        try {
            android.content.pm.verify.domain.DomainVerificationManager manager =
                getSystemService(android.content.pm.verify.domain.DomainVerificationManager.class);
            if (manager == null) return false;
            android.content.pm.verify.domain.DomainVerificationUserState state =
                manager.getDomainVerificationUserState(getPackageName());
            if (state == null || !state.isLinkHandlingAllowed()) return false;
            for (String host : new String[] {"open.spotify.com", "spotify.link", "spotify.app.link"}) {
                Integer status = state.getHostToStateMap().get(host);
                if (status == null || status == android.content.pm.verify.domain.DomainVerificationUserState.DOMAIN_STATE_NONE)
                    return false;
            }
            return true;
        } catch (PackageManager.NameNotFoundException | RuntimeException e) {
            return false;
        }
    }

    void maybePromptSpotifyLinks() {
        if (isFinishing() || isDestroyed()) return;
        android.content.SharedPreferences prefs = getSharedPreferences("onlyfy", MODE_PRIVATE);
        if (prefs.getBoolean(LINK_SETUP_SHOWN, false)) return;
        if (!spotifyLinksEnabled()) {
            openLinkSettings();
            // One question after the other. Someone who goes to the settings gets it when they come back.
            linkSetupDialog.setOnDismissListener(closed -> ui.postDelayed(this::maybeAskNearby, 500L));
        }
        // One prompt per installation, including the first launch after upgrading.
        prefs.edit().putBoolean(LINK_SETUP_SHOWN, true).apply();
    }

    /** Once per installation, also after an update: explains what Android is about to ask. */
    void maybeAskNearby() {
        if (isFinishing() || isDestroyed() || !foreground || showing(linkSetupDialog) || app.nearbyAllowed() || !app.wantsBluetoothWake()) return;
        android.content.SharedPreferences prefs = getSharedPreferences("onlyfy", MODE_PRIVATE);
        if (!prefs.getBoolean(LINK_SETUP_SHOWN, false) || prefs.getBoolean(NEARBY_ASKED, false)) return;
        prefs.edit().putBoolean(NEARBY_ASKED, true).apply();
        nearbyDialog = new OnlyFyDialog.Builder(this).setTitle("Start with your car")
            .setMessage("Allow Nearby devices, so that OnlyFy wakes up when your car’s Bluetooth connects and is ready for Android Auto. OnlyFy does not search for devices.")
            .setPositiveButton("Allow", leaves(() -> askNearby(NEARBY_FIRST)))
            .setNegativeButton("Not now", null).create();
        nearbyDialog.show();
    }

    /** Once per installation, and only on a phone that keeps OnlyFy from starting by itself. */
    void maybeAskAutostart() {
        if (isFinishing() || isDestroyed() || !foreground) return;
        android.content.SharedPreferences prefs = getSharedPreferences("onlyfy", MODE_PRIVATE);
        if (!prefs.getBoolean(LINK_SETUP_SHOWN, false) || prefs.getBoolean(AUTOSTART_ASKED, false)) return;
        // One question after the other, and not over a menu.
        for (AlertDialog open : new AlertDialog[]{linkSetupDialog, nearbyDialog, onlyFySettingsDialog, moreSettingsDialog, openedDialog, problemDialog, conflictDialog, playbackRecovery})
            if (showing(open)) return;
        if (!app.autostartOff.getAsBoolean()) return;
        prefs.edit().putBoolean(AUTOSTART_ASKED, true).apply();
        explainAutostart("");
    }

    private void explainAutostart(String why) {
        dismissSilently(autostartDialog);
        String message = Texts.t("Autostart is off for OnlyFy, so this phone can stop it from opening in the car. On the next page, switch on Autostart for OnlyFy.");
        autostartDialog = new OnlyFyDialog.Builder(this).setTitle("Turn on Autostart")
            .setMessage(why.isEmpty() ? message : why + "\n\n" + message)
            .setPositiveButton("Turn on Autostart", leaves(this::openAutostart))
            .setNegativeButton("Not now", null).show();
    }

    /** The phone's list of apps with this switch. Its page about OnlyFy has the switch too. */
    private void openAutostart() {
        for (Intent page : Autostart.pages()) try {
            startActivity(page);
            return;
        } catch (android.content.ActivityNotFoundException | SecurityException missing) { EventLog.add("App", "An autostart page of the phone did not open"); }
        openAppSettings();
    }

    /** Goes away once it is switched on. */
    private void showAutostart() {
        if (autostartNotice != null) autostartNotice.setVisibility(app.autostartOff.getAsBoolean() ? View.VISIBLE : View.GONE);
    }

    private void askNearby(int from) {
        if (Build.VERSION.SDK_INT < 31) return;
        askedBefore = shouldShowRequestPermissionRationale(android.Manifest.permission.BLUETOOTH_CONNECT);
        requestPermissions(new String[]{android.Manifest.permission.BLUETOOTH_CONNECT}, from);
    }
    private boolean askedBefore;

    @Override public void onRequestPermissionsResult(int from, String[] names, int[] results) {
        super.onRequestPermissionsResult(from, names, results);
        if (from != NEARBY_FIRST && from != NEARBY_FROM_SETTINGS || names.length == 0) return;
        EventLog.add("App", "Nearby devices " + (app.nearbyAllowed() ? "allowed" : "not allowed"));
        showNearby();
        // After two refusals Android answers by itself, without asking. Only the phone's settings can change it then.
        if (from == NEARBY_FROM_SETTINGS && !app.nearbyAllowed() && !askedBefore &&
            !shouldShowRequestPermissionRationale(android.Manifest.permission.BLUETOOTH_CONNECT)) openAppSettings();
    }

    private void openAppSettings() {
        startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName())));
    }

    private void showNearby() {
        if (bluetoothSwitch != null) bluetoothSwitch.setChecked(app.bluetoothWake());
    }

    AlertDialog batteryHelp() {
        return new OnlyFyDialog.Builder(this).setTitle("If OnlyFy still doesn’t start")
            .setMessage("You should not need this. If OnlyFy often stays gray or does not start in the car, open the battery settings and choose the option without restrictions for OnlyFy.")
            .setPositiveButton("Battery settings", leaves(this::openBatterySettings))
            .setNegativeButton("Close", null).show();
    }

    /** Xiaomi has its own page for this. Elsewhere it is under Battery, in Android's page about the app. */
    private void openBatterySettings() {
        if ("xiaomi".equalsIgnoreCase(Build.MANUFACTURER)) try {
            startActivity(new Intent().setClassName("com.miui.powerkeeper", "com.miui.powerkeeper.ui.HiddenAppsConfigActivity")
                .putExtra("package_name", getPackageName()).putExtra("package_label", "OnlyFy"));
            return;
        } catch (android.content.ActivityNotFoundException | SecurityException missing) { EventLog.add("App", "Xiaomi's battery page did not open"); }
        openAppSettings();
    }

    private static boolean showing(AlertDialog dialog) { return dialog != null && dialog.isShowing(); }

    /** Android gives the links to the Spotify app and then does not let another app be chosen for them. */
    private boolean spotifyAppTakesLinks() {
        if (!spotifyInstalled() || spotifyLinksEnabled()) return false;
        Intent link = new Intent(Intent.ACTION_VIEW, Uri.parse("https://open.spotify.com/track/0")).addCategory(Intent.CATEGORY_BROWSABLE);
        PackageManager manager = getPackageManager();
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            var opens = manager.resolveActivity(link, PackageManager.MATCH_DEFAULT_ONLY);
            return opens != null && "com.spotify.music".equals(opens.activityInfo.packageName);
        }
        // Only apps that Android lets open the link are in this list.
        for (var opens : manager.queryIntentActivities(link, PackageManager.MATCH_DEFAULT_ONLY))
            if ("com.spotify.music".equals(opens.activityInfo.packageName)) return true;
        return false;
    }

    void showLinksTaken() {
        linkSetupDialog = new OnlyFyDialog.Builder(this).setTitle("Links open in the Spotify app")
            .setMessage("The official Spotify app is installed and Android gives it all Spotify links, so you can’t choose OnlyFy for them.\n\nUninstall the Spotify app, or open its settings and turn off Open supported links. Then tap Configure links again.")
            .setPositiveButton("Open Spotify app settings", leaves(this::openSpotifyAppSettings))
            .setNegativeButton("Close", null).create();
        linkSetupDialog.show();
    }

    void openLinkSettings() {
        if (linkSetupDialog != null && linkSetupDialog.isShowing()) return;
        if (spotifyAppTakesLinks()) {
            showLinksTaken();
            return;
        }
        linkSetupDialog = new OnlyFyDialog.Builder(this).setTitle("Open Spotify links in OnlyFy")
            .setMessage("Open shared songs, albums and playlists directly in OnlyFy instead of your browser.\n\nIn the next screen, turn on Open supported links and select the Spotify links. If the official Spotify app still opens them, disable its supported links first.")
            .setPositiveButton("Activate links", leaves(this::launchLinkSettings))
            .setNegativeButton("Not now", null).create();
        linkSetupDialog.show();
    }

    private void launchLinkSettings() {
        Uri packageUri = Uri.parse("package:" + getPackageName());
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
                startActivity(new Intent(android.provider.Settings.ACTION_APP_OPEN_BY_DEFAULT_SETTINGS, packageUri));
            else
                startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, packageUri));
        } catch (ActivityNotFoundException e) {
            startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, packageUri));
        }
    }

    private void openSpotifyAppSettings() {
        try {
            startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:com.spotify.music")));
        } catch (ActivityNotFoundException error) {
            Toast.makeText(this, Texts.t("Couldn't open Spotify app settings"), Toast.LENGTH_SHORT).show();
        }
    }

    void showExtension(String key) {
        WebExtension ext = app.extensions.get(key);
        if (ext == null || ext.metaData == null || ext.metaData.optionsPageUrl == null) return;
        closeOptions();
        Uri page = Uri.parse(ext.metaData.optionsPageUrl);
        GeckoSession options = new GeckoSession(new GeckoSessionSettings.Builder().usePrivateMode(false)
            .userAgentMode(GeckoSessionSettings.USER_AGENT_MODE_DESKTOP)
            .viewportMode(GeckoSessionSettings.VIEWPORT_MODE_MOBILE).build());
        options.setNavigationDelegate(new GeckoSession.NavigationDelegate() {
            @Override public GeckoResult<AllowOrDeny> onLoadRequest(GeckoSession s, LoadRequest request) {
                Uri uri = Uri.parse(request.uri);
                if (java.util.Objects.equals(page.getScheme(), uri.getScheme()) && java.util.Objects.equals(page.getHost(), uri.getHost()))
                    return GeckoResult.fromValue(AllowOrDeny.ALLOW);
                if (request.hasUserGesture) openExternal(request.uri);
                return GeckoResult.fromValue(AllowOrDeny.DENY);
            }
            @Override public GeckoResult<GeckoSession> onNewSession(GeckoSession s, String uri) {
                openExternal(uri);
                return null;
            }
        });
        options.setContentDelegate(new GeckoSession.ContentDelegate() {
            @Override public void onCrash(GeckoSession s) { ui.post(MainActivity.this::closeOptions); }
            @Override public void onKill(GeckoSession s) { ui.post(MainActivity.this::closeOptions); }
        });
        options.setPromptDelegate(app.session.getPromptDelegate());
        options.open(app.runtime);
        GeckoView shown = new GeckoView(this);
        // Drawn in the window itself, so that the player's own surface stays below it.
        shown.setViewBackend(GeckoView.BACKEND_TEXTURE_VIEW);
        shown.setBackgroundColor(Theme.page);
        shown.setTag("onlyfy-options");
        shown.setClickable(true);
        shown.setSession(options);
        optionsView = shown;
        root.addView(shown, new FrameLayout.LayoutParams(-1,-1));
        app.session.setFocused(false);
        shown.requestFocus();
        options.loadUri(page.toString());
    }

    boolean showingOptions() { return optionsView != null; }

    /** The music page was never left, so it is still where the person was. */
    private void closeOptions() {
        if (optionsView == null) return;
        GeckoView shown = optionsView;
        optionsView = null;
        GeckoSession options = shown.releaseSession();
        root.removeView(shown);
        if (options != null) options.close();
        view.requestFocus();
        activatePhoneBrowser();
    }

    /** Settings must not come back in another window after this one is gone. */
    private static void dismissSilently(AlertDialog menu) {
        if (menu == null) return;
        menu.setOnDismissListener(null);
        menu.dismiss();
    }

    @Override public void onBackPressed() {
        if (showingOptions()) {
            closeOptions();
            Runnable back = optionsBack;
            optionsBack = null;
            if (back != null) back.run();
            return;
        }
        if (fullscreen) { app.session.exitFullScreen(); return; }
        app.phoneUi.back(() -> {
            if (app.canGoBack) app.session.goBack();
            else if (!isFinishing() && !isDestroyed()) moveTaskToBack(true);
        });
    }

    @Override public boolean onKeyLongPress(int keyCode, android.view.KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_BACK) { settings(); return true; }
        return super.onKeyLongPress(keyCode, event);
    }

    /** Return false while the user is actively using the phone screen. */
    boolean isPhoneVisible(){return phoneVisible;}

    private String installedVersion() {
        try { return getPackageManager().getPackageInfo(getPackageName(), 0).versionName; }
        catch (android.content.pm.PackageManager.NameNotFoundException ignored) { return ""; }
    }

    void restorePhoneViewport() {
        if (!phoneVisible || !viewAttached || app.closing) return;
        GeckoSessionSettings settings = app.session.getSettings();
        int viewport = app.savedMobileLayout() ? GeckoSessionSettings.VIEWPORT_MODE_MOBILE : GeckoSessionSettings.VIEWPORT_MODE_DESKTOP;
        if (settings.getUserAgentMode() != GeckoSessionSettings.USER_AGENT_MODE_DESKTOP)
            settings.setUserAgentMode(GeckoSessionSettings.USER_AGENT_MODE_DESKTOP);
        if (settings.getViewportMode() != viewport) settings.setViewportMode(viewport);
        view.requestLayout();
        view.invalidate();
        if(app.restorePhoneLayout){
            app.restorePhoneLayout=false;
            app.carBrowse.restorePhoneLayout();
        }
    }

    boolean detachForCar() {
        if (phoneVisible) return false;
        if (viewAttached) { view.releaseSession(); viewAttached=false; }
        return true;
    }

    @Override protected void onStart() {
        super.onStart();
        phoneVisible=true;
        app.watchIdle();
        EventLog.add("Screen", "OnlyFy opened");
        app.startFailed=false;
        if (!viewAttached) {
            app.releaseBackground();
            app.releaseCarDisplay();
            viewComposited=false;
            viewAttached=true;
            boolean kept=view.isAttachedToWindow();
            if (kept) root.removeView(view);
            view.setSession(app.session);
            if (kept) returnViewToWindow();
        }
        restorePhoneViewport();
        view.post(this::restorePhoneViewport);
    }

    /** The browser takes the scale of the page from the screen that a view was last added to. That was the car's
        private screen, so a view that stayed in its window is added again. Otherwise the page keeps the car's scale
        and shows its wide layout on the phone. */
    private void returnViewToWindow() {
        root.addView(view, 0, new FrameLayout.LayoutParams(-1,-1));
        if (!showingOptions()) view.requestFocus();
        EventLog.add("Screen", "the page is back from the private screen");
    }

    private boolean isPhoneDisplay() {
        return getWindowManager().getDefaultDisplay().getDisplayId()==android.view.Display.DEFAULT_DISPLAY;
    }

    @Override protected void onResume() {
        super.onResume();
        // Direct projection reuses this very same browser view. Avoid unrelated
        // phone setup/update prompts on an external car screen.
        if (isPhoneDisplay()) {
            root.post(this::maybePromptSpotifyLinks);
            root.post(this::maybeAskNearby);
            root.post(this::maybeAskAutostart);
            showNearby();
            showAutostart();
            updates.resume();
        }
        startService(new Intent(this, TaskLifecycleService.class));
        foreground=true;
        startupRetried=false;
        missedWebProbes=0;
        app.session.setPriorityHint(GeckoSession.PRIORITY_HIGH);
        if ((!app.session.isOpen() || app.pageFailed && !app.playing) && app.navigationStarted)
            reloadBrowser(app.session.isOpen() ? "back on screen after the page failed" : "back on screen after the browser stopped");
        activatePhoneBrowser();
        view.post(() -> {
            activatePhoneBrowser();
            if (foreground) checkKeptPage(app.phoneUi.probe(true));
        });
        showStartupState();
        watchStartup(app.pagePainted && viewComposited ? READY_WAIT_MS : LOAD_WAIT_MS);
        watchNetwork(true);
        ui.postDelayed(webMonitor,6000L);
    }
    @Override public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) activatePhoneBrowser();
    }

    @Override protected void onPause() {
        foreground=false;
        ui.removeCallbacks(webMonitor);
        ui.removeCallbacks(webProbeTimeout);
        ui.removeCallbacks(startupWatchdog);
        watchNetwork(false);
        updates.pause();
        if(playbackRecovery!=null)playbackRecovery.dismiss();
        app.session.setFocused(false);
        super.onPause();
    }
    @Override protected void onStop() {
        phoneVisible=false;
        EventLog.add("Screen", "OnlyFy left");
        if (app.carRequested && !app.closing) app.ensureCarDisplay();
        else if (!app.playing && !app.betweenSongs && !app.interrupted()) app.session.setPriorityHint(GeckoSession.PRIORITY_DEFAULT);
        app.watchIdle();
        super.onStop();
    }
    @Override protected void onDestroy() {
        if (Build.VERSION.SDK_INT >= 33 && backCallback != null)
            getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(backCallback);
        closeOptions();
        if (onlyFySettingsDialog != null) onlyFySettingsDialog.dismiss();
        dismissSilently(moreSettingsDialog);
        dismissSilently(openedDialog);
        dismissSilently(problemDialog);
        updates.close();
        dismissSilently(linkSetupDialog);
        dismissSilently(nearbyDialog);
        dismissSilently(autostartDialog);
        if (conflictDialog != null) conflictDialog.dismiss();
        ui.removeCallbacksAndMessages(null);
        if (viewAttached) { view.releaseSession(); viewAttached=false; }
        if (app.activity.get() == this) {
            app.activity.clear(); app.session.setNavigationDelegate(null); app.watchPageWithoutPhone(); app.session.setProgressDelegate(null); app.session.setPromptDelegate(FyApp.LEAVE_PAGE);

        }
        super.onDestroy();
        if (app.carRequested && !app.closing && app.activity.get() == null) app.ensureCarDisplay();
        else if (isFinishing() && !isChangingConfigurations()) app.phoneScreenClosed();
    }
}

