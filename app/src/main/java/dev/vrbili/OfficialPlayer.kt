package dev.vrbili

import android.annotation.SuppressLint
import android.content.Context
import android.net.Uri
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import dev.vrbili.ui.VrBiliUiState
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

/** Official public embed. No cookie import, JS bridge, resource interception or custom headers. */
internal class OfficialPlayer(private val vm: BilibiliViewModel) {
    private var web: WebView? = null
    private var background = false
    private var resume = false
    private var playing = false

    @SuppressLint("SetJavaScriptEnabled")
    private fun create(context: Context, bv: String, page: Int): WebView {
        val url = Uri.Builder().scheme("https").authority("player.bilibili.com").path("/player.html")
            .appendQueryParameter("isOutside","true").appendQueryParameter("bvid",bv)
            .appendQueryParameter("p",page.toString()).appendQueryParameter("autoplay","1")
            .appendQueryParameter("danmaku","0").build()
        return WebView(context).apply {
            setBackgroundColor(android.graphics.Color.BLACK)
            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                allowFileAccess = false
                allowContentAccess = false
                mediaPlaybackRequiresUserGesture = false
                mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            }
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) =
                    request.url.scheme != "https" || request.url.host != "player.bilibili.com"
            }
            web = this
            playing = false
            loadUrl(url.toString())
        }
    }

    // Operate the ordinary HTML video element in the public player, without reading media URLs.
    private fun media(action: String, reply: (String) -> Unit = {}) {
        val view = web ?: return
        if (Uri.parse(view.url.orEmpty()).host != "player.bilibili.com") return
        view.evaluateJavascript("(()=>{const v=document.querySelector('video');if(!v)return null;" + action + "})()") {
            if (view === web) reply(it.orEmpty())
        }
    }

    @Composable
    fun Screen(bv: String, page: Int, state: VrBiliUiState) {
        key(bv, page) {
            AndroidView(factory = { create(it, bv, page) }, modifier = Modifier.fillMaxSize(),
                onReset = null, onRelease = { view ->
                    if (web === view) web = null
                    view.stopLoading()
                    view.destroy()
                }, update = {})
            LaunchedEffect(bv, page, state.speedLabel, state.muted) {
                val speed = state.speedLabel.removeSuffix("×").toFloatOrNull()?.coerceIn(.5f,2f) ?: 1f
                val options = "v.playbackRate=" + speed + ";v.muted=" + state.muted + ";"
                var applied = false
                while (isActive) {
                    delay(500)
                    if (!background) media((if (applied) "" else options) +
                        "return (v.paused?-1:1)*(1+(v.duration>0?v.currentTime/v.duration:0))") { result ->
                        val ratio = result.toFloatOrNull() ?: return@media
                        applied = true
                        playing = ratio > 0
                        web?.keepScreenOn = playing
                        vm.setPlaybackProgress(kotlin.math.abs(ratio)-1f, playing)
                    }
                }
            }
        }
    }

    fun toggle() = media("if(v.paused)v.play();else v.pause()")
    fun seek(fraction: Float) = media("if(v.duration)v.currentTime=v.duration*" + fraction.coerceIn(0f,1f))
    fun skip(delta: Long) = media("v.currentTime=Math.max(0,v.currentTime+(" + delta/1000.0 + "))")
    fun pause() {
        background = true
        resume = playing
        media("v.pause()")
        web?.onPause()
    }
    fun resume() {
        background = false
        web?.onResume()
        if (resume) media("v.play()")
        resume = false
    }
}
