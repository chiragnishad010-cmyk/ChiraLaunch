package net.kdt.pojavlaunch;

import android.content.Context;
import android.util.Log;
import androidx.annotation.Keep;

@Keep
public class ExitActivity {
    public static void showExitMessage(Context ctx, int code, boolean isSignal) {
        Log.i("ChiraLaunchExit", "JVM exited with code=" + code + " signal=" + isSignal);
    }
}
