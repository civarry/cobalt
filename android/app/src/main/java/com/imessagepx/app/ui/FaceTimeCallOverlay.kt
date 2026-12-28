package com.imessagepx.app.ui

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color as AndroidColor
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.Uri
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.PermissionRequest
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.imessagepx.app.ui.theme.IMessageGreen

data class FaceTimeCallSession(
    val url: String,
    val title: String,
)

@Composable
fun FaceTimeCallOverlay(
    session: FaceTimeCallSession?,
    isInPip: Boolean,
    canEnterPip: Boolean,
    onEnterPip: () -> Unit,
    onDismiss: () -> Unit,
) {
    AnimatedVisibility(
        visible = session != null,
        enter = slideInVertically(
            animationSpec = tween(260),
            initialOffsetY = { it / 5 },
        ) + fadeIn(tween(180)),
        exit = slideOutVertically(
            animationSpec = tween(200),
            targetOffsetY = { it / 5 },
        ) + fadeOut(tween(160)),
    ) {
        if (session != null) {
            FaceTimeCallSurface(
                session = session,
                isInPip = isInPip,
                canEnterPip = canEnterPip,
                onEnterPip = onEnterPip,
                onDismiss = onDismiss,
            )
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun FaceTimeCallSurface(
    session: FaceTimeCallSession,
    isInPip: Boolean,
    canEnterPip: Boolean,
    onEnterPip: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val requiredPerms = remember {
        arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
    }

    fun hasAllCallPerms(): Boolean = requiredPerms.all {
        ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
    }

    var permissionsGranted by remember(session.url) { mutableStateOf(hasAllCallPerms()) }
    var permissionRequested by remember(session.url) { mutableStateOf(false) }
    var pageLoaded by remember(session.url) { mutableStateOf(false) }
    var loadError by remember(session.url) { mutableStateOf<String?>(null) }
    var isFullscreen by remember(session.url) { mutableStateOf(false) }
    var webViewRef by remember(session.url) { mutableStateOf<WebView?>(null) }
    var fullscreenContainerRef by remember(session.url) { mutableStateOf<FrameLayout?>(null) }
    var customViewRef by remember(session.url) { mutableStateOf<View?>(null) }
    var customViewCallbackRef by remember(session.url) { mutableStateOf<WebChromeClient.CustomViewCallback?>(null) }

    val hideChrome = isFullscreen || isInPip

    fun exitFullscreen() {
        val cb = customViewCallbackRef
        customViewCallbackRef = null
        customViewRef?.let { v ->
            (v.parent as? ViewGroup)?.removeView(v)
        }
        customViewRef = null
        fullscreenContainerRef?.apply {
            removeAllViews()
            visibility = View.GONE
        }
        webViewRef?.visibility = View.VISIBLE
        isFullscreen = false
        runCatching { cb?.onCustomViewHidden() }
    }

    val permLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        permissionsGranted = result.values.all { it } || hasAllCallPerms()
        permissionRequested = true
    }

    LaunchedEffect(session.url) {
        if (!permissionsGranted) {
            permLauncher.launch(requiredPerms)
        }
    }

    // Hide/show Android system bars cleanly when HTML5 fullscreen toggles.
    DisposableEffect(isFullscreen) {
        val activity = context as? Activity
        val window = activity?.window
        if (window != null) {
            val controller = WindowCompat.getInsetsController(window, window.decorView)
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            if (isFullscreen) {
                controller.hide(WindowInsetsCompat.Type.systemBars())
            } else {
                controller.show(WindowInsetsCompat.Type.systemBars())
            }
        }
        onDispose {
            if (isFullscreen && window != null) {
                WindowCompat.getInsetsController(window, window.decorView)
                    .show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }

    BackHandler {
        if (isFullscreen) {
            exitFullscreen()
        } else {
            onDismiss()
        }
    }

    // Keep screen awake and route audio for VoIP while the call overlay is active.
    DisposableEffect(session.url) {
        val activity = context as? Activity
        activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        val prevMode = audioManager?.mode ?: AudioManager.MODE_NORMAL
        @Suppress("DEPRECATION")
        val prevSpeaker = audioManager?.isSpeakerphoneOn ?: false
        if (audioManager != null) {
            runCatching {
                audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
                val hasExternalAudio = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any { dev ->
                    dev.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                        dev.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                        dev.type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
                        dev.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                        dev.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
                        dev.type == AudioDeviceInfo.TYPE_USB_HEADSET
                }
                if (!hasExternalAudio) {
                    @Suppress("DEPRECATION")
                    audioManager.isSpeakerphoneOn = true
                }
            }
        }

        onDispose {
            exitFullscreen()
            activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            webViewRef?.let { wv ->
                runCatching {
                    wv.stopLoading()
                    wv.loadUrl("about:blank")
                    wv.onPause()
                    wv.removeAllViews()
                    wv.destroy()
                }
            }
            webViewRef = null
            fullscreenContainerRef = null
            if (audioManager != null) {
                runCatching {
                    @Suppress("DEPRECATION")
                    audioManager.isSpeakerphoneOn = prevSpeaker
                    audioManager.mode = prevMode
                }
            }
        }
    }

    fun openExternalBrowser() {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(session.url))
        runCatching { context.startActivity(intent) }
        onDismiss()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .then(
                if (hideChrome) {
                    Modifier
                } else {
                    Modifier.statusBarsPadding().navigationBarsPadding()
                }
            ),
    ) {
        // Minimal iOS-style top strip (no duplicate FaceTime logo/title above Apple's own call chrome)
        if (!hideChrome) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color.Black)
                    .padding(horizontal = 12.dp, vertical = 7.dp),
            ) {
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.12f))
                        .clickable(onClick = onDismiss),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back to chat",
                        tint = Color.White,
                        modifier = Modifier.size(18.dp),
                    )
                }

                if (session.title.isNotBlank()) {
                    Text(
                        text = session.title,
                        color = Color(0xFFD1D1D6),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(horizontal = 96.dp),
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.align(Alignment.CenterEnd),
                ) {
                    if (canEnterPip && permissionsGranted) {
                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.12f))
                                .clickable(onClick = onEnterPip),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Default.PictureInPictureAlt,
                                contentDescription = "Picture in picture",
                                tint = Color.White,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.12f))
                            .clickable(onClick = { openExternalBrowser() }),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                            contentDescription = "Open in Chrome",
                            tint = Color.White,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .background(Color.Black),
            contentAlignment = Alignment.Center,
        ) {
            if (!permissionsGranted) {
                if (permissionRequested) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.padding(horizontal = 28.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(56.dp)
                                .clip(CircleShape)
                                .background(IMessageGreen.copy(alpha = 0.18f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Default.Videocam,
                                contentDescription = null,
                                tint = IMessageGreen,
                                modifier = Modifier.size(28.dp),
                            )
                        }
                        Text(
                            text = "Camera and Microphone Required",
                            color = Color.White,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            textAlign = TextAlign.Center,
                        )
                        Text(
                            text = "Allow Cobalt to access your camera and microphone to join this FaceTime call in-app, or open it in Chrome.",
                            color = Color(0xFF98989D),
                            style = MaterialTheme.typography.bodyMedium,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(Modifier.height(4.dp))
                        Button(
                            onClick = { permLauncher.launch(requiredPerms) },
                            colors = ButtonDefaults.buttonColors(containerColor = IMessageGreen),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("Allow Camera & Mic", color = Color.White, fontWeight = FontWeight.SemiBold)
                        }
                        OutlinedButton(
                            onClick = { openExternalBrowser() },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("Open in Chrome", color = Color.White)
                        }
                    }
                } else {
                    CircularProgressIndicator(color = IMessageGreen)
                }
            } else {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx ->
                        val root = FrameLayout(ctx).apply {
                            layoutParams = ViewGroup.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT,
                            )
                            setBackgroundColor(AndroidColor.BLACK)
                        }
                        val fsContainer = FrameLayout(ctx).apply {
                            layoutParams = FrameLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT,
                            )
                            setBackgroundColor(AndroidColor.BLACK)
                            visibility = View.GONE
                        }
                        val wv = WebView(ctx).apply {
                            layoutParams = FrameLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT,
                            )
                            setBackgroundColor(AndroidColor.BLACK)
                            setLayerType(View.LAYER_TYPE_HARDWARE, null)
                            val selfWv = this
                            CookieManager.getInstance().apply {
                                setAcceptCookie(true)
                                setAcceptThirdPartyCookies(selfWv, true)
                            }
                            settings.apply {
                                javaScriptEnabled = true
                                domStorageEnabled = true
                                mediaPlaybackRequiresUserGesture = false
                                allowContentAccess = true
                                loadWithOverviewMode = true
                                useWideViewPort = true
                                mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                                val cleanedUa = userAgentString
                                    .replace("; wv", "")
                                    .replace(Regex("""Version/\d+\.\d+\s+"""), "")
                                userAgentString = cleanedUa
                            }
                            webChromeClient = object : WebChromeClient() {
                                override fun onPermissionRequest(request: PermissionRequest?) {
                                    val req = request ?: return
                                    val host = req.origin?.host.orEmpty()
                                    if (!host.equals("facetime.apple.com", ignoreCase = true)) {
                                        req.deny()
                                        return
                                    }
                                    val allowed = req.resources.filter { res ->
                                        res == PermissionRequest.RESOURCE_VIDEO_CAPTURE ||
                                            res == PermissionRequest.RESOURCE_AUDIO_CAPTURE
                                    }.toTypedArray()
                                    if (allowed.isNotEmpty()) {
                                        req.grant(allowed)
                                    } else {
                                        req.deny()
                                    }
                                }

                                override fun onShowCustomView(
                                    view: View?,
                                    callback: CustomViewCallback?,
                                ) {
                                    val v = view ?: return
                                    if (customViewRef != null) {
                                        callback?.onCustomViewHidden()
                                        return
                                    }
                                    (v.parent as? ViewGroup)?.removeView(v)
                                    customViewRef = v
                                    customViewCallbackRef = callback
                                    fsContainer.removeAllViews()
                                    fsContainer.addView(
                                        v,
                                        FrameLayout.LayoutParams(
                                            ViewGroup.LayoutParams.MATCH_PARENT,
                                            ViewGroup.LayoutParams.MATCH_PARENT,
                                        ),
                                    )
                                    fsContainer.visibility = View.VISIBLE
                                    selfWv.visibility = View.GONE
                                    isFullscreen = true
                                }

                                override fun onHideCustomView() {
                                    exitFullscreen()
                                }
                            }
                            webViewClient = object : WebViewClient() {
                                override fun shouldOverrideUrlLoading(
                                    view: WebView?,
                                    request: WebResourceRequest?,
                                ): Boolean {
                                    val target = request?.url ?: return false
                                    val host = target.host.orEmpty().lowercase()
                                    if (host == "facetime.apple.com" || host.endsWith(".apple.com")) {
                                        return false
                                    }
                                    runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, target)) }
                                    return true
                                }

                                override fun onPageFinished(view: WebView?, url: String?) {
                                    pageLoaded = true
                                }

                                override fun onReceivedError(
                                    view: WebView?,
                                    request: WebResourceRequest?,
                                    error: android.webkit.WebResourceError?,
                                ) {
                                    if (request?.isForMainFrame == true) {
                                        loadError = error?.description?.toString() ?: "Could not load FaceTime"
                                        pageLoaded = true
                                    }
                                }
                            }
                        }
                        root.addView(wv)
                        root.addView(fsContainer)
                        webViewRef = wv
                        fullscreenContainerRef = fsContainer
                        wv.loadUrl(session.url)
                        root
                    },
                )

                if (!pageLoaded) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        CircularProgressIndicator(color = IMessageGreen)
                        if (!isInPip) {
                            Text(
                                text = "Connecting to FaceTime...",
                                color = Color(0xFF98989D),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                    }
                }

                if (loadError != null && !isInPip) {
                    Surface(
                        color = Color(0xFF1C1C1E),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .padding(24.dp)
                            .fillMaxWidth(),
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.padding(20.dp),
                        ) {
                            Text(
                                text = "Could not open FaceTime in-app",
                                color = Color.White,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = loadError.orEmpty(),
                                color = Color(0xFF98989D),
                                style = MaterialTheme.typography.bodySmall,
                                textAlign = TextAlign.Center,
                            )
                            Button(
                                onClick = { openExternalBrowser() },
                                colors = ButtonDefaults.buttonColors(containerColor = IMessageGreen),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text("Open in Chrome", color = Color.White, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }
        }
    }
}
