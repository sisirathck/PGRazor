package dev.pgrazor;

import android.app.Activity;
import android.app.ActivityOptions;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Canvas;
import android.graphics.ImageFormat;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.Image;
import android.media.ImageReader;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.DisplayMetrics;
import android.view.Display;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowManager;
import android.widget.Toast;

/** Move the existing game task to an app-owned display. Only the logo lives on display zero. */
final class AodPill {
    private final Activity host;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable sample = this::check;
    private VirtualDisplay display;
    private ImageReader sink;
    private WindowManager windows;
    private Logo logo;
    private Runnable batteryChanged;
    private boolean moved, returning;
    private long started, lastReport;
    private final Pulse pulse = new Pulse();

    AodPill(Activity host) { this.host = host; }

    boolean active() { return display != null; }

    void minimize(Runnable changed) {
        if (active()) return;
        if (displayId() != Display.DEFAULT_DISPLAY ||
                !host.getPackageManager().hasSystemFeature(PackageManager.FEATURE_ACTIVITIES_ON_SECONDARY_DISPLAYS)) {
            message("This device does not support a separate game display");
            return;
        }
        if (!Settings.canDrawOverlays(host)) {
            message("Allow Display over other apps for " + host.getApplicationInfo().loadLabel(host.getPackageManager())
                    + " in Android Settings, then tap Minimize again");
            return;
        }
        try {
            Context context = host.getApplicationContext();
            windows = context.getSystemService(WindowManager.class);
            DisplayMetrics metrics = new DisplayMetrics();
            windows.getDefaultDisplay().getRealMetrics(metrics);
            // Drain hardware buffers without reading or retaining game pixels.
            sink = ImageReader.newInstance(metrics.widthPixels, metrics.heightPixels, ImageFormat.PRIVATE, 2);
            sink.setOnImageAvailableListener(reader -> {
                if (reader == sink) {
                    Image image = reader.acquireLatestImage();
                    if (image != null) image.close();
                }
            }, handler);
            display = context.getSystemService(DisplayManager.class).createVirtualDisplay("PGRazor AOD",
                    metrics.widthPixels, metrics.heightPixels, metrics.densityDpi, sink.getSurface(),
                    DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY);
            if (display == null) throw new IllegalStateException("No display");
            logo = new Logo(context, metrics);
            windows.addView(logo, logo.params);
            moved = returning = false;
            started = SystemClock.elapsedRealtime();
            lastReport = 0;
            pulse.reset(started);
            batteryChanged = changed;
            changed.run();
            move(display.getDisplay().getDisplayId());
            handler.postDelayed(sample, 500);
        } catch (RuntimeException failure) {
            fail("Cannot minimize on this device", failure);
        }
    }

    private int displayId() {
        Display d = host.getWindow().getDecorView().getDisplay();
        return d == null ? Display.INVALID_DISPLAY : d.getDisplayId();
    }

    private void move(int id) {
        // UnityMainActivity is singleTask. Keep its Pad and native session on both moves.
        Intent intent = new Intent(host, host.getClass()).setAction(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_LAUNCHER).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        host.startActivity(intent, ActivityOptions.makeBasic().setLaunchDisplayId(id).toBundle());
        Control.event("aod-pill", "requested display=" + id);
    }

    private void restore() {
        if (!active() || returning) return;
        returning = true;
        started = SystemClock.elapsedRealtime();
        try { move(Display.DEFAULT_DISPLAY); }
        catch (RuntimeException failure) {
            returning = false;
            Control.event("aod-pill", "restore failed " + failure.getClass().getSimpleName());
            message("Open the game from the launcher to return to AOD");
        }
    }

    private void check() {
        if (!active()) return;
        long now = SystemClock.elapsedRealtime();
        int id = displayId();
        if (id == Display.DEFAULT_DISPLAY && (moved || returning)) {
            Control.event("aod-pill", "restored");
            close();
            return;
        }
        if (id == display.getDisplay().getDisplayId()) moved = true;
        if (!moved && now - started > 3000) {
            fail("Android did not move the game to a separate display", null);
            return;
        }
        if (returning && now - started > 3000) {
            returning = false;
            message("Open the game from the launcher to return to AOD");
        }
        long[] health = null;
        try { health = NativeCore.runtimeHealth(); }
        catch (LinkageError unavailable) { /* No running indication without a native reading. */ }
        boolean progressing = pulse.update(now, health);
        boolean active = AutomationManager.active();
        boolean running = moved && progressing && active && !AutomationManager.paused() && Control.connected();
        logo.status(running, active || AutomationManagerMultiAccount.running());
        if (now - lastReport >= 5000) {
            Control.event("aod-pill", "display=" + id + " pulses=" + pulse.count + " manager=" + active
                    + " running=" + running);
            lastReport = now;
        }
        if (!returning && (!Settings.canDrawOverlays(host) || now - pulse.progress > 8000)) {
            message("Returning to AOD. Android could not keep the logo and game active");
            restore();
        }
        handler.postDelayed(sample, 500);
    }

    private void fail(String message, RuntimeException error) {
        Control.event("aod-pill", message + (error == null ? "" : " " + error.getClass().getSimpleName()));
        close();
        message(message);
    }

    private void message(String text) { Toast.makeText(host, text, Toast.LENGTH_LONG).show(); }

    void close() {
        handler.removeCallbacks(sample);
        if (logo != null && logo.isAttachedToWindow()) windows.removeViewImmediate(logo);
        logo = null;
        if (display != null) display.release();
        display = null;
        if (sink != null) sink.close();
        sink = null;
        if (batteryChanged != null) batteryChanged.run();
        batteryChanged = null;
    }

    /** Native scheduler counters, independent of the Java transport's connection lease. */
    static final class Pulse {
        long count, generation, progress;
        boolean seen;
        void reset(long now) { progress = now; count = -1; seen = false; }
        boolean update(long now, long[] health) {
            if (health == null || health.length != 7 || health[0] == 0 || health[1] != 0 || health[2] != 0) {
                count = -1;
                return seen = false;
            }
            if (count < 0 || generation != health[4] || health[3] < count) seen = false;
            else if (health[3] > count) { progress = now; seen = true; }
            count = health[3];
            generation = health[4];
            return seen && now - progress < 2000;
        }
    }

    private final class Logo extends View {
        private final WindowManager.LayoutParams params;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path mark = Pad.razorMark();
        private final int slop, maxX, maxY;
        private int x, y, color;
        private float downX, downY;
        private boolean dragging;

        Logo(Context context, DisplayMetrics metrics) {
            super(context);
            int size = Math.round(52 * metrics.density);
            maxX = Math.max(0, metrics.widthPixels - size);
            maxY = Math.max(0, metrics.heightPixels - size);
            params = new WindowManager.LayoutParams(size, size, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT);
            params.gravity = Gravity.TOP | Gravity.LEFT;
            params.x = maxX;
            params.y = maxY / 4;
            slop = ViewConfiguration.get(context).getScaledTouchSlop();
            setFocusable(true);
            setOnClickListener(v -> restore());
            status(false, AutomationManager.active());
        }

        void status(boolean running, boolean paused) {
            int next = running ? 0xff54dfad : paused ? 0xffffbf57 : 0xffa1a8b2;
            if (next == color) return;
            color = next;
            setContentDescription("PGRazor. Automation " + (running ? "running" : paused ? "paused or waiting" : "stopped")
                    + ". Tap to restore. Drag to move.");
            invalidate();
        }

        @Override protected void onDraw(Canvas canvas) {
            float scale = getWidth() / 48f;
            canvas.scale(scale, scale);
            paint.setColor(color);
            canvas.drawCircle(24, 24, 23, paint);
            paint.setColor(0xff10171f);
            canvas.drawCircle(24, 24, 21, paint);
            paint.setColor(0xffedf5ff);
            canvas.drawPath(mark, paint);
            paint.setColor(color);
            canvas.drawCircle(39, 39, 6, paint);
            paint.setColor(0xff10171f);
            if (color == 0xff54dfad) {
                canvas.drawCircle(39, 39, 2, paint);
            } else if (color == 0xffffbf57) {
                canvas.drawRect(36, 36, 38, 42, paint);
                canvas.drawRect(40, 36, 42, 42, paint);
            } else canvas.drawRect(36, 36, 42, 42, paint);
        }

        @Override public boolean onTouchEvent(MotionEvent event) {
            float dx = event.getRawX() - downX, dy = event.getRawY() - downY;
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX = event.getRawX(); downY = event.getRawY();
                    x = params.x; y = params.y; dragging = false;
                    break;
                case MotionEvent.ACTION_MOVE:
                    if (Math.hypot(dx, dy) > slop) dragging = true;
                    if (dragging) {
                        params.x = Math.max(0, Math.min(maxX, x + Math.round(dx)));
                        params.y = Math.max(0, Math.min(maxY, y + Math.round(dy)));
                        windows.updateViewLayout(this, params);
                    }
                    break;
                case MotionEvent.ACTION_UP:
                    if (!dragging && Math.hypot(dx, dy) <= slop) performClick();
                    break;
            }
            return true;
        }
    }
}
