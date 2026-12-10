package net.kdt.pojavlaunch.utils;

import android.content.Context;
import android.system.Os;
import android.util.Log;
import androidx.annotation.Keep;
import java.io.File;
import java.util.ArrayList;

@Keep
public final class JREUtils {
    private static volatile boolean sLibrariesLoaded = false;

    private JREUtils() {
    }

    public static synchronized boolean ensureNativeLibrariesLoaded() {
        if (sLibrariesLoaded) return true;
        try {
            System.loadLibrary("exithook");
            System.loadLibrary("pojavexec");
            System.loadLibrary("pojavexec_awt");
            sLibrariesLoaded = true;
            return true;
        } catch (UnsatisfiedLinkError err) {
            Log.e("JREUtils", "Failed loading native Pojav bridge libraries", err);
            return false;
        }
    }

    public static String findJreLibSubdir(String jreHome) {
        File aarch64 = new File(jreHome, "lib/aarch64");
        if (aarch64.isDirectory()) return "lib/aarch64";
        File x8664 = new File(jreHome, "lib/amd64");
        if (x8664.isDirectory()) return "lib/amd64";
        return "lib";
    }

    public static String buildLdLibraryPath(String jreHome, String nativeLibDir, String extraRendererDir) {
        String libSubdir = findJreLibSubdir(jreHome);
        File jreLibDir = new File(jreHome, libSubdir);
        File serverDir = new File(jreLibDir, "server");
        File jvmDir = serverDir.isDirectory() ? serverDir : new File(jreLibDir, "client");
        StringBuilder sb = new StringBuilder();
        sb.append(jvmDir.getAbsolutePath()).append(":");
        sb.append(jreLibDir.getAbsolutePath()).append("/jli:");
        sb.append(jreLibDir.getAbsolutePath()).append(":");
        if (extraRendererDir != null && !extraRendererDir.isEmpty()) {
            sb.append(extraRendererDir).append(":");
        }
        sb.append("/system/lib64:/vendor/lib64:/vendor/lib64/hw:");
        sb.append(nativeLibDir);
        return sb.toString();
    }

    public static void initJavaRuntime(String jreHome, String nativeLibDir) {
        String libSubdir = findJreLibSubdir(jreHome);
        File jreLibDir = new File(jreHome, libSubdir);
        File serverDir = new File(jreLibDir, "server");
        File jvmDir = serverDir.isDirectory() ? serverDir : new File(jreLibDir, "client");

        dlopen(findInLdPath("libjli.so", new File(jreLibDir, "jli").getAbsolutePath()));
        if (!dlopen("libjvm.so")) {
            dlopen(new File(jvmDir, "libjvm.so").getAbsolutePath());
        }
        dlopen(findInLdPath("libverify.so", jreLibDir.getAbsolutePath()));
        dlopen(findInLdPath("libjava.so", jreLibDir.getAbsolutePath()));
        dlopen(findInLdPath("libnet.so", jreLibDir.getAbsolutePath()));
        dlopen(findInLdPath("libnio.so", jreLibDir.getAbsolutePath()));
        dlopen(findInLdPath("libawt.so", jreLibDir.getAbsolutePath()));
        dlopen(findInLdPath("libawt_headless.so", jreLibDir.getAbsolutePath()));
        dlopen(findInLdPath("libfreetype.so", nativeLibDir));
        dlopen(findInLdPath("libfontmanager.so", jreLibDir.getAbsolutePath()));

        ArrayList<File> extraLibs = locateLibs(jreLibDir);
        for (File f : extraLibs) {
            dlopen(f.getAbsolutePath());
        }
        File openAl = new File(nativeLibDir, "libopenal.so");
        if (openAl.exists()) {
            dlopen(openAl.getAbsolutePath());
        }
    }

    private static String findInLdPath(String libName, String preferredDir) {
        File direct = new File(preferredDir, libName);
        if (direct.exists()) return direct.getAbsolutePath();
        String ld = Os.getenv("LD_LIBRARY_PATH");
        if (ld != null) {
            for (String dir : ld.split(":")) {
                File f = new File(dir, libName);
                if (f.exists() && f.isFile()) return f.getAbsolutePath();
            }
        }
        return libName;
    }

    private static ArrayList<File> locateLibs(File path) {
        ArrayList<File> out = new ArrayList<>();
        File[] list = path.listFiles();
        if (list == null) return out;
        for (File f : list) {
            if (f.isFile() && f.getName().endsWith(".so")) {
                out.add(f);
            } else if (f.isDirectory()) {
                out.addAll(locateLibs(f));
            }
        }
        return out;
    }

    public static native int chdir(String path);

    public static native boolean dlopen(String libPath);

    public static native void setLdLibraryPath(String ldLibraryPath);

    public static native void setupBridgeWindow(Object surface);

    public static native void releaseBridgeWindow();

    public static native void initializeHooks();

    public static native void setupExitMethod(Context context);

    public static native int[] renderAWTScreenFrame();
}
