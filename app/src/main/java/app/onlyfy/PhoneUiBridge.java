package app.onlyfy;

import android.net.Uri;
import org.json.JSONException;
import org.json.JSONObject;
import org.mozilla.geckoview.WebExtension;

final class PhoneUiBridge implements WebExtension.MessageDelegate, WebExtension.PortDelegate {
    private final FyApp app;
    private WebExtension.Port port;
    private boolean menuOpen;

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
    }

    @Override public void onPortMessage(Object message, WebExtension.Port from) {
        if (from == port && message instanceof JSONObject) {
            JSONObject state = (JSONObject)message;
            menuOpen = state.optBoolean("menuOpen");
            if (state.optBoolean("pageReady")) {
                app.phonePageReady = true;
                MainActivity phone = app.activity.get();
                if (phone != null) phone.showStartupState();
            }
        }
    }

    @Override public void onDisconnect(WebExtension.Port from) {
        if (from == port) {
            port = null;
            menuOpen = false;
        }
    }

    boolean dismissMenu() {
        return menuOpen && send("back");
    }

    private boolean send(String type) {
        if (port == null) return false;
        try {
            port.postMessage(new JSONObject().put("type", type));
            return true;
        } catch (JSONException | RuntimeException error) {
            menuOpen = false;
            return false;
        }
    }
}
