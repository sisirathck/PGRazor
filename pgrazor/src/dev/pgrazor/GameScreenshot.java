package dev.pgrazor;

import android.app.Activity;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.view.PixelCopy;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Toast;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

/** Copies the game's own surface. The option to include overlays composites the Pad above it. */
final class GameScreenshot {
    private static final Executor SAVER = Executors.newSingleThreadExecutor();
    private static final long TIMEOUT_MS = 4_000;
    private final Activity activity;
    private final View overlays;
    private final Runnable refresh;
    private final Handler main = new Handler(Looper.getMainLooper());
    private long serial, request, nativeRequest;
    private boolean previewClean, saving, closed;

    GameScreenshot(Activity activity, View overlays, Runnable refresh) {
        this.activity = activity;
        this.overlays = overlays;
        this.refresh = refresh;
    }

    boolean busy() { return request != 0 || saving; }
    boolean hidesPreviewOverlays() { return previewClean; }

    void take(boolean clean) {
        if (busy() || closed || !activity.hasWindowFocus()) return;
        if ((activity.getWindow().getAttributes().flags & WindowManager.LayoutParams.FLAG_SECURE) != 0) {
            message("This screen can’t be captured.");
            return;
        }
        SurfaceView surface = findSurface(activity.findViewById(android.R.id.content));
        if (surface == null && !Control.preview()) {
            message("The game screen isn’t ready to capture.");
            return;
        }
        long shot = request = ++serial;
        if (clean) {
            if (Control.preview()) previewClean = true;
            else nativeRequest = Control.beginNativeScreenshot();
        }
        refresh.run();
        main.postDelayed(() -> {
            if (shot == request) fail("The game screen wasn’t ready. Try again.");
        }, TIMEOUT_MS);
        awaitFrame(shot, surface, clean);
    }

    private void awaitFrame(long shot, SurfaceView surface, boolean clean) {
        if (shot != request) return;
        if (!activity.hasWindowFocus() || activity.isFinishing() || activity.isDestroyed()) {
            finish();
            return;
        }
        if (nativeRequest != 0 && !Control.nativeScreenshotReady(nativeRequest)) {
            main.postDelayed(() -> awaitFrame(shot, surface, clean), 25);
            return;
        }
        // Let the game queue a rendered frame after it hides its Unity overlays.
        main.postDelayed(() -> copy(shot, surface, clean), clean ? 150 : 0);
    }

    private void copy(long shot, SurfaceView surface, boolean clean) {
        if (shot != request) return;
        if (!activity.hasWindowFocus() || (activity.getWindow().getAttributes().flags & WindowManager.LayoutParams.FLAG_SECURE) != 0) {
            finish();
            return;
        }
        View source = surface == null ? activity.getWindow().getDecorView() : surface;
        if (!source.isShown() || source.getWidth() < 1 || source.getHeight() < 1) {
            fail("The game screen isn’t ready to capture.");
            return;
        }
        final Bitmap bitmap;
        try {
            bitmap = Bitmap.createBitmap(source.getWidth(), source.getHeight(), Bitmap.Config.ARGB_8888);
        } catch (IllegalArgumentException | OutOfMemoryError unavailable) {
            fail("Couldn’t allocate the screenshot.");
            return;
        }
        PixelCopy.OnPixelCopyFinishedListener done = result -> {
            if (shot != request) { bitmap.recycle(); return; }
            if (result == PixelCopy.ERROR_SOURCE_NO_DATA) {
                bitmap.recycle();
                main.postDelayed(() -> copy(shot, surface, clean), 80);
                return;
            }
            if (result != PixelCopy.SUCCESS || !activity.hasWindowFocus()
                    || (activity.getWindow().getAttributes().flags & WindowManager.LayoutParams.FLAG_SECURE) != 0
                    || source.getWidth() != bitmap.getWidth() || source.getHeight() != bitmap.getHeight()) {
                bitmap.recycle();
                fail("Couldn’t capture this game screen.");
                return;
            }
            if (!clean && surface != null && overlays.isShown()) {
                int[] origin = new int[2], layer = new int[2];
                surface.getLocationInWindow(origin);
                overlays.getLocationInWindow(layer);
                Canvas canvas = new Canvas(bitmap);
                canvas.translate(layer[0] - origin[0], layer[1] - origin[1]);
                try {
                    overlays.draw(canvas);
                } catch (RuntimeException drawFailed) {
                    bitmap.recycle();
                    fail("Couldn’t capture the overlay layer.");
                    return;
                }
            }
            saving = true;
            finish();
            save(bitmap);
        };
        try {
            if (surface == null) PixelCopy.request(activity.getWindow(), bitmap, done, main);
            else PixelCopy.request(surface, bitmap, done, main);
        } catch (IllegalArgumentException unavailable) {
            bitmap.recycle();
            fail("Couldn’t capture this game screen.");
        }
    }

    /** The main Unity SurfaceView fills the content area. Ignore smaller surfaces such as a preview. */
    private static SurfaceView findSurface(View view) {
        if (view == null || !view.isShown()) return null;
        SurfaceView largest = view instanceof SurfaceView && ((SurfaceView) view).getHolder().getSurface().isValid()
            ? (SurfaceView) view : null;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                SurfaceView candidate = findSurface(group.getChildAt(i));
                if (candidate != null && (largest == null
                        || (long) candidate.getWidth() * candidate.getHeight() > (long) largest.getWidth() * largest.getHeight()))
                    largest = candidate;
            }
        }
        return largest;
    }

    private void save(Bitmap bitmap) {
        Context app = activity.getApplicationContext();
        SAVER.execute(() -> {
            String status;
            try {
                status = saveImage(app, bitmap);
            } catch (IOException | RuntimeException error) {
                status = "Couldn’t save the screenshot.";
            } finally {
                bitmap.recycle();
            }
            String result = status;
            main.post(() -> {
                saving = false;
                if (!closed) refresh.run();
                message(result);
            });
        });
    }

    private static String saveImage(Context context, Bitmap bitmap) throws IOException {
        String name = "Screenshot_" + new SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(new Date()) + ".png";
        if (Build.VERSION.SDK_INT < 29) {
            File directory = context.getExternalFilesDir(Environment.DIRECTORY_PICTURES);
            if (directory == null) directory = new File(context.getFilesDir(), "Pictures");
            if (!directory.isDirectory() && !directory.mkdirs()) throw new IOException("Pictures unavailable");
            File image = new File(directory, name);
            try (OutputStream stream = new FileOutputStream(image)) {
                write(bitmap, stream);
            } catch (IOException | RuntimeException error) {
                image.delete();
                throw error;
            }
            return "Saved to app Pictures";
        }
        ContentResolver resolver = context.getContentResolver();
        ContentValues values = new ContentValues();
        values.put(MediaStore.Images.Media.DISPLAY_NAME, name);
        values.put(MediaStore.Images.Media.MIME_TYPE, "image/png");
        values.put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/Screenshots");
        values.put(MediaStore.Images.Media.IS_PENDING, 1);
        Uri uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values);
        if (uri == null) throw new IOException("Pictures unavailable");
        boolean published = false;
        try {
            try (OutputStream stream = resolver.openOutputStream(uri)) { write(bitmap, stream); }
            values.clear();
            values.put(MediaStore.Images.Media.IS_PENDING, 0);
            published = resolver.update(uri, values, null, null) == 1;
            if (!published) throw new IOException("Publishing failed");
        } finally {
            if (!published) resolver.delete(uri, null, null);
        }
        return "Screenshot saved";
    }

    private static void write(Bitmap bitmap, OutputStream stream) throws IOException {
        if (stream == null || !bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream))
            throw new IOException("PNG encoding failed");
    }

    void close() {
        closed = true;
        finish();
    }

    private void finish() {
        Control.endNativeScreenshot(nativeRequest);
        nativeRequest = request = 0;
        previewClean = false;
        if (!closed) refresh.run();
    }

    private void fail(String text) {
        finish();
        message(text);
    }

    private void message(String text) {
        if (!closed) Toast.makeText(activity, text, Toast.LENGTH_SHORT).show();
    }
}
