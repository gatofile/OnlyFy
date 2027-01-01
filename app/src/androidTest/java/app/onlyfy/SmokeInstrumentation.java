package app.onlyfy;

import android.app.Instrumentation;
import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.os.SystemClock;
import android.util.Base64;
import android.view.View;
import android.widget.Button;
import android.widget.ProgressBar;
import android.widget.TextView;
import java.util.concurrent.atomic.AtomicBoolean;

/** Device integration check: real Gecko video playback and Android lock-screen media controls. */
public final class SmokeInstrumentation extends Instrumentation {
    private boolean updatePromptTest, spotifyLinkTest, dialogLayoutTest, carMediaTest, carBrowseTest, phoneMediaTest, carEndTest, closeCompletely, widgetStartTest, failedPageTest, adBlockerTest, carStartTest;

    @Override public void onCreate(Bundle arguments) {
        super.onCreate(arguments);
        updatePromptTest = arguments != null && "true".equals(arguments.getString("updatePrompt"));
        spotifyLinkTest = arguments != null && "true".equals(arguments.getString("spotifyLinks"));
        dialogLayoutTest = arguments != null && "true".equals(arguments.getString("dialogLayout"));
        carMediaTest = arguments != null && "true".equals(arguments.getString("carMedia"));
        closeCompletely = arguments != null && "true".equals(arguments.getString("closeCompletely"));
        carEndTest = arguments != null && "true".equals(arguments.getString("carEnd"));
        phoneMediaTest = carEndTest || arguments != null && "true".equals(arguments.getString("phoneMedia"));
        carBrowseTest = arguments != null && "true".equals(arguments.getString("carBrowse"));
        adBlockerTest = arguments != null && "true".equals(arguments.getString("adBlocker"));
        failedPageTest = arguments != null && "true".equals(arguments.getString("failedPage"));
        carStartTest = arguments != null && "true".equals(arguments.getString("carStart"));
        widgetStartTest = arguments != null && "true".equals(arguments.getString("widgetStart"));
        start();
    }

    private void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }

    private void await(java.util.function.BooleanSupplier condition, String message) { await(condition, message, 60_000L); }

    private void await(java.util.function.BooleanSupplier condition, String message, long patience) {
        long deadline = SystemClock.elapsedRealtime() + patience;
        while (SystemClock.elapsedRealtime() < deadline) {
            AtomicBoolean value = new AtomicBoolean();
            runOnMainSync(() -> value.set(condition.getAsBoolean()));
            if (value.get()) return;
            SystemClock.sleep(200L);
        }
        throw new AssertionError(message);
    }

    private void checkLinkSetupPrompt(MainActivity activity) {
        android.content.SharedPreferences prefs = activity.getSharedPreferences("onlyfy", android.content.Context.MODE_PRIVATE);
        runOnMainSync(() -> {
            if (activity.linkSetupDialog != null) activity.linkSetupDialog.dismiss();
            prefs.edit().remove(MainActivity.LINK_SETUP_SHOWN).apply();
            activity.maybePromptSpotifyLinks();
        });
        waitForIdleSync();
        android.app.AlertDialog dialog = activity.linkSetupDialog;
        check(dialog != null && dialog.isShowing(), "First-launch link setup was not displayed");
        check("Activate links".contentEquals(dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).getText()), "Activation button is missing");
        check(prefs.getBoolean(MainActivity.LINK_SETUP_SHOWN, false), "Link setup prompt was not recorded");

        android.content.IntentFilter filter = new android.content.IntentFilter(android.os.Build.VERSION.SDK_INT >= 31
            ? android.provider.Settings.ACTION_APP_OPEN_BY_DEFAULT_SETTINGS
            : android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
        filter.addDataScheme("package");
        ActivityMonitor monitor = addMonitor(filter, null, true);
        runOnMainSync(() -> dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).performClick());
        waitForIdleSync();
        check(monitor.getHits() == 1, "Activation button did not launch Android settings");
        removeMonitor(monitor);
        runOnMainSync(activity::maybePromptSpotifyLinks);
        waitForIdleSync();
        check(!dialog.isShowing() && activity.linkSetupDialog == dialog, "Link setup prompt appeared twice");
    }

    private void checkNearbyPrompt(MainActivity activity) {
        FyApp app = (FyApp)activity.getApplication();
        if (android.os.Build.VERSION.SDK_INT < 31) { check(app.nearbyAllowed(), "Older Android needs no permission"); return; }
        check(!app.nearbyAllowed(), "Nearby devices should start as not allowed");
        android.content.SharedPreferences prefs = activity.getSharedPreferences("onlyfy", android.content.Context.MODE_PRIVATE);
        // The links test has just opened Android's settings.
        await(() -> activity.hasWindowFocus() && !(activity.linkSetupDialog != null && activity.linkSetupDialog.isShowing()), "OnlyFy is not in front");
        runOnMainSync(() -> { prefs.edit().remove(MainActivity.NEARBY_ASKED).apply(); activity.maybeAskNearby(); });
        await(() -> activity.nearbyDialog != null && activity.nearbyDialog.isShowing(), "Nearby devices was not explained", 5_000L);
        check(prefs.getBoolean(MainActivity.NEARBY_ASKED, false), "The question was not recorded");
        android.app.AlertDialog dialog = activity.nearbyDialog;
        runOnMainSync(() -> dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).performClick());
        refuseNearby("Allow did not open Android's question");
        await(activity::hasWindowFocus, "OnlyFy did not come back after Android's question");
        check(!app.nearbyAllowed(), "A refusal was taken as allowed");
        runOnMainSync(activity::maybeAskNearby);
        waitForIdleSync();
        check(!dialog.isShowing() && activity.nearbyDialog == dialog, "The question appeared twice");
        // The switch in the Android Auto settings asks again.
        android.app.AlertDialog[] auto = new android.app.AlertDialog[1];
        runOnMainSync(() -> auto[0] = activity.androidAutoSettings());
        waitForIdleSync();
        android.widget.Switch wake = auto[0].getWindow().getDecorView().findViewWithTag("onlyfy-bluetooth-wake");
        check(app.wantsBluetoothWake() && !app.bluetoothWake() && !wake.isChecked(), "Waking with Bluetooth should be wanted, but wait for Android");
        runOnMainSync(wake::performClick);
        refuseNearby("The Android Auto settings did not ask for Nearby devices");
        await(auto[0].getWindow().getDecorView()::hasWindowFocus, "The settings did not stay open after Android's question");
        await(() -> !wake.isChecked(), "The switch stayed on after a refusal");
        // Android does not ask a third time, so the switch opens the phone's settings.
        opensAppSettings(wake, "After two refusals the switch did not open the phone's settings");
        runOnMainSync(() -> auto[0].dismiss());
        await(activity::hasWindowFocus, "OnlyFy did not come back after its settings");
        // Switched off, Android does not start OnlyFy for Bluetooth, and nothing asks for it.
        runOnMainSync(() -> { app.saveBluetoothWake(false); prefs.edit().remove(MainActivity.NEARBY_ASKED).apply(); activity.maybeAskNearby(); });
        waitForIdleSync();
        check(activity.nearbyDialog == dialog && bluetoothReceiver(app) == android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED, "Waking with Bluetooth was not switched off");
        runOnMainSync(() -> { app.saveBluetoothWake(true); prefs.edit().putBoolean(MainActivity.NEARBY_ASKED, true).apply(); });
        check(bluetoothReceiver(app) == android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DEFAULT, "Waking with Bluetooth was not switched on again");
        // The last resort explains itself first.
        android.app.AlertDialog[] battery = new android.app.AlertDialog[1];
        runOnMainSync(() -> battery[0] = activity.batteryHelp());
        waitForIdleSync();
        opensAppSettings(battery[0].getButton(android.content.DialogInterface.BUTTON_POSITIVE), "The battery settings did not open");
        await(activity::hasWindowFocus, "OnlyFy did not come back after the battery settings");
    }

    /** The emulator has no such switch, so the test says whether it is off. */
    private void checkAutostart(MainActivity activity) {
        FyApp app = (FyApp)activity.getApplication();
        check(!app.autostartOff.getAsBoolean(), "A phone without the switch was taken for one that has it off");
        android.content.SharedPreferences prefs = activity.getSharedPreferences("onlyfy", android.content.Context.MODE_PRIVATE);
        java.util.function.BooleanSupplier real = app.autostartOff;
        android.app.AlertDialog[] auto = new android.app.AlertDialog[1];
        // Choices from before sleeping was the default.
        boolean hadSleep = prefs.contains("sleep_after_car"), sleep = app.sleepAfterCar(), hadClose = prefs.contains("end_after_car"), close = app.closeAfterCar();
        try {
            prefs.edit().remove("sleep_after_car").remove("end_after_car").commit();
            check(app.sleepAfterCar() && !app.closeAfterCar(), "Sleeping should be the default");
            app.saveCloseAfterCar(true);
            check(app.closeAfterCar() && !app.sleepAfterCar(), "An earlier choice to close was lost");
            app.saveCloseAfterCar(false);
            check(!app.closeAfterCar() && !app.sleepAfterCar(), "An earlier choice to stay open was lost");
            prefs.edit().remove("end_after_car").remove(MainActivity.AUTOSTART_ASKED).commit();
            runOnMainSync(activity::maybeAskAutostart);
            check(activity.autostartDialog == null && !prefs.getBoolean(MainActivity.AUTOSTART_ASKED, false), "Autostart was asked for without need");
            runOnMainSync(() -> { app.autostartOff = () -> true; activity.maybeAskAutostart(); });
            waitForIdleSync();
            android.app.AlertDialog first = activity.autostartDialog;
            check(first != null && first.isShowing() && prefs.getBoolean(MainActivity.AUTOSTART_ASKED, false), "Autostart was not explained");
            opensAppSettings(first.getButton(android.content.DialogInterface.BUTTON_POSITIVE), "Autostart did not open the phone's settings");
            await(activity::hasWindowFocus, "OnlyFy did not come back after the autostart settings");
            runOnMainSync(activity::maybeAskAutostart);
            waitForIdleSync();
            check(activity.autostartDialog == first && !first.isShowing(), "Autostart was explained twice");
            // The settings say why it does not work, and closing explains it again.
            runOnMainSync(() -> auto[0] = activity.androidAutoSettings());
            waitForIdleSync();
            View content = auto[0].getWindow().getDecorView(), notice = content.findViewWithTag("onlyfy-autostart-notice");
            check(notice != null && notice.isShown(), "The Android Auto settings do not say that autostart is off");
            android.widget.Switch closes = content.findViewWithTag("onlyfy-close-after-car");
            runOnMainSync(() -> closes.setChecked(true));
            waitForIdleSync();
            check(activity.autostartDialog != first && activity.autostartDialog.isShowing() && app.closeAfterCar(), "Closing did not explain autostart");
            runOnMainSync(() -> activity.autostartDialog.getButton(android.content.DialogInterface.BUTTON_NEGATIVE).performClick());
            waitForIdleSync();
            check(auto[0].isShowing() && app.closeAfterCar() && notice.isShown(), "Not now should keep the choice and the reason");
            await(content::hasWindowFocus, "The Android Auto settings did not come back");
            opensAppSettings(content.findViewWithTag("onlyfy-autostart"), "The notice did not open the phone's settings");
            await(content::hasWindowFocus, "The Android Auto settings did not stay open");
            runOnMainSync(() -> { auto[0].dismiss(); app.autostartOff = real; auto[0] = activity.androidAutoSettings(); });
            waitForIdleSync();
            check(!auto[0].getWindow().getDecorView().findViewWithTag("onlyfy-autostart-notice").isShown(), "The notice stayed after switching autostart on");
        } finally {
            runOnMainSync(() -> { app.autostartOff = real; if (auto[0] != null) auto[0].dismiss(); });
            android.content.SharedPreferences.Editor edit = prefs.edit().remove("sleep_after_car").remove("end_after_car").putBoolean(MainActivity.AUTOSTART_ASKED, true);
            if (hadSleep) edit.putBoolean("sleep_after_car", sleep);
            if (hadClose) edit.putBoolean("end_after_car", close);
            edit.commit();
        }
        await(activity::hasWindowFocus, "OnlyFy did not come back after its settings");
    }

    private static int bluetoothReceiver(FyApp app) {
        return app.getPackageManager().getComponentEnabledSetting(new android.content.ComponentName(app, BluetoothReceiver.class));
    }

    private void opensAppSettings(View button, String message) {
        android.content.IntentFilter filter = new android.content.IntentFilter(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
        filter.addDataScheme("package");
        ActivityMonitor monitor = addMonitor(filter, null, true);
        runOnMainSync(button::performClick);
        await(() -> monitor.getHits() == 1, message, 20_000L);
        removeMonitor(monitor);
    }

    /** Taps "Don't allow" in Android's own question. */
    private void refuseNearby(String message) {
        long deadline = SystemClock.elapsedRealtime() + 30_000L;
        while (SystemClock.elapsedRealtime() < deadline) {
            android.view.accessibility.AccessibilityNodeInfo window = getUiAutomation().getRootInActiveWindow();
            if (window != null) for (String id : new String[]{"permission_deny_button", "permission_deny_and_dont_ask_again_button"})
                for (android.view.accessibility.AccessibilityNodeInfo button : window.findAccessibilityNodeInfosByViewId("com.android.permissioncontroller:id/" + id))
                    if (button.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK)) return;
            SystemClock.sleep(300L);
        }
        throw new AssertionError(message);
    }

    /** A dialog has to be drawn in its final place from its very first frame. */
    private void checkSettled(String name, java.util.function.Supplier<android.app.Dialog> open) {
        java.util.List<String> frames = new java.util.ArrayList<>();
        android.app.Dialog[] shown = new android.app.Dialog[1];
        runOnMainSync(() -> {
            shown[0] = open.get();
            View decor = shown[0].getWindow().getDecorView();
            int[] at = new int[2];
            decor.getViewTreeObserver().addOnDrawListener(() -> {
                decor.getLocationOnScreen(at);
                frames.add(at[0] + "," + at[1] + " " + decor.getWidth() + "x" + decor.getHeight());
            });
        });
        await(() -> !frames.isEmpty(), name + " was not drawn");
        SystemClock.sleep(600L);
        java.util.Set<String> places = new java.util.LinkedHashSet<>();
        runOnMainSync(() -> { places.addAll(frames); shown[0].dismiss(); });
        waitForIdleSync();
        android.util.Log.i("OnlyFyTest", name + " " + places);
        check(places.size() == 1, name + " moved after it was first drawn: " + places);
    }

    private void checkDialogsSettle(MainActivity activity) {
        checkSettled("More settings", activity::settings);
        checkSettled("What's new", activity::whatsNew);
        checkSettled("Report a problem", () -> activity.showProblemReport("12-23 E/OnlyFy: example"));
        checkSettled("Android Auto", activity::androidAutoSettings);
        checkSettled("OnlyFy settings", () -> activity.showOnlyFySettings(true, mobile -> {}));
        checkSettled("Spotify app conflict", () -> { activity.showSpotifyConflict(); return activity.conflictDialog; });
        checkSettled("Configure links", () -> { activity.openLinkSettings(); return activity.linkSetupDialog; });
        checkSettled("Links taken", () -> {
            activity.showLinksTaken();
            check("Open Spotify app settings".contentEquals(activity.linkSetupDialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).getText()),
                "The links warning should lead to the Spotify app's settings");
            return activity.linkSetupDialog;
        });
        for (UpdatePrompt.Stage stage : UpdatePrompt.Stage.values())
            checkSettled("Update " + stage, () -> {
                UpdatePrompt prompt = new UpdatePrompt(activity, stage, "1.3.2", "New things", null, null);
                prompt.show();
                return prompt;
            });
    }

    private void checkOnlyFySettings(MainActivity activity) throws android.content.pm.PackageManager.NameNotFoundException {
        android.app.AlertDialog[] dialog = new android.app.AlertDialog[1];
        AtomicBoolean layout = new AtomicBoolean(false);
        check(!activity.updates.automaticUpdatesEnabled(), "Automatic updates should be off");
        check(!activity.updates.hasStartedCheck(), "Opening the app while automatic updates are off started a check");
        runOnMainSync(() -> {
            FyApp app = (FyApp)activity.getApplication();
            var prefs = activity.getSharedPreferences("onlyfy", android.content.Context.MODE_PRIVATE);
            boolean hadLayout = prefs.contains("mobile_viewport");
            boolean previousLayout = app.savedMobileLayout();
            prefs.edit().remove("mobile_viewport").remove("autoDownload").apply();
            try {
                check(app.savedMobileLayout(), "Mobile layout should default on");
                check(activity.updates.automaticUpdatesEnabled(), "Automatic updates should default on");
                check(!activity.updates.betaUpdatesEnabled(), "Beta updates should default off");
            } finally {
                var restore = prefs.edit().putBoolean("autoDownload", false);
                if (hadLayout) restore.putBoolean("mobile_viewport", previousLayout);
                restore.apply();
            }
        });
        checkDialogsSettle(activity);
        checkMenusGoBack(activity);
        android.app.AlertDialog[] more = new android.app.AlertDialog[1];
        runOnMainSync(() -> more[0] = activity.settings());
        waitForIdleSync();
        View moreContent = more[0].getWindow().getDecorView();
        android.widget.Switch betas = moreContent.findViewWithTag("onlyfy-beta-updates");
        android.widget.Switch automatic = moreContent.findViewWithTag("onlyfy-automatic");
        check(automatic != null && !automatic.isChecked(), "Settings switches do not reflect current state");
        runOnMainSync(() -> automatic.setChecked(true));
        check(activity.updates.automaticUpdatesEnabled(), "Enabling automatic updates was not persisted");
        runOnMainSync(() -> automatic.setChecked(false));
        check(!activity.updates.automaticUpdatesEnabled(), "Turning automatic updates off was not persisted");
        check(betas!=null && !betas.isChecked() && !activity.updates.betaUpdatesEnabled(),"Beta updates should default off");
        runOnMainSync(()->betas.setChecked(true));
        check(activity.updates.betaUpdatesEnabled(),"Beta opt-in was not persisted");
        check(!activity.updates.hasStartedCheck(),"Beta opt-in started a check despite automatic updates being off");
        checkBetaIndex();
        checkWhatsNew(activity, true);
        runOnMainSync(()->betas.setChecked(false));
        check(!activity.updates.betaUpdatesEnabled(),"Beta opt-out was not persisted");
        checkWhatsNew(activity, false);
        check(moreContent.findViewWithTag("onlyfy-whats-new") == null, "What's new should be in OnlyFy settings");
        check(moreContent.findViewWithTag("onlyfy-report") == null, "Report a problem should be in OnlyFy settings");
        FyApp settingsApp = (FyApp)activity.getApplication();
        for (String moved : new String[]{"onlyfy-layout", "onlyfy-android-auto", "onlyfy-links"})
            check(moreContent.findViewWithTag(moved) == null, moved + " should only be in OnlyFy settings");
        for (String gone : new String[]{"Spotify home", "Android Auto", "Open Spotify links", "Mobile layout"})
            check(rows(more[0], gone).isEmpty(), gone + " should no longer be in More settings");
        android.widget.Switch animation = moreContent.findViewWithTag("onlyfy-animations");
        check(animation != null && animation.isChecked() && settingsApp.animations(), "Animations should default on");
        check(more[0].getWindow().getAttributes().windowAnimations == R.style.OnlyFyDialogAnimation, "More settings should open animated");
        runOnMainSync(() -> animation.setChecked(false));
        check(!settingsApp.animations(), "Turning animations off was not persisted");
        check(more[0].getWindow().getAttributes().windowAnimations == 0, "More settings should close at once with animations off");
        runOnMainSync(() -> { animation.setChecked(true); moreContent.findViewWithTag("onlyfy-conflict").performClick(); });
        check(settingsApp.animations(), "Turning animations on was not persisted");
        waitForIdleSync();
        check(!more[0].isShowing(), "The conflict entry did not leave More settings");
        check(activity.conflictDialog != null && activity.conflictDialog.isShowing(), "Spotify app conflict did not show anything");
        runOnMainSync(() -> activity.conflictDialog.dismiss());
        waitForIdleSync();
        android.app.AlertDialog[] auto = new android.app.AlertDialog[1];
        runOnMainSync(() -> auto[0] = activity.androidAutoSettings());
        waitForIdleSync();
        android.widget.Switch afterCar = auto[0].getWindow().getDecorView().findViewWithTag("onlyfy-close-after-car");
        android.widget.Switch sleeps = auto[0].getWindow().getDecorView().findViewWithTag("onlyfy-sleep-after-car");
        check(sleeps!=null && sleeps.isChecked() && settingsApp.sleepAfterCar(),"Sleeping after Android Auto should default on");
        check(afterCar!=null && !afterCar.isChecked() && !settingsApp.closeAfterCar(),"Closing after Android Auto should default off");
        runOnMainSync(()->afterCar.setChecked(true));
        check(settingsApp.closeAfterCar() && !settingsApp.sleepAfterCar() && !sleeps.isChecked(),"Closing could not be chosen after Android Auto");
        runOnMainSync(()->sleeps.setChecked(true));
        check(settingsApp.sleepAfterCar() && !settingsApp.closeAfterCar() && !afterCar.isChecked(),"Sleeping did not replace closing after Android Auto");
        runOnMainSync(()->sleeps.setChecked(false));
        check(!settingsApp.closeAfterCar() && !settingsApp.sleepAfterCar(),"Closing and sleeping after Android Auto could not both be off");
        runOnMainSync(()->sleeps.setChecked(true));
        runOnMainSync(()->afterCar.setChecked(true));
        check(settingsApp.closeAfterCar() && !settingsApp.sleepAfterCar() && !sleeps.isChecked(),"Closing did not replace sleeping after Android Auto");
        check(auto[0].getWindow().getDecorView().findViewWithTag("onlyfy-battery")!=null,"The battery settings have no button");
        android.widget.SeekBar listSize = auto[0].getWindow().getDecorView().findViewWithTag("onlyfy-list-size");
        TextView listSizeText = auto[0].getWindow().getDecorView().findViewWithTag("onlyfy-list-size-text");
        check(listSize != null && settingsApp.carListSize() == CatalogPagination.WHOLE_LIST && listSizeText.getText().toString().contains("Infinite"),
            "Android Auto lists should start whole");
        runOnMainSync(() -> listSize.setProgress(0));
        check(settingsApp.carListSize() == 10, "The smallest list size should be 10");
        runOnMainSync(() -> listSize.setProgress(listSize.getMax() - 1));
        check(settingsApp.carListSize() == 100, "The largest paged list size should be 100");
        runOnMainSync(() -> listSize.setProgress(listSize.getMax()));
        check(settingsApp.carListSize() == CatalogPagination.WHOLE_LIST && listSizeText.getText().toString().contains("Infinite"),
            "The last list size should be the whole list");
        runOnMainSync(() -> listSize.setProgress(CatalogPagination.positionOf(20)));
        check(settingsApp.carListSize() == 20, "The list size could not be changed back");
        runOnMainSync(() -> { auto[0].dismiss(); dialog[0] = activity.showOnlyFySettings(true,layout::set); });
        waitForIdleSync();
        View content = dialog[0].getWindow().getDecorView();
        for (String moved : new String[]{"onlyfy-automatic", "onlyfy-check", "onlyfy-beta-updates", "onlyfy-close-after-car", "onlyfy-animations"})
            check(content.findViewWithTag(moved) == null, moved + " should no longer be in OnlyFy settings");
        TextView version = content.findViewWithTag("onlyfy-subtitle");

        String installedVersion = activity.getPackageManager().getPackageInfo(activity.getPackageName(), 0).versionName;
        check(version != null && ("Version " + installedVersion).contentEquals(version.getText()),
                "Wrong settings version: expected " + installedVersion + ", displayed " + (version == null ? "(missing)" : version.getText()));
        TextView support = content.findViewWithTag("onlyfy-kofi");
        View report = content.findViewWithTag("onlyfy-report");
        check(report != null && report.hasOnClickListeners(), "OnlyFy settings should offer to report a problem");
        View news = content.findViewWithTag("onlyfy-whats-new");
        check(news != null && news.hasOnClickListeners(), "OnlyFy settings should offer What's new");
        checkProblemReport(activity, installedVersion);
        check(support != null && support.hasOnClickListeners() && "https://ko-fi.com/gatofile".equals(MainActivity.KOFI),
            "Settings should offer the Ko-fi link");
        TextView github = content.findViewWithTag("onlyfy-github"), projects = content.findViewWithTag("onlyfy-projects");
        check(github != null && projects != null, "Settings should offer both GitHub pages");
        int[] above = new int[2], left = new int[2], right = new int[2];
        support.getLocationInWindow(above); github.getLocationInWindow(left); projects.getLocationInWindow(right);
        check(left[1] == right[1] && left[1] >= above[1] + support.getHeight() && left[0] + github.getWidth() <= right[0] &&
            Math.abs(github.getWidth() - projects.getWidth()) <= 1, "The GitHub buttons should share one row under Ko-fi");
        for (TextView button : new TextView[]{github, projects})
            check(button.getLineCount() == 1 && button.getLayout().getEllipsisCount(0) == 0 &&
                button.getLayout().getLineWidth(0) <= button.getWidth() - button.getPaddingLeft() - button.getPaddingRight(),
                "The text of a GitHub button does not fit: " + button.getText());
        android.widget.Switch mobile = content.findViewWithTag("onlyfy-layout");
        check(mobile != null && mobile.isChecked(), "Mobile layout switch does not reflect the current layout");
        check(content.findViewWithTag("onlyfy-android-auto") != null && content.findViewWithTag("onlyfy-links") != null,
            "Android Auto and Configure links should be in OnlyFy settings");
        runOnMainSync(() -> { dialog[0].getButton(android.content.DialogInterface.BUTTON_POSITIVE).performClick(); });
        waitForIdleSync();
        check(layout.get(), "Settings did not persist selected state");
        runOnMainSync(() -> dialog[0] = activity.showOnlyFySettings(true,layout::set));
        waitForIdleSync();
        runOnMainSync(() -> {
            // Anywhere on the row works, not only the switch.
            ((View)dialog[0].getWindow().getDecorView().findViewWithTag("onlyfy-layout").getParent()).performClick();
            dialog[0].dismiss();
        });
        waitForIdleSync();
        check(!layout.get(), "Mobile layout was not changed from OnlyFy settings");
        runOnMainSync(() -> { activity.updates.pause(); activity.updates.resume(); });
        check(!activity.updates.hasStartedCheck(), "Resuming with automatic updates off initiated a check");
        runOnMainSync(() -> more[0] = activity.settings());
        waitForIdleSync();
        android.widget.Switch yeat = more[0].getWindow().getDecorView().findViewWithTag("onlyfy-yeat-fy");
        check(yeat != null && !yeat.isChecked() && "YeatiFy".contentEquals(yeat.getContentDescription()),
            "YeatiFy should be named correctly and default off");
        checkLauncherBrand(activity, "OnlyFy", ".OnlyFyLauncher");
        try {
            runOnMainSync(() -> yeat.setChecked(true));
            checkLauncherBrand(activity, "YeatiFy", ".YeatFyLauncher");
            checkOnlyFyCarServices(activity);
            checkWidgetName((FyApp)activity.getApplication(), "YeatiFy");
        } finally {
            runOnMainSync(() -> { yeat.setChecked(false); more[0].dismiss(); });
        }
        checkWidgetName((FyApp)activity.getApplication(), "OnlyFy");
        checkLauncherBrand(activity, "OnlyFy", ".OnlyFyLauncher");
        checkOnlyFyCarServices(activity);
        runOnMainSync(() -> dialog[0] = activity.showOnlyFySettings(true,layout::set));
        waitForIdleSync();
        for (String[] page : new String[][]{{"onlyfy-github", "https://github.com/gatofile/OnlyFy"}, {"onlyfy-projects", "https://github.com/gatofile"}}) {
            java.util.concurrent.atomic.AtomicReference<String> opened = new java.util.concurrent.atomic.AtomicReference<>();
            // Catches the browser before it opens.
            ActivityMonitor browser = new ActivityMonitor() {
                @Override public ActivityResult onStartActivity(android.content.Intent intent) {
                    if (!android.content.Intent.ACTION_VIEW.equals(intent.getAction())) return null;
                    opened.set(intent.getDataString());
                    return new ActivityResult(0, null);
                }
            };
            addMonitor(browser);
            try {
                runOnMainSync(() -> dialog[0].getWindow().getDecorView().findViewWithTag(page[0]).performClick());
                waitForIdleSync();
            } finally { removeMonitor(browser); }
            check(page[1].equals(opened.get()), page[0] + " opened " + opened.get());
            check(!dialog[0].isShowing(), page[0] + " left the settings open");
            runOnMainSync(() -> dialog[0] = activity.showOnlyFySettings(true,layout::set));
            waitForIdleSync();
        }
        runOnMainSync(() -> dialog[0].getWindow().getDecorView().findViewWithTag("onlyfy-links").performClick());
        waitForIdleSync();
        check(activity.linkSetupDialog != null && activity.linkSetupDialog.isShowing(), "Configure links did not open setup");
        runOnMainSync(() -> { activity.linkSetupDialog.dismiss(); dialog[0] = activity.showOnlyFySettings(true,layout::set); });
        waitForIdleSync();
        check(dialog[0].getWindow().getDecorView().findViewWithTag("onlyfy-more").hasOnClickListeners(), "More settings cannot be opened");
        runOnMainSync(() -> { dialog[0].dismiss(); dialog[0] = activity.settings(); });
        waitForIdleSync();
        runOnMainSync(() -> dialog[0].getWindow().getDecorView().findViewWithTag("onlyfy-check").performClick());
        await(() -> activity.updates.hasStartedCheck(), "Manual check must work with automatic updates off");
    }

    private static boolean showing(android.app.Dialog dialog) { return dialog != null && dialog.isShowing(); }

    private void press(android.app.Dialog dialog, String tag) {
        runOnMainSync(() -> dialog.getWindow().getDecorView().findViewWithTag(tag).performClick());
        await(() -> !dialog.isShowing(), tag + " did not open");
    }

    private String shell(String command) {
        try (java.io.InputStream stream = new android.os.ParcelFileDescriptor.AutoCloseInputStream(getUiAutomation().executeShellCommand(command))) {
            java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
            byte[] buffer = new byte[8192]; int n;
            while ((n = stream.read(buffer)) != -1) bytes.write(buffer, 0, n);
            return bytes.toString();
        } catch (java.io.IOException error) { throw new AssertionError(error); }
    }

    /** The window that has the keys, also when it belongs to Android or another app. */
    private String focusedWindow() {
        for (String line : shell("dumpsys window").split("\n")) if (line.contains("mCurrentFocus")) return line.trim();
        return "nothing";
    }

    /** Closes Android's pop-up about another app that stopped, such as the home screen of a slow test phone. OnlyFy's own stays, and fails the test. */
    private void closeForeignError() {
        var error = java.util.regex.Pattern.compile("Application (?:Not Responding|Error): ([\\w.]+)").matcher(focusedWindow());
        if (!error.find() || error.group(1).startsWith("app.onlyfi")) return;
        android.util.Log.i("OnlyFyTest", "Closing the pop-up of " + error.group(1));
        shell("am force-stop " + error.group(1));
    }

    /** Presses Back once the menu holds the keys: on a slow phone it is drawn before it does. */
    private void back(java.util.function.Supplier<android.app.AlertDialog> menu, String name) {
        long started = SystemClock.elapsedRealtime();
        java.util.concurrent.atomic.AtomicBoolean focused = new java.util.concurrent.atomic.AtomicBoolean();
        while (!focused.get()) {
            runOnMainSync(() -> focused.set(showing(menu.get()) && menu.get().getWindow().getDecorView().hasWindowFocus()));
            if (focused.get()) break;
            long waited = SystemClock.elapsedRealtime() - started;
            check(waited < 60_000L, name + " never got the focus; it is on " + focusedWindow());
            if (waited > 3_000L) closeForeignError();
            SystemClock.sleep(200L);
        }
        android.util.Log.i("OnlyFyTest", name + " had the focus after " + (SystemClock.elapsedRealtime() - started) + " ms");
        android.app.AlertDialog open = menu.get();
        sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK);
        await(() -> !open.isShowing(), "Back did not close " + name);
    }

    /** Back in a menu goes to the menu before it, all the way up, and only then closes. */
    private void checkMenusGoBack(MainActivity activity) {
        java.util.List<Boolean> answers = new java.util.ArrayList<>();
        runOnMainSync(() -> activity.showOnlyFySettings(true,answers::add));
        for (String tag : new String[]{"onlyfy-android-auto", "onlyfy-links", "onlyfy-whats-new", "onlyfy-report"}) {
            press(activity.onlyFySettingsDialog,tag);
            await(() -> activity.openedDialog != null && showing(activity.openedDialog), tag + " opened nothing");
            check(!showing(activity.onlyFySettingsDialog), tag + " did not stay open");
            back(() -> activity.openedDialog, tag);
            await(() -> showing(activity.onlyFySettingsDialog), "Back from " + tag + " did not return to OnlyFy settings");
            waitForIdleSync();
        }
        check(answers.size() == 1 && answers.get(0), "The page was answered more than once: " + answers);
        press(activity.onlyFySettingsDialog,"onlyfy-more");
        await(() -> showing(activity.moreSettingsDialog), "More settings did not open");
        for (String tag : new String[]{"onlyfy-background", "onlyfy-audio", "onlyfy-conflict", "onlyfy-language", "onlyfy-reload", "onlyfy-restore", "onlyfy-about"}) {
            check(showing(activity.moreSettingsDialog), "More settings is not open before " + tag);
            press(activity.moreSettingsDialog,tag);
            await(() -> activity.openedDialog != activity.moreSettingsDialog && showing(activity.openedDialog), tag + " opened nothing");
            check(!showing(activity.moreSettingsDialog), tag + " did not stay open");
            back(() -> activity.openedDialog, tag);
            await(() -> showing(activity.moreSettingsDialog), "Back from " + tag + " did not return to More settings");
            waitForIdleSync();
        }
        check("Back".contentEquals(activity.moreSettingsDialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).getText()),
            "A menu that goes back should say so");
        runOnMainSync(() -> activity.moreSettingsDialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).performClick());
        await(() -> showing(activity.onlyFySettingsDialog), "Back from More settings did not return to OnlyFy settings");
        waitForIdleSync();
        back(() -> activity.onlyFySettingsDialog, "OnlyFy settings");
        SystemClock.sleep(500L);
        check(!showing(activity.onlyFySettingsDialog) && !showing(activity.moreSettingsDialog), "A menu came back after the last one closed");
        // Opened on its own, More settings has nothing to go back to.
        runOnMainSync(activity::settings);
        waitForIdleSync();
        back(() -> activity.moreSettingsDialog, "More settings");
        SystemClock.sleep(500L);
        check(!showing(activity.onlyFySettingsDialog) && !showing(activity.moreSettingsDialog), "More settings on its own opened another menu");
    }

    private void checkLanguages(MainActivity activity) {
        FyApp app = (FyApp)activity.getApplication();
        var prefs = activity.getSharedPreferences("onlyfy", android.content.Context.MODE_PRIVATE);
        String before = prefs.getString("spotify_language", null);
        android.app.AlertDialog[] dialog = new android.app.AlertDialog[1];
        try {
            check(Texts.SAME_AS_SPOTIFY.equals(Texts.chosen(activity)), "The language should be Spotify's by default");
            runOnMainSync(() -> { if (Texts.spotifyUses(app, "pt-PT")) app.languageChanged(); dialog[0] = activity.settings(); });
            waitForIdleSync();
            check(!rows(dialog[0], "Idioma").isEmpty() && !rows(dialog[0], "O mesmo do Spotify").isEmpty(), "OnlyFy did not follow the language of Spotify");
            runOnMainSync(() -> { dialog[0].dismiss(); dialog[0] = activity.languageSettings(); });
            waitForIdleSync();
            var list = dialog[0].getListView();
            check(list.getCount() == 33 && list.getCheckedItemPosition() == 0, "Wrong language choices");
            int german = Texts.NAMES.indexOf("Deutsch") + 1;
            runOnMainSync(() -> list.performItemClick(list.getAdapter().getView(german, null, list), german, german));
            waitForIdleSync();
            check("de".equals(Texts.chosen(activity)) && "Abbrechen".equals(Texts.t("Cancel")), "German was not chosen");
            // A choice wins over Spotify; an unknown language is English.
            runOnMainSync(() -> check(!Texts.spotifyUses(app, "fr") && "de".equals(Texts.code()), "Spotify's language replaced the chosen one"));
            runOnMainSync(() -> {
                Texts.choose(app, Texts.SAME_AS_SPOTIFY);
                check("fr".equals(Texts.code()), "Going back to Spotify's language failed");
                Texts.spotifyUses(app, "ja");
                check("ja".equals(Texts.code()) && "キャンセル".equals(Texts.t("Cancel")), "OnlyFy did not follow Spotify into Japanese");
                Texts.spotifyUses(app, "eo");
                check("en".equals(Texts.code()) && "Cancel".equals(Texts.t("Cancel")), "An unknown language should be English");
                check(!Texts.spotifyUses(app, "<b>"), "A wrong language was accepted");
            });
            String[][] tags = {{"es", "es"}, {"es-ES", "es"}, {"es-419", "es-419"}, {"es-MX", "es-419"}, {"pt", "pt"}, {"pt-PT", "pt"}, {"pt-BR", "pt-BR"},
                {"zh-CN", "zh-CN"}, {"zh-Hans-HK", "zh-CN"}, {"zh-TW", "zh-TW"}, {"zh-Hant-HK", "zh-TW"}, {"iw-IL", "he"}, {"in-ID", "id"},
                {"no", "nb"}, {"nn-NO", "nb"}, {"tl", "fil"}, {"fil-PH", "fil"}, {"de_AT", "de"}, {"en-GB", "en"}, {"eo", "en"}};
            for (String[] tag : tags) check(tag[1].equals(Texts.match(tag[0])), tag[0] + " became " + Texts.match(tag[0]));
            for (String language : Texts.CODES) runOnMainSync(() -> {
                check(language.equals(Texts.match(language)), language + " cannot be chosen");
                Texts.choose(app, language);
                check(language.equals(Texts.code()) && (language.equals("en") || !"Cancel".equals(Texts.t("Cancel"))), language + " was not read");
                check(Texts.duration(79).contains("19") && !Texts.duration(60).contains("0") && !Texts.duration(1440).contains(" 0"), "Wrong time in " + language);
            });
            // Long words, other scripts and both directions.
            for (String language : java.util.List.of("en", "pt", "de", "el", "hu", "ar", "th", "ja")) {
                runOnMainSync(() -> { Texts.choose(app, language); app.languageChanged(); });
                checkSettled("More settings " + language, activity::settings);
                checkSettled("OnlyFy settings " + language, () -> activity.showOnlyFySettings(true, mobile -> {}));
                checkSettled("Android Auto " + language, activity::androidAutoSettings);
                runOnMainSync(() -> {
                    UpdatePrompt prompt = new UpdatePrompt(activity, UpdatePrompt.Stage.AVAILABLE, "1.3.2", "A new thing", () -> {}, null);
                    prompt.show();
                    int direction = prompt.findViewById(R.id.update_card).getLayoutDirection();
                    prompt.dismiss();
                    check(direction == ("ar".equals(language) ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR), "The update message has the wrong direction in " + language);
                });
            }
        } finally {
            runOnMainSync(() -> {
                var restore = prefs.edit().remove("language");
                if (before == null) restore.remove("spotify_language"); else restore.putString("spotify_language", before);
                restore.commit();
                Texts.load(app);
                app.languageChanged();
            });
        }
    }

    private static java.util.ArrayList<View> rows(android.app.AlertDialog dialog, String text) {
        java.util.ArrayList<View> found = new java.util.ArrayList<>();
        dialog.getWindow().getDecorView().findViewsWithText(found, text, View.FIND_VIEWS_WITH_TEXT);
        found.removeIf(view -> !text.contentEquals(((TextView)view).getText()));
        return found;
    }

    /** Without a song, the widgets show the name that the app has on the phone. */
    private void checkWidgetName(FyApp app, String name) {
        check(app.media == null, "A song hides the name on the widgets");
        for (PlayerWidget kind : PlayerWidget.KINDS) {
            if (kind.layout() == R.layout.player_widget_buttons) continue;
            TextView title = widget(app, kind.layout()).findViewById(R.id.widget_title);
            check(title == null || name.contentEquals(title.getText()), kind.getClass().getSimpleName() + " is not named " + name);
        }
    }

    private void checkLauncherBrand(MainActivity activity, String label, String alias) {
        Intent launcher = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            .setPackage(activity.getPackageName());
        var pm = activity.getPackageManager();
        var entries = pm.queryIntentActivities(launcher, 0);
        check(entries.size() == 1, "Expected exactly one enabled launcher");
        var entry = entries.get(0);
        check(entry.activityInfo.name.endsWith(alias) && label.contentEquals(entry.loadLabel(pm)),
            "Wrong launcher branding for " + label);
        if ("YeatiFy".equals(label)) check(entry.getIconResource() == R.drawable.yeat_photo, "Missing YeatiFy photo");
    }

    private void checkOnlyFyCarServices(android.content.Context context) {
        var pm = context.getPackageManager();
        var services = pm.queryIntentServices(new Intent("android.media.browse.MediaBrowserService").setPackage(context.getPackageName()), 0);
        check(services.size() == 1, "Expected one enabled car service");
        var entry = services.get(0);
        check(CarMediaService.class.getName().equals(entry.serviceInfo.name) &&
            entry.getIconResource() == R.mipmap.ic_launcher &&
            "OnlyFy".contentEquals(entry.loadLabel(pm)), "Wrong OnlyFy car service");
        // With screens of its own, OnlyFy would look different from car to car.
        check(pm.queryIntentServices(new Intent("androidx.car.app.CarAppService").setPackage(context.getPackageName()), 0).isEmpty(),
            "OnlyFy still has its own car screens");
    }

    private void checkCarServiceUpgrade(android.content.Context context) {
        var pm = context.getPackageManager();
        pm.setComponentEnabledSetting(new android.content.ComponentName(context, CarMediaService.class),
            android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
            android.content.pm.PackageManager.DONT_KILL_APP);
        new CarServiceUpgradeReceiver().onReceive(context, new Intent(Intent.ACTION_MY_PACKAGE_REPLACED));
        checkOnlyFyCarServices(context);
    }

    private void checkWhatsNew(MainActivity activity, boolean betas) {
        try {
            java.util.List<ReleaseNotes> releases = ReleaseNotes.parse("""
                [{"tag_name":"v2.0.1b","draft":false,"prerelease":true,"published_at":"2026-12-23T10:00:00Z","body":"Beta thing\\r\\nSecond"},
                 {"tag_name":"v2.0.0","draft":false,"prerelease":false,"published_at":"2026-12-20T10:00:00Z","body":"Stable thing"},
                 {"tag_name":"v1.9.9","draft":false,"prerelease":false,"published_at":null,"body":null},
                 {"tag_name":"v3.0.0","draft":true,"prerelease":false,"body":"Secret draft"},
                 {"tag_name":"../evil","draft":false,"prerelease":false,"body":"Invalid"}]
                """);
            StringBuilder text = new StringBuilder();
            runOnMainSync(() -> {
                android.widget.LinearLayout list = new android.widget.LinearLayout(activity);
                activity.showWhatsNew(list, releases, betas);
                for (int i=0; i<list.getChildCount(); i++) text.append(((TextView)list.getChildAt(i)).getText()).append('|');
            });
            String shown = text.toString();
            check((shown.contains("2.0.0|") && shown.contains("Stable thing|") && shown.contains("1.9.9|No notes for this version.|")) == !betas,
                "The stable tab should list the stable versions only: " + shown);
            check((shown.contains("2.0.1b|") && shown.contains("Beta thing\nSecond|")) == betas,
                "The betas tab should list the betas only: " + shown);
            android.app.AlertDialog[] dialog = new android.app.AlertDialog[1];
            runOnMainSync(() -> dialog[0] = activity.whatsNew());
            waitForIdleSync();
            View window = dialog[0].getWindow().getDecorView();
            View stable = window.findViewWithTag("onlyfy-whats-new-stable"), beta = window.findViewWithTag("onlyfy-whats-new-betas");
            android.widget.LinearLayout notes = window.findViewWithTag("onlyfy-whats-new");
            check((beta != null) == betas && (stable != null) == betas, "The tabs should only show with beta updates on");
            java.util.function.Supplier<String> first = () -> ((TextView)notes.getChildAt(0)).getText().toString();
            // Each tab starts with its newest version, and the installed one is marked.
            String running = activity.getPackageManager().getPackageInfo(activity.getPackageName(), 0).versionName;
            java.util.function.Function<Boolean, String> newest = wanted -> activity.savedNotes().stream()
                .filter(release -> release.beta() == wanted).findFirst().map(ReleaseNotes::version)
                .map(version -> version.equals(running) ? version + " · Installed" : version).orElse("");
            if (betas) {
                boolean betaInstalled = running.contains("b");
                check(beta.isSelected() == betaInstalled && stable.isSelected() != betaInstalled &&
                    first.get().equals(newest.apply(betaInstalled)), "What's new should open on the installed version: " + first.get());
                runOnMainSync(stable::performClick);
                check(stable.isSelected() && !beta.isSelected() && first.get().equals(newest.apply(false)), "Wrong stable tab: " + first.get());
                runOnMainSync(beta::performClick);
                check(beta.isSelected() && !stable.isSelected() && first.get().equals(newest.apply(true)), "Wrong betas tab: " + first.get());
            } else check(first.get().equals(newest.apply(false)), "Without betas only stable versions should show: " + first.get());
            runOnMainSync(dialog[0]::dismiss);
            check(!shown.contains("Secret") && !shown.contains("Invalid"), "What's new shows drafts or invalid versions: " + shown);
            java.util.List<ReleaseNotes> saved = activity.savedNotes();
            java.util.List<String> versions = new java.util.ArrayList<>();
            for (ReleaseNotes release : saved) versions.add(release.version());
            String installed = activity.getPackageManager().getPackageInfo(activity.getPackageName(), 0).versionName;
            check(versions.indexOf(installed) == 0 && versions.contains("1.5.49.43b") && versions.contains("1.5.49.22b") && versions.contains("1.5.49.15") &&
                new java.util.HashSet<>(versions).size() == versions.size(), "The app does not keep the notes of every version: " + versions);
            for (ReleaseNotes release : saved) check(!release.date().isEmpty() && !release.text().startsWith("No notes"), "Saved notes are incomplete: " + release);
            check(ReleaseNotes.merged(saved, null) == saved && ReleaseNotes.merged(saved, java.util.List.of()).equals(saved),
                "Saved versions disappear when GitHub has none");
            java.util.List<ReleaseNotes> newer = new java.util.ArrayList<>(releases);
            newer.addAll(saved.subList(0, 2));
            java.util.List<ReleaseNotes> all = ReleaseNotes.merged(saved, newer);
            check(all.size() == saved.size() + releases.size() && all.get(0).version().equals("2.0.1b") && all.subList(releases.size(), all.size()).equals(saved),
                "Newer versions should come first, once each: " + all);
        } catch (org.json.JSONException | android.content.pm.PackageManager.NameNotFoundException e) { throw new AssertionError(e); }
    }

    private void checkProblemReport(MainActivity activity, String version) {
        check("E/OnlyFy: at [link] and [link] by [e-mail]".equals(
            ProblemReport.clean("E/OnlyFy: at https://open.spotify.com/track/1?si=2 and spotify:track:3 by some.one@example.com")),
            "Reports should not contain links or addresses");
        android.util.Log.e("AndroidRuntime", "Report test https://example.com/private");
        for (int i = 0; i < 3; i++) EventLog.w("OnlyFy", "Log test https://example.com/private");
        try { EventLog.crash(Thread.currentThread(), new IllegalStateException("Crash test", new RuntimeException("Its cause"))); }
        catch (Exception error) { throw new AssertionError(error); }
        String log = EventLog.recent(300);
        check(log.contains(" App: started, ") && log.contains("App: WARNING Log test [link]\n    (the same 2 more times)\n") &&
            log.contains("java.lang.IllegalStateException: Crash test\n    at app.onlyfy.SmokeInstrumentation.checkProblemReport") &&
            log.contains("    caused by java.lang.RuntimeException: Its cause") && !log.contains("example.com"), "The log misses something: " + log);
        for (int i = 0; i < 4000; i++) EventLog.add("App", "filling the log to its limit " + i);
        check(EventLog.recent(300).split("\n").length == 300 && EventLog.recent(20).contains("limit 3999"), "The log lost its newest lines");
        long size = 0;
        for (java.io.File file : new java.io.File(getTargetContext().getFilesDir(), "log").listFiles()) size += file.length();
        check(size < 220 * 1024, "The log grows without a limit: " + size);
        String[] errors = new String[1];
        await(() -> (errors[0] = ProblemReport.recentErrors()).contains("Report test [link]"), "Recent errors were not read");
        android.app.AlertDialog[] dialog = new android.app.AlertDialog[1];
        runOnMainSync(() -> dialog[0] = activity.showProblemReport(errors[0]));
        waitForIdleSync();
        TextView details = dialog[0].getWindow().getDecorView().findViewWithTag("onlyfy-report-details");
        check(!details.isShown(), "The long text of the report should start closed");
        runOnMainSync(() -> dialog[0].getWindow().getDecorView().findViewWithTag("onlyfy-report-show").performClick());
        check(details.isShown(), "The text of the report cannot be read");
        for (String tag : new String[]{"onlyfy-report-save", "onlyfy-report-share", "onlyfy-report-github"})
            check(dialog[0].getWindow().getDecorView().findViewWithTag(tag).isShown(), tag + " is missing");
        check(dialog[0].getButton(android.content.DialogInterface.BUTTON_NEUTRAL).getVisibility() != View.VISIBLE, "The report has more than one button at the bottom");
        String text = details.getText().toString();
        check(text.contains("OnlyFy " + version) && text.contains(android.os.Build.MODEL) && text.contains("Report test [link]") && text.contains("Log, newest last:") && text.contains("limit 3999"),
            "The report should show everything it contains: " + text);
        String url = ProblemReport.issueUrl("It & breaks?\nBadly", version, text + "\nlast line".repeat(2000));
        check(url.length() <= 7000 && url.startsWith("https://github.com/gatofile/OnlyFy/issues/new?title=It%20%26%20breaks%3F&body=It%20%26%20breaks%3F%0ABadly") &&
            url.contains("last%20line"), "Wrong report address: " + url.length() + " " + url.substring(0, 200));
        checkSavedReport(dialog[0], version);
        runOnMainSync(() -> dialog[0].dismiss());
        waitForIdleSync();
    }

    /** The file in Downloads has what was typed and the whole log, more than the menu shows. */
    private void checkSavedReport(android.app.AlertDialog dialog, String version) {
        android.content.ContentResolver files = getTargetContext().getContentResolver();
        android.net.Uri downloads = android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI;
        String[] columns = {"_id", "_display_name", "relative_path"};
        String mine = "_display_name LIKE 'OnlyFy-report-%'";
        files.delete(downloads, mine, null);
        runOnMainSync(() -> {
            View content = dialog.getWindow().getDecorView();
            ((TextView)content.findViewWithTag("onlyfy-report-text")).setText("It stopped – twice");
            content.findViewWithTag("onlyfy-report-save").performClick();
        });
        String[] saved = new String[3];
        await(() -> {
            try (android.database.Cursor found = files.query(downloads, columns, mine + " AND is_pending = 0", null, null)) {
                if (found == null || !found.moveToFirst()) return false;
                for (int i = 0; i < 3; i++) saved[i] = found.getString(i);
                return true;
            }
        }, "The report was not saved in Downloads");
        check(saved[1].startsWith("OnlyFy-report-" + version + "-") && saved[1].endsWith(".txt") && saved[2].startsWith("Download"),
            "The report has a wrong name or place: " + saved[2] + saved[1]);
        android.net.Uri file = android.net.Uri.withAppendedPath(downloads, saved[0]);
        try (java.io.InputStream in = files.openInputStream(file)) {
            String text = new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
            check(text.startsWith("It stopped – twice\n\nOnlyFy " + version) && text.contains(android.os.Build.MODEL) && text.contains("Report test [link]") &&
                text.contains("limit 3999") && text.split("\n").length > 1000, "The saved report misses something: " + text.length() + " " + text.substring(0, Math.min(600, text.length())));
        } catch (java.io.IOException error) { throw new AssertionError(error); }
        check(dialog.isShowing(), "Saving the report closed its menu");
        files.delete(file, null, null);
    }

    private void checkBetaIndex() {
        try {
            String sample = """
                [{"tag_name":"v1.4.1.02b","draft":false,"prerelease":true,"assets":[{"name":"update.json","state":"uploaded","browser_download_url":"https://untrusted.invalid/update.json"}]},
                 {"tag_name":"v1.4.1","draft":false,"prerelease":true,"assets":[{"name":"OnlyFy.apk","state":"uploaded"}]},
                 {"tag_name":"v1.5.0","draft":true,"prerelease":true,"assets":[{"name":"update.json","state":"uploaded"}]},
                 {"tag_name":"v1.5.00","draft":false,"prerelease":false,"assets":[{"name":"update.json","state":"uploaded"}]},
                 {"tag_name":"v../evil","draft":false,"prerelease":true,"assets":[{"name":"update.json","state":"uploaded"}]}]
                """;
            check(BetaReleaseIndex.tags(sample).equals(java.util.Collections.singletonList("v1.4.1.02b")),
                "Prerelease index failed to filter stable, draft, missing metadata and invalid tag");
        } catch (org.json.JSONException e) { throw new AssertionError(e); }
    }

    private void checkSharedDialogs(MainActivity activity) {
        android.app.AlertDialog[] dialog = new android.app.AlertDialog[1];
        AtomicBoolean clicked = new AtomicBoolean();
        runOnMainSync(() -> dialog[0] = new OnlyFyDialog.Builder(activity)
            .setTitle("Playback settings").setMessage("A reusable OnlyFy dialog.")
            .setPositiveButton("Continue",(d,w)->clicked.set(true)).setNegativeButton("Cancel",null).show());
        waitForIdleSync();
        check(dialog[0].getButton(android.content.DialogInterface.BUTTON_POSITIVE).getBackground() instanceof android.graphics.drawable.RippleDrawable,
            "Shared dialog is missing rounded card background");
        runOnMainSync(() -> dialog[0].getButton(android.content.DialogInterface.BUTTON_POSITIVE).performClick());
        await(clicked::get, "Shared popup button failed");
    }

    private void checkUpdateConsent(MainActivity activity) throws java.io.IOException {
        UpdateInfo update=UpdateInfo.validate("app.onlyfi","OnlyFy","app.onlyfi",1,1000,"99.0.0",
            "https://github.com/gatofile/OnlyFy/releases/download/v99.0.0/OnlyFy-99.0.0.apk","0".repeat(64));
        runOnMainSync(()->{
            activity.updates.setAutomaticUpdates(true);
            UpdatePrompt prompt=activity.updates.offer(update,false);
            check(prompt!=null&&prompt.isShowing(),"An automatic check must offer the update before downloading");
            check(prompt.findViewById(R.id.update_progress_group).getVisibility()!=View.VISIBLE,
                "Download progress appeared before consent");
            prompt.findViewById(R.id.update_secondary).performClick();
            check(activity.updates.offer(update,false)==null,"Later must dismiss the automatic offer");
            UpdatePrompt manual=activity.updates.offer(update,true);
            check(manual!=null&&manual.isShowing(),"A manual check should offer a previously declined update");
            manual.dismiss();
            activity.updates.setAutomaticUpdates(false);
        });
    }

    private void checkStartupUpdateTiming(MainActivity activity) throws java.io.IOException {
        UpdateInfo update=UpdateInfo.validate("app.onlyfi","OnlyFy","app.onlyfi",1,1000,"99.0.0",
            "https://github.com/gatofile/OnlyFy/releases/download/v99.0.0/OnlyFy-99.0.0.apk","0".repeat(64));
        runOnMainSync(()->{
            android.content.SharedPreferences prefs=activity.getSharedPreferences("onlyfy",android.content.Context.MODE_PRIVATE);
            prefs.edit().remove("updateOfferStable").putBoolean("betaUpdates",false).putBoolean("autoDownload",false).apply();
            UpdateChecker early=new UpdateChecker(activity);
            early.resume();
            early.setAutomaticUpdates(true);
            early.acceptResult(update,false,false);
            UpdatePrompt prompt=early.finishStartup(true);
            check(prompt!=null&&prompt.isShowing(),"A ready update must appear at the startup transition");
            prompt.dismiss();
            early.close();

            prefs.edit().remove("updateOfferStable").putBoolean("autoDownload",false).apply();
            UpdateChecker late=new UpdateChecker(activity);
            late.resume();
            late.setAutomaticUpdates(true);
            check(late.finishStartup(true)==null,"Startup must proceed without an update result");
            late.acceptResult(update,false,false);
            check(late.finishStartup(true)==null,"A late update must not reopen the startup window");
            check(late.waiting()==update,"A late update must show its dot");
            late.setAutomaticUpdates(false);
            check(late.waiting()==null,"No dot when updates are not checked");
            late.setAutomaticUpdates(true);
            UpdatePrompt manualOffer=late.offer(update,false);
            check(manualOffer!=null&&manualOffer.isShowing(),"A late automatic result must not have shown a dialog");
            manualOffer.dismiss();
            late.close();

            prefs.edit().putBoolean("autoDownload",false).apply();
            UpdateChecker cached=new UpdateChecker(activity);
            cached.resume();
            cached.setAutomaticUpdates(true);
            UpdatePrompt cachedPrompt=cached.finishStartup(true);
            check(cachedPrompt!=null&&cachedPrompt.isShowing(),"A previously checked update must be ready on the next launch");
            cached.close();
            prefs.edit().remove("updateOfferStable").putBoolean("autoDownload",false).apply();
        });
    }

    private void checkStartupProgress(MainActivity activity) {
        FyApp app=(FyApp)activity.getApplication();
        runOnMainSync(()->{
            android.widget.ProgressBar bar=activity.getWindow().getDecorView().findViewWithTag("onlyfy-startup-progress");
            check(bar!=null,"Missing startup progress bar");
            // The real page may have opened by now.
            app.phonePageReady=false;
            app.pagePainted=false;
            activity.showStartupState();
            var progress=app.session.getProgressDelegate();
            check(progress!=null,"Missing Gecko page progress delegate");
            progress.onPageStart(app.session,"https://open.spotify.com/");
            progress.onProgressChange(app.session,42);
            check(bar.isShown()&&!bar.isIndeterminate()&&bar.getProgress()==42,
                "Loading bar must reflect the browser's progress");
            progress.onProgressChange(app.session,30);
            check(bar.getProgress()==42,"Progress went backwards during a document load");
            progress.onPageStop(app.session,false);
            check(bar.isShown()&&!bar.isIndeterminate()&&bar.getProgress()==42,
                "Failed load should stop animating");
            progress.onPageStart(app.session,"https://open.spotify.com/");
            check(!bar.isIndeterminate()&&bar.getProgress()==0,"Retry should reset the progress");
            progress.onPageStop(app.session,true);
            check(bar.isIndeterminate(),"Preparing the player should show indeterminate progress");
            progress.onPageStart(app.session,"about:blank");
            progress.onPageStop(app.session,true);
            app.navigationStarted=true;
            progress.onPageStart(app.session,"https://open.spotify.com/");
            progress.onProgressChange(app.session,60);
            check(!app.pagePainted,"A new page must not count as painted");
            progress.onPageStart(app.session,"about:blank");
            progress.onPageStop(app.session,true);
            check(!bar.isIndeterminate()&&bar.getProgress()==60,"The browser's empty page must not look like a loaded Spotify");
            progress.onPageStart(app.session,"https://open.spotify.com/");
            app.session.getContentDelegate().onFirstComposite(app.session);
            app.session.getContentDelegate().onFirstContentfulPaint(app.session);
            check(bar.isShown(),"A painted page still gets a moment to finish");
            activity.checkStartup();
            check(!bar.isShown(),"A page that can be seen must open without its ready message");
            app.phonePageReady=false;
            activity.showStartupState();
            check(bar.isShown(),"The loading screen should be back for the next check");
            app.phonePageReady=true;
            app.session.getContentDelegate().onFirstComposite(app.session);
            check(!bar.isShown(),"The progress bar must disappear when the player opens");
            // Spotify's error stays hidden, also over a page that was open.
            app.playing=true;
            app.pageFailed(true);
            check(!bar.isShown()&&!app.pageFailed,"An error must not cover a player with music");
            app.playing=false;
            app.pageFailed(false);
            check(bar.isShown()&&app.pageFailed,"Spotify's error page was left on the screen");
            activity.checkStartup();
            check(bar.isShown(),"The startup timer showed Spotify's error page");
            progress.onPageStart(app.session,"https://open.spotify.com/");
            check(!app.pageFailed,"A new page must start without the old error");
            // The reload comes by itself.
            app.pageFailed(false);
        });
        await(()->!app.pageFailed,"The error page was not loaded again");
    }

    private void checkUpdatePrompts(Activity activity) {
        for (UpdatePrompt.Stage stage : UpdatePrompt.Stage.values()) {
            AtomicBoolean actionCalled = new AtomicBoolean();
            UpdatePrompt[] shown = new UpdatePrompt[1];
            boolean downloading = stage == UpdatePrompt.Stage.DOWNLOADING;
            Runnable action = () -> actionCalled.set(true);
            runOnMainSync(() -> {
                UpdatePrompt prompt = new UpdatePrompt(activity, stage, "1.3.2", "A new thing\nAnother",
                    downloading ? null : action, downloading ? action : null);
                prompt.show();
                if (downloading) prompt.setDownloadProgress(43);
                shown[0] = prompt;
            });
            waitForIdleSync();
            UpdatePrompt prompt = shown[0];
            TextView version = prompt.findViewById(R.id.update_version);
            check(version.isShown() && "OnlyFy 1.3.2".contentEquals(version.getText()), "Update version must be visible");
            TextView notes = prompt.findViewById(R.id.update_notes);
            check(notes.isShown() == (stage == UpdatePrompt.Stage.AVAILABLE) &&
                (!notes.isShown() || "A new thing\nAnother".contentEquals(notes.getText())), "Wrong release notes for " + stage);
            Button button = prompt.findViewById(downloading ? R.id.update_secondary : R.id.update_primary);
            android.graphics.Rect visible = new android.graphics.Rect();
            int minimum = Math.round(48 * activity.getResources().getDisplayMetrics().density);
            check(button.getGlobalVisibleRect(visible) && visible.height() >= minimum, "Update action is clipped for " + stage);
            if (downloading) {
                ProgressBar progress = prompt.findViewById(R.id.update_progress);
                check(progress.getVisibility() == View.VISIBLE && !progress.isIndeterminate() && progress.getProgress() == 43,
                    "Download progress did not update");
                runOnMainSync(() -> prompt.setDownloadProgress(100));
                TextView label = prompt.findViewById(R.id.update_progress_label);
                check(progress.isIndeterminate() && activity.getText(R.string.update_verifying).equals(label.getText()),
                    "Verification status did not display");
            }
            runOnMainSync(button::performClick);
            check(actionCalled.get() && !prompt.isShowing(), "Update action did not dismiss " + stage);
        }
    }

    private void checkSpotifyLinks(MainActivity activity) {
        FyApp app = (FyApp)activity.getApplication();
        await(() -> app.ready && app.navigationStarted, "Cold-start link did not start navigation");
        check("https://open.spotify.com/track/4cOdK2wGLETKBW3PvgPWqT?si=onlyfy-test".equals(app.lastSpotifyNavigation),
            "Cold-start link was replaced by the home page");
        org.mozilla.geckoview.GeckoSession session = app.session;

        // A normally shared HTTPS URL must resolve to OnlyFy once the user selects its domains.
        for (String url : new String[] {
                "https://open.spotify.com/playlist/37i9dQZF1DXcBWIGoYBM5M",
                "https://spotify.link/example",
                "https://spotify.app.link/example",
                "spotify:album:6JWc4iAiJ9FjyK0g7aD6Hj" }) {
            Intent view = new Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE);
            java.util.List<android.content.pm.ResolveInfo> handlers = activity.getPackageManager().queryIntentActivities(view.setPackage(activity.getPackageName()), android.content.pm.PackageManager.MATCH_DEFAULT_ONLY);
            check(handlers.stream().anyMatch(info -> activity.getPackageName().equals(info.activityInfo.packageName)),
                "Missing registered intent handler: " + url);
        }
        String warm = "https://open.spotify.com/album/6JWc4iAiJ9FjyK0g7aD6Hj?si=warm";
        runOnMainSync(() -> activity.startActivity(new Intent(Intent.ACTION_VIEW, android.net.Uri.parse(warm))
            .addCategory(Intent.CATEGORY_BROWSABLE).setPackage(activity.getPackageName())));
        await(() -> warm.equals(app.lastSpotifyNavigation), "Warm link did not navigate");
        check(app.session == session && app.activity.get() == activity, "Warm link must reuse the persistent activity/session");

        runOnMainSync(() -> activity.startActivity(new Intent(Intent.ACTION_VIEW, android.net.Uri.parse("spotify:episode:123abc"))
            .addCategory(Intent.CATEGORY_BROWSABLE).setPackage(activity.getPackageName())));
        String episode = "https://open.spotify.com/episode/123abc";
        await(() -> episode.equals(app.lastSpotifyNavigation), "spotify: URI did not navigate as HTTPS");
        runOnMainSync(() -> activity.startActivity(new Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://open.spotify.com.evil.test/track/abc"))
            .setClass(activity, MainActivity.class)));
        waitForIdleSync();
        check(episode.equals(app.lastSpotifyNavigation), "An invalid explicit intent must not navigate");
    }

    private static String asset(android.content.Context context, String path) throws java.io.IOException {
        try (java.io.InputStream stream = context.getAssets().open(path)) {
            java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
            byte[] buffer = new byte[4096]; int n;
            while ((n = stream.read(buffer)) != -1) bytes.write(buffer, 0, n);
            return new String(bytes.toByteArray(), java.nio.charset.StandardCharsets.UTF_8);
        }
    }

    private void checkBundledExtensions(FyApp app) throws Exception {
        for (String folder : new String[]{"appearance", "ublock"}) {
            String expected = new org.json.JSONObject(asset(getTargetContext(), folder + "/manifest.json")).getString("version");
            org.mozilla.geckoview.WebExtension extension = app.extensions.get(folder);
            check(extension != null && extension.metaData != null && expected.equals(extension.metaData.version),
                "Stale installed " + folder + " extension, expected version " + expected);
        }
    }

    private void checkDialogLayout(MainActivity activity) throws java.io.IOException {
        FyApp app = (FyApp)activity.getApplication();
        await(() -> app.ready && app.navigationStarted, "Gecko did not initialize for dialog layout test");
        String html = asset(getContext(), "dialog-engine.html")
            .replace("/*ONLYFY_CSS*/", asset(getTargetContext(), "appearance/dark.css"))
            .replace("/*ONLYFY_JS*/", asset(getTargetContext(), "appearance/mobile-layout.js"));
        String uri = "data:text/html;base64," + Base64.encodeToString(html.getBytes(java.nio.charset.StandardCharsets.UTF_8), Base64.NO_WRAP);
        java.util.concurrent.atomic.AtomicReference<String> result = new java.util.concurrent.atomic.AtomicReference<>("");
        runOnMainSync(() -> {
            app.session.setContentDelegate(new org.mozilla.geckoview.GeckoSession.ContentDelegate() {
                @Override public void onTitleChange(org.mozilla.geckoview.GeckoSession s, String title) {
                    if (title != null && title.startsWith("OnlyFy dialog ")) result.set(title);
                }
                @Override public void onFirstContentfulPaint(org.mozilla.geckoview.GeckoSession s) {
                    app.pagePainted = true; activity.showStartupState();
                }
            });
            app.session.setNavigationDelegate(null);
            app.session.getSettings().setViewportMode(org.mozilla.geckoview.GeckoSessionSettings.VIEWPORT_MODE_MOBILE);
            app.session.loadUri(uri);
        });
        await(() -> !result.get().isEmpty(), "Gecko dialog test did not report a result");
        check("OnlyFy dialog PASS".equals(result.get()), result.get());
        checkTapBesideMenu(activity, app);
    }

    /** A real finger beside an open menu closes the menu and does not press what lies behind. */
    private void checkTapBesideMenu(MainActivity activity, FyApp app) throws java.io.IOException {
        String html = asset(getContext(), "tap-engine.html")
            .replace("/*ONLYFY_CSS*/", asset(getTargetContext(), "appearance/dark.css"))
            .replace("/*ONLYFY_JS*/", asset(getTargetContext(), "appearance/mobile-layout.js"));
        String uri = "data:text/html;base64," + Base64.encodeToString(html.getBytes(java.nio.charset.StandardCharsets.UTF_8), Base64.NO_WRAP);
        java.util.concurrent.atomic.AtomicReference<String> title = new java.util.concurrent.atomic.AtomicReference<>("");
        runOnMainSync(() -> {
            app.session.setContentDelegate(new org.mozilla.geckoview.GeckoSession.ContentDelegate() {
                @Override public void onTitleChange(org.mozilla.geckoview.GeckoSession s, String text) {
                    if (text != null && text.startsWith("OnlyFy tap ")) title.set(text);
                }
                // Without this OnlyFy takes the page for one that never showed, and loads it again after a while.
                @Override public void onFirstContentfulPaint(org.mozilla.geckoview.GeckoSession s) {
                    app.pagePainted = true; activity.showStartupState();
                }
            });
            app.session.loadUri(uri);
        });
        int row = 0;
        for (String way : new String[]{"pointerdown", "mousedown", "click"}) {
            float height = (row++ * 16 + 8) / 100f;
            try { await(() -> title.get().equals("OnlyFy tap open " + way), "The menu that closes with " + way + " did not open"); }
            catch (AssertionError error) { throw new AssertionError(error.getMessage() + ", the page says: " + title.get()); }
            tapPage(activity, height);
            try { await(() -> title.get().startsWith("OnlyFy tap closed"), "A tap beside the menu did not close it"); }
            catch (AssertionError error) { throw new AssertionError(error.getMessage() + " with " + way + ": " + title.get()); }
            check(title.get().equals("OnlyFy tap closed nothing"), "A tap beside a menu pressed or highlighted what lay behind: " + title.get());
            tapPage(activity, height);
            try { await(() -> !title.get().startsWith("OnlyFy tap closed"), "The page stayed blocked after a menu closed"); }
            catch (AssertionError error) { throw new AssertionError(error.getMessage() + " with " + way + ": " + title.get()); }
        }
        await(() -> title.get().equals("OnlyFy tap done"), "The tap test did not end");
    }

    private void tapPage(MainActivity activity, float height) {
        runOnMainSync(() -> {
            org.mozilla.geckoview.GeckoView gecko = findGeckoView(activity.getWindow().getDecorView());
            long when = SystemClock.uptimeMillis();
            for (int action : new int[]{android.view.MotionEvent.ACTION_DOWN, android.view.MotionEvent.ACTION_UP}) {
                android.view.MotionEvent touch = android.view.MotionEvent.obtain(when,
                    when + (action == android.view.MotionEvent.ACTION_UP ? 80 : 0), action, gecko.getWidth()/2f, gecko.getHeight()*height, 0);
                touch.setSource(android.view.InputDevice.SOURCE_TOUCHSCREEN);
                gecko.dispatchTouchEvent(touch);
                touch.recycle();
            }
        });
    }

    private final java.util.concurrent.atomic.AtomicReference<java.util.List<android.media.browse.MediaBrowser.MediaItem>>
        carItems = new java.util.concurrent.atomic.AtomicReference<>();
    private android.media.browse.MediaBrowser carBrowser;
    private android.media.session.MediaController carController;

    private void connectCarBeforeActivity() {
        FyApp app = (FyApp)getTargetContext().getApplicationContext();
        AtomicBoolean connected = new AtomicBoolean();
        runOnMainSync(() -> {
            carBrowser = new android.media.browse.MediaBrowser(getTargetContext(),
                new android.content.ComponentName(getTargetContext(), CarMediaService.class),
                new android.media.browse.MediaBrowser.ConnectionCallback() {
                    @Override public void onConnected() {
                        carController = new android.media.session.MediaController(getTargetContext(), carBrowser.getSessionToken());
                        carBrowser.subscribe(carBrowser.getRoot(), new android.media.browse.MediaBrowser.SubscriptionCallback() {
                            @Override public void onChildrenLoaded(String parentId, java.util.List<android.media.browse.MediaBrowser.MediaItem> children) {
                                carItems.set(children);
                            }
                        });
                        connected.set(true);
                    }
                }, null);
            carBrowser.connect();
        });
        await(connected::get, "Android Auto media browser failed to connect at cold start");
        await(() -> carItems.get() != null, "Android Auto got no tabs");
        // A fifth item, playable or not, turns the last tab into "More".
        check(carItems.get().stream().map(android.media.browse.MediaBrowser.MediaItem::getMediaId).toList().equals(
            java.util.stream.Stream.of("home","library","queue").map(tab -> CarBrowseBridge.SECTION + tab).toList()),
            "Expected the tabs Home, Library and Queue, got " + carItems.get());
        await(() -> carController.getPlaybackState() != null &&
            carController.getPlaybackState().getState() == android.media.session.PlaybackState.STATE_PAUSED &&
            (carController.getPlaybackState().getActions() & android.media.session.PlaybackState.ACTION_PLAY)!=0,
            "Idle media session should offer Play");
        check(app.runtime == null && app.activity.get() == null && !app.playing,
            "Cold car connection must not launch phone UI or start audio");
        check(getTargetContext().getSystemService(android.app.NotificationManager.class).getActiveNotifications().length == 0,
            "Cold car connection must not post a notification");
        check(carBrowser.getRoot().equals(CarMediaService.ROOT), "Unexpected media browser root");
        if (carBrowseTest || carStartTest) return;
        // An explicit car browse starts a real browser without opening an activity.
        android.util.Log.i("OnlyFyCarTest","Start private viewport from cold car");
        runOnMainSync(app::ensureCarDisplay);
        await(() -> app.runtime != null && app.hasCarDisplay() && app.activity.get() == null,
            "Car-only browser has no offscreen viewport");
        android.util.Log.i("OnlyFyCarTest","Cold car viewport ready");
    }

    private java.util.concurrent.atomic.AtomicReference<java.util.List<android.media.browse.MediaBrowser.MediaItem>> subscribeCar(String parent) {
        java.util.concurrent.atomic.AtomicReference<java.util.List<android.media.browse.MediaBrowser.MediaItem>> items=new java.util.concurrent.atomic.AtomicReference<>();
        runOnMainSync(()->carBrowser.subscribe(parent,new android.media.browse.MediaBrowser.SubscriptionCallback() {
            @Override public void onChildrenLoaded(String id,java.util.List<android.media.browse.MediaBrowser.MediaItem> children) {items.set(children); android.util.Log.i("OnlyFyCarTest","Received "+id+" "+children);}
        }));
        return items;
    }
    private boolean hasCarItem(java.util.List<android.media.browse.MediaBrowser.MediaItem> items,String id,String title,boolean playable) {
        return items!=null && items.stream().anyMatch(item->id.equals(item.getMediaId()) && title.contentEquals(item.getDescription().getTitle()) &&
            (playable?item.isPlayable():item.isBrowsable()));
    }
    /** Android Auto starts before there is internet: Home shows its last lists, and the page loads by itself later. */
    private void checkCarStart() throws Exception {
        FyApp app = (FyApp)getTargetContext().getApplicationContext();
        try (CarFixtureServer server = new CarFixtureServer()) {
            server.down = true;
            // Like Spotify when its player is not ready: the first press turns Play into Pause, and nothing is heard.
            server.extra = "<button data-testid=\"control-button-playpause\" aria-label=\"Play\">Play</button><script>{" +
                "const bar=document.querySelector('[data-testid=control-button-playpause]');let presses=0;bar.onclick=()=>{" +
                "const start=bar.getAttribute('aria-label')==='Play';bar.setAttribute('aria-label',start?'Pause':'Play');" +
                "if(!start)audio.pause();else if(++presses>1)play('Car song');};}</script>";
            CarForYou.save(app, "home", new org.json.JSONArray().put(new org.json.JSONObject()
                .put("path", "/playlist/lasthome").put("title", "Last playlist").put("artwork", "https://i.scdn.co/image/fixture-art")));
            runOnMainSync(() -> app.carFixtureOrigin = server.origin());
            connectCarBeforeActivity();
            var home = subscribeCar(CarBrowseBridge.SECTION + "home");
            await(() -> home.get() != null, "Home shows only the circle while the page cannot load", 45_000L);
            check(home.get().size() == 1 && hasCarItem(home.get(), CarBrowseBridge.PREFIX + "/playlist/lasthome", "Last playlist", false),
                "Home does not show its last lists: " + home.get());
            await(() -> app.pageFailed, "The page that did not load was not noticed");
            check(app.activity.get() == null && !app.playing, "The start in the car opened the phone or played music");
            server.down = false;
            // Nobody touches the car screen.
            await(() -> hasCarItem(home.get(), CarBrowseBridge.PREFIX + "/playlist/testplaylist", "Car playlist", false),
                "Home was not read after the connection came back", 90_000L);
            check(!app.pageFailed && !app.playing, "The page still counts as failed, or music started");
            carController.getTransportControls().play();
            await(() -> PlaybackService.starting(), "Play in the car did not start anything");
            await(() -> app.playing && carHasTitle("Car song"), "A press that Spotify's player missed was not repeated", 30_000L);
            SystemClock.sleep(3_000L);
            check(app.playing && !PlaybackService.starting() && app.activity.get() == null, "The music did not stay on after the start");
            runOnMainSync(() -> carBrowser.disconnect());
        }
    }
    /** The car and the phone draw the page at different scales. The phone gets its own back, also in a screen that stayed open. */
    private void checkPhoneScale(FyApp app, CarFixtureServer server, MainActivity phone) throws java.io.IOException {
        int own = Math.round(phone.getResources().getDisplayMetrics().density * 100);
        check(own > 150, "This phone has the scale of the car, so the test says nothing");
        for (int drive = 0; drive < 3; drive++) {
            awaitScale(server, own, "on the phone, after going to the car " + drive + " times");
            runOnMainSync(() -> phone.moveTaskToBack(true));
            await(app::hasCarDisplay, "The car did not get the page back");
            awaitScale(server, 100, "in the car");
            android.os.ParcelFileDescriptor start = getUiAutomation().executeShellCommand(
                "am start -n " + getTargetContext().getPackageName() + "/app.onlyfy.MainActivity");
            try (java.io.InputStream output = new android.os.ParcelFileDescriptor.AutoCloseInputStream(start)) {
                while (output.read() != -1) {}
            }
            await(() -> !app.hasCarDisplay() && phone.isPhoneVisible(), "The phone did not take the page back");
            check(app.activity.get() == phone, "The phone opened a new screen, so the test says nothing");
        }
        awaitScale(server, own, "on the phone at the end");
        check(server.width < 600, "The page is too wide for the phone layout: " + server.width);
    }

    private void awaitScale(CarFixtureServer server, int scale, String where) {
        try {
            await(() -> Math.abs(server.scale - scale) < 5, "", 15_000L);
        } catch (AssertionError failure) {
            throw new AssertionError("The page is drawn at " + server.scale + " % instead of " + scale + " % " + where + ", " + server.width + " wide", failure);
        }
    }

    private void checkCarBrowse() throws Exception {
        FyApp app=(FyApp)getTargetContext().getApplicationContext();
        try(CarFixtureServer server=new CarFixtureServer()) {
            server.extra = CarFixtureServer.TELLS_SCALE;
            runOnMainSync(() -> {
                app.carFixtureOrigin = server.origin();
                checkCarServiceUpgrade(app);
            });
            connectCarBeforeActivity();
            check(app.runtime==null && !app.playing,"Browsing woke the player");
            var forYou=checkEmptyForYou(app);
            var home=subscribeCar(CarBrowseBridge.SECTION+"home");
            try {
                await(()->hasCarItem(home.get(),CarBrowseBridge.PREFIX+"/playlist/testplaylist","Car playlist",false),"Missing rendered home playlist");
            } catch(AssertionError failure){
                throw new AssertionError("Missing rendered home playlist; received "+home.get()+" browserReady="+app.ready+" navigationStarted="+app.navigationStarted+" pagePainted="+app.pagePainted+" error="+app.error,failure);
            }
            check(home.get().stream().anyMatch(item->(CarBrowseBridge.PREFIX+"/playlist/testplaylist").equals(item.getMediaId())&&
                item.getDescription().getIconUri()!=null),"Missing Pickasso recommendation artwork URI");
            check(home.get().stream().noneMatch(item->item.getMediaId().contains("/section/recommended")),
                "Home should omit the Show all row");
            checkBundledExtensions(app);
            check(!app.playing,"Browsing unexpectedly started music");
            checkForYou(app,forYou);
            var library=subscribeCar(CarBrowseBridge.SECTION+"library");
            await(()->hasCarItem(library.get(),CarBrowseBridge.PREFIX+"/playlist/testplaylist","Car playlist",false)&&
                hasCarItem(library.get(),CarBrowseBridge.PREFIX+"/playlist/testplaylist2","Car playlist 2",false)&&
                hasCarItem(library.get(),CarBrowseBridge.PREFIX+"/artist/testartist","Car artist",false),
                "Missing artist or playlist in the combined Library");
            check(library.get().stream().anyMatch(item->item.getMediaId().startsWith(CarBrowseBridge.PREFIX+"/onlyfy-local/artist/")&&
                "Other artist".contentEquals(item.getDescription().getTitle())),"Missing linkless artist in the combined Library");
            var queue=subscribeCar(CarBrowseBridge.SECTION+"queue");
            await(() -> {
                var items = queue.get();
                return items != null && items.stream()
                    .filter(item -> item.isPlayable() && "Queued song".contentEquals(item.getDescription().getTitle()))
                    .map(android.media.browse.MediaBrowser.MediaItem::getMediaId).distinct().count() == 2;
            }, "Expected two playable occurrences of the asynchronously rendered queue track");
            check(queue.get().stream().noneMatch(SmokeInstrumentation::hasHeading), "The queue has a heading");
            var artist=subscribeCar(CarBrowseBridge.PREFIX+"/artist/testartist");
            try {
                await(()->hasCarItem(artist.get(),CarBrowseBridge.PREFIX+"/track/artisttrack","Artist song",true),"Missing artist popular track");
            } catch (AssertionError failure) {
                throw new AssertionError("Missing artist popular track; received "+artist.get(),failure);
            }
            check(artist.get().stream().allMatch(item -> item.isPlayable()),"Artist page must not return album/artist links");
            var playlist=subscribeCar(CarBrowseBridge.PREFIX+"/playlist/testplaylist");
            await(()->hasCarItem(playlist.get(),CarBrowseBridge.PREFIX+"/track/testtrack","Car song",true),"Missing rendered playlist track");
            check(!app.playing,"Opening playlist unexpectedly started music");
            carController.getTransportControls().playFromMediaId(CarBrowseBridge.PREFIX+"/track/testtrack",null);
            await(()->app.playing && carHasTitle("Car song"),"Selecting track did not start playback");
            check(app.activity.get()==null,"Car playback launched a phone Activity");
            Activity phone = startActivitySync(new Intent(getTargetContext(), MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            await(() -> !app.hasCarDisplay(),"Phone did not take over the car browser");
            checkPhoneScale(app, server, (MainActivity)phone);
            runOnMainSync(phone::finish);
            await(() -> app.activity.get()==null && app.hasCarDisplay(),"Car browser did not reattach after phone exit");
            check(app.playing && carHasTitle("Car song"),"Closing the phone interrupted Android Auto playback");
            java.util.concurrent.atomic.AtomicReference<org.json.JSONObject> listResult=new java.util.concurrent.atomic.AtomicReference<>();
            runOnMainSync(()->app.carBrowse.toggleMode("shuffle",listResult::set));
            await(()->listResult.get()!=null && app.carBrowse.shuffleMode()==1,"Shuffle setting did not turn on");
            listResult.set(null);
            runOnMainSync(()->app.carBrowse.request("playList","/playlist/testplaylist",listResult::set));
            await(()->listResult.get()!=null,"Play list did not return");
            check(listResult.get().optBoolean("ok") && listResult.get().optBoolean("modeApplied"),"Play list did not start normally");
            await(()->app.carBrowse.shuffleMode()==0 && app.playing,"Normal list Play must disable shuffle");
            carController.getTransportControls().pause();
            await(()->!app.playing,"Could not pause the loaded track before Shuffle Play");
            listResult.set(null);
            runOnMainSync(()->app.carBrowse.requestFromList("playList","/playlist/testplaylist","/playlist/testplaylist",true,listResult::set));
            await(()->listResult.get()!=null,"Shuffle list did not return");
            check(listResult.get().optBoolean("ok") && listResult.get().optBoolean("modeApplied"),"Shuffle list did not start");
            await(()->app.carBrowse.shuffleMode()==1 && carHasTitle("Shuffle song"),"Bottom-player Shuffle must be enabled before native list Play");
            listResult.set(null);
            runOnMainSync(()->app.carBrowse.request("playList","/playlist/testplaylist",listResult::set));
            await(()->listResult.get()!=null && app.carBrowse.shuffleMode()==0 && carHasTitle("Car song"),"Normal Play must start first song and disable shuffle");
            listResult.set(null);
            runOnMainSync(()->app.carBrowse.request("browse","/artist/testartist",listResult::set));
            await(()->CarBrowseBridge.items(listResult.get()).stream().anyMatch(item->
                "Artist song".contentEquals(item.getDescription().getTitle())),"Artist page did not open during playback");
            check(app.playing&&carHasTitle("Car song"),"Opening an artist page interrupted the current song");
            java.util.concurrent.atomic.AtomicReference<android.media.browse.MediaBrowser.MediaItem> currentItem =
                new java.util.concurrent.atomic.AtomicReference<>();
            runOnMainSync(() -> carBrowser.getItem(CarMediaService.CURRENT, new android.media.browse.MediaBrowser.ItemCallback() {
                @Override public void onItemLoaded(android.media.browse.MediaBrowser.MediaItem item) {
                    currentItem.set(item);
                }
            }));
            await(() -> currentItem.get()!=null &&
                "Car song".contentEquals(currentItem.get().getDescription().getTitle()),
                "Android Auto could not load the current song");

            await(()->hasCarItem(carItems.get(),CarBrowseBridge.SECTION+"library","Library",false),"Missing native Library tab");
            await(()->carController.getPlaybackState().getCustomActions().size()==2,"Missing shuffle and loop buttons");
            check(carController.getPlaybackState().getCustomActions().get(0).getAction().equals(PlaybackService.CAR_SHUFFLE)
                && carController.getPlaybackState().getCustomActions().get(1).getAction().equals(PlaybackService.CAR_REPEAT),
                "Wrong custom action order");
            carController.getTransportControls().sendCustomAction(PlaybackService.CAR_SHUFFLE,null);
            await(()->app.carBrowse.shuffleMode()==1 && carController.getPlaybackState().getCustomActions().get(0).getIcon()==R.drawable.ic_car_shuffle_on,"Shuffle did not really switch on");
            carController.getTransportControls().sendCustomAction(PlaybackService.CAR_SHUFFLE,null);
            await(()->app.carBrowse.shuffleMode()==2 && carController.getPlaybackState().getCustomActions().get(0).getIcon()==R.drawable.ic_car_shuffle_smart,"Smart Shuffle did not switch on");
            carController.getTransportControls().sendCustomAction(PlaybackService.CAR_SHUFFLE,null);
            await(()->app.carBrowse.shuffleMode()==0,"Shuffle did not really switch off");
            carController.getTransportControls().sendCustomAction(PlaybackService.CAR_REPEAT,null);
            await(()->app.carBrowse.repeatMode()==1 && carController.getPlaybackState().getCustomActions().get(1).getIcon()==R.drawable.ic_car_repeat_on,"Loop all did not switch on");
            carController.getTransportControls().sendCustomAction(PlaybackService.CAR_REPEAT,null);
            await(()->app.carBrowse.repeatMode()==2 && carController.getPlaybackState().getCustomActions().get(1).getIcon()==R.drawable.ic_car_repeat_one,"Loop one did not switch on");
            carController.getTransportControls().sendCustomAction(PlaybackService.CAR_REPEAT,null);
            await(()->app.carBrowse.repeatMode()==0,"Loop did not switch off");
            await(()->carController.getMetadata().getLong(android.media.MediaMetadata.METADATA_KEY_DURATION)>0,
                "Missing track duration");
            await(()->(carController.getPlaybackState().getActions() & android.media.session.PlaybackState.ACTION_SEEK_TO)!=0,"Missing seek action");
            carController.getTransportControls().skipToNext();
            await(()->carHasTitle("Car next"),"Next track control did not reach player");
            carController.getTransportControls().skipToPrevious();
            await(()->carHasTitle("Car song"),"Previous track control did not reach player");
            carController.getTransportControls().seekTo(7000);
            await(()->carController.getPlaybackState().getPosition()>=6500,"Seek control did not reach player");
            carController.getTransportControls().pause();
            await(()->!app.playing,"Car pause did not reach selected track");
            java.util.concurrent.atomic.AtomicReference<org.json.JSONObject> interruptedBrowse=new java.util.concurrent.atomic.AtomicReference<>();
            runOnMainSync(()->{
                app.carBrowse.request("browse","library",interruptedBrowse::set);
                app.carBrowse.toggleMode("shuffle",response->{});
                app.carBrowse.toggleMode("repeat",response->{});
            });
            await(()->app.carBrowse.shuffleMode()==1&&app.carBrowse.repeatMode()==1,
                "Headless Shuffle and Loop did not wait for the temporarily disabled transport");
            await(()->interruptedBrowse.get()!=null && interruptedBrowse.get().optBoolean("ok"),
                "Mode actions interrupted Library browsing");
            check(!app.playing&&app.activity.get()==null,"Mode controls resumed audio or required a phone Activity");
            carController.getTransportControls().play();
            await(()->app.playing,"Car resume did not reach selected track");
            java.util.concurrent.atomic.AtomicReference<org.json.JSONObject> browseDuringPlayback=new java.util.concurrent.atomic.AtomicReference<>();
            runOnMainSync(()->app.carBrowse.request("searchBrowse","While playing",browseDuringPlayback::set));
            await(()->CarBrowseBridge.items(browseDuringPlayback.get()).stream().anyMatch(item->
                "While playing".contentEquals(item.getDescription().getTitle())),"Search while playing did not return the album");
            check(app.playing&&carHasTitle("Car song"),"Search interrupted the current song");
            browseDuringPlayback.set(null);
            runOnMainSync(()->app.carBrowse.request("browse","home",browseDuringPlayback::set));
            await(()->CarBrowseBridge.items(browseDuringPlayback.get()).stream().anyMatch(item->
                "Car playlist".contentEquals(item.getDescription().getTitle())),"First Home request did not return Home content");
            check(app.playing&&carHasTitle("Car song"),"Returning Home interrupted the current song");
            // The real player gets quieter, stops, and is as loud as before for the next song.
            // Long enough for a test phone that stands still for a few seconds.
            runOnMainSync(()->app.sleepTimer.start(15_000L));
            try {
                await(()->carHasTitle("Quiet song")&&app.playing,"The sleep timer did not make the player quieter");
            } catch (AssertionError error) {
                throw new AssertionError(error.getMessage() + "; title " + app.title + ", playing " + app.playing + ", volume " + app.sleepTimer.volume(), error);
            }
            await(()->!app.playing,"The sleep timer did not pause the player");
            await(()->carHasTitle("Car song"),"The player stayed quiet after the sleep timer");
            carController.getTransportControls().play();
            await(()->app.playing,"The player did not start again after the sleep timer");
            carController.getTransportControls().stop();
            await(()->carController.getPlaybackState().getState()==android.media.session.PlaybackState.STATE_PAUSED,
                "Stop did not return to available idle player");
            java.util.concurrent.atomic.AtomicReference<org.json.JSONObject> searchResult=new java.util.concurrent.atomic.AtomicReference<>();
            runOnMainSync(()->app.carBrowse.request("searchBrowse","Retry album",searchResult::set));
            await(()->CarBrowseBridge.items(searchResult.get()).stream().anyMatch(item->
                "Retry album".contentEquals(item.getDescription().getTitle())),
                "Search did not reload a stalled Spotify document and find the album");
            searchResult.set(null);
            runOnMainSync(()->app.carBrowse.request("browse","/playlist/batchfixture",searchResult::set));
            await(()->searchResult.get()!=null,"First playlist batch did not return");
            for (int first = 0; first < 420; first += 50) {
                var response = searchResult.get();
                var batch = CarBrowseBridge.items(response);
                int tracks = Math.min(50, 420 - first);
                check(batch.size() == tracks + 1, "Expected only the new tracks and Play All");
                for (int offset = 0; offset < tracks; offset++)
                    check(("Batch song " + (first + offset + 1)).contentEquals(batch.get(offset + 1).getDescription().getTitle()),
                        "Playlist batch lost its order");
                var cursor = response.optJSONObject("nextCursor");
                check((cursor != null) == (first + tracks < 420), "Unexpected playlist continuation");
                if (cursor != null) {
                    searchResult.set(null);
                    runOnMainSync(() -> app.carBrowse.requestNextPage("/playlist/batchfixture",cursor,searchResult::set));
                    await(() -> searchResult.get() != null,"Next playlist batch did not return");
                }
            }
            // The car reads a playlist in pages of the chosen size.
            searchResult.set(null);
            runOnMainSync(() -> app.carBrowse.request("browse","/playlist/batchfixture",searchResult::set));
            var whole = new java.util.ArrayList<String>();
            for (int request = 0; request < 25; request++) {
                await(() -> searchResult.get() != null,"Whole playlist batch did not return");
                var response = searchResult.get();
                check(response.optBoolean("ok"),"Whole playlist batch failed");
                for (var item : CarBrowseBridge.items(response))
                    if (!item.getMediaId().startsWith(CarBrowseBridge.PLAY)) whole.add(item.getMediaId());
                var cursor = response.optJSONObject("nextCursor");
                if (cursor == null) break;
                searchResult.set(null);
                runOnMainSync(() -> app.carBrowse.requestNextPage("/playlist/batchfixture",cursor,
                    20,searchResult::set));
            }
            check(whole.size() == 420,"Expected all 420 tracks, got " + whole.size());
            for (int i = 0; i < 420; i++)
                check((CarBrowseBridge.PREFIX+"/track/batch"+i).equals(whole.get(i)),"Whole playlist lost its order");
            runOnMainSync(() -> {
                check(app.carBrowse.knownItem(CarBrowseBridge.PREFIX+"/track/batch0") != null,"First song is unavailable");
                check(app.carBrowse.knownItem(CarBrowseBridge.PREFIX+"/track/batch419") != null,"Last song is unavailable");
            });
            checkCarLists(app);
            checkCarSearch();
            checkCarRetry(app);
            checkCoverSizes();
            runOnMainSync(() -> carBrowser.disconnect());
        }
    }

    /** Titles in one string, with > for a row that opens another list. */
    private static String carRows(java.util.List<android.media.browse.MediaBrowser.MediaItem> items) {
        return items == null ? "" : items.stream().map(item -> (item.isBrowsable() ? ">" : "") + item.getDescription().getTitle())
            .collect(java.util.stream.Collectors.joining("|"));
    }

    private static boolean hasHeading(android.media.browse.MediaBrowser.MediaItem row) {
        var extras = row.getDescription().getExtras();
        return extras != null && extras.containsKey(androidx.media.utils.MediaConstants.DESCRIPTION_EXTRAS_KEY_CONTENT_STYLE_GROUP_TITLE);
    }

    private static String batchSongs(int from, int to) {
        return java.util.stream.IntStream.range(from, to).mapToObj(i -> "Batch song " + (i + 1)).collect(java.util.stream.Collectors.joining("|"));
    }

    private static String hugeSongs(int from, int to) {
        return java.util.stream.IntStream.range(from, to).mapToObj(i -> "Huge song with a longer name " + (i + 1)).collect(java.util.stream.Collectors.joining("|"));
    }

    /** Collects every version of a page the way an app with the support library gets it. */
    private android.support.v4.media.MediaBrowserCompat subscribeCompat(String parent, java.util.List<String> seen) {
        var browser = new java.util.concurrent.atomic.AtomicReference<android.support.v4.media.MediaBrowserCompat>();
        runOnMainSync(() -> {
            browser.set(new android.support.v4.media.MediaBrowserCompat(getTargetContext(),
                new android.content.ComponentName(getTargetContext(), CarMediaService.class),
                new android.support.v4.media.MediaBrowserCompat.ConnectionCallback() {
                    @Override public void onConnected() {
                        browser.get().subscribe(parent, new android.support.v4.media.MediaBrowserCompat.SubscriptionCallback() {
                            @Override public void onChildrenLoaded(String id, java.util.List<android.support.v4.media.MediaBrowserCompat.MediaItem> items) {
                                var parcel = android.os.Parcel.obtain();
                                parcel.writeTypedList(items);
                                android.util.Log.i("OnlyFyTest", "Compat page of " + items.size() + " rows, " + parcel.dataSize() + " bytes");
                                parcel.recycle();
                                seen.add(items.stream().map(item -> (item.isBrowsable() ? ">" : "") + item.getDescription().getTitle())
                                    .collect(java.util.stream.Collectors.joining("|")));
                            }
                        });
                    }
                }, null));
            browser.get().connect();
        });
        return browser.get();
    }

    private static String letterSongs(int from, int to) {
        return java.util.stream.IntStream.range(from, to).mapToObj(i -> (char)('A' + i * 7 % 26) + " song " + (i + 1))
            .collect(java.util.stream.Collectors.joining("|"));
    }

    private java.util.List<android.media.browse.MediaBrowser.MediaItem> openCarList(String id, String expected) {
        var rows = subscribeCar(id);
        try {
            await(() -> expected.equals(carRows(rows.get())), "Wrong rows in " + id);
        } catch (AssertionError failure) {
            throw new AssertionError(failure.getMessage() + ": expected " + expected + ", got " + carRows(rows.get()), failure);
        }
        return rows.get();
    }

    private static String titleOf(android.media.browse.MediaBrowser.MediaItem item) {
        return item.getDescription().getTitle().toString();
    }

    // Playlists in the car, on Android Auto's own screen.
    private void checkCarLists(FyApp app) {
        String list = CarBrowseBridge.PREFIX + "/playlist/letterfixture", top = "Play|Shuffle|";
        app.getSharedPreferences("onlyfy", android.content.Context.MODE_PRIVATE).edit().remove("car_list_size").commit();
        // The whole list by default, past the 50 songs that one request brings.
        var whole = openCarList(list, top + letterSongs(0, 130));
        var transport = carController.getTransportControls();
        // A song starts while a long list is still read; that list is complete afterwards.
        var reading = subscribeCar(CarBrowseBridge.PREFIX + "/playlist/batchfixture");
        SystemClock.sleep(1_500L);
        transport.playFromMediaId(whole.get(3).getMediaId(), null);
        await(() -> app.playing && carHasTitle(titleOf(whole.get(3))), "A song did not start while a list was read", 40_000L);
        // All 420 songs on one page, so Android Auto's letters know every one of them.
        await(() -> (top + batchSongs(0, 420)).equals(carRows(reading.get())), "The long list is not complete", 120_000L);
        var many = reading.get();
        // A smaller size opens the page early, and the other songs join it without a tap.
        app.saveCarListSize(20);
        var seen = java.util.Collections.synchronizedList(new java.util.ArrayList<String>());
        String huge = CarBrowseBridge.PREFIX + "/playlist/hugefixture";
        var growing = subscribeCompat(huge, seen);
        await(() -> !seen.isEmpty(), "The first songs did not show", 60_000L);
        check(seen.get(0).equals(top + hugeSongs(0, 20)), "Wrong first songs: " + seen.get(0));
        // All 2600 songs reach an app that uses the support library, as Android Auto may.
        await(() -> seen.contains(top + hugeSongs(0, 2600)), "The other songs did not join the page", 180_000L);
        check(app.playing && carHasTitle(titleOf(whole.get(3))), "Reading a list changed the music");
        app.saveCarListSize(CatalogPagination.DEFAULT_PAGE);
        runOnMainSync(growing::disconnect);
        // Another song, a list and a shuffled list while music plays. The page with the letters
        // ignores a press during playback, the other one does not.
        String testlist = CarBrowseBridge.PREFIX + "/playlist/testplaylist";
        transport.playFromMediaId(whole.get(7).getMediaId(), null);
        await(() -> app.playing && carHasTitle(titleOf(whole.get(7))), "A song did not start over another one", 40_000L);
        var small = openCarList(testlist, "Play|Shuffle|Car song|Shuffle song");
        transport.playFromMediaId(small.get(0).getMediaId(), null);
        await(() -> app.playing && carHasTitle("Car song"), "A list did not start over a song", 40_000L);
        transport.playFromMediaId(small.get(3).getMediaId(), null);
        await(() -> app.playing && carHasTitle("Shuffle song"), "A song did not start over a list", 40_000L);
        transport.playFromMediaId(whole.get(0).getMediaId(), null);
        await(() -> app.playing && !carHasTitle("Shuffle song"), "A list did not start over a song on a page that ignores the press", 40_000L);
        transport.playFromMediaId(small.get(1).getMediaId(), null);
        await(() -> app.playing && app.carBrowse.shuffleMode() == 1 && (carHasTitle("Car song") || carHasTitle("Shuffle song")),
            "A shuffled list did not start over a song", 60_000L);
        // Play and Shuffle in a library list without a link, over music and from silence.
        var library = subscribeCar(CarBrowseBridge.SECTION + "library");
        await(() -> library.get() != null && library.get().stream().anyMatch(item -> "Linkless list".contentEquals(item.getDescription().getTitle())), "No library list without a link", 60_000L);
        String linkless = library.get().stream().filter(item -> "Linkless list".contentEquals(item.getDescription().getTitle())).findFirst().get().getMediaId();
        check(linkless.startsWith(CarBrowseBridge.PREFIX + "/onlyfy-local/playlist/"), "The library list has a link: " + linkless);
        var own = openCarList(linkless, "Play|Shuffle|Car song|Shuffle song");
        for (boolean silent : new boolean[]{false, true}) {
            for (int row : new int[]{0, 1}) {
                transport.playFromMediaId(whole.get(7).getMediaId(), null);
                await(() -> app.playing && carHasTitle(titleOf(whole.get(7))), "No music before the library list", 60_000L);
                if (silent) {
                    transport.pause();
                    await(() -> !app.playing, "The music did not pause");
                }
                transport.playFromMediaId(own.get(row).getMediaId(), null);
                await(() -> app.playing && (carHasTitle("Car song") || row == 1 && carHasTitle("Shuffle song")) && app.carBrowse.shuffleMode() == row,
                    (row == 0 ? "Play" : "Shuffle") + " in a library list did not start it, silent=" + silent, 60_000L);
            }
        }
        // Android Auto shows its letters only next to a list without a heading.
        for (var rows : java.util.List.of(whole, many))
            check(rows.stream().noneMatch(SmokeInstrumentation::hasHeading), "A song list has a heading");
        String chosen = whole.get(100).getDescription().getTitle().toString();
        carController.getTransportControls().playFromMediaId(whole.get(100).getMediaId(), null);
        await(() -> app.playing && carHasTitle(chosen), "A song far down the list did not start");
        carController.getTransportControls().pause();
        await(() -> !app.playing, "The song far down the list did not pause");
        openCarList(CarBrowseBridge.PREFIX + "/playlist/testplaylist", "Play|Shuffle|Car song|Shuffle song");
        carController.getTransportControls().playFromMediaId(CarMediaService.SHUFFLE + "/playlist/testplaylist", null);
        await(() -> app.playing && app.carBrowse.shuffleMode() == 1, "Shuffle in a list did not start it shuffled");
        carController.getTransportControls().pause();
        await(() -> !app.playing, "The shuffled list did not pause");
    }

    /** Android Auto searches with every letter; only the whole text counts. */
    /** The Google app reads "For you" with its own connection, which a test cannot open. Its pages can be read. */
    private java.util.concurrent.atomic.AtomicReference<java.util.List<android.media.browse.MediaBrowser.MediaItem>> checkEmptyForYou(FyApp app) {
        String google = "com.google.android.googlequicksearchbox", suggested = androidx.media.MediaBrowserServiceCompat.BrowserRoot.EXTRA_SUGGESTED;
        Bundle hints = new Bundle();
        hints.putBoolean(suggested, true);
        check(CarMediaService.FOR_YOU.equals(CarMediaService.rootFor(google)), "Wrong page for the Google app");
        check(CarMediaService.ROOT.equals(CarMediaService.rootFor("com.google.android.projection.gearhead")), "Android Auto lost its tabs");
        // Version 002b had a switch that refused these suggestions. Left on, it must not matter.
        app.getSharedPreferences("onlyfy", android.content.Context.MODE_PRIVATE).edit().putBoolean("hide_for_you", true).commit();
        AtomicBoolean connected = new AtomicBoolean();
        var browser = new java.util.concurrent.atomic.AtomicReference<android.media.browse.MediaBrowser>();
        runOnMainSync(() -> {
            browser.set(new android.media.browse.MediaBrowser(getTargetContext(), new android.content.ComponentName(getTargetContext(), CarMediaService.class),
                new android.media.browse.MediaBrowser.ConnectionCallback() {
                    @Override public void onConnected() { connected.set(true); }
                }, hints));
            browser.get().connect();
        });
        await(connected::get, "The old For you switch still refuses the car");
        check(browser.get().getExtras().getBoolean(androidx.media.utils.MediaConstants.BROWSER_SERVICE_EXTRAS_KEY_SEARCH_SUPPORTED), "No search icon");
        runOnMainSync(browser.get()::disconnect);
        CarForYou.clear(app);
        // Nothing is saved yet, and still there are lists with covers on it, without waiting for a page.
        // The addresses of versions 003b and 004b get them too.
        for (String page : new String[]{"onlyfy:foryou", "onlyfy:foryou:list"}) {
            var old = subscribeCar(page);
            await(() -> old.get() != null && old.get().size() >= 4, "The earlier For you page is empty: " + page, 5_000L);
        }
        var list = subscribeCar(CarMediaService.FOR_YOU);
        await(() -> list.get() != null, "For you did not answer at once", 5_000L);
        var first = list.get();
        check(first.size() >= 4 && first.stream().allMatch(item -> item.isPlayable() && item.getDescription().getIconUri() != null &&
            CarMediaService.playedList(item.getMediaId()) != null), "Wrong first rows in For you: " + first);
        String notes = ProblemReport.details(app, "1", true, "");
        check(notes.contains(" connected ") && notes.contains("asked for For you: got " + first.size() + " lists, 0 of the user"),
            "The report does not say what the car got: " + notes);
        check(hasCarItem(first, CarBrowseBridge.PLAY + "/collection/tracks", "Liked Songs", true), "For you misses Liked Songs: " + first);
        for (var item : first) try (var cover = getTargetContext().getContentResolver().openInputStream(item.getDescription().getIconUri())) {
            check(android.graphics.BitmapFactory.decodeStream(cover) != null, "For you has a broken cover: " + item);
        } catch (java.io.IOException error) { throw new AssertionError("No cover in For you: " + item, error); }
        // Nobody opened Home: For you reads it by itself.
        await(() -> hasCarItem(list.get(), CarBrowseBridge.PLAY + "/playlist/testplaylist", "Car playlist", true), "For you did not read Home by itself", 120_000L);
        check(!app.playing, "For you started music");
        return list;
    }
    private void checkForYou(FyApp app, java.util.concurrent.atomic.AtomicReference<java.util.List<android.media.browse.MediaBrowser.MediaItem>> list) {
        String id = CarBrowseBridge.PLAY + "/playlist/testplaylist";
        await(() -> hasCarItem(list.get(), id, "Car playlist", true), "For you did not take over the lists of Home");
        check(id.equals(list.get().get(0).getMediaId()), "Home does not come first in For you: " + list.get());
        check(list.get().stream().allMatch(item -> item.isPlayable() && CarMediaService.playedList(item.getMediaId()) != null) && list.get().size() <= 10,
            "Wrong rows in For you: " + list.get());
        check(list.get().stream().anyMatch(item -> id.equals(item.getMediaId()) && item.getDescription().getIconUri() != null), "For you has no cover");
        // As after a restart, when nothing but the saved rows is known.
        runOnMainSync(app.carBrowse::clearCatalog);
        carController.getTransportControls().playFromMediaId(id, null);
        await(() -> app.playing && carHasTitle("Car song"), "A tile of For you did not start its music", 60_000L);
        carController.getTransportControls().pause();
        await(() -> !app.playing, "The music of For you did not pause");
    }
    private void checkCarSearch() {
        var browser = new java.util.concurrent.atomic.AtomicReference<android.support.v4.media.MediaBrowserCompat>();
        var answers = new java.util.concurrent.ConcurrentHashMap<String, String>();
        AtomicBoolean connected = new AtomicBoolean();
        runOnMainSync(() -> {
            browser.set(new android.support.v4.media.MediaBrowserCompat(getTargetContext(),
                new android.content.ComponentName(getTargetContext(), CarMediaService.class),
                new android.support.v4.media.MediaBrowserCompat.ConnectionCallback() {
                    @Override public void onConnected() { connected.set(true); }
                }, null));
            browser.get().connect();
        });
        await(connected::get, "The car search did not connect");
        String text = "While playing";
        for (int pass = 0; pass < 2; pass++) {
            answers.clear();
            for (int letters = 1; letters <= text.length(); letters++) {
                String typed = text.substring(0, letters);
                if (typed.endsWith(" ")) continue;
                runOnMainSync(() -> browser.get().search(typed, null, new android.support.v4.media.MediaBrowserCompat.SearchCallback() {
                    @Override public void onSearchResult(String query, Bundle extras, java.util.List<android.support.v4.media.MediaBrowserCompat.MediaItem> items) {
                        answers.put(query, items.stream().map(item -> String.valueOf(item.getDescription().getTitle())).toList().toString());
                    }
                    @Override public void onError(String query, Bundle extras) { answers.put(query, "error"); }
                }));
                // Slow enough that a search starts before the text is complete.
                SystemClock.sleep(letters == 5 ? 2_500L : 150L);
                if (pass == 0) check(answers.isEmpty(), "The search answered before the text was complete: " + answers);
            }
            await(() -> answers.size() == text.length() - 1, "Not every search was answered");
            check(answers.values().stream().allMatch("[While playing]"::equals), "Wrong search results: " + answers);
        }
        runOnMainSync(() -> browser.get().disconnect());
    }

    /** No row while a page loads, and a failed page is read again without another page. */
    private void checkCarRetry(FyApp app) {
        String id = CarBrowseBridge.SECTION + "queue", songs = "Queued song|Queued song";
        carController.getTransportControls().playFromMediaId(CarBrowseBridge.PREFIX + "/track/testtrack", null);
        openCarList(CarBrowseBridge.PREFIX + "/playlist/testplaylist", "Play|Shuffle|Car song|Shuffle song");
        carController.getTransportControls().play();
        await(() -> app.playing, "No music for the queue");
        var before = openCarList(id, songs);
        // The next song reads the open queue again. It fails here, so the old one stays.
        var queue = subscribeCar(id);
        await(() -> queue.get() != null && queue.get() != before, "The queue did not open");
        var shown = queue.get();
        // Also behind another page.
        openCarList(CarBrowseBridge.PREFIX + "/playlist/testplaylist", "Play|Shuffle|Car song|Shuffle song");
        check(queue.get() == shown, "The queue was read without a reason");
        carController.getTransportControls().skipToNext();
        await(() -> carHasTitle("Car next"), "The next song did not start");
        await(() -> queue.get() != shown, "The queue was not read again for the next song", 120_000L);
        check(carRows(queue.get()).equals(songs), "A failed refresh changed the queue: " + carRows(queue.get()));
        // A normal visit: nothing at all until the last try, then a row that opens no page.
        subscribeCar(CarBrowseBridge.SECTION + "library");
        var broken = subscribeCar(id);
        SystemClock.sleep(12_000L);
        check(broken.get() == null, "A loading page already shows " + broken.get());
        await(() -> broken.get() != null, "The queue never gave up", 120_000L);
        check(carRows(broken.get()).equals("Tap to retry") && broken.get().get(0).isPlayable() && !broken.get().get(0).isBrowsable(),
            "Wrong row for a page that failed: " + broken.get());
        carController.getTransportControls().seekTo(3_000L);
        SystemClock.sleep(1_000L);
        carController.getTransportControls().playFromMediaId(broken.get().get(0).getMediaId(), null);
        await(() -> carRows(broken.get()).equals(songs), "Tap to retry did not refresh the page");
        check(app.playing && carHasTitle("Car next"), "Tap to retry changed the music");
        carController.getTransportControls().pause();
        await(() -> !app.playing, "The music did not pause after the queue");
    }

    private void checkCoverSizes() {
        String i = "https://i.scdn.co/image/", hash = "2c5b24ecfa39523a75c993c4", mosaic = "https://mosaic.scdn.co/",
            liked = "https://misc.scdn.co/liked-songs/liked-songs-";
        String[][] covers = {{i + "ab67616d00004851" + hash, i + "ab67616d0000b273" + hash}, {i + "ab6761610000f178" + hash, i + "ab6761610000e5eb" + hash},
            {i + "ab67706c0000d72c" + hash, i + "ab67706c0000bebb" + hash}, {i + "ab67706f00000001" + hash, i + "ab67706f00000003" + hash},
            {mosaic + "60/" + hash, mosaic + "640/" + hash}, {liked + "64.png", liked + "640.png"},
            {i + "ab67616d0000b273" + hash, i + "ab67616d0000b273" + hash}, {i + "other", i + "other"}};
        for (String[] cover : covers)
            check(cover[1].equals(CarArtworkProvider.large(cover[0])), "Wrong large cover for " + cover[0] + ": " + CarArtworkProvider.large(cover[0]));
    }

    /** uBlock's settings must not touch the music or the page under them. */
    private void checkBlockerSettings(MainActivity activity, FyApp app) {
        await(() -> app.ready, "uBlock Origin did not start");
        for (int visit = 0; visit < 2; visit++) {
            java.util.concurrent.atomic.AtomicInteger pages = new java.util.concurrent.atomic.AtomicInteger();
            org.mozilla.geckoview.GeckoSession.ProgressDelegate[] before = new org.mozilla.geckoview.GeckoSession.ProgressDelegate[1];
            java.util.concurrent.atomic.AtomicReference<String> title = new java.util.concurrent.atomic.AtomicReference<>();
            runOnMainSync(() -> {
                before[0] = app.session.getProgressDelegate();
                app.session.setProgressDelegate(new org.mozilla.geckoview.GeckoSession.ProgressDelegate() {
                    @Override public void onPageStart(org.mozilla.geckoview.GeckoSession s, String url) { pages.incrementAndGet(); }
                });
                activity.showExtension("ublock");
                org.mozilla.geckoview.GeckoView options = activity.getWindow().getDecorView().findViewWithTag("onlyfy-options");
                check(options != null && options.getSession() != app.session, "uBlock's settings took the place of the player");
                org.mozilla.geckoview.GeckoSession.ContentDelegate shown = options.getSession().getContentDelegate();
                options.getSession().setContentDelegate(new org.mozilla.geckoview.GeckoSession.ContentDelegate() {
                    @Override public void onTitleChange(org.mozilla.geckoview.GeckoSession s, String text) { title.set(text); }
                    @Override public void onCrash(org.mozilla.geckoview.GeckoSession s) { shown.onCrash(s); }
                    @Override public void onKill(org.mozilla.geckoview.GeckoSession s) { shown.onKill(s); }
                });
            });
            await(() -> title.get() != null && title.get().contains("uBlock"), "uBlock's settings did not load");
            SystemClock.sleep(3_000L);
            check(app.playing && activity.showingOptions(), "Opening uBlock's settings stopped the music");
            runOnMainSync(activity::onBackPressed);
            waitForIdleSync();
            check(!activity.showingOptions(), "Back did not close uBlock's settings");
            SystemClock.sleep(1_000L);
            runOnMainSync(() -> app.session.setProgressDelegate(before[0]));
            check(app.playing && pages.get() == 0, "uBlock's settings left the page or stopped the music");
        }
    }

    private void checkSleepTimerAndWidget(MainActivity activity, FyApp app, android.media.session.MediaController controller) {
        checkWidget(activity, app, "OnlyFy Test", "Pause");
        // A set time, with the player going on until then.
        runOnMainSync(() -> app.sleepTimer.start(8_000L));
        check(app.sleepTimer.active() && app.playing, "The sleep timer stopped the music at once");
        // Both are read at the same moment: once the music has stopped, the volume goes back to normal.
        AtomicBoolean fading = new AtomicBoolean();
        await(() -> {
            fading.set(app.playing && app.sleepTimer.volume() < .5);
            return fading.get() || !app.playing;
        }, "The music did not fade before the sleep timer ended");
        check(fading.get(), "The music stopped before it was quiet");
        await(() -> !app.playing, "The sleep timer did not pause the music");
        check(!app.sleepTimer.active(), "The sleep timer did not end");
        await(() -> app.sleepTimer.volume() == 1, "The volume did not come back after the sleep timer");
        checkWidget(activity, app, "OnlyFy Test", "Play");
        controller.getTransportControls().play();
        await(() -> app.playing, "Music did not play again after the sleep timer");
        runOnMainSync(() -> { app.sleepTimer.start(1_500L); app.sleepTimer.cancel(); });
        SystemClock.sleep(2_500L);
        check(app.playing && app.sleepTimer.volume() == 1, "A sleep timer that was turned off paused the music or kept it quiet");
        for (int minutes=-1; minutes<=1500; minutes++)
            check(SleepTimer.offered(minutes) == (minutes > 0 && minutes <= 1440), "Wrong sleep timer choice " + minutes);
        // The next time starts with the time used last; the end of a song is not a time.
        runOnMainSync(() -> {
            try {
                app.sleepTimer.startMinutes(79);
                app.sleepTimer.cancel();
                app.sleepTimer.startEndOfSong();
                app.sleepTimer.cancel();
                check(new SleepTimer(app).state().getInt("last") == 79, "The last sleep timer was not saved");
                app.saveSleepMinutes(0);
                check(app.sleepTimer.state().getInt("last") == 30, "A wrong saved sleep timer was used");
            } catch (org.json.JSONException error) { throw new AssertionError(error); }
        });
        // The widget's own buttons, pressed as the home screen does.
        for (int press=0; press<2; press++) {
            boolean playing = app.playing;
            runOnMainSync(() -> PlayerWidget.views(app, R.layout.player_widget).apply(activity, new android.widget.FrameLayout(activity)).findViewById(R.id.widget_play).performClick());
            await(() -> app.playing != playing, "The widget's button did not " + (playing ? "pause" : "play"));
        }
        // The end of the song: a skipped song does not count, the end of the next one does.
        runOnMainSync(() -> { songAt(app, 15); app.sleepTimer.startEndOfSong(); });
        runOnMainSync(() -> PlayerWidget.views(app, R.layout.player_widget).apply(activity, new android.widget.FrameLayout(activity)).findViewById(R.id.widget_next).performClick());
        await(() -> "OnlyFy Next".equals(app.title), "The next song did not start");
        SystemClock.sleep(500L);
        check(app.playing && app.sleepTimer.active(), "Skipping a song ended the sleep timer");
        checkWidget(activity, app, "OnlyFy Next", "Pause");
        runOnMainSync(() -> { songAt(app, 27); app.sleepTimer.playbackChanged(); });
        SystemClock.sleep(1_000L);
        check(app.playing, "The sleep timer did not wait for the end of the song");
        await(() -> !app.playing, "The sleep timer did not stop at the end of the song");
        check(!app.sleepTimer.active(), "The sleep timer went on after the song");
        controller.getTransportControls().skipToPrevious();
        controller.getTransportControls().play();
        await(() -> app.playing && "OnlyFy Test".equals(app.title), "Music did not go on after the sleep timer");
    }

    private void checkClosedAfterDrive(FyApp app, android.app.NotificationManager notifications) {
        await(() -> app.activity.get() == null && getTargetContext().getSystemService(android.app.ActivityManager.class).getAppTasks().isEmpty(),
            "The window stayed after leaving the car");
        await(() -> PlaybackService.sessionToken() == null && notifications.getActiveNotifications().length == 0,
            "The player stayed after leaving the car");
        SystemClock.sleep(4_000L);
        check(!app.hasCarDisplay() && !app.carRequested && !app.playing, "Something started again after leaving the car");
        await(() -> app.session.isOpen() && app.media != null, "The page did not stay ready for the next drive", 1_000L);
    }

    /** While music plays: the sound changes only then, and both menus work. */
    private void checkEqualizerAndColors(MainActivity activity, FyApp app, android.media.session.MediaController controller) {
        // The closing test starts with it on, as after an earlier start.
        boolean saved = carEndTest;
        check(app.equalizer.on() == saved && app.equalizer.active() == saved, "The equalizer did not start as it was saved");
        check(AudioSessions.watching() == saved, "The equalizer looks at the sound while it is off");
        if (saved) check(AudioSessions.known() && !app.equalizer.everywhere(), "The saved equalizer changes other apps too");
        for (int preset=0; preset<EqualizerCurve.presets(); preset++) {
            int[] bars = EqualizerCurve.preset(preset);
            check(bars.length == 10 && java.util.Arrays.stream(bars).allMatch(bar -> Math.abs(bar) <= 10), "A preset is too strong");
        }
        int[] sample = {5, 0, 0, 0, 0, 0, 8, 0, 0, -4};
        check(EqualizerCurve.presets() == Equalizer.CUSTOM && EqualizerCurve.level(sample, 20) == 5 && EqualizerCurve.level(sample, 2_000) == 8 &&
            Math.abs(EqualizerCurve.level(sample, Math.sqrt(2_000 * 4_000.0)) - 4) < .01 && EqualizerCurve.level(sample, 20_000) == -4, "A bar changes the wrong tones");
        check(java.util.Arrays.equals(sample, EqualizerCurve.parse(EqualizerCurve.text(sample), Equalizer.MOST)) &&
            EqualizerCurve.parse("1,2", Equalizer.MOST) == null && EqualizerCurve.parse("a,0,0,0,0,0,0,0,0,0", Equalizer.MOST) == null, "The bars are not saved well");
        int rock = java.util.Arrays.asList(Equalizer.PRESETS).indexOf("Rock");
        android.app.AlertDialog[] menu = new android.app.AlertDialog[1];
        runOnMainSync(() -> {
            menu[0] = EqualizerMenu.show(activity, app.equalizer);
            View window = menu[0].getWindow().getDecorView();
            window.findViewWithTag("onlyfy-equalizer-preset-" + rock).performClick();
        });
        check(app.equalizer.on() && app.equalizer.active() && app.equalizer.preset() == rock, "The preset did not change the sound");
        check(app.equalizer.everywhere() != saved, "The equalizer changes the wrong sound");
        check((menu[0].getWindow().getDecorView().findViewWithTag("onlyfy-equalizer-late").getVisibility() == View.VISIBLE) != saved, "The menu is wrong about opening OnlyFy again");
        SystemClock.sleep(500L);
        runOnMainSync(() -> {
            View window = menu[0].getWindow().getDecorView();
            for (int i=0; i<10; i++) {
                View bar = window.findViewWithTag("onlyfy-equalizer-bar-" + i);
                check(bar.getWidth() >= 20 * activity.getResources().getDisplayMetrics().density, "A bar is too narrow");
            }
            // Drag the sixth bar all the way up, and a finger past its end.
            View bar = window.findViewWithTag("onlyfy-equalizer-bar-5");
            long now = SystemClock.uptimeMillis();
            float[] places = {bar.getHeight() / 2f, 40, -50};
            for (int i=0; i<4; i++) {
                android.view.MotionEvent touch = android.view.MotionEvent.obtain(now, now + i * 20, i == 0 ? android.view.MotionEvent.ACTION_DOWN : i == 3 ? android.view.MotionEvent.ACTION_UP : android.view.MotionEvent.ACTION_MOVE, bar.getWidth() / 2f, places[Math.min(i, 2)], 0);
                bar.dispatchTouchEvent(touch); touch.recycle();
            }
            check(bar.performAccessibilityAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD, null), "A screen reader cannot move a bar");
        });
        check(app.equalizer.active() && app.equalizer.preset() == Equalizer.CUSTOM && java.util.Arrays.equals(app.equalizer.bars(), new int[]{5, 5, 4, 2, -1, 11, 1, 3, 4, 5}), "The bars did not change the sound: " + java.util.Arrays.toString(app.equalizer.bars()));
        SystemClock.sleep(600L);
        runOnMainSync(() -> check(menu[0].getWindow().getDecorView().findViewWithTag("onlyfy-equalizer-preset-" + Equalizer.CUSTOM).getGlobalVisibleRect(new android.graphics.Rect()), "Custom is out of sight"));
        check(new Equalizer(app).preset() == Equalizer.CUSTOM && new Equalizer(app).bars()[5] == 11, "The bars were not saved");
        controller.getTransportControls().pause();
        // A slow phone takes a moment to pause; the equalizer lets go three seconds after that.
        await(() -> !app.playing, "The music did not pause for the equalizer");
        SystemClock.sleep(4_000L);
        check(!app.equalizer.everywhere(), "The equalizer changes other apps while OnlyFy is quiet");
        controller.getTransportControls().play();
        await(() -> app.playing && app.equalizer.active() && app.equalizer.everywhere() != saved, "The equalizer did not come back with the music");
        runOnMainSync(() -> {
            app.equalizer.choose(0); app.equalizer.turn(false);
            menu[0].dismiss();
            check(!app.equalizer.active(), "The equalizer did not turn off");
            check(Theme.choice() == 0 && !Theme.black() && Theme.pageAccent().isEmpty(), "The colors should start as Spotify's");
            Theme.saveBlack(activity, true); Theme.saveChoice(activity, 2); activity.themeChanged();
            check(((android.graphics.drawable.ColorDrawable)((android.view.ViewGroup)activity.findViewById(android.R.id.content)).getChildAt(0).getBackground()).getColor() == android.graphics.Color.BLACK && "#a970ff".equals(Theme.pageAccent()), "The colors did not change");
            Theme.load(activity);
            check(Theme.black() && Theme.choice() == 2, "The colors were not saved");
            for (int choice=0; choice<Theme.NAMES.length; choice++) {
                Theme.saveChoice(activity, choice);
                check(androidx.core.graphics.ColorUtils.calculateContrast(android.graphics.Color.WHITE, Theme.button) >= 4.4, Theme.NAMES[choice] + " makes buttons hard to read");
            }
            Theme.saveBlack(activity, false); Theme.saveChoice(activity, 0); activity.themeChanged();
        });
    }

    /** Every choice goes back after a confirmation, except beta updates. */
    private void checkRestoreDefaults(MainActivity activity, FyApp app) {
        var prefs = activity.getSharedPreferences("onlyfy", android.content.Context.MODE_PRIVATE);
        java.util.Map<String, ?> before = new java.util.HashMap<>(prefs.getAll());
        String stays = "Beta updates will stay on.";
        android.app.AlertDialog[] dialog = new android.app.AlertDialog[1];
        java.util.function.Supplier<String> message = () -> ((TextView)dialog[0].findViewById(android.R.id.message)).getText().toString();
        try {
            for (boolean beta : new boolean[]{false, true}) {
                runOnMainSync(() -> {
                    activity.updates.setBetaUpdates(beta);
                    activity.updates.setAutomaticUpdates(false);
                    app.saveAnimations(false); app.saveSleepAfterCar(false); app.saveCloseAfterCar(true); app.saveBluetoothWake(false); app.saveSleepMinutes(45);
                    app.equalizer.setBar(2, 7); app.equalizer.turn(true);
                    Theme.saveBlack(activity, true); Theme.saveChoice(activity, 3); activity.themeChanged();
                    Texts.choose(app, "de"); app.languageChanged();
                    prefs.edit().putInt("car_list_size", 7).putString("spotify_language", "en").putBoolean(MainActivity.LINK_SETUP_SHOWN, true).commit();
                    Texts.choose(app, "en");
                    dialog[0] = activity.confirmRestore();
                });
                waitForIdleSync();
                check(message.get().contains(stays) == beta, "Wrong words about beta updates: " + message.get());
                runOnMainSync(() -> dialog[0].getButton(android.content.DialogInterface.BUTTON_NEGATIVE).performClick());
                waitForIdleSync();
                check(Theme.choice() == 3 && app.equalizer.on() && app.closeAfterCar(), "Cancel restored the defaults");
                runOnMainSync(() -> dialog[0] = activity.confirmRestore());
                waitForIdleSync();
                runOnMainSync(() -> dialog[0].getButton(android.content.DialogInterface.BUTTON_POSITIVE).performClick());
                waitForIdleSync();
                check(activity.updates.betaUpdatesEnabled() == beta, "Restoring the defaults changed beta updates");
                check(activity.updates.automaticUpdatesEnabled() && app.animations() && app.sleepAfterCar() && !app.closeAfterCar() && app.wantsBluetoothWake() && bluetoothReceiver(app) == android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DEFAULT && app.sleepMinutes() == 30 && app.savedMobileLayout(), "A setting was not restored");
                check(app.carListSize() == CatalogPagination.pageSize(CatalogPagination.DEFAULT_PAGE), "The list size was not restored");
                check(Theme.choice() == 0 && !Theme.black(), "The colors were not restored");
                check(!app.equalizer.on() && !app.equalizer.active() && app.equalizer.preset() == 0, "The equalizer was not restored");
                check(Texts.SAME_AS_SPOTIFY.equals(Texts.chosen(activity)) && "en".equals(prefs.getString("spotify_language", null)), "The language was not restored");
                check(prefs.getBoolean(MainActivity.LINK_SETUP_SHOWN, false), "A notice that was already read would come back");
            }
        } finally {
            runOnMainSync(() -> {
                activity.updates.setBetaUpdates(Boolean.TRUE.equals(before.get("betaUpdates")));
                var edit = prefs.edit().clear();
                before.forEach((name, value) -> {
                    if (value instanceof Boolean flag) edit.putBoolean(name, flag);
                    else if (value instanceof Integer number) edit.putInt(name, number);
                    else if (value instanceof Long number) edit.putLong(name, number);
                    else if (value instanceof String text) edit.putString(name, text);
                });
                edit.commit();
                Texts.load(app); app.languageChanged();
            });
        }
    }

    private View widget(FyApp app, int layout) {
        View[] shown = new View[1];
        runOnMainSync(() -> shown[0] = PlayerWidget.views(app, layout).apply(getTargetContext(), new android.widget.FrameLayout(getTargetContext())));
        return shown[0];
    }

    private void pressWidget(FyApp app, int button) {
        View shown = widget(app, R.layout.player_widget_buttons);
        runOnMainSync(() -> shown.findViewById(button).performClick());
    }

    /** Whether the ad on a page that loads now is asked for. */
    private boolean loadsAd(FyApp app, CarFixtureServer server) {
        int pages = server.pages.get();
        server.ads.set(0);
        runOnMainSync(() -> app.session.reload());
        await(() -> server.pages.get() > pages, "The page did not load again");
        SystemClock.sleep(2_000L);
        return server.ads.get() > 0;
    }

    private android.widget.Switch blockerSwitch(MainActivity activity) {
        runOnMainSync(activity::settings);
        waitForIdleSync();
        return activity.moreSettingsDialog.getWindow().getDecorView().findViewWithTag("onlyfy-ad-blocker");
    }

    /** Run twice: the first start turns it off, the next one finds it off and turns it on again. */
    private void checkAdBlocker() throws Exception {
        FyApp app = (FyApp)getTargetContext().getApplicationContext();
        boolean second = !app.adBlocker();
        try (CarFixtureServer server = new CarFixtureServer()) {
            server.withAd = true;
            runOnMainSync(() -> {
                app.carFixtureOrigin = server.origin();
                app.getSharedPreferences("onlyfy", android.content.Context.MODE_PRIVATE).edit().putBoolean(MainActivity.LINK_SETUP_SHOWN, true).commit();
            });
            MainActivity phone = (MainActivity)startActivitySync(new Intent(getTargetContext(), MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            await(() -> app.ready && app.phonePageReady, "OnlyFy did not start with the ad blocker " + (second ? "off" : "on"));
            check(loadsAd(app, server) == second, second ? "The ad blocker did not stay off" : "The ad blocker does not block");
            android.widget.Switch toggle = blockerSwitch(phone);
            check(toggle != null && toggle.isChecked() != second, "The switch does not show the ad blocker");
            int pages = server.pages.get();
            runOnMainSync(toggle::performClick);
            await(() -> server.pages.get() > pages, "The switch did not reload the page");
            check(app.extensions.get("ublock").metaData.enabled == second, "The switch did not reach the ad blocker");
            if (second) {
                // It needs a moment to read its lists.
                boolean ad = true;
                for (int attempt = 0; attempt < 5 && ad; attempt++) ad = loadsAd(app, server);
                check(!ad, "The ad blocker did not turn on again");
            }
            else check(loadsAd(app, server), "The ad blocker still blocks when it is off");
            runOnMainSync(phone::finish);
        }
    }

    /** Spotify fails a few times while OnlyFy opens. Nobody has to see that or tap anything. */
    private void checkFailedPage() throws Exception {
        FyApp app = (FyApp)getTargetContext().getApplicationContext();
        try (CarFixtureServer server = new CarFixtureServer()) {
            java.util.Collections.addAll(server.failures, "text", "dialog", "text");
            runOnMainSync(() -> {
                app.carFixtureOrigin = server.origin();
                app.getSharedPreferences("onlyfy", android.content.Context.MODE_PRIVATE).edit().putBoolean(MainActivity.LINK_SETUP_SHOWN, true).commit();
            });
            Activity phone = startActivitySync(new Intent(getTargetContext(), MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            View bar = phone.getWindow().getDecorView().findViewWithTag("onlyfy-startup-progress");
            boolean[] told = new boolean[1];
            await(() -> {
                boolean works = server.failures.isEmpty() && !app.pageFailed;
                told[0] |= app.pageFailed;
                if (!works) check(bar.isShown(), "Spotify's error page was shown, still to fail: " + server.failures);
                return works && !bar.isShown();
            }, "OnlyFy did not get past Spotify's errors: " + server.failures);
            check(told[0], "The page did not report its errors");
            SystemClock.sleep(3_000L);
            check(!app.pageFailed && app.phonePageReady && !bar.isShown(), "The page that works was taken for an error");
            // Spotify stops while it is open.
            server.failures.add("dialog");
            runOnMainSync(() -> app.session.reload());
            await(server.failures::isEmpty, "The page was not loaded again");
            await(() -> app.pageFailed && bar.isShown(), "An error after the start was not noticed");
            await(() -> !app.pageFailed && !bar.isShown(), "OnlyFy did not recover from a later error");
            checkBackInPage((MainActivity)phone, app, server);
            runOnMainSync(phone::finish);
        }
    }

    /** The Back button closes what is open in the page, then goes back a page, and then leaves OnlyFy. */
    private void checkBackInPage(MainActivity phone, FyApp app, CarFixtureServer server) {
        java.util.concurrent.atomic.AtomicReference<String> title = new java.util.concurrent.atomic.AtomicReference<>("");
        server.extra = "<script>setTimeout(()=>{history.pushState({},'','/playlist/before');history.pushState({},'','/playlist/back');history.pushState({},'','/playlist/back');const menu=document.createElement('div');" +
            "menu.setAttribute('role','menu');menu.style.cssText='position:fixed;left:20px;top:200px;width:200px';" +
            "menu.innerHTML='<button role=\"menuitem\">Share</button>';document.body.append(menu);" +
            "menu.addEventListener('keydown',e=>{if(e.key==='Escape'){menu.remove();document.title='Back: closed on '+location.pathname;}});" +
            "addEventListener('popstate',()=>setTimeout(()=>document.title='Back: page '+location.pathname,300));" +
            "document.title='Back: open';},4000);</script>";
        runOnMainSync(() -> {
            app.session.setContentDelegate(new org.mozilla.geckoview.GeckoSession.ContentDelegate() {
                @Override public void onTitleChange(org.mozilla.geckoview.GeckoSession s, String text) {
                    if (text != null && text.startsWith("Back: ")) title.set(text);
                }
                @Override public void onFirstContentfulPaint(org.mozilla.geckoview.GeckoSession s) {
                    app.pagePainted = true; phone.showStartupState();
                }
            });
            app.session.reload();
        });
        await(() -> title.get().equals("Back: open"), "The page for the Back test did not open");
        await(phone::hasWindowFocus, "OnlyFy did not get the focus for the Back test");
        sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK);
        await(() -> !title.get().equals("Back: open"), "Back did nothing with a menu open");
        SystemClock.sleep(1_500L);
        check(title.get().equals("Back: closed on /playlist/back"), "Back with a menu open also left the page: " + title.get());
        sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK);
        await(() -> title.get().startsWith("Back: page "), "Back did not go back a page");
        SystemClock.sleep(700L);
        check(title.get().equals("Back: page /playlist/before") && phone.isPhoneVisible(), "Back went to the wrong place: " + title.get());
        sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK);
        await(() -> !title.get().contains("/playlist/before"), "Back did not go back to the first page");
        check(phone.isPhoneVisible(), "Back left OnlyFy too early");
        await(() -> !app.canGoBack, "There is still a page before the first one");
        sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK);
        await(() -> !phone.isPhoneVisible(), "Back on the first page did not leave OnlyFy");
    }

    /** OnlyFy is closed: its widgets start it in the background, like Android Auto does. */
    private void checkWidgetStart() throws Exception {
        FyApp app = (FyApp)getTargetContext().getApplicationContext();
        try (CarFixtureServer server = new CarFixtureServer(true)) {
            server.extra = CarFixtureServer.TELLS_SLEEP + CarFixtureServer.TELLS_NEXT;
            runOnMainSync(() -> app.carFixtureOrigin = server.origin());
            check(app.runtime == null && !app.playing, "OnlyFy was not closed");
            for (PlayerWidget kind : PlayerWidget.KINDS) {
                View shown = widget(app, kind.layout());
                check("Play".contentEquals(shown.findViewById(R.id.widget_play).getContentDescription()), "A widget cannot start the music");
                check(shown.findViewById(R.id.widget_wait).getVisibility() == View.GONE, "A widget waits for nothing");
            }
            pressWidget(app, R.id.widget_play);
            await(() -> PlaybackService.starting(), "The widget did not start OnlyFy");
            for (PlayerWidget kind : PlayerWidget.KINDS) {
                View shown = widget(app, kind.layout());
                check(shown.findViewById(R.id.widget_wait).getVisibility() == View.VISIBLE, "A widget does not show that the music is starting");
                check("Stop".contentEquals(shown.findViewById(R.id.widget_play).getContentDescription()), "A start cannot be stopped");
            }
            await(() -> app.playing && "Car song".equals(app.title), "The widget did not start the music");
            check(!PlaybackService.starting() && app.activity.get() == null && !app.carRequested, "The widget opened OnlyFy or acted as a car");
            await(() -> !app.hasCarDisplay(), "The private screen stayed after the start");
            SystemClock.sleep(1_500L);
            check(app.playing, "The music stopped without the private screen");
            pressWidget(app, R.id.widget_play);
            await(() -> !app.playing, "The widget did not pause");
            SystemClock.sleep(1_000L);
            pressWidget(app, R.id.widget_play);
            await(() -> app.playing, "The widget did not go on with the song");
            pressWidget(app, R.id.widget_next);
            await(() -> "Car next".equals(app.title), "The widget did not go to the next song");
            check(app.activity.get() == null, "A widget button opened OnlyFy");
            Activity first = startActivitySync(new Intent(getTargetContext(), MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            SystemClock.sleep(2_000L);
            check(app.playing && !app.hasCarDisplay(), "Opening OnlyFy after a widget stopped the music");
            // Icon shortcuts move within the page, so the music goes on.
            await(() -> app.phonePageReady, "The page did not take the phone's screen");
            for (String action : new String[]{"SEARCH", "LIKED"}) {
                runOnMainSync(() -> first.startActivity(new Intent("app.onlyfy." + action).setClass(first, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)));
                SystemClock.sleep(1_500L);
                check(app.playing, "The shortcut " + action + " stopped the music");
            }
            // From the home screen, Android puts a new screen in place of the one before.
            shell("settings put secure show_ime_with_hard_keyboard 1");
            int loaded = server.pages.get();
            for (String action : new String[]{"LIKED", "SEARCH"}) {
                MainActivity before = app.activity.get();
                runOnMainSync(() -> app.startActivity(new Intent("app.onlyfy." + action).setClass(app, MainActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK)));
                await(() -> app.activity.get() != null && app.activity.get() != before && app.phoneVisible(), "The shortcut " + action + " opened no new screen");
                SystemClock.sleep(4_000L);
                check(app.playing && server.pages.get() == loaded, "The shortcut " + action + " from the home screen stopped the music or loaded the page again");
            }
            MainActivity phone = app.activity.get();
            await(phone::keyboardShown, "Search did not open the keyboard", 20_000L);
            // A link opens in the page, over nothing that was still open.
            android.app.AlertDialog[] menu = new android.app.AlertDialog[1];
            runOnMainSync(() -> menu[0] = phone.settings());
            waitForIdleSync();
            check(menu[0].isShowing(), "The settings did not open");
            runOnMainSync(() -> app.startActivity(new Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://open.spotify.com/album/testalbum?si=test"))
                .setClass(app, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)));
            await(() -> (server.origin() + "/album/testalbum?si=test").equals(app.lastSpotifyNavigation), "The link was not followed");
            SystemClock.sleep(2_000L);
            check(!menu[0].isShowing(), "The menu stayed open over the link");
            check(app.playing && server.pages.get() == loaded, "The link stopped the music or loaded the page again");
            // In the background the page sleeps only while no music plays, and wakes up for the widget.
            runOnMainSync(() -> phone.moveTaskToBack(true));
            await(() -> !app.phoneVisible(), "OnlyFy did not go to the background");
            SystemClock.sleep(35_000L);
            check(app.playing && !app.asleep, "The page fell asleep while music played");
            checkMusicGoesOn(app, server);
            loaded = server.pages.get();
            pressWidget(app, R.id.widget_play);
            await(() -> !app.playing, "The widget did not pause in the background");
            // Short of memory, Android may end a paused page before it sleeps. The widget then has to bring it back, and it has to sleep after that.
            for (int ended = 0; ; ended++) {
                AtomicBoolean gone = new AtomicBoolean();
                await(() -> {
                    gone.set(!app.session.isOpen());
                    return gone.get() || app.asleep && server.hidden;
                }, "The page did not sleep after a pause in the background");
                if (!gone.get()) break;
                check(ended < 3, "Android ended the paused page each time, so its sleep could not be checked");
                android.util.Log.i("OnlyFyCarTest", "Android ended the paused page before its sleep, time " + (ended + 1));
                SystemClock.sleep(1_500L);
                pressWidget(app, R.id.widget_play);
                await(() -> app.playing && app.session.isOpen(), "The widget did not bring back the page that Android ended");
                check(!app.phoneVisible(), "The widget opened OnlyFy for the page that Android ended");
                SystemClock.sleep(3_000L);
                loaded = server.pages.get();
                pressWidget(app, R.id.widget_play);
                await(() -> !app.playing, "The widget did not pause the page that came back");
            }
            SystemClock.sleep(3_000L);
            pressWidget(app, R.id.widget_play);
            await(() -> app.playing && !app.asleep && !server.hidden, "The widget did not wake the page");
            check(server.pages.get() == loaded, "The page was loaded again after its sleep");
            // Swiped away: the process may live on, with its page or without it.
            for (boolean crashed : new boolean[]{false, true}) {
                android.util.Log.i("OnlyFyCarTest", "Swiped away, page gone=" + crashed);
                runOnMainSync(() -> { if (!phone.isFinishing()) phone.finishAndRemoveTask(); });
                await(() -> !app.playing && app.activity.get() == null, "Closing OnlyFy did not stop the music");
                SystemClock.sleep(1_500L);
                if (crashed) {
                    int ended = 0;
                    for (var process : app.getSystemService(android.app.ActivityManager.class).getRunningAppProcesses())
                        if (process.processName.matches(".*:.*tab.*")) { android.os.Process.killProcess(process.pid); ended++; }
                    check(ended > 0, "The page has no process of its own");
                    await(() -> !app.session.isOpen(), "The page did not end");
                }
                pressWidget(app, R.id.widget_play);
                await(() -> app.playing, "The widget did not start the music after OnlyFy was swiped away, page gone=" + crashed);
                check(app.activity.get() == null, "The widget opened OnlyFy");
                SystemClock.sleep(1_000L);
                if (!crashed) runOnMainSync(() -> app.dismissPhoneTask());
            }
            checkMediaButtons(app);
        }
    }

    /** The player is gone: Play on a car or headphones brings the music back, as Android sends it. */
    /** In the background: ads are out of the list, and music that nobody stopped comes back by itself. */
    private void checkMusicGoesOn(FyApp app, CarFixtureServer server) {
        await(() -> server.afterSong == 2, "An ad was left in the list of the player");
        try { await(() -> app.songState.expectsMusic(), "The app does not know that a song follows"); }
        catch (AssertionError error) { throw new AssertionError(error.getMessage() + ": " + app.songState); }
        int before = server.pages.get();
        runOnMainSync(() -> {
            songAt(app, 30);
            app.session.getMediaSessionDelegate().onPause(app.session, app.media);
        });
        SystemClock.sleep(5_000L);
        check(PlaybackService.inForeground(), "OnlyFy left the foreground while the next song was missing");
        await(() -> app.playing && server.pages.get() > before, "The music did not go on after a next song that did not start");
        check(!app.phoneVisible(), "OnlyFy opened by itself for the next song");
        // A page is loaded for this only once in a while.
        SystemClock.sleep(31_000L);
        check(app.playing, "The music that came back stopped");
        int loaded = server.pages.get(), ended = 0;
        for (var process : app.getSystemService(android.app.ActivityManager.class).getRunningAppProcesses())
            if (process.processName.matches(".*:.*tab.*")) { android.os.Process.killProcess(process.pid); ended++; }
        check(ended > 0, "The page has no process of its own while music plays");
        await(() -> app.playing && server.pages.get() > loaded, "The music did not go on after Android ended the page");
        check(!app.phoneVisible(), "OnlyFy opened by itself after Android ended the page");
        await(() -> !app.backgroundRequested, "The start in the background did not end");
        check(app.playing, "The music stopped after the start in the background");
        // A pause that was asked for stays one.
        int quiet = server.pages.get();
        runOnMainSync(() -> { app.cancelFocusResume(); app.media.pause(); });
        await(() -> !app.playing, "The music did not pause");
        SystemClock.sleep(12_000L);
        check(!app.playing && server.pages.get() == quiet, "Music that was paused came back by itself");
        pressWidget(app, R.id.widget_play);
        await(() -> app.playing, "The widget did not go on after the pause");
    }

    private void checkMediaButtons(FyApp app) throws Exception {
        for (int key : new int[]{android.view.KeyEvent.KEYCODE_MEDIA_PLAY, android.view.KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE}) {
            android.util.Log.i("OnlyFyCarTest", "Media button " + key);
            runOnMainSync(() -> app.dismissPhoneTask());
            await(() -> !app.playing && PlaybackService.sessionToken() == null, "The player did not end before the media button");
            SystemClock.sleep(1_500L);
            sendMediaButton(app, android.view.KeyEvent.KEYCODE_MEDIA_NEXT);
            SystemClock.sleep(1_500L);
            check(!PlaybackService.starting() && !app.playing, "Next started a player that was closed");
            sendMediaButton(app, key);
            await(() -> app.playing, "The media button " + key + " did not start the music");
            check(app.activity.get() == null && !app.carRequested, "The media button opened OnlyFy or acted as a car");
            SystemClock.sleep(1_000L);
        }
        // Now the whole way through Android, which has to remember OnlyFy as the last player.
        runOnMainSync(() -> app.dismissPhoneTask());
        await(() -> !app.playing && PlaybackService.sessionToken() == null, "The player did not end before Android's media button");
        SystemClock.sleep(1_500L);
        String remembered = shell("dumpsys media_session").lines().filter(line -> line.toLowerCase(java.util.Locale.ROOT).contains("button")).collect(java.util.stream.Collectors.joining("; "));
        shell("cmd media_session dispatch play");
        await(() -> app.playing, "Android did not pass Play to OnlyFy. It remembers: " + remembered);
        check(app.activity.get() == null, "Android's media button opened OnlyFy");
    }

    private void sendMediaButton(FyApp app, int key) {
        for (int action : new int[]{android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.ACTION_UP})
            app.sendBroadcast(new Intent(Intent.ACTION_MEDIA_BUTTON).setClass(app, MediaButtons.class)
                .putExtra(Intent.EXTRA_KEY_EVENT, new android.view.KeyEvent(action, key)));
    }

    /** In the background: the end of a song and a call keep what Android would not give back, and the music goes on. */
    private void checkInterruptions(FyApp app) {
        await(PlaybackService::inForeground, "The player was not in the foreground before the call");
        runOnMainSync(() -> {
            // What Spotify's player reports at the end of each song.
            songAt(app, 30);
            app.session.getMediaSessionDelegate().onPause(app.session, app.media);
            check(app.betweenSongs && PlaybackService.inForeground(), "The end of a song took the player out of the foreground");
            app.session.getMediaSessionDelegate().onPlay(app.session, app.media);
            check(app.playing && !app.betweenSongs, "The next song did not start");
        });
        android.media.AudioManager audio = app.getSystemService(android.media.AudioManager.class);
        android.media.AudioFocusRequest[] calls = new android.media.AudioFocusRequest[2];
        for (int i=0; i<calls.length; i++) calls[i] = new android.media.AudioFocusRequest.Builder(android.media.AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            .setAudioAttributes(new android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_VOICE_COMMUNICATION).build())
            .setOnAudioFocusChangeListener(change -> {}, new android.os.Handler(android.os.Looper.getMainLooper())).build();
        check(audio.requestAudioFocus(calls[0]) == android.media.AudioManager.AUDIOFOCUS_REQUEST_GRANTED, "The test call got no sound");
        await(() -> !app.playing && app.interrupted(), "A call did not pause the music");
        SystemClock.sleep(3_000L);
        check(!app.playing && PlaybackService.inForeground(), "A call took the player out of the foreground");
        // From ringing to talking.
        audio.abandonAudioFocusRequest(calls[0]);
        audio.requestAudioFocus(calls[1]);
        SystemClock.sleep(6_000L);
        check(!app.playing && app.interrupted() && PlaybackService.inForeground(), "The music did not wait for the end of the call");
        audio.abandonAudioFocusRequest(calls[1]);
        await(() -> app.playing, "The music did not go on after the call");
        check(PlaybackService.inForeground() && !app.interrupted(), "The player did not go on after the call");
        // A pause during a call stays a pause.
        audio.requestAudioFocus(calls[0]);
        await(() -> !app.playing && app.interrupted(), "The second call did not pause the music");
        runOnMainSync(app::cancelFocusResume);
        audio.abandonAudioFocusRequest(calls[0]);
        SystemClock.sleep(5_000L);
        check(!app.playing, "Music that was paused during a call started again");
        runOnMainSync(() -> app.media.play());
        await(() -> app.playing, "Music did not play after the calls");
    }

    private static void songAt(FyApp app, double position) {
        app.duration = 30; app.position = position; app.playbackRate = 1;
        app.positionUpdatedAt = SystemClock.elapsedRealtime();
    }

    private void checkWidget(MainActivity activity, FyApp app, String title, String button) {
        runOnMainSync(() -> {
            var manager = android.appwidget.AppWidgetManager.getInstance(activity);
            var offered = new java.util.HashSet<String>();
            if (manager != null) for (var info : manager.getInstalledProvidersForPackage(activity.getPackageName(), null))
                offered.add(info.provider.getClassName() + info.initialLayout);
            for (PlayerWidget kind : PlayerWidget.KINDS) {
                String name = kind.getClass().getSimpleName();
                check(offered.isEmpty() || offered.contains(kind.getClass().getName() + kind.layout()), name + " is not in the phone's widget list");
                View widget = PlayerWidget.views(app, kind.layout()).apply(activity, new android.widget.FrameLayout(activity));
                TextView song = widget.findViewById(R.id.widget_title), artist = widget.findViewById(R.id.widget_artist);
                check(song == null || (artist == null ? (title + " · Test artist").contentEquals(song.getText()) :
                    title.contentEquals(song.getText()) && "Test artist".contentEquals(artist.getText())), name + " shows another song");
                View play = widget.findViewById(R.id.widget_play);
                check(button.contentEquals(play.getContentDescription()) && play.hasOnClickListeners() && widget.hasOnClickListeners(), name + " cannot play or pause");
                for (int id : new int[]{R.id.widget_previous, R.id.widget_next}) {
                    View skip = widget.findViewById(id);
                    check(skip == null || skip.getVisibility() == View.VISIBLE && skip.hasOnClickListeners(), name + " cannot change songs");
                }
            }
            check(PlayerWidget.KINDS.length == 5 && (offered.isEmpty() || offered.size() == 5), "Wrong number of widgets: " + offered);
        });
    }

    private static org.mozilla.geckoview.GeckoView findGeckoView(View view) {
        if (view instanceof org.mozilla.geckoview.GeckoView) return (org.mozilla.geckoview.GeckoView)view;
        if (view instanceof android.view.ViewGroup) {
            android.view.ViewGroup group = (android.view.ViewGroup)view;
            for (int i=0;i<group.getChildCount();i++) {
                org.mozilla.geckoview.GeckoView found = findGeckoView(group.getChildAt(i));
                if (found != null) return found;
            }
        }
        return null;
    }

    private boolean carHasTitle(String title) {
        android.media.MediaMetadata metadata=carController.getMetadata();
        return metadata!=null && title.equals(metadata.getString(android.media.MediaMetadata.METADATA_KEY_TITLE));

    }

    @Override public void onStart() {
        Bundle result = new Bundle();
        try {
            // Its own test opens this question; it must not cover the others.
            getTargetContext().getSharedPreferences("onlyfy", android.content.Context.MODE_PRIVATE).edit().putBoolean(MainActivity.NEARBY_ASKED, true).commit();
            if (carBrowseTest) {
                checkCarBrowse();
                result.putString("stream","PASS: Android Auto browse, playlist selection, shuffle/loop, real metadata, pause/resume and no phone Activity.\n");
                finish(Activity.RESULT_OK,result);return;
            }
            if (carStartTest) {
                checkCarStart();
                result.putString("stream","PASS: Android Auto starts without internet and gets there by itself.\n");
                finish(Activity.RESULT_OK,result);return;
            }
            if (adBlockerTest) {
                checkAdBlocker();
                result.putString("stream","PASS: the ad blocker turns off, stays off for the next start and turns on again.\n");
                finish(Activity.RESULT_OK,result);return;
            }
            if (failedPageTest) {
                checkFailedPage();
                result.putString("stream","PASS: error pages of Spotify stay hidden and are loaded again.\n");
                finish(Activity.RESULT_OK,result);return;
            }
            if (widgetStartTest) {
                checkWidgetStart();
                result.putString("stream","PASS: a widget starts, pauses and resumes the music without opening OnlyFy.\n");
                finish(Activity.RESULT_OK,result);return;
            }
            if (carEndTest) {
                // Its own sound can only be told apart when the equalizer was on before the first sound.
                FyApp early = (FyApp)getTargetContext().getApplicationContext();
                early.getSharedPreferences("onlyfy",android.content.Context.MODE_PRIVATE).edit().putBoolean("equalizer",true).commit();
                // This thread can be faster than the start of the app itself.
                waitForIdleSync();
                runOnMainSync(() -> early.equalizer.reload());
            }
            if (carMediaTest) connectCarBeforeActivity();
            Intent intent = new Intent(getTargetContext(), MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            if (spotifyLinkTest) intent.setAction(Intent.ACTION_VIEW).setData(android.net.Uri.parse("https://open.spotify.com/track/4cOdK2wGLETKBW3PvgPWqT?si=onlyfy-test"));
            if (updatePromptTest) getTargetContext().getSharedPreferences("onlyfy",android.content.Context.MODE_PRIVATE)
                .edit().putBoolean("autoDownload",false).remove("betaUpdates").commit();
            MainActivity activity = (MainActivity)startActivitySync(intent);
            if (dialogLayoutTest) {
                checkDialogLayout(activity);
                result.putString("stream", "PASS: GeckoView dialog layout and actions.\n");
                finish(Activity.RESULT_OK, result);
                return;
            }
            if (spotifyLinkTest) {
                checkSpotifyLinks(activity);
                result.putString("stream", "PASS: Spotify links on cold and warm starts.\n");
                finish(Activity.RESULT_OK, result);
                return;
            }
            if (updatePromptTest) {
                checkLinkSetupPrompt(activity);
                checkNearbyPrompt(activity);
                checkAutostart(activity);
                checkUpdatePrompts(activity);
                checkUpdateConsent(activity);
                checkStartupUpdateTiming(activity);
                checkSharedDialogs(activity);
                checkOnlyFySettings(activity);
                checkLanguages(activity);
                checkStartupProgress(activity);
                result.putString("stream", "PASS: update prompt layout and actions.\nPASS: OnlyFy settings, automatic updates off, manual check and links.\nPASS: startup update timing, no late popup, and reuse on next launch.\nPASS: startup progress and retry states.\n");
                finish(Activity.RESULT_OK, result);
                return;
            }
            FyApp app = (FyApp)activity.getApplication();
            if (carMediaTest) {
                await(() -> !app.hasCarDisplay(), "Phone must take over the car viewport");
                android.util.Log.i("OnlyFyCarTest","Phone took over private viewport");
            }
            Bitmap launch = getUiAutomation().takeScreenshot();
            if (launch != null) {
                int pixel = launch.getPixel(Math.max(1, launch.getWidth()/16), launch.getHeight()/2);
                check(android.graphics.Color.red(pixel) < 100 && android.graphics.Color.green(pixel) < 100 && android.graphics.Color.blue(pixel) < 100, "Launch canvas must be dark");
                launch.recycle();
            }
            await(() -> app.ready, "Extensions did not become ready: " + app.error);
            check(app.extensions.size() == 2, "Both extensions must load");
            checkBundledExtensions(app);
            check(app.session.getSettings().getUserAgentMode() == org.mozilla.geckoview.GeckoSessionSettings.USER_AGENT_MODE_DESKTOP, "Desktop user agent is required");
            int expectedViewport = app.savedMobileLayout()
                ? org.mozilla.geckoview.GeckoSessionSettings.VIEWPORT_MODE_MOBILE
                : org.mozilla.geckoview.GeckoSessionSettings.VIEWPORT_MODE_DESKTOP;
            await(() -> app.session.getSettings().getViewportMode() == expectedViewport, "Viewport did not match the saved layout");
            check(MainActivity.allowed("https://open.spotify.com/track/test"), "Spotify navigation must stay in app");
            check(!MainActivity.allowed("https://spotify.com.evil.test/"), "Lookalike domains must be rejected");
            byte[] clip;
            try (java.io.InputStream stream = getContext().getAssets().open("pip-test.webm")) {
                java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
                byte[] buffer = new byte[4096]; int n;
                while ((n = stream.read(buffer)) != -1) bytes.write(buffer, 0, n);
                clip = bytes.toByteArray();
            }
            String html = "<html style='background:#0f0f0f'><body style='margin:0;background:#0f0f0f'>" +
                "<video style='width:100%' autoplay loop playsinline controls src='data:video/webm;base64," +
                Base64.encodeToString(clip, Base64.NO_WRAP) + "'></video><script>" +
                "navigator.mediaSession.metadata=new MediaMetadata({title:'OnlyFy Test',artist:'Test artist'});" +
                "navigator.mediaSession.setActionHandler('nexttrack',()=>{navigator.mediaSession.metadata=new MediaMetadata({title:'OnlyFy Next',artist:'Test artist'});});" +
                "navigator.mediaSession.setActionHandler('previoustrack',()=>{navigator.mediaSession.metadata=new MediaMetadata({title:'OnlyFy Test',artist:'Test artist'});});" +
                "navigator.mediaSession.setActionHandler('seekto',e=>{document.querySelector('video').currentTime=e.seekTime;navigator.mediaSession.metadata=new MediaMetadata({title:'OnlyFy Seek',artist:'Test artist'});});" +
                "navigator.mediaSession.setActionHandler('play',()=>document.querySelector('video').play());" +
                "navigator.mediaSession.setActionHandler('pause',()=>document.querySelector('video').pause());" +
                "document.querySelector('video').play();</script>" +
                "<button style='position:fixed;inset:0;font-size:40px' onclick=\"document.querySelector('video').play();this.remove()\">Play test clip</button></body></html>";
            // The car test is audio-only. Generate a small PCM WAV in the
            // page instead of relying on the emulator's VP8/Opus video decoder.
            if (carMediaTest || phoneMediaTest) html = """
                <!doctype html><meta name="viewport" content="width=device-width">
                <title>Car fixture loading</title>
                <body style="margin:0;background:#121212;color:white">
                <audio id="audio" loop></audio>
                <button id="start" style="position:fixed;inset:0;width:100%;height:100%;font-size:28px">Play test audio</button>
                <script>
                const audio=document.getElementById('audio');
                const samples=16000*30, wav=new ArrayBuffer(44+samples*2), dv=new DataView(wav);
                function ascii(offset,str){for(let i=0;i<str.length;i++)dv.setUint8(offset+i,str.charCodeAt(i));}
                ascii(0,'RIFF');dv.setUint32(4,36+samples*2,true);ascii(8,'WAVE');ascii(12,'fmt ');
                dv.setUint32(16,16,true);dv.setUint16(20,1,true);dv.setUint16(22,1,true);
                dv.setUint32(24,16000,true);dv.setUint32(28,32000,true);dv.setUint16(32,2,true);
                dv.setUint16(34,16,true);ascii(36,'data');dv.setUint32(40,samples*2,true);
                for(let i=0;i<samples;i++)dv.setInt16(44+i*2,Math.round(1000*Math.sin(2*Math.PI*440*i/16000)),true);
                audio.src=URL.createObjectURL(new Blob([wav],{type:'audio/wav'}));
                function metadata(title){navigator.mediaSession.metadata=new MediaMetadata({title,artist:'Test artist'});}
                metadata('OnlyFy Test');
                navigator.mediaSession.setActionHandler('play',()=>audio.play());
                navigator.mediaSession.setActionHandler('pause',()=>audio.pause());
                navigator.mediaSession.setActionHandler('nexttrack',()=>metadata('OnlyFy Next'));
                navigator.mediaSession.setActionHandler('previoustrack',()=>metadata('OnlyFy Test'));
                navigator.mediaSession.setActionHandler('seekto',e=>{audio.currentTime=e.seekTime;metadata('OnlyFy Seek');});
                audio.addEventListener('loadedmetadata',()=>{navigator.mediaSession.setPositionState({duration:audio.duration,position:0,playbackRate:1});document.title='Car fixture ready';});
                audio.addEventListener('playing',()=>{navigator.mediaSession.playbackState='playing';document.title='Car fixture playing';});
                audio.addEventListener('pause',()=>{navigator.mediaSession.playbackState='paused';});
                audio.addEventListener('error',()=>{document.title='Car fixture error '+(audio.error&&audio.error.message);});
                let attempts=0;
                async function startAudio(){
                    if(!audio.paused)return;
                    try{await audio.play();}
                    catch(e){document.title='Car fixture autoplay '+e.name+': '+e.message;if(++attempts<8)setTimeout(startAudio,1000);}
                }
                document.getElementById('start').onclick=startAudio;
                audio.addEventListener('canplay',()=>setTimeout(startAudio,1500),{once:true});
                </script></body>
                """;
            String uri = "data:text/html;base64," + Base64.encodeToString(html.getBytes(java.nio.charset.StandardCharsets.UTF_8), Base64.NO_WRAP);
            AtomicBoolean loaded = new AtomicBoolean();
            java.util.concurrent.atomic.AtomicReference<String> fixtureTitle = new java.util.concurrent.atomic.AtomicReference<>("");
            runOnMainSync(() -> {
                if (activity.linkSetupDialog != null && activity.linkSetupDialog.isShowing()) activity.linkSetupDialog.dismiss();
                if (carMediaTest || phoneMediaTest) {
                    app.session.setContentDelegate(new org.mozilla.geckoview.GeckoSession.ContentDelegate() {
                        @Override public void onTitleChange(org.mozilla.geckoview.GeckoSession s, String title) { fixtureTitle.set(title == null ? "" : title); }
                        @Override public void onFirstContentfulPaint(org.mozilla.geckoview.GeckoSession s) {
                            app.pagePainted = true; activity.showStartupState();
                        }
                    });
                }
                app.session.setProgressDelegate(new org.mozilla.geckoview.GeckoSession.ProgressDelegate() {
                    @Override public void onPageStop(org.mozilla.geckoview.GeckoSession session, boolean success) { loaded.set(true); }
                });
                app.session.setNavigationDelegate(null);
                app.session.loadUri(uri);
            });
            await(loaded::get, "Local media test page did not load");
            if (carMediaTest || phoneMediaTest) {
                try { await(() -> (fixtureTitle.get().startsWith("Car fixture ready") ||
                    fixtureTitle.get().startsWith("Car fixture playing") ||
                    fixtureTitle.get().startsWith("Car fixture autoplay")) && app.pagePainted,
                    "Local audio fixture did not become ready"); }
                catch (AssertionError e) { throw new AssertionError(e.getMessage() + ": page title=" + fixtureTitle.get()); }
            }
            SystemClock.sleep(carMediaTest || phoneMediaTest ? 3_000L : 1_000L);
            if (!app.playing) {
            android.graphics.Point screen = new android.graphics.Point();
            activity.getWindowManager().getDefaultDisplay().getRealSize(screen);
            long tap = SystemClock.uptimeMillis();
            android.view.MotionEvent down = android.view.MotionEvent.obtain(tap, tap, android.view.MotionEvent.ACTION_DOWN, screen.x/2f, screen.y/2f, 0);
            android.view.MotionEvent up = android.view.MotionEvent.obtain(tap, tap+80, android.view.MotionEvent.ACTION_UP, screen.x/2f, screen.y/2f, 0);
            down.setSource(android.view.InputDevice.SOURCE_TOUCHSCREEN);
            up.setSource(android.view.InputDevice.SOURCE_TOUCHSCREEN);
            getUiAutomation().injectInputEvent(down, true); getUiAutomation().injectInputEvent(up, true);
            down.recycle(); up.recycle();
            if (carMediaTest || phoneMediaTest) {
                SystemClock.sleep(1_000L);
                runOnMainSync(() -> {
                    if (app.playing) return;
                    org.mozilla.geckoview.GeckoView gecko = findGeckoView(activity.getWindow().getDecorView());
                    if (gecko == null) return;
                    long when = SystemClock.uptimeMillis();
                    android.view.MotionEvent gd = android.view.MotionEvent.obtain(when,when,android.view.MotionEvent.ACTION_DOWN,gecko.getWidth()/2f,gecko.getHeight()/2f,0);
                    android.view.MotionEvent gu = android.view.MotionEvent.obtain(when,when+80,android.view.MotionEvent.ACTION_UP,gecko.getWidth()/2f,gecko.getHeight()/2f,0);
                    gd.setSource(android.view.InputDevice.SOURCE_TOUCHSCREEN);gu.setSource(android.view.InputDevice.SOURCE_TOUCHSCREEN);
                    gecko.dispatchTouchEvent(gd);gecko.dispatchTouchEvent(gu);gd.recycle();gu.recycle();
                });
            }
            }
            try { await(() -> app.playing, "Local media did not play after a user tap"); }
            catch (AssertionError e) { throw new AssertionError(e.getMessage() + ": page title=" + fixtureTitle.get()); }
            await(() -> PlaybackService.sessionToken() != null, "Android media session was not created");
            android.media.session.MediaController controller = new android.media.session.MediaController(activity, PlaybackService.sessionToken());
            await(() -> controller.getPlaybackState() != null && controller.getPlaybackState().getState() == android.media.session.PlaybackState.STATE_PLAYING,
                "Android player did not report playing");
            await(() -> controller.getMetadata() != null && "OnlyFy Test".equals(controller.getMetadata().getString(android.media.MediaMetadata.METADATA_KEY_TITLE)),
                "Lock-screen metadata did not contain the video title");
            if (carMediaTest) {
                check(carController.getSessionToken().equals(controller.getSessionToken()), "Car and phone must share one session token");
                await(() -> carHasTitle("OnlyFy Test"), "Native Now Playing metadata did not update to current song");
                check("Test artist".equals(carController.getMetadata().getString(android.media.MediaMetadata.METADATA_KEY_ARTIST)), "Car browse artist missing");
                long required = android.media.session.PlaybackState.ACTION_SKIP_TO_NEXT |
                    android.media.session.PlaybackState.ACTION_SKIP_TO_PREVIOUS | android.media.session.PlaybackState.ACTION_SEEK_TO;
                await(() -> (carController.getPlaybackState().getActions() & required) == required, "Missing supported car controls");
                carController.getTransportControls().skipToNext();
                await(() -> carHasTitle("OnlyFy Next"), "Car next did not reach Gecko media session");
                carController.getTransportControls().seekTo(0);
                await(() -> carHasTitle("OnlyFy Seek"), "Car seek did not reach Gecko media session");
                carController.getTransportControls().skipToPrevious();
                await(() -> carHasTitle("OnlyFy Test"), "Car previous did not reach Gecko media session");
            }
            if (phoneMediaTest) {
                checkEqualizerAndColors(activity, app, controller);
                checkRestoreDefaults(activity, app);
                checkSleepTimerAndWidget(activity, app, controller);
                checkBlockerSettings(activity, app);
            }
            android.app.NotificationManager notifications = activity.getSystemService(android.app.NotificationManager.class);
            // MediaSession state can become visible before Android's notification service
            // has finished posting the foreground media notification, especially after an upgrade.
            // Wait for the real notification, not just for the playback state.
            try {
                await(() -> {
                    android.service.notification.StatusBarNotification[] active = notifications.getActiveNotifications();
                    if (active.length != 1) return false;
                    android.app.Notification posted = active[0].getNotification();
                    android.media.session.MediaSession.Token postedToken =
                        posted.extras.getParcelable(android.app.Notification.EXTRA_MEDIA_SESSION);
                    return controller.getSessionToken().equals(postedToken);
                }, "Playback must expose exactly one media notification linked to the active Android media session");
            } catch (AssertionError e) {
                android.service.notification.StatusBarNotification[] active = notifications.getActiveNotifications();
                StringBuilder details = new StringBuilder(" active=").append(active.length)
                    .append(" notificationsEnabled=").append(notifications.areNotificationsEnabled());
                for (android.service.notification.StatusBarNotification item : active) {
                    details.append(" id=").append(item.getId())
                        .append(" channel=").append(item.getNotification().getChannelId())
                        .append(" tokenMatches=").append(controller.getSessionToken().equals(
                            item.getNotification().extras.getParcelable(android.app.Notification.EXTRA_MEDIA_SESSION)));
                }
                throw new AssertionError(e.getMessage() + details, e);
            }
            android.app.NotificationChannel channel = activity.getSystemService(android.app.NotificationManager.class).getNotificationChannel("media_playback");
            check(channel != null && channel.getSound() == null && channel.getImportance() <= android.app.NotificationManager.IMPORTANCE_LOW,
                "The playback notification must be silent");
            AtomicBoolean movedBack = new AtomicBoolean();
            runOnMainSync(() -> movedBack.set(activity.moveTaskToBack(true)));
            check(movedBack.get(), "The activity could not move to the background");
            // Some emulator launchers do not hide the decor on moveTaskToBack alone.
            SystemClock.sleep(500L);
            AtomicBoolean stillVisible = new AtomicBoolean();
            runOnMainSync(() -> stillVisible.set(activity.getWindow().getDecorView().getWindowVisibility() == android.view.View.VISIBLE));
            if (stillVisible.get()) {
                android.os.ParcelFileDescriptor home = getUiAutomation().executeShellCommand("input keyevent KEYCODE_HOME");
                try (java.io.InputStream completion = new android.os.ParcelFileDescriptor.AutoCloseInputStream(home)) {
                    while (completion.read() != -1) {}
                } catch (java.io.IOException e) { throw new AssertionError(e); }
            }
            await(() -> activity.getWindow().getDecorView().getWindowVisibility() != android.view.View.VISIBLE,
                "The activity must be hidden before testing background audio");
            if (carMediaTest) {
                await(app::hasCarDisplay, "Background car lost its browser viewport");
                android.util.Log.i("OnlyFyCarTest","Background private viewport ready");
            }
            SystemClock.sleep(3_000L);
            AtomicBoolean stillPlaying = new AtomicBoolean();
            runOnMainSync(() -> stillPlaying.set(app.playing && !activity.isInPictureInPictureMode()));
            check(stillPlaying.get(), "Audio must continue in the background without PiP");
            (carMediaTest ? carController : controller).getTransportControls().pause();
            await(() -> !app.playing, "Lock-screen pause did not pause the browser video");
            await(() -> controller.getPlaybackState().getState() == android.media.session.PlaybackState.STATE_PAUSED,
                "Android player did not report paused");
            if (carEndTest) {
                // The paused player is what stays behind when the car disconnects.
                check(notifications.getActiveNotifications().length == 1, "The paused player should still be shown");
                runOnMainSync(() -> {
                    app.saveSleepAfterCar(!closeCompletely);
                    app.saveCloseAfterCar(closeCompletely);
                    app.ensureCarDisplay();
                });
                SystemClock.sleep(3_000L);
                runOnMainSync(() -> app.carConnection(true));
                SystemClock.sleep(8_000L);
                await(() -> app.session.isOpen() && app.media != null, "OnlyFy closed while the car was connected", 1_000L);
                android.util.Log.i("OnlyFyCarTest", "Leaving the car");
                runOnMainSync(() -> app.carConnection(false));
                if (closeCompletely) {
                    // Closing ends this process too, so the caller checks what is left from outside.
                    SystemClock.sleep(30_000L);
                    throw new AssertionError("OnlyFy stayed open after leaving the car");
                }
                checkClosedAfterDrive(app, notifications);
                // The next drive finds the same process and page, and plays. Android's own player looks at the car
                // service for a moment when music starts, so it must be held for the whole drive, as Android Auto does.
                AtomicBoolean joined = new AtomicBoolean();
                runOnMainSync(() -> {
                    carBrowser = new android.media.browse.MediaBrowser(getTargetContext(),
                        new android.content.ComponentName(getTargetContext(), CarMediaService.class),
                        new android.media.browse.MediaBrowser.ConnectionCallback() {
                            @Override public void onConnected() { joined.set(true); }
                        }, null);
                    carBrowser.connect();
                });
                await(joined::get, "The car could not connect again after a drive");
                runOnMainSync(app::ensureCarDisplay);
                await(app::hasCarDisplay, "The next drive did not show the page again");
                runOnMainSync(() -> { app.carConnection(true); app.media.play(); });
                await(() -> app.playing, "Music did not play on the next drive");
                SystemClock.sleep(8_000L);
                check(app.playing && app.hasCarDisplay(), "OnlyFy closed during the next drive: playing=" + app.playing +
                    " display=" + app.hasCarDisplay() + " car=" + app.carRequested + "\n" + EventLog.recent(40));
                android.util.Log.i("OnlyFyCarTest", "Leaving the car again");
                runOnMainSync(() -> { carBrowser.disconnect(); app.carConnection(false); });
                checkClosedAfterDrive(app, notifications);
                // And so does the phone.
                MainActivity reopened = (MainActivity)startActivitySync(intent);
                await(() -> app.session.isOpen() && app.activity.get() == reopened, "OnlyFy did not open on the phone after a drive");
                result.putString("stream", "PASS: OnlyFy sleeps after a drive and is ready for the next one.\n");
                finish(Activity.RESULT_OK, result);
                return;
            }
            if (carMediaTest) carController.getTransportControls().playFromMediaId(CarMediaService.CURRENT, null);
            else controller.getTransportControls().play();
            await(() -> app.playing, "Lock-screen play did not resume the browser video in the background");
            await(() -> controller.getPlaybackState().getState() == android.media.session.PlaybackState.STATE_PLAYING,
                "Android player did not report resumed playback");
            checkInterruptions(app);
            // Android refuses the player notification when the page starts music in the background.
            (carMediaTest ? carController : controller).getTransportControls().pause();
            await(() -> !app.playing && !PlaybackService.inForeground(), "The background player did not pause again");
            runOnMainSync(() -> { PlaybackService.refuseForeground = true; app.media.play(); });
            await(() -> app.playing, "Music did not start while Android refused the notification");
            SystemClock.sleep(3_000L);
            check(app.playing && !PlaybackService.inForeground() && notifications.getActiveNotifications().length == 1,
                "The refused notification stopped the music or the player");
            PlaybackService.refuseForeground = false;
            await(PlaybackService::inForeground, "The player notification was not tried again", 20_000L);
            runOnMainSync(() -> activity.startActivity(intent));
            await(() -> app.playing, "Returning interrupted playback");
            (carMediaTest ? carController : controller).getTransportControls().stop();
            if (carMediaTest) {
                await(() -> carItems.get() != null && carItems.get().size() == 3 && carItems.get().stream().allMatch(item -> item.isBrowsable()), "The stopped car player still shows a song among the tabs");
                await(() -> carController.getPlaybackState().getState() == android.media.session.PlaybackState.STATE_PAUSED,
                    "Car stop failed to clear current playback");
                runOnMainSync(() -> carBrowser.disconnect());
            }
            await(() -> PlaybackService.sessionToken() == null, "Stopping playback did not release the Android media session");
            await(() -> notifications.getActiveNotifications().length == 0,
                "Stopping playback must remove the media notification");
            result.putString("stream", carMediaTest
                ? "PASS: Android Auto media browser cold start, shared session, live metadata, next/previous/seek, background pause/resume, stop and cleanup.\n"
                : "PASS: phone browser playback, Android player pause/resume, background playback and notification cleanup.\n");
            runOnMainSync(() -> {
                app.sleepTimer.start(10_000L);
                check(app.sleepTimer.active() && app.sleepTimer.volume() <= 1, "The sleep timer did not start");
                app.dismissPhoneTask();
                check(!app.sleepTimer.active() && app.sleepTimer.volume() == 1, "Closing OnlyFy left the sleep timer on");
            });
            activity.runOnUiThread(() -> new android.os.Handler(android.os.Looper.getMainLooper())
                .postDelayed(activity::finishAndRemoveTask, 2_000L));
            finish(Activity.RESULT_OK, result);
        } catch (Throwable error) {
            result.putString("stream", "FAIL: " + android.util.Log.getStackTraceString(error));
            finish(Activity.RESULT_CANCELED, result);
        }
    }
}


