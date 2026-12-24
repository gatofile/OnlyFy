package app.onlyfy;

import androidx.car.app.model.GridItem;
import androidx.car.app.model.OnClickDelegate;
import androidx.car.app.model.Row;
import androidx.car.app.model.SectionedItemTemplate;
import androidx.car.app.model.TabTemplate;
import java.util.ArrayList;
import java.util.List;

/** A stand-in for the car: it shows OnlyFy's own car screens and taps them. Main thread only. */
final class CarScreen {
    final CarPlaybackTemplateService.CarSession session = new CarPlaybackTemplateService.CarSession();
    int listLimit = 500, gridLimit = 100;

    private final androidx.car.app.constraints.IConstraintHost.Stub limits = new androidx.car.app.constraints.IConstraintHost.Stub() {
        @Override public int getContentLimit(int type) {
            return type == androidx.car.app.constraints.ConstraintManager.CONTENT_LIMIT_TYPE_GRID ? gridLimit : listLimit;
        }
        @Override public int getInterfaceVersion() { return 1; }
        @Override public boolean isAppDrivenRefreshEnabled() { return true; }
    };
    private final androidx.car.app.IAppHost.Stub host = new androidx.car.app.IAppHost.Stub() {
        @Override public int getInterfaceVersion() { return 1; }
        @Override public void invalidate() {}
        @Override public void showToast(CharSequence text, int duration) {}
        @Override public void setSurfaceCallback(androidx.car.app.ISurfaceCallback callback) {}
        @Override public void sendLocation(android.location.Location location) {}
        @Override public void showAlert(androidx.car.app.serialization.Bundleable alert) {}
        @Override public void dismissAlert(int id) {}
        @Override public androidx.car.app.serialization.Bundleable openMicrophone(androidx.car.app.serialization.Bundleable request) { return null; }
    };

    CarScreen(android.content.Context app) throws Exception {
        var configure = androidx.car.app.Session.class.getDeclaredMethod("configure", android.content.Context.class,
            androidx.car.app.HandshakeInfo.class, androidx.car.app.HostInfo.class, androidx.car.app.ICarHost.class, android.content.res.Configuration.class);
        configure.setAccessible(true);
        configure.invoke(session, app, new androidx.car.app.HandshakeInfo(app.getPackageName(), 8),
            new androidx.car.app.HostInfo(app.getPackageName(), android.os.Process.myUid()), new androidx.car.app.ICarHost.Stub() {
                @Override public int getInterfaceVersion() { return 1; }
                @Override public void startCarApp(android.content.Intent intent) {}
                @Override public android.os.IBinder getHost(String type) {
                    return "constraints".equals(type) ? limits : "app".equals(type) ? host : null;
                }
                @Override public void finish() {}
            }, app.getResources().getConfiguration());
        lifecycle(androidx.lifecycle.Lifecycle.Event.ON_CREATE);
        manager().push(session.onCreateScreen(new android.content.Intent()));
        lifecycle(androidx.lifecycle.Lifecycle.Event.ON_START);
        lifecycle(androidx.lifecycle.Lifecycle.Event.ON_RESUME);
    }

    private void lifecycle(androidx.lifecycle.Lifecycle.Event event) throws Exception {
        var handle = androidx.car.app.Session.class.getDeclaredMethod("handleLifecycleEvent", androidx.lifecycle.Lifecycle.Event.class);
        handle.setAccessible(true);
        handle.invoke(session, event);
    }

    androidx.car.app.ScreenManager manager() {
        return session.getCarContext().getCarService(androidx.car.app.ScreenManager.class);
    }

    void open(String target, String title) {
        manager().push(new CarPlaybackTemplateService.CatalogScreen(session, target, title, 1));
    }

    void back() { session.getCarContext().getOnBackPressedDispatcher().onBackPressed(); }

    void close() throws Exception {
        lifecycle(androidx.lifecycle.Lifecycle.Event.ON_PAUSE);
        lifecycle(androidx.lifecycle.Lifecycle.Event.ON_STOP);
        lifecycle(androidx.lifecycle.Lifecycle.Event.ON_DESTROY);
    }

    /** The template on top; null while it loads or when it is not one of OnlyFy's lists. */
    private TabTemplate shown() {
        return manager().getTop() instanceof CarPlaybackTemplateService.CatalogScreen screen &&
            screen.onGetTemplate() instanceof TabTemplate tabs ? tabs : null;
    }

    List<String> tabs() {
        List<String> names = new ArrayList<>();
        if (shown() != null) shown().getTabs().forEach(tab -> names.add(tab.getTitle().toString()));
        return names;
    }

    private List<Object> items() {
        List<Object> items = new ArrayList<>();
        TabTemplate tabs = shown();
        if (tabs == null || !(tabs.getTabContents().getTemplate() instanceof SectionedItemTemplate list) || list.isLoading()) return items;
        for (var section : list.getSections()) {
            var rows = section.getItemsDelegate();
            if (rows.getSize() > 0) rows.requestItemRange(0, rows.getSize() - 1, new androidx.car.app.OnDoneCallback() {
                @Override public void onSuccess(androidx.car.app.serialization.Bundleable response) {
                    try { items.addAll((List<?>) response.get()); }
                    catch (androidx.car.app.serialization.BundlerException error) { throw new IllegalStateException(error); }
                }
            });
        }
        return items;
    }

    /** Titles of the rows, or of the tiles with "tile " before them. */
    List<String> titles() {
        List<String> titles = new ArrayList<>();
        for (Object item : items())
            titles.add(item instanceof GridItem tile ? "tile " + tile.getTitle() : String.valueOf(((Row) item).getTitle()));
        return titles;
    }

    /** How many rows Android Auto's letters may list; 0 when it shows none. */
    int letters() {
        TabTemplate tabs = shown();
        if (tabs == null || !(tabs.getTabContents().getTemplate() instanceof SectionedItemTemplate list) ||
            list.getAlphabeticalIndexingStrategy() == SectionedItemTemplate.ALPHABETICAL_INDEXING_DISABLED) return 0;
        return (int) items().stream().filter(item -> item instanceof Row row && row.isIndexable()).count();
    }

    void tap(int index) {
        Object item = items().get(index);
        OnClickDelegate click = item instanceof GridItem tile ? tile.getOnClickDelegate() : ((Row) item).getOnClickDelegate();
        click.sendClick(new androidx.car.app.OnDoneCallback() {});
    }
}
