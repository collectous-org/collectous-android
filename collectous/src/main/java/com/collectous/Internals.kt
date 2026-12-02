package com.collectous

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.TextView
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.Collections
import java.util.Locale
import java.util.WeakHashMap

// ── HTTP — بلا مكتبةٍ خارجية: تطبيقُ العميل لا يرث تبعيّةً لأجل طلبين ──────
internal object Http {
    fun get(url: String, headers: Map<String, String>): String? = runCatching {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 10_000; c.readTimeout = 10_000
        headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
        (if (c.responseCode in 200..299) c.inputStream else c.errorStream).bufferedReader().use { it.readText() }
    }.getOrNull()

    fun postMultipart(url: String, headers: Map<String, String>, fields: Map<String, String>, png: ByteArray?): String? = runCatching {
        val boundary = "----collectous" + System.nanoTime()
        val c = URL(url).openConnection() as HttpURLConnection
        c.doOutput = true; c.requestMethod = "POST"
        c.connectTimeout = 15_000; c.readTimeout = 30_000
        c.setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
        headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
        DataOutputStream(c.outputStream).use { out ->
            fields.forEach { (k, v) ->
                out.write("--$boundary\r\nContent-Disposition: form-data; name=\"$k\"\r\n\r\n".toByteArray())
                out.write(v.toByteArray(Charsets.UTF_8)); out.write("\r\n".toByteArray())
            }
            if (png != null) {
                out.write("--$boundary\r\nContent-Disposition: form-data; name=\"screenshot\"; filename=\"screenshot.png\"\r\nContent-Type: image/png\r\n\r\n".toByteArray())
                out.write(png); out.write("\r\n".toByteArray())
            }
            out.write("--$boundary--\r\n".toByteArray())
        }
        (if (c.responseCode in 200..299) c.inputStream else c.errorStream).bufferedReader().use { it.readText() }
    }.getOrNull()
}

// ── الإخفاء: Views بعلامة، وعناصرُ Compose بمستطيلاتها في النافذة ──────────
internal object Mask {
    val views: MutableSet<View> = Collections.newSetFromMap(WeakHashMap())
    val rects: MutableMap<Any, RectF> = Collections.synchronizedMap(LinkedHashMap())
    fun setView(v: View, on: Boolean) { if (on) views.add(v) else views.remove(v) }
}

internal object Screenshot {
    // ★ تُرسم الشاشةُ قبل فتح النموذج: بعده تكون صورةَ النموذج لا الشاشةِ التي فيها المشكلة.
    fun capture(activity: Activity): ByteArray? = runCatching {
        val root = activity.window.decorView
        if (root.width == 0 || root.height == 0) return null
        val scale = minOf(1f, 1080f / root.width)
        val bmp = Bitmap.createBitmap((root.width * scale).toInt(), (root.height * scale).toInt(), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.scale(scale, scale)
        root.draw(canvas)
        val black = Paint().apply { color = Color.BLACK }
        val loc = IntArray(2)
        Mask.views.filter { it.isShown }.forEach { v ->
            v.getLocationInWindow(loc)
            canvas.drawRect(Rect(loc[0], loc[1], loc[0] + v.width, loc[1] + v.height), black)
        }
        synchronized(Mask.rects) { Mask.rects.values.forEach { canvas.drawRect(it, black) } }
        ByteArrayOutputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it); it.toByteArray() }.also { bmp.recycle() }
    }.getOrNull()
}

internal object FloatingButton {
    private const val TAG_ID = "collectous-button"

    fun sync(activity: Activity) {
        val decor = activity.window.decorView as? ViewGroup ?: return
        val existing = decor.findViewWithTag<View>(TAG_ID)
        val show = Collectous.enabled && Invocation.FLOATING_BUTTON in Collectous.invocations
        if (!show) { existing?.let { decor.removeView(it) }; return }
        if (existing != null) return
        val d = activity.resources.displayMetrics.density
        val size = (54 * d).toInt()
        val button = object : View(activity) {
            private val p = Paint(Paint.ANTI_ALIAS_FLAG)
            override fun onDraw(c: Canvas) {
                p.color = Collectous.brandColor; c.drawCircle(width / 2f, height / 2f, width / 2f, p)
                p.color = Color.WHITE; p.textSize = height * 0.5f; p.typeface = Typeface.DEFAULT_BOLD; p.textAlign = Paint.Align.CENTER
                c.drawText("!", width / 2f, height / 2f - (p.descent() + p.ascent()) / 2, p)
            }
        }.apply {
            tag = TAG_ID
            contentDescription = Collectous.strings().open
            elevation = 6 * d
            setOnClickListener { Collectous.show() }
        }
        val pos = Collectous.config?.optJSONObject("widget")?.optString("position") ?: "auto"
        val rtl = activity.resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL
        val left = pos == "bottom-left" || (pos == "auto" && rtl)
        val navInset = when {
            Build.VERSION.SDK_INT >= 30 ->
                decor.rootWindowInsets?.getInsets(android.view.WindowInsets.Type.systemBars())?.bottom ?: 0
            Build.VERSION.SDK_INT >= 23 -> @Suppress("DEPRECATION") (decor.rootWindowInsets?.systemWindowInsetBottom ?: 0)
            else -> 0
        }
        decor.addView(button, FrameLayout.LayoutParams(size, size, Gravity.BOTTOM or if (left) Gravity.LEFT else Gravity.RIGHT).apply {
            setMargins((18 * d).toInt(), 0, (18 * d).toInt(), (24 * d).toInt() + navInset)
        })
    }
}

internal class ReportForm(
    private val activity: Activity,
    private val initial: ReportType,
    private val screenshot: ByteArray?,
    private val onClosed: () -> Unit,
) {
    fun show() {
        val s = Collectous.strings()
        val d = activity.resources.displayMetrics.density
        fun dp(v: Int) = (v * d).toInt()
        val box = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), 0)
            layoutDirection = if (s.rtl) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
        }
        val bug = RadioButton(activity).apply { text = s.bug; id = View.generateViewId() }
        val idea = RadioButton(activity).apply { text = s.idea; id = View.generateViewId() }
        val group = RadioGroup(activity).apply {
            orientation = RadioGroup.HORIZONTAL
            addView(bug); addView(idea)
            check(if (initial == ReportType.IDEA) idea.id else bug.id)
        }
        val message = EditText(activity).apply {
            hint = s.bugHint; minLines = 3; maxLines = 6; gravity = Gravity.TOP or Gravity.START
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        }
        group.setOnCheckedChangeListener { _, id -> message.hint = if (id == idea.id) s.ideaHint else s.bugHint }
        val email = EditText(activity).apply {
            hint = s.email; inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
            setText(Collectous.userEmail ?: "")
        }
        val attach = CheckBox(activity).apply { text = s.attach; isChecked = screenshot != null; isEnabled = screenshot != null }
        val error = TextView(activity).apply { setTextColor(Color.rgb(200, 30, 30)); visibility = View.GONE }
        box.addView(group); box.addView(message); box.addView(email)
        if (screenshot != null) {
            val row = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            row.addView(ImageView(activity).apply {
                setImageBitmap(android.graphics.BitmapFactory.decodeByteArray(screenshot, 0, screenshot.size))
                scaleType = ImageView.ScaleType.CENTER_CROP
                background = GradientDrawable().apply { cornerRadius = 8 * d }
                clipToOutline = true
            }, LinearLayout.LayoutParams(dp(42), dp(64)).apply { marginEnd = dp(10) })
            row.addView(attach)
            box.addView(row)
        }
        box.addView(error)

        val dialog = AlertDialog.Builder(activity)
            .setTitle(s.title)
            .setView(box)
            .setPositiveButton(s.send, null)
            .setNegativeButton(android.R.string.cancel, null)
            .setOnDismissListener { onClosed() }
            .create()
        dialog.setOnShowListener {
            val send = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
            send.setTextColor(Collectous.brandColor)
            // ⚠️ الزرُّ لا يُغلق الحوار تلقائياً: الإرسالُ قد يفشل، والنصُّ المكتوب لا يُرمى
            send.setOnClickListener {
                val text = message.text.toString().trim()
                if (text.isEmpty()) { error.text = s.emptyMessage; error.visibility = View.VISIBLE; return@setOnClickListener }
                send.isEnabled = false; error.visibility = View.GONE
                Collectous.send(
                    if (group.checkedRadioButtonId == idea.id) ReportType.IDEA else ReportType.BUG,
                    text, email.text.toString().trim(), if (attach.isChecked) screenshot else null,
                ) { ok, code ->
                    if (ok) {
                        dialog.setTitle(s.thanks); box.visibility = View.GONE; send.visibility = View.GONE
                        Collectous.main.postDelayed({ if (dialog.isShowing) dialog.dismiss() }, 1300)
                    } else {
                        send.isEnabled = true; error.text = s.failed(code); error.visibility = View.VISIBLE
                    }
                }
            }
        }
        dialog.show()
        message.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        message.requestFocus()
    }
}

internal class Strings(
    val rtl: Boolean, val title: String, val bug: String, val idea: String, val bugHint: String, val ideaHint: String,
    val email: String, val attach: String, val send: String, val thanks: String, val emptyMessage: String, val open: String,
    private val generic: String, private val reasons: Map<String, String>,
) {
    fun failed(code: String?) = reasons[code] ?: generic

    companion object {
        private val AR = Strings(true, "أرسل لنا ملاحظتك", "مشكلة", "اقتراح", "ماذا حدث؟ وماذا كنت تتوقّع أن يحدث؟",
            "ما الذي تقترحه؟", "بريدك (اختياري) — لنخبرك عند الحلّ", "إرفاق لقطة الشاشة", "إرسال", "شكراً! وصلنا بلاغك",
            "اكتب وصفاً قصيراً أولاً", "أبلغ عن مشكلة", "تعذّر الإرسال — حاول مجدداً",
            mapOf("network" to "لا اتصال بالإنترنت — حاول مجدداً", "too_many_reports" to "أرسلت بلاغات كثيرة — انتظر قليلاً"))
        private val EN = Strings(false, "Send us feedback", "Bug", "Idea", "What happened? What did you expect?",
            "What would you suggest?", "Your email (optional) — we'll tell you when it's fixed", "Attach screenshot", "Send",
            "Thanks! We got your report", "Write a short description first", "Report a problem", "Couldn't send — please try again",
            mapOf("network" to "No internet connection — try again", "too_many_reports" to "Too many reports — wait a moment"))
        fun of(locale: Locale) = if (locale.language == "ar") AR else EN
    }
}
