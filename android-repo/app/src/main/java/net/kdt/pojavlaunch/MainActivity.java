package net.kdt.pojavlaunch;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import androidx.annotation.Keep;

@Keep
public class MainActivity {
    public static ClipboardManager GLOBAL_CLIPBOARD;

    public static void initClipboard(Context context) {
        if (GLOBAL_CLIPBOARD == null && context != null) {
            Object svc = context.getApplicationContext().getSystemService(Context.CLIPBOARD_SERVICE);
            if (svc instanceof ClipboardManager) {
                GLOBAL_CLIPBOARD = (ClipboardManager) svc;
            }
        }
    }

    public static void copyText(Context context, String text) {
        initClipboard(context);
        if (GLOBAL_CLIPBOARD != null && text != null) {
            GLOBAL_CLIPBOARD.setPrimaryClip(ClipData.newPlainText("ChiraLaunch", text));
        }
    }

    public static void openLink(String link) {
        // Handled safely without launching arbitrary external URIs from game JNI thread
    }
}
