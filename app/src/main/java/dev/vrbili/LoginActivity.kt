package dev.vrbili

import android.annotation.SuppressLint
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.webkit.CookieManager
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.addCallback
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import dev.vrbili.data.BilibiliApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** Official web sign-in. The H5 route follows PiliBabel/PiliPlus web_login_view.dart.
 * Passwords and verification codes are entered on Bilibili's page, with no JS bridge.
 */
class LoginActivity : ComponentActivity() {
    private var web: WebView? = null
    private var checking = false

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.rgb(14, 16, 22))
        }
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        val bar = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        fun button(label: String) = Button(this).apply {
            text = label
            textSize = 14f
            isAllCaps = false
            setTextColor(Color.rgb(255, 118, 163))
            backgroundTintList = android.content.res.ColorStateList.valueOf(Color.TRANSPARENT)
            minimumWidth = dp(70)
            setPadding(dp(12), 0, dp(12), 0)
        }
        val back = button("返回").apply { setOnClickListener { finish() } }
        val done = button("完成登录")
        bar.addView(back)
        bar.addView(TextView(this).apply {
            text = "B 站官方登录"
            textSize = 16f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
        }, LinearLayout.LayoutParams(0, dp(54), 1f))
        bar.addView(done)
        root.addView(bar)
        val status = TextView(this).apply {
            text = "请在 B 站官方页面完成登录"
            textSize = 12f
            setTextColor(Color.rgb(183, 190, 206))
            setPadding(dp(18), dp(4), dp(18), dp(12))
        }
        root.addView(status)
        val progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply { isIndeterminate = true }
        root.addView(progress, LinearLayout.LayoutParams(-1, dp(2)))
        fun check() {
            if (checking) return
            if (!CookieManager.getInstance().getCookie("https://www.bilibili.com").orEmpty().contains("SESSDATA=")) {
                status.text = "尚未登录，请完成官方页面验证后点「完成登录」"
                return
            }
            checking = true
            done.isEnabled = false
            lifecycleScope.launch {
                try {
                    CookieManager.getInstance().flush()
                    val name = BilibiliApi().accountName()
                    if (name != null) {
                        setResult(RESULT_OK)
                        finish()
                    } else status.text = "尚未登录，请完成官方页面验证"
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                    status.text = "暂时无法确认登录状态，请稍后再试"
                } finally {
                    checking = false
                    done.isEnabled = true
                }
            }
        }
        done.setOnClickListener { check() }
        val browser = WebView(this).apply {
            setBackgroundColor(Color.WHITE)
            // The native hierarchy and software layer keep MuMu from compositing over the bar.
            setLayerType(View.LAYER_TYPE_SOFTWARE, null)
            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                allowFileAccess = false
                allowContentAccess = false
                mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            }
            CookieManager.getInstance().setAcceptCookie(true)
            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    val u = request.url
                    val host = u.host.orEmpty()
                    return u.scheme != "https" || !(host == "bilibili.com" || host.endsWith(".bilibili.com") ||
                        host == "geetest.com" || host.endsWith(".geetest.com"))
                }
                override fun onPageFinished(view: WebView, url: String) {
                    progress.visibility = View.GONE
                    if (Uri.parse(url).host?.endsWith(".bilibili.com") == true &&
                        CookieManager.getInstance().getCookie("https://www.bilibili.com").orEmpty().contains("SESSDATA=")) check()
                }
                override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                    if (request.isForMainFrame) {
                        progress.visibility = View.GONE
                        status.text = "官方登录页加载失败，请检查网络后重新进入"
                    }
                }
            }
        }
        web = browser
        root.addView(browser, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
        ViewCompat.requestApplyInsets(root)
        browser.loadUrl("https://passport.bilibili.com/h5-app/passport/login")
        onBackPressedDispatcher.addCallback(this) {
            if (browser.canGoBack()) browser.goBack() else finish()
        }
    }

    override fun onDestroy() {
        web?.apply { stopLoading(); CookieManager.getInstance().flush(); destroy() }
        web = null
        super.onDestroy()
    }
}

