package app.onlyfy;

import android.net.Uri;
import org.json.JSONException;
import org.json.JSONObject;
import org.mozilla.geckoview.GeckoResult;
import org.mozilla.geckoview.WebExtension;

final class PhoneUiBridge implements WebExtension.MessageDelegate, WebExtension.PortDelegate {
    private final FyApp app;
    private WebExtension.Port port;
    private boolean menuOpen;
    private boolean homeRequested, libraryRequested;
    private Boolean pendingLayout;
    private JSONObject pendingResume;
    private long resumeDeadline;
    private int nextProbe, lastPong;

    PhoneUiBridge(FyApp app) {
        this.app = app;
    }

    @Override public void onConnect(WebExtension.Port incoming) {
        WebExtension.MessageSender sender = incoming.sender;
        Uri uri = Uri.parse(sender.url == null ? "" : sender.url);
        boolean spotify = "https".equals(uri.getScheme()) && "open.spotify.com".equals(uri.getHost());
        if (sender.session != app.session || !sender.isTopLevel() || (!spotify && !app.isCarFixture(uri))) {
            incoming.disconnect();
            return;
        }
        port = incoming;
        menuOpen = false;
        incoming.setDelegate(this);
        updateSurface();
        sendTexts();
        sendLayout();
        sendAnimations();
        sendTheme();
        sendSleepTimer();
        sendUpdate();
        if (app.sleepTimer.volume() < 1) sendVolume();
        if (searchUntil != 0 && android.os.SystemClock.elapsedRealtime() < searchUntil) sendSearch();
        searchUntil = 0;
        if (pendingResume != null && android.os.SystemClock.elapsedRealtime() < resumeDeadline) {
            try {
                incoming.postMessage(pendingResume);
            } catch (RuntimeException ignored) {
                // A disconnected document cannot receive the resume request.
            }
        }
        pendingResume = null;
    }

    @Override public void onPortMessage(Object message, WebExtension.Port from) {
        if (from == port && message instanceof JSONObject) {
            JSONObject state = (JSONObject)message;
            if (state.optBoolean("homeOpened")) {
                homeRequested = false;
                MainActivity phone = app.activity.get();
                if (phone != null) phone.homeOpened();
                return;
            }
            if (state.optBoolean("searchFocused")) {
                MainActivity phone = app.activity.get();
                if (phone != null) phone.showKeyboard();
                return;
            }
            if (state.has("pong")) {
                lastPong = state.optInt("pong");
                return;
            }
            if (state.has("language")) {
                if (Texts.spotifyUses(app, state.optString("language"))) app.languageChanged();
                return;
            }
            JSONObject sleep = state.optJSONObject("sleepTimer");
            if (sleep != null) {
                setSleepTimer(sleep);
                return;
            }
            // Spotify shows that it plays. After a call that can be wrong, and only a new page helps.
            boolean silent = state.optBoolean("playbackShown");
            if (silent && (app.playing || !app.silentAfterCall)) return;
            // Music that began since Play was pressed did start, whatever the page shows now.
            if (!silent && state.optLong("waited") > 0 && app.playedAt != 0 &&
                android.os.SystemClock.elapsedRealtime() - app.playedAt < state.optLong("waited")) return;
            if (silent || state.optBoolean("playbackStalled")) {
                EventLog.w("OnlyFy", "Spotify's player does not go on");
                String track = state.optString("resumeTrack");
                String path = state.optString("path");
                MainActivity phone = app.activity.get();
                if (phone == null || !track.matches("/(?:track|episode)/[a-zA-Z0-9]+") ||
                        !path.startsWith("/") || !phone.recoverIdlePlayback()) {
                    offerPlaybackRecovery();
                    return;
                }
                pendingResume = new JSONObject();
                try {
                    pendingResume.put("resumeTrack", track).put("path", path);
                    resumeDeadline = android.os.SystemClock.elapsedRealtime() + 30_000L;
                } catch (JSONException error) {
                    pendingResume = null;
                }
                return;
            }
            if (state.has("pageFailed")) {
                app.pageFailed("dialog".equals(state.optString("pageFailed")));
                return;
            }
            if (state.has("back")) {
                Runnable leave = backs.remove(state.optInt("back"));
                if (leave != null && !state.optBoolean("handled")) leave.run();
                return;
            }
            menuOpen = state.optBoolean("menuOpen");
            if (state.optBoolean("pageReady")) markPageReady();
        }
    }

    /** What Spotify's player does, from no-ads.js. A page that starts is told whether ads may play. */
    private GeckoResult<Object> player(JSONObject told) {
        String type = told.optString("type");
        if ("start".equals(type)) {
            app.songState.clear();
            try { return GeckoResult.fromValue(new JSONObject().put("ads", !app.adBlocker())); }
            catch (JSONException error) { return GeckoResult.fromValue(null); }
        }
        if ("state".equals(type)) app.songState.report(told.optString("song"), told.optBoolean("going"), told.optBoolean("next"), app.playing);
        else if ("ad".equals(type)) EventLog.add("Ads", "an ad was " + ("skipped".equals(told.optString("what")) ? "skipped" :
            "reached the player".equals(told.optString("what")) ? "not skipped in time and reached the player" : "taken out of the list"));
        else if ("stuck".equals(type)) app.recoverPlayback("an ad does not end");
        return GeckoResult.fromValue(null);
    }

    @Override public GeckoResult<Object> onMessage(String nativeApp, Object message, WebExtension.MessageSender sender) {
        if ("onlyfy_phone".equals(nativeApp) && message instanceof JSONObject && ((JSONObject)message).optJSONObject("player") != null) {
            Uri page = Uri.parse(sender.url == null ? "" : sender.url);
            if (sender.session != app.session || !sender.isTopLevel() ||
                !("https".equals(page.getScheme()) && "open.spotify.com".equals(page.getHost())) && !app.isCarFixture(page)) return GeckoResult.fromValue(null);
            return player(((JSONObject)message).optJSONObject("player"));
        }
        if ("onlyfy_phone_bg".equals(nativeApp) && sender.session==null && message instanceof JSONObject) {
            Uri origin=Uri.parse(((JSONObject)message).optString("source"));
            if (("https".equals(origin.getScheme()) && "open.spotify.com".equals(origin.getHost()))
                || app.isCarFixture(origin)) {
                JSONObject state = (JSONObject)message;
                if (state.optJSONObject("player") != null) return player(state.optJSONObject("player"));
                if (state.has("pageFailed")) app.pageFailed("dialog".equals(state.optString("pageFailed")));
                else if (state.optBoolean("playbackStalled")) offerPlaybackRecovery();
                else markPageReady();
            }
        }
        return GeckoResult.fromValue(null);
    }

    private void offerPlaybackRecovery() {
        EventLog.w("OnlyFy", "Play was pressed in the page and nothing began, connection: " + app.network());
        MainActivity phone=app.activity.get();
        if(phone!=null)phone.offerPlaybackRecovery();
    }

    private void markPageReady() {
        app.phonePageReady = true;
        MainActivity phone = app.activity.get();
        if (phone != null) phone.showStartupState();
    }

    @Override public void onDisconnect(WebExtension.Port from) {
        if (from == port) {
            port = null;
            menuOpen = false;
        }
    }

    private boolean hasPhoneSurface() {
        return app.activity.get() != null && !app.hasCarDisplay();
    }

    /** The page owns the layout setting; a page that is still loading gets it on connecting. */
    void changeLayout(boolean mobile) {
        pendingLayout = mobile;
        sendLayout();
    }

    void layoutApplied(boolean mobile) {
        if (pendingLayout != null && pendingLayout == mobile) pendingLayout = null;
    }

    private void sendLayout() {
        if (port == null || pendingLayout == null) return;
        try {
            port.postMessage(new JSONObject().put("type", "layout").put("mobile", pendingLayout.booleanValue()));
        } catch (JSONException | RuntimeException ignored) {
            // Kept for the next page that connects.
        }
    }

    /** Sent to every page that connects, and again when the language changes. */
    void sendTexts() {
        if (port == null) return;
        try {
            port.postMessage(new JSONObject().put("type", "texts").put("texts", Texts.page()));
        } catch (JSONException | RuntimeException ignored) {
            // The next page that connects gets them.
        }
    }

    /** Sent to every page that connects, and again when the switch changes. */
    void sendAnimations() {
        if (port == null) return;
        try {
            port.postMessage(new JSONObject().put("type", "playerAnimation").put("enabled", app.animations()));
        } catch (JSONException | RuntimeException ignored) {
            // The next page that connects gets the saved choice.
        }
    }

    /** Sent to every page that connects, and again when a color changes. */
    void sendTheme() {
        if (port == null) return;
        try {
            port.postMessage(new JSONObject().put("type", "theme").put("black", Theme.black()).put("accent", Theme.pageAccent()));
        } catch (JSONException | RuntimeException ignored) {
            // The next page that connects gets the saved choice.
        }
    }

    private void setSleepTimer(JSONObject wanted) {
        int minutes = wanted.optInt("minutes");
        String message;
        if (wanted.optBoolean("song")) {
            app.sleepTimer.startEndOfSong();
            message = Texts.t("Music will stop when this song ends");
        } else if (SleepTimer.offered(minutes)) {
            app.sleepTimer.startMinutes(minutes);
            message = Texts.t("Music will stop in %s", Texts.duration(minutes));
        } else {
            app.sleepTimer.cancel();
            message = Texts.t("Sleep timer off");
        }
        android.widget.Toast.makeText(app, message, android.widget.Toast.LENGTH_SHORT).show();
    }

    /** The sleep timer makes the page's players quieter, or as loud as they were. */
    void sendVolume() {
        if (port == null) return;
        try {
            port.postMessage(new JSONObject().put("type", "volume").put("level", app.sleepTimer.volume()));
        } catch (JSONException | RuntimeException ignored) {
            // A new page starts at full volume and is told when it connects.
        }
    }

    /** A dot on the way to OnlyFy settings, for a new version found while the app was in use. */
    void sendUpdate() {
        if (port == null) return;
        MainActivity phone = app.activity.get();
        try {
            port.postMessage(new JSONObject().put("type", "update")
                .put("available", phone != null && phone.updates != null && phone.updates.waiting() != null));
        } catch (JSONException | RuntimeException ignored) {
            // The next page that connects is told.
        }
    }

    /** The page shows the timer; the app keeps it. */
    void sendSleepTimer() {
        if (port == null) return;
        try {
            port.postMessage(app.sleepTimer.state());
        } catch (JSONException | RuntimeException ignored) {
            // The next page that connects gets the current timer.
        }
    }

    void requestHome() {
        homeRequested = true;
        updateSurface();
    }

    /** Another place in Spotify without loading the page again, which would stop the music. */
    boolean openPage(String path) {
        if (port == null) return false;
        homeRequested = false;
        try {
            port.postMessage(new JSONObject().put("openPage", path));
            return true;
        } catch (JSONException | RuntimeException error) {
            return false;
        }
    }

    private long searchUntil;
    /** The search page with the cursor in its field. False when a page that loads now does it once it connects. */
    boolean openSearch(boolean pageReady) {
        homeRequested = false;
        searchUntil = 0;
        if (pageReady && port != null && sendSearch()) return true;
        searchUntil = android.os.SystemClock.elapsedRealtime() + 60_000L;
        return false;
    }

    private boolean sendSearch() {
        try {
            port.postMessage(new JSONObject().put("openSearch", true));
            return true;
        } catch (JSONException | RuntimeException error) {
            return false;
        }
    }

    /** The library is a layer of the page, without an address of its own. */
    void openLibrary() {
        libraryRequested = true;
        updateSurface();
    }

    void updateSurface() {
        if (port == null) return;
        try {
            port.postMessage(new JSONObject().put("phoneSurface", hasPhoneSurface()).put("openHome", homeRequested)
                .put("openLibrary", libraryRequested));
            // The page opens it as soon as it has one.
            libraryRequested = false;
        } catch (JSONException | RuntimeException error) {
            menuOpen = false;
        }
    }

    int probe(boolean refresh) {
        if (port == null) return 0;
        int id = ++nextProbe;
        try {
            port.postMessage(new JSONObject().put("type", "probe").put("id", id).put("refresh", refresh)
                .put("phoneSurface", hasPhoneSurface()).put("openHome", homeRequested));
            return id;
        } catch (JSONException | RuntimeException error) {
            return 0;
        }
    }

    boolean responded(int id) { return lastPong == id; }

    private static final long BACK_LIMIT = 700L;
    private final android.os.Handler ui = new android.os.Handler(android.os.Looper.getMainLooper());
    private int lastBack;
    private final java.util.Map<Integer, Runnable> backs = new java.util.HashMap<>();

    /** The page closes what is open in it. Only the page knows that for sure, so it is always asked;
        with nothing open, or no answer, {@code leave} goes back a page. */
    void back(Runnable leave) {
        if (port != null) {
            int id = ++lastBack;
            try {
                port.postMessage(new JSONObject().put("type", "back").put("id", id)
                    .put("expires", System.currentTimeMillis() + BACK_LIMIT));
                backs.put(id, leave);
                ui.postDelayed(() -> {
                    Runnable unanswered = backs.remove(id);
                    if (unanswered != null && !menuOpen) unanswered.run();
                }, BACK_LIMIT + 100L);
                return;
            } catch (JSONException | RuntimeException error) {
                menuOpen = false;
            }
        }
        leave.run();
    }
}
