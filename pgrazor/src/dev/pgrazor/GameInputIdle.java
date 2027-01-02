package dev.pgrazor;

import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.Window;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;

/** Observes game-window input before Unity or the overlay consumes it. */
final class GameInputIdle {
    static final long IDLE_MS = 60_000;
    private static final long HELD = Long.MAX_VALUE;
    private static final long UNAVAILABLE = -1;

    private Window window;
    private Window.Callback original;
    private Window.Callback observer;
    private volatile long lastInput = UNAVAILABLE;
    private boolean touchHeld;
    private boolean buttonHeld;

    void attach(Window target) {
        if (target == null) return;
        if (target == window && target.getCallback() == observer) return;
        detach(window);
        Window.Callback delegate = target.getCallback();
        if (delegate == null) return;
        Window.Callback callback = (Window.Callback) Proxy.newProxyInstance(
                Window.Callback.class.getClassLoader(), new Class<?>[]{Window.Callback.class},
                (proxy, method, args) -> {
                    if (proxy == observer) observe(method.getName(), args);
                    try {
                        return method.invoke(delegate, args);
                    } catch (InvocationTargetException error) {
                        throw error.getCause();
                    }
                });
        target.setCallback(callback);
        window = target;
        original = delegate;
        observer = callback;
        reset();
    }

    void detach(Window target) {
        if (target == null || target != window) return;
        lastInput = UNAVAILABLE;
        if (window.getCallback() == observer) window.setCallback(original);
        window = null;
        original = null;
        observer = null;
    }

    boolean idle() {
        long last = lastInput;
        return last >= 0 && last != HELD && SystemClock.elapsedRealtime() - last >= IDLE_MS;
    }

    private void reset() {
        touchHeld = false;
        buttonHeld = false;
        lastInput = SystemClock.elapsedRealtime();
    }

    private void observe(String method, Object[] args) {
        switch (method) {
            case "dispatchTouchEvent":
                MotionEvent touch = (MotionEvent) args[0];
                int action = touch.getActionMasked();
                if (action == MotionEvent.ACTION_DOWN) touchHeld = true;
                if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) touchHeld = false;
                break;
            case "dispatchGenericMotionEvent":
                MotionEvent motion = (MotionEvent) args[0];
                switch (motion.getActionMasked()) {
                    case MotionEvent.ACTION_BUTTON_PRESS:
                    case MotionEvent.ACTION_BUTTON_RELEASE:
                        buttonHeld = motion.getButtonState() != 0;
                        break;
                    case MotionEvent.ACTION_SCROLL:
                        break;
                    default:
                        return;
                }
                break;
            case "dispatchKeyEvent":
            case "dispatchKeyShortcutEvent":
                break;
            case "onWindowFocusChanged":
                reset();
                return;
            default:
                return;
        }
        lastInput = touchHeld || buttonHeld ? HELD : SystemClock.elapsedRealtime();
    }
}
