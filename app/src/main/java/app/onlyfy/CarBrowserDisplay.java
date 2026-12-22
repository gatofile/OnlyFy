package app.onlyfy;

import android.app.Presentation;
import android.content.Context;
import android.graphics.PixelFormat;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.ImageReader;
import android.os.Handler;
import android.view.WindowManager;
import org.mozilla.geckoview.GeckoSession;
import org.mozilla.geckoview.GeckoView;

/**
 * An app-owned display with no phone UI, overlay permission or screen capture.
 * Android composes the standard GeckoView SurfaceView into a private image
 * reader. This preserves the SurfaceControl and lifecycle GeckoView expects.
 */
final class CarBrowserDisplay implements AutoCloseable {
    private static final int WIDTH=1080, HEIGHT=900;
    private ImageReader sink;
    // Discard browser frames away from the thread that serves the car screen.
    private final android.os.HandlerThread frames=new android.os.HandlerThread("OnlyFy car frames",android.os.Process.THREAD_PRIORITY_BACKGROUND);
    private VirtualDisplay display;
    private Presentation presentation;
    private GeckoView view;
    private boolean attached;

    CarBrowserDisplay(Context context, GeckoSession session) {
        try {
            frames.start();
            sink=ImageReader.newInstance(WIDTH,HEIGHT,PixelFormat.RGBA_8888,3);
            sink.setOnImageAvailableListener(reader->{
                try(android.media.Image image=reader.acquireLatestImage()) { }
                catch(IllegalStateException ignored) { }
            },new Handler(frames.getLooper()));
            DisplayManager manager=context.getSystemService(DisplayManager.class);
            if(manager==null) throw new IllegalStateException("Display manager unavailable");
            display=manager.createVirtualDisplay("OnlyFy car browser",WIDTH,HEIGHT,160,sink.getSurface(),
                DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY | DisplayManager.VIRTUAL_DISPLAY_FLAG_PRESENTATION);
            if(display==null) throw new IllegalStateException("Private display unavailable");
            presentation=new Presentation(context,display.getDisplay(),android.R.style.Theme_Material_NoActionBar);
            presentation.getWindow().addFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE |
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE);
            view=new GeckoView(presentation.getContext());
            presentation.setContentView(view);
            presentation.show();
            view.setSession(session);
            attached=true;
        } catch(RuntimeException error) {
            close();
            throw error;
        }
    }

    @Override public void close() {
        if(view!=null && attached) {
            attached=false;
            try { view.releaseSession(); } catch(RuntimeException error) {
                android.util.Log.w("OnlyFyCar","Virtual GeckoView release",error);
            }
        }
        if(presentation!=null) {
            try { presentation.dismiss(); }catch(RuntimeException ignored) { }
            presentation=null;
        }
        view=null;
        if(display!=null) { display.release(); display=null; }
        if(sink!=null) { sink.close(); sink=null; }
        frames.quitSafely();
    }
}
