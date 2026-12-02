package com.collectous

import android.app.Activity
import android.app.Application
import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.View
import org.json.JSONArray
import org.json.JSONObject
import java.lang.ref.WeakReference
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.Executors
import kotlin.math.sqrt

/** How the report form can be opened. */
enum class Invocation { SHAKE, FLOATING_BUTTON }

/** The kind of report. */
enum class ReportType(internal val wire: String) { BUG("bug"), IDEA("idea") }

/**
 * Collectous — in-app bug reports and feedback.
 *
 * ```kotlin
 * Collectous.init(application = this, apiKey = "pk_live_…", invocations = setOf(Invocation.SHAKE))
 * ```
 */
object Collectous {
    const val VERSION = BuildConfig.SDK_VERSION
    private const val TAG = "Collectous"

    internal var apiKey = ""
    internal var apiBase = "https://api.collectous.com"
    internal var invocations: Set<Invocation> = setOf(Invocation.FLOATING_BUTTON)
    internal var locale: Locale? = null
    internal lateinit var app: Application
    internal val io = Executors.newSingleThreadExecutor()
    internal val main = Handler(Looper.getMainLooper())

    @Volatile internal var config: JSONObject? = null
    internal val enabled get() = config?.optBoolean("enabled") == true
    internal val brandColor: Int
        get() = runCatching {
            android.graphics.Color.parseColor(config?.optJSONObject("widget")?.optString("color") ?: "#6B4EE6")
        }.getOrDefault(0xFF6B4EE6.toInt())

    private var userId: String? = null
    internal var userEmail: String? = null
    private var userName: String? = null
    private val metadata = LinkedHashMap<String, Any?>()
    private val logs = ArrayDeque<JSONObject>()
    private var currentActivity: WeakReference<Activity>? = null
    private var formOpen = false

    /** Current screen name shown in reports. Defaults to the Activity class name. */
    @JvmStatic var screenName: String? = null

    @JvmStatic
    @JvmOverloads
    fun init(
        application: Application,
        apiKey: String,
        invocations: Set<Invocation> = setOf(Invocation.FLOATING_BUTTON),
        locale: Locale? = null,
        captureCrashes: Boolean = false,
        apiBase: String = "https://api.collectous.com",
    ) {
        require(apiKey.startsWith("pk_live_")) { "Collectous: use the public key (pk_live_…), never the secret key" }
        this.app = application
        this.apiKey = apiKey
        this.apiBase = apiBase.trimEnd('/')
        this.invocations = invocations
        this.locale = locale
        if (captureCrashes) installCrashHandler()
        restorePendingCrash()
        application.registerActivityLifecycleCallbacks(lifecycle)
        refreshConfig()
    }

    /** Open the report form from your own button. */
    @JvmStatic
    @JvmOverloads
    fun show(type: ReportType = ReportType.BUG) {
        main.post {
            val activity = currentActivity?.get() ?: return@post Unit.also { Log.w(TAG, "show(): no resumed activity") }
            if (!enabled) { Log.w(TAG, "disabled: ${config?.optString("reason")}"); return@post }
            if (formOpen) return@post
            formOpen = true
            val shot = Screenshot.capture(activity)
            ReportForm(activity, type, shot) { formOpen = false }.show()
        }
    }

    @JvmStatic
    @JvmOverloads
    fun identify(id: String? = null, email: String? = null, name: String? = null) {
        userId = id; userEmail = email; userName = name
    }

    @JvmStatic
    fun setMetadata(data: Map<String, Any?>) { synchronized(metadata) { metadata.putAll(data) } }

    @JvmStatic
    fun reset() {
        userId = null; userEmail = null; userName = null
        synchronized(metadata) { metadata.clear() }
    }

    /** Add a line to the log that ships with the next report (last 50 kept). */
    @JvmStatic
    @JvmOverloads
    fun log(message: String, level: String = "log") {
        synchronized(logs) {
            logs.addLast(JSONObject().put("level", level).put("message", message.take(1000)).put("time", System.currentTimeMillis()))
            while (logs.size > 50) logs.removeFirst()
        }
    }

    fun refreshConfig() {
        io.execute {
            val res = Http.get("$apiBase/v1/init.php?key=$apiKey", headers())
            config = res?.let { runCatching { JSONObject(it) }.getOrNull() } ?: JSONObject().put("enabled", false).put("reason", "network")
            if (!enabled) Log.w(TAG, "disabled: ${config?.optString("reason")} — add \"${app.packageName}\" to the project's allowed domains")
            main.post { currentActivity?.get()?.let { FloatingButton.sync(it) } }
        }
    }

    internal fun headers() = mapOf("X-Collectous-App" to app.packageName, "X-Collectous-SDK" to "android/$VERSION")

    internal fun strings(): Strings = Strings.of(locale ?: Locale.getDefault())

    /** Sends a report on a background thread; [done] runs on the main thread with (ok, errorCode). */
    internal fun send(type: ReportType, message: String, email: String?, screenshotPng: ByteArray?, done: (Boolean, String?) -> Unit) {
        val activity = currentActivity?.get()
        val dm = app.resources.displayMetrics
        val pkg = runCatching { app.packageManager.getPackageInfo(app.packageName, 0) }.getOrNull()
        @Suppress("DEPRECATION")
        val build = pkg?.let { if (Build.VERSION.SDK_INT >= 28) it.longVersionCode.toString() else it.versionCode.toString() } ?: ""
        val label = runCatching { app.applicationInfo.loadLabel(app.packageManager).toString() }.getOrDefault(app.packageName)
        val screen = screenName ?: activity?.javaClass?.simpleName ?: ""
        val fields = linkedMapOf(
            "key" to apiKey,
            "type" to type.wire,
            "message" to message,
            "page_url" to "app://${app.packageName}/$screen",
            "page_title" to screen,
            "browser" to "$label ${pkg?.versionName ?: ""} ($build)",
            "os" to "Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})",
            "device" to "${Build.MANUFACTURER} ${Build.MODEL}",
            "viewport" to "${(dm.widthPixels / dm.density).toInt()}x${(dm.heightPixels / dm.density).toInt()}",
            "locale" to (locale ?: Locale.getDefault()).toLanguageTag(),
            "timezone" to TimeZone.getDefault().id,
            "console" to synchronized(logs) { JSONArray(logs.toList()).toString() },
            "network" to "[]",
            "metadata" to synchronized(metadata) { JSONObject(metadata as Map<*, *>).toString() },
        )
        (email?.takeIf { it.isNotBlank() } ?: userEmail)?.let { fields["email"] = it }
        userName?.let { fields["name"] = it }
        userId?.let { fields["ext_id"] = it }
        io.execute {
            val body = Http.postMultipart("$apiBase/v1/report.php", headers(), fields, screenshotPng)
            val j = body?.let { runCatching { JSONObject(it) }.getOrNull() }
            val ok = j?.optString("status") == "success"
            main.post { done(ok, if (ok) null else (j?.optString("message") ?: "network")) }
        }
    }

    // ── دورةُ حياة النشاطات: الزرُّ يُضاف لكل نشاطٍ مُستأنَف، والهزّةُ تُسمع ما دام في المقدّمة ──
    private val lifecycle = object : Application.ActivityLifecycleCallbacks {
        override fun onActivityResumed(activity: Activity) {
            currentActivity = WeakReference(activity)
            FloatingButton.sync(activity)
            if (Invocation.SHAKE in invocations) shake.start(activity)
        }
        override fun onActivityPaused(activity: Activity) { shake.stop() }
        override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
        override fun onActivityStarted(activity: Activity) {}
        override fun onActivityStopped(activity: Activity) {}
        override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
        override fun onActivityDestroyed(activity: Activity) {
            if (currentActivity?.get() === activity) currentActivity = null
        }
    }

    private val shake = object : SensorEventListener {
        private var sm: SensorManager? = null
        private var last = 0L
        fun start(ctx: Context) {
            sm = ctx.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
            sm?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)?.let { sm?.registerListener(this, it, SensorManager.SENSOR_DELAY_UI) }
        }
        fun stop() { sm?.unregisterListener(this); sm = null }
        override fun onSensorChanged(e: SensorEvent) {
            val g = sqrt(e.values[0] * e.values[0] + e.values[1] * e.values[1] + e.values[2] * e.values[2]) / SensorManager.GRAVITY_EARTH
            val now = System.currentTimeMillis()
            if (g > 2.7f && now - last > 1500) { last = now; show() }
        }
        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
    }

    // العطلُ يُطفئ التطبيق قبل أيّ إرسال — فيُحفظ ويُرفق بأوّل بلاغٍ بعد إعادة الفتح.
    private fun installCrashHandler() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            runCatching {
                app.getSharedPreferences("collectous", Context.MODE_PRIVATE).edit()
                    .putString("crash", Log.getStackTraceString(e).take(1000)).commit()
            }
            previous?.uncaughtException(t, e)
        }
    }

    private fun restorePendingCrash() {
        val prefs = app.getSharedPreferences("collectous", Context.MODE_PRIVATE)
        prefs.getString("crash", null)?.let { log(it, "unhandled"); prefs.edit().remove("crash").apply() }
    }
}

/** Hide this view from Collectous screenshots (it stays visible to the user). */
fun View.collectousMask(masked: Boolean = true) = Mask.setView(this, masked)
