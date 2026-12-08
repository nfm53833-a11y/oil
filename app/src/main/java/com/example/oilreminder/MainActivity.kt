package com.example.oilreminder

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.PorterDuff
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.webkit.WebViewAssetLoader

class MainActivity : AppCompatActivity() {

    private lateinit var web: WebView
    private lateinit var splash: FrameLayout

    private val handler = Handler(Looper.getMainLooper())
    private val startTime = System.currentTimeMillis()
    private var pageReady = false
    private var splashGone = false

    // أقل مدة تظهر فيها الشاشة الافتتاحية، وأقصى مدة انتظار لو الصفحة اتأخرت
    private val minSplashMs = 1800L
    private val maxSplashMs = 6000L

    private val notifPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    // خطوات إذونات التتبع: (موقع + نشاط + إشعارات) ثم (الموقع طول الوقت)
    private val basicPerms =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { afterBasic() }
    private val bgPerm =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { finishEnable() }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Scheduler.ensureChannel(this)
        Tracker.ensureChannels(this)

        // يحمّل صفحة التطبيق من فولدر assets على عنوان https داخلي
        // علشان التخزين المحلي (localStorage) يفضل ثابت ومايضيعش.
        val loader = WebViewAssetLoader.Builder()
            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(this))
            .build()

        web = WebView(this)
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        web.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(
                view: WebView,
                request: WebResourceRequest
            ): WebResourceResponse? = loader.shouldInterceptRequest(request.url)

            override fun onPageFinished(view: WebView, url: String) {
                pageReady = true
                hideSplashWhenReady()
            }
        }
        web.addJavascriptInterface(Bridge(), "Android")

        val root = FrameLayout(this)
        root.setBackgroundColor(Color.BLACK)
        root.addView(web, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        splash = buildSplash()
        root.addView(splash, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        setContentView(root)

        web.loadUrl("https://appassets.androidplatform.net/assets/index.html")
        handler.postDelayed({ hideSplash() }, maxSplashMs)

        // زر الرجوع: يقفل النافذة المفتوحة الأول، وبعدها يخرج من التطبيق
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (!splashGone) return
                web.evaluateJavascript("window.handleBack ? window.handleBack() : false") { r ->
                    if (r != "true") {
                        isEnabled = false
                        onBackPressedDispatcher.onBackPressed()
                    }
                }
            }
        })
    }

    override fun onResume() {
        super.onResume()
        // كل ما التطبيق يفتح: يسحب الكيلومترات اللي اتسجلت في الخلفية
        if (::web.isInitialized) {
            web.evaluateJavascript("window.onResume && window.onResume()", null)
        }
    }

    private fun dp(v: Int) =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics).toInt()

    /** الشاشة الافتتاحية: الصورة + دايرة تحميل بتلف + كلمة Loading... */
    private fun buildSplash(): FrameLayout {
        val f = FrameLayout(this)
        f.setBackgroundColor(Color.BLACK)
        f.isClickable = true   // علشان اللمس مايعديش للصفحة اللي تحتها

        val img = ImageView(this)
        img.setImageResource(R.drawable.splash)
        img.scaleType = ImageView.ScaleType.CENTER_CROP
        f.addView(img, FrameLayout.LayoutParams(-1, -1))

        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.gravity = Gravity.CENTER_HORIZONTAL

        val bar = ProgressBar(this)
        bar.isIndeterminate = true
        bar.indeterminateDrawable.setColorFilter(Color.parseColor("#FFB800"), PorterDuff.Mode.SRC_IN)
        box.addView(bar, LinearLayout.LayoutParams(dp(48), dp(48)))

        val tv = TextView(this)
        tv.text = "Loading..."
        tv.setTextColor(Color.parseColor("#CCCCCC"))
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        val tlp = LinearLayout.LayoutParams(-2, -2)
        tlp.topMargin = dp(8)
        box.addView(tv, tlp)

        val lp = FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)
        lp.bottomMargin = dp(56)
        f.addView(box, lp)
        return f
    }

    private fun hideSplashWhenReady() {
        val wait = minSplashMs - (System.currentTimeMillis() - startTime)
        handler.postDelayed({ hideSplash() }, if (wait > 0) wait else 0)
    }

    private fun hideSplash() {
        if (splashGone) return
        splashGone = true
        splash.animate().alpha(0f).setDuration(400).withEndAction {
            splash.visibility = View.GONE
        }.start()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    // ---------- إذونات التتبع التلقائي ----------
    private fun startEnableFlow() {
        val need = ArrayList<String>()
        need.add(Manifest.permission.ACCESS_FINE_LOCATION)
        need.add(Manifest.permission.ACCESS_COARSE_LOCATION)
        if (Build.VERSION.SDK_INT >= 29) need.add(Manifest.permission.ACTIVITY_RECOGNITION)
        if (Build.VERSION.SDK_INT >= 33) need.add(Manifest.permission.POST_NOTIFICATIONS)
        val missing = need.filter { !Tracker.hasPerm(this, it) }
        if (missing.isEmpty()) afterBasic() else basicPerms.launch(missing.toTypedArray())
    }

    private fun afterBasic() {
        if (!Tracker.hasPerm(this, Manifest.permission.ACCESS_FINE_LOCATION)) {
            notifyTrackingChanged()
            return
        }
        if (Build.VERSION.SDK_INT >= 29 &&
            !Tracker.hasPerm(this, Manifest.permission.ACCESS_BACKGROUND_LOCATION)
        ) {
            bgPerm.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
        } else {
            finishEnable()
        }
    }

    private fun finishEnable() {
        val ok = Tracker.hasPerm(this, Manifest.permission.ACCESS_FINE_LOCATION) &&
            (Build.VERSION.SDK_INT < 29 ||
                Tracker.hasPerm(this, Manifest.permission.ACTIVITY_RECOGNITION))
        if (ok) {
            TripStore.setEnabled(this, true)
            Tracker.register(this)
        }
        notifyTrackingChanged()
    }

    private fun notifyTrackingChanged() {
        web.evaluateJavascript("window.onTrackingChanged && window.onTrackingChanged()", null)
    }

    inner class Bridge {
        // ----- التنبيهات بالتاريخ -----
        @JavascriptInterface
        fun askNotificationPermission() {
            runOnUiThread {
                if (Build.VERSION.SDK_INT >= 33 &&
                    ContextCompat.checkSelfPermission(
                        this@MainActivity, Manifest.permission.POST_NOTIFICATIONS
                    ) != PackageManager.PERMISSION_GRANTED
                ) {
                    notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            }
        }

        @JavascriptInterface
        fun setAlarms(json: String) {
            Scheduler.replaceAll(applicationContext, json)
        }

        @JavascriptInterface
        fun notifyNow(id: Int, title: String, body: String) {
            Scheduler.show(applicationContext, id, title, body)
        }

        // ----- التتبع التلقائي -----
        @JavascriptInterface
        fun setVehicles(json: String) {
            TripStore.setVehicles(applicationContext, json)
        }

        @JavascriptInterface
        fun takeAdds(): String = TripStore.takeAdds(applicationContext)

        @JavascriptInterface
        fun getPending(): String = TripStore.pendingJson(applicationContext)

        @JavascriptInterface
        fun resolvePending(id: String, vid: String) {
            TripStore.resolvePending(applicationContext, id, vid)
        }

        @JavascriptInterface
        fun trackingStatus(): String = Tracker.status(applicationContext)

        @JavascriptInterface
        fun enableTracking() {
            runOnUiThread { startEnableFlow() }
        }

        @JavascriptInterface
        fun disableTracking() {
            TripStore.setEnabled(applicationContext, false)
            Tracker.unregister(applicationContext)
            if (TripStore.tripActive(applicationContext)) {
                applicationContext.stopService(Intent(applicationContext, TripService::class.java))
                TripStore.clearTrip(applicationContext)
            }
        }

        @JavascriptInterface
        fun openAppSettings() {
            runOnUiThread {
                startActivity(
                    Intent(
                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:$packageName")
                    )
                )
            }
        }
    }
}
