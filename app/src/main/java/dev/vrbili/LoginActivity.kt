package dev.vrbili

import android.annotation.SuppressLint
import android.net.Uri
import android.os.Bundle
import android.webkit.CookieManager
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import dev.vrbili.data.BilibiliApi
import kotlinx.coroutines.launch

/** Official first-party login in the platform browser engine. Credentials stay on that page.
 * The H5 login route follows PiliBabel/PiliPlus web_login_view.dart. No fingerprint scripts.
 */
class LoginActivity : ComponentActivity() {
    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            var web by remember { mutableStateOf<WebView?>(null) }
            var status by remember { mutableStateOf("请在 B 站官方页面完成登录") }
            var checking by remember { mutableStateOf(false) }
            var loading by remember { mutableStateOf(true) }
            val scope = rememberCoroutineScope()
            val check: () -> Unit = {
                if (!checking) scope.launch {
                    checking = true
                    try {
                        CookieManager.getInstance().flush()
                        val name = BilibiliApi().accountName()
                        if (name != null) {
                            setResult(RESULT_OK)
                            finish()
                        } else status = "尚未登录，请完成官方页面验证后点「完成登录」"
                    } catch (_: Exception) {
                        status = "暂时无法确认登录状态，请稍后再试"
                    } finally { checking = false }
                }
            }
            BackHandler { if (web?.canGoBack() == true) web?.goBack() else finish() }
            MaterialTheme(colorScheme = darkColorScheme(primary = Color(0xFFFF76A3))) {
                Column(Modifier.fillMaxSize().background(Color(0xFF0E1016)).statusBarsPadding().navigationBarsPadding()) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween) {
                        TextButton(onClick = { finish() }) { Text("返回") }
                        Text("B 站官方登录", Modifier.padding(top = 12.dp), color = Color.White)
                        TextButton(onClick = check, enabled = !checking) { Text(if (checking) "确认中" else "完成登录") }
                    }
                    Text(status, Modifier.padding(start = 18.dp, end = 18.dp, bottom = 12.dp),
                        style = MaterialTheme.typography.bodySmall, color = Color(0xFFB7BECE))
                    if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                    AndroidView(
                        factory = { context ->
                            WebView(context).apply {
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
                                        return u.scheme != "https" || !(host == "bilibili.com" ||
                                            host.endsWith(".bilibili.com") || host == "geetest.com" || host.endsWith(".geetest.com"))
                                    }
                                    override fun onPageFinished(view: WebView, url: String) {
                                        loading = false
                                        if (Uri.parse(url).host?.endsWith(".bilibili.com") == true &&
                                            CookieManager.getInstance().getCookie("https://www.bilibili.com")
                                                .orEmpty().contains("SESSDATA=")) check()
                                    }
                                    override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                                        if (request.isForMainFrame) {
                                            loading = false
                                            status = "官方登录页加载失败，请检查网络后重新进入"
                                        }
                                    }
                                }
                                web = this
                                loadUrl("https://passport.bilibili.com/h5-app/passport/login")
                            }
                        },
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        onRelease = { view ->
                            if (web === view) web = null
                            view.stopLoading()
                            CookieManager.getInstance().flush()
                            view.destroy()
                        }
                    )
                }
            }
        }
    }
}

