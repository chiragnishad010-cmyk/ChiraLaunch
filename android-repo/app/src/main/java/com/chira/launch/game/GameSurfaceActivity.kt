package com.chira.launch.game

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.system.Os
import android.util.Log
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.chira.launch.render.ControlProfileSerializer
import com.chira.launch.render.ControlsOverlayView
import com.chira.launch.render.GlfwKeys
import com.chira.launch.render.InputBridge
import com.oracle.dalvik.VMLauncher
import net.kdt.pojavlaunch.Logger
import net.kdt.pojavlaunch.MainActivity
import net.kdt.pojavlaunch.utils.JREUtils
import org.lwjgl.glfw.CallbackBridge
import java.io.File
import java.util.TimeZone
import kotlin.math.hypot

/**
 * Dedicated `:game` process Activity hosting the ANativeWindow SurfaceView,
 * ControlsOverlayView, touch/keyboard input forwarding, and in-process OpenJDK JVM boot.
 */
class GameSurfaceActivity : ComponentActivity() {

    companion object {
        private const val TAG = "ChiraGameSurface"

        const val EXTRA_MC_VERSION = "mc_version"
        const val EXTRA_JAVA_HOME = "java_home"
        const val EXTRA_JAVA_MAJOR = "java_major"
        const val EXTRA_RENDERER_ID = "renderer_id"
        const val EXTRA_RENDERER_LIB = "renderer_lib"
        const val EXTRA_EXTRA_RENDERER_DIR = "extra_renderer_dir"
        const val EXTRA_GAME_DIR = "game_dir"
        const val EXTRA_NATIVES_DIR = "natives_dir"
        const val EXTRA_CLASSPATH = "classpath"
        const val EXTRA_MAIN_CLASS = "main_class"
        const val EXTRA_RAM_MB = "ram_mb"
        const val EXTRA_JVM_ARGS = "jvm_args"
        const val EXTRA_GAME_ARGS = "game_args"
        const val EXTRA_CONTROL_PROFILE_JSON = "control_profile_json"

        fun createIntent(
            context: Context,
            mcVersion: String,
            javaHome: String,
            javaMajor: Int,
            rendererId: String,
            rendererLib: String,
            extraRendererDir: String?,
            gameDir: String,
            nativesDir: String,
            classpath: String,
            mainClass: String,
            ramMb: Int,
            jvmArgs: ArrayList<String>,
            gameArgs: ArrayList<String>,
            controlProfileJson: String? = null
        ): Intent = Intent(context, GameSurfaceActivity::class.java).apply {
            putExtra(EXTRA_MC_VERSION, mcVersion)
            putExtra(EXTRA_JAVA_HOME, javaHome)
            putExtra(EXTRA_JAVA_MAJOR, javaMajor)
            putExtra(EXTRA_RENDERER_ID, rendererId)
            putExtra(EXTRA_RENDERER_LIB, rendererLib)
            putExtra(EXTRA_EXTRA_RENDERER_DIR, extraRendererDir)
            putExtra(EXTRA_GAME_DIR, gameDir)
            putExtra(EXTRA_NATIVES_DIR, nativesDir)
            putExtra(EXTRA_CLASSPATH, classpath)
            putExtra(EXTRA_MAIN_CLASS, mainClass)
            putExtra(EXTRA_RAM_MB, ramMb)
            putStringArrayListExtra(EXTRA_JVM_ARGS, jvmArgs)
            putStringArrayListExtra(EXTRA_GAME_ARGS, gameArgs)
            if (controlProfileJson != null) {
                putExtra(EXTRA_CONTROL_PROFILE_JSON, controlProfileJson)
            }
        }
    }

    private lateinit var surfaceView: SurfaceView
    private lateinit var controlsOverlay: ControlsOverlayView
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var jvmStarted = false
    private var controlsVisible = true
    private var cameraSensitivity = 1.0f

    private var activePointerId = MotionEvent.INVALID_POINTER_ID
    private var lastTouchX = 0f
    private var lastTouchY = 0f
    private var totalDragDist = 0f
    private var touchDownMs = 0L
    private var holdingLeftFromLongPress = false

    private val grabListener = CallbackBridge.GrabListener { isGrabbing ->
        controlsOverlay.setInMenuMode(!isGrabbing)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableImmersiveGameMode()

        MainActivity.initClipboard(this)

        val mcVersion = intent.getStringExtra(EXTRA_MC_VERSION) ?: "1.21.4"
        val javaHome = intent.getStringExtra(EXTRA_JAVA_HOME).orEmpty()
        val javaMajor = intent.getIntExtra(EXTRA_JAVA_MAJOR, 21)
        val rendererId = intent.getStringExtra(EXTRA_RENDERER_ID) ?: "gl4es"
        val rendererLib = intent.getStringExtra(EXTRA_RENDERER_LIB) ?: "libgl4es_114.so"
        val extraRendererDir = intent.getStringExtra(EXTRA_EXTRA_RENDERER_DIR)
        val gameDir = intent.getStringExtra(EXTRA_GAME_DIR) ?: filesDir.absolutePath
        val nativesDir = intent.getStringExtra(EXTRA_NATIVES_DIR) ?: cacheDir.absolutePath
        val classpath = intent.getStringExtra(EXTRA_CLASSPATH).orEmpty()
        val mainClass = intent.getStringExtra(EXTRA_MAIN_CLASS) ?: "net.minecraft.client.main.Main"
        val ramMb = intent.getIntExtra(EXTRA_RAM_MB, 2048)
        val rawJvmArgs = intent.getStringArrayListExtra(EXTRA_JVM_ARGS) ?: arrayListOf()
        val gameArgs = intent.getStringArrayListExtra(EXTRA_GAME_ARGS) ?: arrayListOf()
        val profileJson = intent.getStringExtra(EXTRA_CONTROL_PROFILE_JSON)

        if (javaHome.isBlank() || classpath.isBlank()) {
            Toast.makeText(this, "Missing launch arguments for Minecraft.", Toast.LENGTH_LONG).show()
            finish()
            return
        }

        val profile = if (!profileJson.isNullOrBlank()) {
            ControlProfileSerializer.parseOrDefault(profileJson)
        } else {
            ControlProfileSerializer.defaultProfile()
        }
        cameraSensitivity = profile.cameraSensitivity.coerceIn(0.2f, 4.0f)

        val root = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
        }

        surfaceView = SurfaceView(this).apply {
            isFocusable = true
            isFocusableInTouchMode = true
        }
        root.addView(
            surfaceView,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        controlsOverlay = ControlsOverlayView(this).apply {
            setProfile(profile)
            attachBridge(object : InputBridge {
                override fun sendKey(glfwKey: Int, action: Int, mods: Int) {
                    val isDown = action != GlfwKeys.RELEASE
                    CallbackBridge.setModifiers(glfwKey, isDown)
                    CallbackBridge.sendKeycode(glfwKey, '\u0000', 0, mods, isDown)
                }

                override fun sendMouseButton(button: Int, action: Int) {
                    CallbackBridge.sendMouseButton(button, action != GlfwKeys.RELEASE)
                }

                override fun sendCursorPos(x: Double, y: Double) {
                    CallbackBridge.sendCursorPos(x.toFloat(), y.toFloat())
                }

                override fun sendScroll(dx: Double, dy: Double) {
                    CallbackBridge.sendScroll(dx, dy)
                }

                override fun sendChar(codepoint: Int) {
                    CallbackBridge.sendChar(codepoint.toChar(), CallbackBridge.getCurrentMods())
                }
            })
        }
        root.addView(
            controlsOverlay,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        val quickToolbar = buildQuickToolbar(mcVersion)
        root.addView(
            quickToolbar,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.END
            ).apply {
                val m = (8 * resources.displayMetrics.density).toInt()
                setMargins(m, m, m, m)
            }
        )

        setContentView(root)
        CallbackBridge.addGrabListener(grabListener)
        setupSurfaceTouchHandling()

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                CallbackBridge.sendKeyPress(GlfwKeys.KEY_ESCAPE, 0, true)
                CallbackBridge.sendKeyPress(GlfwKeys.KEY_ESCAPE, 0, false)
            }
        })

        surfaceView.holder.addCallback(object : SurfaceHolder.Callback {
            override fun surfaceCreated(holder: SurfaceHolder) {
                val w = surfaceView.width.coerceAtLeast(1280)
                val h = surfaceView.height.coerceAtLeast(720)
                CallbackBridge.physicalWidth = w
                CallbackBridge.physicalHeight = h
                CallbackBridge.windowWidth = w
                CallbackBridge.windowHeight = h

                if (!JREUtils.ensureNativeLibrariesLoaded()) {
                    Toast.makeText(
                        this@GameSurfaceActivity,
                        "Native bridge (libpojavexec.so) missing from APK.",
                        Toast.LENGTH_LONG
                    ).show()
                    finish()
                    return
                }

                configureEnvironment(
                    mcVersion = mcVersion,
                    javaHome = javaHome,
                    rendererId = rendererId,
                    extraRendererDir = extraRendererDir,
                    gameDir = gameDir
                )

                JREUtils.setupBridgeWindow(holder.surface)
                CallbackBridge.sendUpdateWindowSize(w, h)

                if (!jvmStarted) {
                    jvmStarted = true
                    val launchThread = Thread({
                        bootMinecraftJvm(
                            mcVersion = mcVersion,
                            javaHome = javaHome,
                            javaMajor = javaMajor,
                            rendererLib = rendererLib,
                            gameDir = gameDir,
                            nativesDir = nativesDir,
                            classpath = classpath,
                            mainClass = mainClass,
                            ramMb = ramMb,
                            rawJvmArgs = rawJvmArgs,
                            gameArgs = gameArgs,
                            windowWidth = w,
                            windowHeight = h
                        )
                    }, "ChiraJVM")
                    launchThread.start()
                }
            }

            override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
                val w = width.coerceAtLeast(1)
                val h = height.coerceAtLeast(1)
                CallbackBridge.physicalWidth = w
                CallbackBridge.physicalHeight = h
                CallbackBridge.sendUpdateWindowSize(w, h)
            }

            override fun surfaceDestroyed(holder: SurfaceHolder) {
                JREUtils.releaseBridgeWindow()
            }
        })
    }

    private fun buildQuickToolbar(mcVersion: String): View {
        val density = resources.displayMetrics.density
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding((4 * density).toInt(), (2 * density).toInt(), (4 * density).toInt(), (2 * density).toInt())
            setBackgroundColor(Color.argb(140, 15, 23, 42))
        }

        fun makeActionBtn(label: String, onClick: () -> Unit): Button {
            return Button(this).apply {
                text = label
                textSize = 11f
                setTextColor(Color.WHITE)
                setBackgroundColor(Color.TRANSPARENT)
                minWidth = (42 * density).toInt()
                minimumWidth = (42 * density).toInt()
                minHeight = (34 * density).toInt()
                minimumHeight = (34 * density).toInt()
                setPadding((8 * density).toInt(), (2 * density).toInt(), (8 * density).toInt(), (2 * density).toInt())
                setOnClickListener { onClick() }
            }
        }

        bar.addView(makeActionBtn("KB") { toggleSoftKeyboard() })
        bar.addView(makeActionBtn("HUD") {
            controlsVisible = !controlsVisible
            controlsOverlay.visibility = if (controlsVisible) View.VISIBLE else View.GONE
        })
        bar.addView(makeActionBtn("ESC") {
            CallbackBridge.sendKeyPress(GlfwKeys.KEY_ESCAPE, 0, true)
            CallbackBridge.sendKeyPress(GlfwKeys.KEY_ESCAPE, 0, false)
        })
        bar.addView(makeActionBtn("EXIT") {
            Toast.makeText(this, "Closing Minecraft $mcVersion...", Toast.LENGTH_SHORT).show()
            finish()
        })
        return bar
    }

    private fun toggleSoftKeyboard() {
        surfaceView.requestFocus()
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager ?: return
        @Suppress("DEPRECATION")
        imm.toggleSoftInput(InputMethodManager.SHOW_FORCED, 0)
    }

    private fun setupSurfaceTouchHandling() {
        val touchSlop = ViewConfiguration.get(this).scaledTouchSlop.toFloat()
        surfaceView.setOnTouchListener { view, event ->
            val vw = view.width.coerceAtLeast(1).toFloat()
            val vh = view.height.coerceAtLeast(1).toFloat()
            val gw = CallbackBridge.windowWidth.coerceAtLeast(1).toFloat()
            val gh = CallbackBridge.windowHeight.coerceAtLeast(1).toFloat()

            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    activePointerId = event.getPointerId(0)
                    lastTouchX = event.x
                    lastTouchY = event.y
                    totalDragDist = 0f
                    touchDownMs = event.eventTime
                    holdingLeftFromLongPress = false

                    if (!CallbackBridge.isGrabbing()) {
                        val gx = (event.x / vw) * gw
                        val gy = (event.y / vh) * gh
                        CallbackBridge.sendCursorPos(gx, gy)
                        CallbackBridge.sendMouseButton(GlfwKeys.MOUSE_LEFT, true)
                    }
                    true
                }

                MotionEvent.ACTION_MOVE -> {
                    val idx = event.findPointerIndex(activePointerId)
                    if (idx < 0) return@setOnTouchListener true
                    val x = event.getX(idx)
                    val y = event.getY(idx)
                    val dx = x - lastTouchX
                    val dy = y - lastTouchY
                    lastTouchX = x
                    lastTouchY = y
                    totalDragDist += hypot(dx.toDouble(), dy.toDouble()).toFloat()

                    if (CallbackBridge.isGrabbing()) {
                        val scaleX = (gw / vw) * cameraSensitivity
                        val scaleY = (gh / vh) * cameraSensitivity
                        CallbackBridge.sendCursorPos(
                            CallbackBridge.mouseX + dx * scaleX,
                            CallbackBridge.mouseY + dy * scaleY
                        )
                        if (!holdingLeftFromLongPress && totalDragDist < touchSlop && (event.eventTime - touchDownMs) > 350L) {
                            holdingLeftFromLongPress = true
                            CallbackBridge.sendMouseButton(GlfwKeys.MOUSE_LEFT, true)
                        }
                    } else {
                        val gx = (x / vw) * gw
                        val gy = (y / vh) * gh
                        CallbackBridge.sendCursorPos(gx, gy)
                    }
                    true
                }

                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (CallbackBridge.isGrabbing()) {
                        if (holdingLeftFromLongPress) {
                            CallbackBridge.sendMouseButton(GlfwKeys.MOUSE_LEFT, false)
                            holdingLeftFromLongPress = false
                        } else if (totalDragDist < touchSlop) {
                            CallbackBridge.sendMouseButton(GlfwKeys.MOUSE_RIGHT, true)
                            CallbackBridge.sendMouseButton(GlfwKeys.MOUSE_RIGHT, false)
                        }
                    } else {
                        CallbackBridge.sendMouseButton(GlfwKeys.MOUSE_LEFT, false)
                    }
                    activePointerId = MotionEvent.INVALID_POINTER_ID
                    true
                }

                else -> true
            }
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val unicode = event.unicodeChar
        if (unicode > 0 && event.action == KeyEvent.ACTION_DOWN) {
            CallbackBridge.sendChar(unicode.toChar(), CallbackBridge.getCurrentMods())
            return true
        }
        val glfw = mapAndroidKeyToGlfw(keyCode)
        if (glfw != 0) {
            CallbackBridge.setModifiers(glfw, true)
            CallbackBridge.sendKeycode(glfw, '\u0000', 0, CallbackBridge.getCurrentMods(), true)
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        val glfw = mapAndroidKeyToGlfw(keyCode)
        if (glfw != 0) {
            CallbackBridge.setModifiers(glfw, false)
            CallbackBridge.sendKeycode(glfw, '\u0000', 0, CallbackBridge.getCurrentMods(), false)
            return true
        }
        return super.onKeyUp(keyCode, event)
    }

    private fun mapAndroidKeyToGlfw(keyCode: Int): Int = when (keyCode) {
        KeyEvent.KEYCODE_W -> GlfwKeys.KEY_W
        KeyEvent.KEYCODE_A -> GlfwKeys.KEY_A
        KeyEvent.KEYCODE_S -> GlfwKeys.KEY_S
        KeyEvent.KEYCODE_D -> GlfwKeys.KEY_D
        KeyEvent.KEYCODE_E -> GlfwKeys.KEY_E
        KeyEvent.KEYCODE_F -> GlfwKeys.KEY_F
        KeyEvent.KEYCODE_Q -> GlfwKeys.KEY_Q
        KeyEvent.KEYCODE_T -> GlfwKeys.KEY_T
        KeyEvent.KEYCODE_SPACE -> GlfwKeys.KEY_SPACE
        KeyEvent.KEYCODE_ESCAPE, KeyEvent.KEYCODE_BACK -> GlfwKeys.KEY_ESCAPE
        KeyEvent.KEYCODE_TAB -> GlfwKeys.KEY_TAB
        KeyEvent.KEYCODE_SHIFT_LEFT -> GlfwKeys.KEY_LEFT_SHIFT
        KeyEvent.KEYCODE_CTRL_LEFT -> GlfwKeys.KEY_LEFT_CONTROL
        KeyEvent.KEYCODE_ENTER -> 257
        KeyEvent.KEYCODE_DEL -> 259
        else -> 0
    }

    private fun configureEnvironment(
        mcVersion: String,
        javaHome: String,
        rendererId: String,
        extraRendererDir: String?,
        gameDir: String
    ) {
        val nativeLibDir = applicationInfo.nativeLibraryDir
        val ldPath = JREUtils.buildLdLibraryPath(javaHome, nativeLibDir, extraRendererDir)

        safeSetEnv("HOME", gameDir)
        safeSetEnv("TMPDIR", cacheDir.absolutePath)
        safeSetEnv("JAVA_HOME", javaHome)
        safeSetEnv("MC_VERSION", mcVersion)
        safeSetEnv("POJAV_NATIVEDIR", nativeLibDir)
        safeSetEnv("LD_LIBRARY_PATH", ldPath)

        when (rendererId) {
            "mobileglues" -> {
                safeSetEnv("POJAV_RENDERER", "opengles3")
                safeSetEnv("LIBGL_ES", "3")
            }
            "ltw" -> {
                safeSetEnv("POJAV_RENDERER", "opengles3_ltw")
                safeSetEnv("LIBGL_ES", "3")
            }
            else -> {
                safeSetEnv("POJAV_RENDERER", "opengles2")
                safeSetEnv("LIBGL_ES", "2")
                safeSetEnv("LIBGL_MIPMAP", "3")
                safeSetEnv("LIBGL_NORMALIZE", "1")
                safeSetEnv("LIBGL_NOERROR", "1")
                safeSetEnv("LIBGL_NOINTOVLHACK", "1")
                safeSetEnv("LIBGL_GL", "21")
            }
        }
        JREUtils.setLdLibraryPath(ldPath)
    }

    private fun safeSetEnv(key: String, value: String) {
        try {
            Os.setenv(key, value, true)
        } catch (ex: Exception) {
            Log.w(TAG, "setenv($key) failed: ${ex.message}")
        }
    }

    private fun bootMinecraftJvm(
        mcVersion: String,
        javaHome: String,
        javaMajor: Int,
        rendererLib: String,
        gameDir: String,
        nativesDir: String,
        classpath: String,
        mainClass: String,
        ramMb: Int,
        rawJvmArgs: List<String>,
        gameArgs: List<String>,
        windowWidth: Int,
        windowHeight: Int
    ) {
        try {
            File(gameDir).mkdirs()
            Logger.begin(File(gameDir, "latestlog.txt").absolutePath)
            Logger.appendToLog("[ChiraLaunch] Starting Minecraft $mcVersion (Java $javaMajor, renderer=$rendererLib)")

            val nativeLibDir = applicationInfo.nativeLibraryDir
            JREUtils.chdir(gameDir)
            JREUtils.initJavaRuntime(javaHome, nativeLibDir)
            JREUtils.setupExitMethod(applicationContext)
            JREUtils.initializeHooks()
            CallbackBridge.nativeSetUseInputStackQueue(true)

            val jvmArgs = buildFinalJvmArgs(
                mcVersion = mcVersion,
                javaHome = javaHome,
                javaMajor = javaMajor,
                rendererLib = rendererLib,
                gameDir = gameDir,
                nativesDir = nativesDir,
                classpath = classpath,
                mainClass = mainClass,
                ramMb = ramMb,
                rawJvmArgs = rawJvmArgs,
                gameArgs = gameArgs,
                windowWidth = windowWidth,
                windowHeight = windowHeight
            )
            Logger.appendToLog("[ChiraLaunch] Launching JVM (${jvmArgs.size} args), mainClass=$mainClass")

            val exitCode = VMLauncher.launchJVM(jvmArgs.toTypedArray())
            Logger.appendToLog("[ChiraLaunch] JVM exited with code $exitCode")
            mainHandler.post {
                if (exitCode != 0) {
                    Toast.makeText(
                        this,
                        "Minecraft exited with code $exitCode (check latestlog.txt in instance folder).",
                        Toast.LENGTH_LONG
                    ).show()
                }
                finish()
            }
        } catch (t: Throwable) {
            Log.e(TAG, "JVM boot failed", t)
            Logger.appendToLog("[ChiraLaunch][ERROR] ${t.stackTraceToString()}")
            mainHandler.post {
                Toast.makeText(this, "Game launch error: ${t.message}", Toast.LENGTH_LONG).show()
                finish()
            }
        }
    }

    private fun buildFinalJvmArgs(
        mcVersion: String,
        javaHome: String,
        javaMajor: Int,
        rendererLib: String,
        gameDir: String,
        nativesDir: String,
        classpath: String,
        mainClass: String,
        ramMb: Int,
        rawJvmArgs: List<String>,
        gameArgs: List<String>,
        windowWidth: Int,
        windowHeight: Int
    ): List<String> {
        val runtimeRoot = File(filesDir, "runtimes")
        val nativeLibDir = applicationInfo.nativeLibraryDir
        val cachePath = cacheDir.absolutePath
        val args = mutableListOf<String>()

        args += "java"
        val xms = (ramMb / 2).coerceAtLeast(256)
        args += "-Xms${xms}M"
        args += "-Xmx${ramMb}M"

        args += "-Djava.home=$javaHome"
        args += "-Duser.home=$gameDir"
        args += "-Duser.language=en"
        args += "-Duser.timezone=${TimeZone.getDefault().id}"
        args += "-Djava.io.tmpdir=$cachePath"
        args += "-Djna.tmpdir=$cachePath"
        args += "-Djna.boot.library.path=$nativeLibDir"
        args += "-Dorg.lwjgl.system.SharedLibraryExtractPath=$cachePath"
        args += "-Dio.netty.native.workdir=$cachePath"
        args += "-Djava.library.path=$nativeLibDir:$nativesDir"
        args += "-Dorg.lwjgl.opengl.libname=$rendererLib"
        args += "-Dorg.lwjgl.freetype.libname=libfreetype.so"
        args += "-Dorg.lwjgl.system.allocator=system"
        args += "-Dglfwstub.windowWidth=$windowWidth"
        args += "-Dglfwstub.windowHeight=$windowHeight"
        args += "-Djava.awt.headless=false"
        args += "-Dos.name=Linux"
        args += "-Dos.arch=${if (Build.SUPPORTED_ABIS.firstOrNull() == "x86_64") "amd64" else "aarch64"}"
        args += "-Dos.version=Android-${Build.VERSION.RELEASE}"

        if (javaMajor <= 8) {
            val cacioJars = listJarFiles(File(runtimeRoot, "caciocavallo"))
            if (cacioJars.isNotEmpty()) {
                args += "-Xbootclasspath/p:${cacioJars.joinToString(":")}"
                args += "-Dawt.toolkit=net.java.openjdk.cacio.ctc.CTCToolkit"
                args += "-Djava.awt.graphicsenv=net.java.openjdk.cacio.ctc.CTCGraphicsEnvironment"
            }
        } else {
            val cacio17Jars = listJarFiles(File(runtimeRoot, "caciocavallo17"))
            if (cacio17Jars.isNotEmpty()) {
                args += "-Xbootclasspath/a:${cacio17Jars.joinToString(":")}"
                args += "-Dawt.toolkit=com.github.caciocavallo.cacio.ctc.CTCToolkit"
                args += "-Djava.awt.graphicsenv=com.github.caciocavallo.cacio.ctc.CTCGraphicsEnvironment"
            }
            args += listOf(
                "--add-exports=java.desktop/java.awt=ALL-UNNAMED",
                "--add-exports=java.desktop/java.awt.peer=ALL-UNNAMED",
                "--add-exports=java.desktop/sun.awt=ALL-UNNAMED",
                "--add-exports=java.desktop/sun.java2d=ALL-UNNAMED",
                "--add-opens=java.base/java.lang=ALL-UNNAMED",
                "--add-opens=java.base/java.util=ALL-UNNAMED"
            )
        }

        // Security policy / log4j RCE patch if bundled
        val securityDir = File(runtimeRoot, "security")
        val log4j112 = File(securityDir, "log4j-rce-patch-1.12.xml")
        val log4j17 = File(securityDir, "log4j-rce-patch-1.7.xml")
        val minor = Regex("""^1\.(\d+)""").find(mcVersion)?.groupValues?.getOrNull(1)?.toIntOrNull()
        if (minor != null) {
            when {
                minor in 7..11 && log4j17.exists() -> args += "-Dlog4j.configurationFile=${log4j17.absolutePath}"
                minor in 12..17 && log4j112.exists() -> args += "-Dlog4j.configurationFile=${log4j112.absolutePath}"
            }
        }

        // Optional DNS injector for SRV records on Android bionic
        val resolvFile = File(runtimeRoot, "resolv.conf")
        val dnsJar = File(runtimeRoot, "arc_dns_injector/arc_dns_injector.jar")
        if (dnsJar.exists() && resolvFile.exists()) {
            args += "-javaagent:${dnsJar.absolutePath}=${resolvFile.absolutePath}"
        }

        // Preserve non-conflicting JVM args from version JSON / user overrides
        var skipNext = false
        for (item in rawJvmArgs) {
            if (skipNext) {
                skipNext = false
                continue
            }
            when {
                item == "-cp" || item == "-classpath" -> skipNext = true
                item.startsWith("-Xms") || item.startsWith("-Xmx") -> Unit
                item.startsWith("-Djava.library.path=") -> Unit
                else -> args += item
            }
        }

        // Prepend Pojav Android LWJGL bridge jars so GLFW binds our SurfaceView ANativeWindow
        val lwjglBridgeJars = listJarFiles(File(runtimeRoot, "lwjgl3"))
        val combinedClasspath = buildList {
            addAll(lwjglBridgeJars)
            addAll(classpath.split(':').filter { it.isNotBlank() })
        }.joinToString(":")

        args += "-cp"
        args += combinedClasspath
        args += mainClass
        args += gameArgs

        return args
    }

    private fun listJarFiles(dir: File): List<String> {
        if (!dir.isDirectory) return emptyList()
        return dir.listFiles()
            ?.filter { it.isFile && it.name.endsWith(".jar") }
            ?.sortedBy { if (it.name == "lwjgl-glfw-classes.jar") "" else it.name }
            ?.map { it.absolutePath }
            .orEmpty()
    }

    private fun enableImmersiveGameMode() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
    }

    override fun onDestroy() {
        CallbackBridge.removeGrabListener(grabListener)
        super.onDestroy()
    }
}
