package dev.pgrazor;

import android.app.Activity;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.drawable.Drawable;
import android.media.Image;
import android.media.ImageReader;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.Surface;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowManager;
import android.widget.Toast;
import java.lang.reflect.Method;

/** A tiny non-focusable window and a separate render target for the existing Unity player.
 * Only a user-initiated minimize holds the Pad through stop. No Activity lifecycle is synthesized.
 */
final class AodPill {
    private final Activity host;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable sample = this::check;
    private final AodPulse pulse = new AodPulse();
    private ImageReader sink;
    private Object player;
    private Method bind, resume;
    private WindowManager windows;
    private Logo logo;
    private Runnable batteryChanged;
    private boolean stopped, returning, bound, restoreFailed;
    private long started, lastReport, frames, lastFrame;

    AodPill(Activity host) { this.host = host; }

    boolean active() { return logo != null; }

    void minimize(Runnable changed) {
        if (active()) return;
        if (!Settings.canDrawOverlays(host)) {
            message("Allow Display over other apps for " + host.getApplicationInfo().loadLabel(host.getPackageManager())
                    + " in Android Settings, then tap Minimize again");
            return;
        }
        try {
            // The game provides UnityPlayerForActivityOrService. Use its public library API only.
            player = host.getClass().getMethod("getUnityPlayerConnection").invoke(host);
            bind = player.getClass().getMethod("displayChanged", int.class, Surface.class);
            resume = player.getClass().getMethod("resume");
            Context context = host.getApplicationContext();
            windows = context.getSystemService(WindowManager.class);
            DisplayMetrics metrics = new DisplayMetrics();
            windows.getDefaultDisplay().getRealMetrics(metrics);
            // No game view in the overlay. Consume frames without copying or displaying pixels.
            sink = ImageReader.newInstance(metrics.widthPixels, metrics.heightPixels, PixelFormat.RGBA_8888, 3);
            sink.setOnImageAvailableListener(reader -> {
                if (reader != sink) return;
                try (Image frame = reader.acquireLatestImage()) {
                    if (frame != null) { frames++; lastFrame = SystemClock.elapsedRealtime(); }
                }
            }, handler);
            Logo view = new Logo(context, metrics);
            windows.addView(view, view.params);
            logo = view;
            stopped = returning = restoreFailed = false;
            frames = lastReport = lastFrame = 0;
            started = SystemClock.elapsedRealtime();
            pulse.reset(started);
            batteryChanged = changed;
            changed.run();
            if (!host.moveTaskToBack(true)) {
                close();
                message("Android could not minimize the game");
                return;
            }
            handler.postDelayed(sample, 500);
        } catch (ReflectiveOperationException | RuntimeException failure) {
            Control.event("aod-pill", "unavailable " + failure.getClass().getSimpleName());
            close();
            message("Minimize is unavailable for this game or device");
        }
    }

    boolean onStopped() {
        if (!active() || host.isFinishing() || host.isChangingConfigurations()) return false;
        stopped = true;
        // Wait for Android to finish stopping the original surface before binding the replacement.
        handler.post(() -> {
            if (!active() || !stopped || returning || bound) return;
            try {
                bound = Boolean.TRUE.equals(bind.invoke(player, 0, sink.getSurface()));
                if (!bound) throw new IllegalStateException("No render target");
                resume.invoke(player);
                pulse.reset(SystemClock.elapsedRealtime());
                Control.event("aod-pill", "render target attached");
            } catch (ReflectiveOperationException | RuntimeException failed) {
                Control.event("aod-pill", "render target failed " + failed.getClass().getSimpleName());
                restore();
            }
        });
        return true;
    }

    private void restore() {
        if (!active() || returning) return;
        returning = true;
        started = SystemClock.elapsedRealtime();
        PipMode.expand(host);
    }

    private void check() {
        if (!active()) return;
        long now = SystemClock.elapsedRealtime();
        // A busy map load can take several seconds to deliver onStop.
        if (!stopped && !returning && now - started > 12000) {
            if (host.hasWindowFocus()) {
                close();
                message("Android did not minimize the game");
                return;
            }
            if (!restoreFailed) restore();
        }
        if (returning && now - started > 4000) {
            returning = false;
            restoreFailed = true;
            message("Open the game from the launcher to return to AOD");
            pulse.reset(now);
        }
        long[] health = null;
        try { health = NativeCore.runtimeHealth(); }
        catch (LinkageError unavailable) { /* No running indication without a native reading. */ }
        boolean progressing = pulse.update(now, health);
        boolean manager = AutomationManager.active();
        boolean running = bound && progressing && lastFrame != 0 && now - lastFrame < 2000
                && manager && !AutomationManager.paused() && Control.connected() && AccountProfiles.allowed();
        logo.status(running, manager || AutomationManagerMultiAccount.running());
        if (now - lastReport >= 5000) {
            Control.event("aod-pill", "frames=" + frames + " pulses=" + pulse.count + " manager=" + manager
                    + " running=" + running);
            lastReport = now;
        }
        if (!returning && !restoreFailed && (!Settings.canDrawOverlays(host)
                || (stopped && now - pulse.progress > 8000))) {
            message("Returning to AOD. Android could not keep the logo and game active");
            restore();
        }
        handler.postDelayed(sample, 500);
    }

    private void message(String text) { Toast.makeText(host, text, Toast.LENGTH_LONG).show(); }

    void close() {
        handler.removeCallbacks(sample);
        if (logo != null) {
            try { windows.removeViewImmediate(logo); }
            catch (IllegalArgumentException removed) { /* Window already gone. */ }
            logo = null;
            Control.event("aod-pill", "closed frames=" + frames);
        }
        if (bound) {
            try { bind.invoke(player, 0, null); }
            catch (ReflectiveOperationException | RuntimeException failure) {
                Control.event("aod-pill", "detach failed " + failure.getClass().getSimpleName());
            }
        }
        bound = stopped = returning = false;
        player = null;
        if (sink != null) sink.close();
        sink = null;
        if (batteryChanged != null) batteryChanged.run();
        batteryChanged = null;
    }

    private final class Logo extends View {
        private final WindowManager.LayoutParams params;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path mark = Pad.razorMark();
        private final Path iconClip = new Path();
        private final Drawable gameIcon;
        private static final int RUNNING = 0xff54dfad, WAITING = 0xffffbf57, STOPPED = 0xffa1a8b2;
        private final int slop, maxX, maxY;
        private int x, y, color;
        private float downX, downY;
        private boolean dragging;

        Logo(Context context, DisplayMetrics metrics) {
            super(context);
            Drawable icon = null;
            try {
                if (host.getApplicationInfo().icon != 0) {
                    icon = host.getPackageManager().getApplicationIcon(host.getApplicationInfo());
                }
            } catch (RuntimeException unavailable) {
                // Keep the existing mark if the game icon cannot be loaded.
            }
            gameIcon = icon;
            iconClip.addCircle(24, 24, 20, Path.Direction.CW);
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
            int next = running ? RUNNING : paused ? WAITING : STOPPED;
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
            if (gameIcon != null) {
                canvas.save();
                canvas.clipPath(iconClip);
                gameIcon.setBounds(4, 4, 44, 44);
                gameIcon.draw(canvas);
                canvas.restore();
            } else {
                paint.setColor(0xffedf5ff);
                canvas.drawPath(mark, paint);
            }
            paint.setColor(color);
            canvas.drawCircle(39, 39, 6, paint);
            paint.setColor(0xff10171f);
            if (color == RUNNING) {
                canvas.drawCircle(39, 39, 2, paint);
            } else if (color == WAITING) {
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
