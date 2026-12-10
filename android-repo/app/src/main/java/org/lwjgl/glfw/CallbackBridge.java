package org.lwjgl.glfw;

import android.content.ClipData;
import android.content.ClipDescription;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import androidx.annotation.Keep;
import androidx.annotation.Nullable;
import dalvik.annotation.optimization.CriticalNative;
import net.kdt.pojavlaunch.MainActivity;
import net.kdt.pojavlaunch.utils.JREUtils;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

@Keep
public class CallbackBridge {
    public static final int CLIPBOARD_COPY = 2000;
    public static final int CLIPBOARD_PASTE = 2001;
    public static final int CLIPBOARD_OPEN = 2002;

    private static final int GLFW_KEY_LEFT_SHIFT = 340;
    private static final int GLFW_KEY_LEFT_CONTROL = 341;
    private static final int GLFW_KEY_LEFT_ALT = 342;
    private static final int GLFW_KEY_CAPS_LOCK = 280;
    private static final int GLFW_KEY_NUM_LOCK = 282;

    private static final int GLFW_MOD_SHIFT = 0x0001;
    private static final int GLFW_MOD_CONTROL = 0x0002;
    private static final int GLFW_MOD_ALT = 0x0004;
    private static final int GLFW_MOD_CAPS_LOCK = 0x0010;
    private static final int GLFW_MOD_NUM_LOCK = 0x0020;

    private static final Handler sMainHandler = new Handler(Looper.getMainLooper());
    private static final Set<GrabListener> sGrabListeners = Collections.synchronizedSet(new HashSet<>());

    public static volatile int windowWidth = 1280;
    public static volatile int windowHeight = 720;
    public static volatile int physicalWidth = 1280;
    public static volatile int physicalHeight = 720;
    public static float mouseX = 0f;
    public static float mouseY = 0f;
    public static volatile boolean holdingShift = false;
    public static volatile boolean holdingCtrl = false;
    public static volatile boolean holdingAlt = false;
    public static volatile boolean holdingCapslock = false;
    public static volatile boolean holdingNumlock = false;
    public static volatile boolean sGamepadDirectInput = false;
    private static volatile boolean isGrabbing = false;

    public interface GrabListener {
        void onGrabState(boolean isGrabbing);
    }

    static {
        JREUtils.ensureNativeLibrariesLoaded();
        if (JREUtils.ensureNativeLibrariesLoaded()) {
            try {
                nativeCreateGamepadButtonBuffer();
                ByteBuffer axisBuf = nativeCreateGamepadAxisBuffer();
                if (axisBuf != null) {
                    axisBuf.order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer();
                }
            } catch (UnsatisfiedLinkError ignored) {
            }
        }
    }

    public static void sendCursorPos(float x, float y) {
        mouseX = x;
        mouseY = y;
        nativeSendCursorPos(mouseX, mouseY);
    }

    public static void sendKeycode(int keycode, char keychar, int scancode, int modifiers, boolean isDown) {
        if (keycode != 0) {
            nativeSendKey(keycode, scancode, isDown ? 1 : 0, modifiers);
        }
        if (isDown && keychar != '\u0000') {
            nativeSendCharMods(keychar, modifiers);
            nativeSendChar(keychar);
        }
    }

    public static void sendChar(char keychar, int modifiers) {
        nativeSendCharMods(keychar, modifiers);
        nativeSendChar(keychar);
    }

    public static void sendKeyPress(int keyCode, int modifiers, boolean status) {
        sendKeycode(keyCode, '\u0000', 0, modifiers, status);
    }

    public static void sendMouseButton(int button, boolean status) {
        nativeSendMouseButton(button, status ? 1 : 0, getCurrentMods());
    }

    public static void sendScroll(double xoffset, double yoffset) {
        nativeSendScroll(xoffset, yoffset);
    }

    public static void sendUpdateWindowSize(int w, int h) {
        windowWidth = w;
        windowHeight = h;
        nativeSendScreenSize(w, h);
    }

    public static boolean isGrabbing() {
        return isGrabbing;
    }

    public static int getCurrentMods() {
        int mods = 0;
        if (holdingAlt) mods |= GLFW_MOD_ALT;
        if (holdingCapslock) mods |= GLFW_MOD_CAPS_LOCK;
        if (holdingCtrl) mods |= GLFW_MOD_CONTROL;
        if (holdingNumlock) mods |= GLFW_MOD_NUM_LOCK;
        if (holdingShift) mods |= GLFW_MOD_SHIFT;
        return mods;
    }

    public static void setModifiers(int keyCode, boolean isDown) {
        switch (keyCode) {
            case GLFW_KEY_LEFT_SHIFT: holdingShift = isDown; return;
            case GLFW_KEY_LEFT_CONTROL: holdingCtrl = isDown; return;
            case GLFW_KEY_LEFT_ALT: holdingAlt = isDown; return;
            case GLFW_KEY_CAPS_LOCK: holdingCapslock = isDown; return;
            case GLFW_KEY_NUM_LOCK: holdingNumlock = isDown;
        }
    }

    public static void addGrabListener(GrabListener listener) {
        sGrabListeners.add(listener);
        listener.onGrabState(isGrabbing);
    }

    public static void removeGrabListener(GrabListener listener) {
        sGrabListeners.remove(listener);
    }

    @Keep
    @Nullable
    public static String accessAndroidClipboard(int type, String copy) {
        switch (type) {
            case CLIPBOARD_COPY:
                if (MainActivity.GLOBAL_CLIPBOARD != null && copy != null) {
                    MainActivity.GLOBAL_CLIPBOARD.setPrimaryClip(ClipData.newPlainText("ChiraLaunch", copy));
                }
                return null;
            case CLIPBOARD_PASTE:
                if (MainActivity.GLOBAL_CLIPBOARD != null
                        && MainActivity.GLOBAL_CLIPBOARD.hasPrimaryClip()
                        && MainActivity.GLOBAL_CLIPBOARD.getPrimaryClipDescription() != null
                        && MainActivity.GLOBAL_CLIPBOARD.getPrimaryClipDescription().hasMimeType(ClipDescription.MIMETYPE_TEXT_PLAIN)) {
                    CharSequence txt = MainActivity.GLOBAL_CLIPBOARD.getPrimaryClip().getItemAt(0).getText();
                    return txt != null ? txt.toString() : "";
                }
                return "";
            case CLIPBOARD_OPEN:
                MainActivity.openLink(copy);
                return null;
            default:
                return null;
        }
    }

    @Keep
    private static void onDirectInputEnable() {
        Log.i("CallbackBridge", "onDirectInputEnable()");
        sGamepadDirectInput = true;
    }

    @Keep
    private static void onGrabStateChanged(final boolean grabbing) {
        isGrabbing = grabbing;
        sMainHandler.post(() -> {
            synchronized (sGrabListeners) {
                for (GrabListener listener : sGrabListeners) {
                    listener.onGrabState(grabbing);
                }
            }
        });
    }

    @Keep
    public static FloatBuffer createGamepadAxisBuffer() {
        ByteBuffer buf = nativeCreateGamepadAxisBuffer();
        return buf != null ? buf.order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer() : null;
    }

    @Keep @CriticalNative public static native void nativeSetUseInputStackQueue(boolean useInputStackQueue);
    @Keep @CriticalNative private static native boolean nativeSendChar(char codepoint);
    @Keep @CriticalNative private static native boolean nativeSendCharMods(char codepoint, int mods);
    @Keep @CriticalNative private static native void nativeSendKey(int key, int scancode, int action, int mods);
    @Keep @CriticalNative private static native void nativeSendCursorPos(float x, float y);
    @Keep @CriticalNative private static native void nativeSendMouseButton(int button, int action, int mods);
    @Keep @CriticalNative private static native void nativeSendScroll(double xoffset, double yoffset);
    @Keep @CriticalNative private static native void nativeSendScreenSize(int width, int height);
    @Keep public static native void nativeSetWindowAttrib(int attrib, int value);
    @Keep private static native ByteBuffer nativeCreateGamepadButtonBuffer();
    @Keep private static native ByteBuffer nativeCreateGamepadAxisBuffer();
}
