package com.stardewhub.app.ui.store

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.stardewhub.app.R
import com.stardewhub.app.core.common.AppConstants
import com.stardewhub.app.core.storage.StoragePermissionManager
import com.stardewhub.app.ui.components.StardewCard
import com.stardewhub.app.worker.ModDownloadWorker

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun ModStoreScreen(
    onOpenModDetail: (String) -> Unit = {},
    viewModel: ModStoreViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        viewModel.refreshStorageState()
    }

    BackHandler(enabled = state.canGoBack) {
        webViewRef?.goBack()
    }

    DisposableEffect(Unit) {
        onDispose {
            runCatching { CookieManager.getInstance().flush() }
            webViewRef?.apply {
                stopLoading()
                destroy()
            }
            webViewRef = null
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // Compact Browser Controls
        Surface(tonalElevation = 2.dp, modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = { webViewRef?.goBack() },
                        enabled = state.canGoBack,
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.browser_back),
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    IconButton(
                        onClick = { webViewRef?.goForward() },
                        enabled = state.canGoForward,
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                            contentDescription = stringResource(R.string.browser_forward),
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    IconButton(
                        onClick = {
                            val wv = webViewRef ?: return@IconButton
                            if (state.isPageLoading) wv.stopLoading() else wv.reload()
                        },
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(
                            imageVector = if (state.isPageLoading) Icons.Default.Close else Icons.Default.Refresh,
                            contentDescription = stringResource(R.string.action_refresh),
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    IconButton(
                        onClick = { webViewRef?.loadUrl(AppConstants.NEXUS_STARDEW_URL) },
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Home,
                            contentDescription = "Nexus Mods",
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 6.dp)
                    ) {
                        Text(
                            text = state.pageTitle,
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = state.currentUrl.removePrefix("https://").removePrefix("http://"),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(
                        onClick = {
                            runCatching {
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(state.currentUrl)))
                            }
                        },
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                            contentDescription = stringResource(R.string.browser_open_external),
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }

                // Quick site chips (Nexus Mods, Login, ModDrop, SMAPI Compatibility)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    AssistChip(
                        onClick = { webViewRef?.loadUrl(AppConstants.NEXUS_STARDEW_URL) },
                        label = { Text(stringResource(R.string.browser_site_nexus)) }
                    )
                    AssistChip(
                        onClick = { webViewRef?.loadUrl(AppConstants.NEXUS_LOGIN_URL) },
                        label = { Text(stringResource(R.string.browser_site_login)) }
                    )
                    AssistChip(
                        onClick = { webViewRef?.loadUrl(AppConstants.MODDROP_STARDEW_URL) },
                        label = { Text(stringResource(R.string.browser_site_moddrop)) }
                    )
                    AssistChip(
                        onClick = { webViewRef?.loadUrl(AppConstants.SMAPI_COMPAT_URL) },
                        label = { Text(stringResource(R.string.browser_site_smapi)) }
                    )
                }
            }
        }

        if (state.isPageLoading && state.loadProgress in 1..99) {
            LinearProgressIndicator(
                progress = { state.loadProgress / 100f },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(3.dp)
            )
        }

        // Storage permission quick hint so WebView downloads auto-extract to /DewM/Mods
        if (!state.modsStorageReady) {
            Surface(
                color = MaterialTheme.colorScheme.secondaryContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Icon(
                        imageVector = Icons.Default.FolderOpen,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.browser_storage_needed_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Button(
                        onClick = { StoragePermissionManager.openSettings(context) }
                    ) {
                        Text(stringResource(R.string.action_grant))
                    }
                }
            }
        }

        // Active Download & Auto-Extract Banner
        state.activeDownload?.let { dl ->
            StardewCard(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                containerColor = if (dl.error != null) {
                    MaterialTheme.colorScheme.errorContainer
                } else {
                    MaterialTheme.colorScheme.primaryContainer
                }
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = dl.fileName,
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val stageLabel = when (dl.stage) {
                            ModDownloadWorker.STAGE_VERIFYING, ModDownloadWorker.STAGE_EXTRACTING ->
                                stringResource(R.string.store_extracting)
                            ModDownloadWorker.STAGE_COMPLETED ->
                                stringResource(R.string.store_installed_success)
                            ModDownloadWorker.STAGE_SAVED_ARCHIVE ->
                                dl.savedPath ?: stringResource(R.string.store_installed_success)
                            ModDownloadWorker.STAGE_FAILED ->
                                dl.error ?: "Download failed"
                            else ->
                                stringResource(R.string.store_downloading, dl.progress)
                        }
                        Text(
                            text = stageLabel,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    if (dl.isFinished) {
                        TextButton(onClick = { viewModel.dismissActiveDownload() }) {
                            Text(stringResource(R.string.action_close))
                        }
                    }
                }
                if (!dl.isFinished) {
                    LinearProgressIndicator(
                        progress = { dl.progress / 100f },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }

        // Feedback message banner (e.g. install result or missing dependency notice)
        state.message?.let { msg ->
            Surface(
                color = MaterialTheme.colorScheme.tertiaryContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = { viewModel.clearMessage() }) {
                        Text(stringResource(R.string.action_close))
                    }
                }
            }
        }

        // Embedded WebView (user logs in natively on Nexus Mods / ModDrop — no API key needed!)
        AndroidView(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            factory = { ctx ->
                WebView(ctx).apply {
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )

                    val cookieManager = CookieManager.getInstance()
                    cookieManager.setAcceptCookie(true)
                    cookieManager.setAcceptThirdPartyCookies(this, true)

                    settings.apply {
                        javaScriptEnabled = true
                        domStorageEnabled = true
                        databaseEnabled = true
                        allowFileAccess = true
                        useWideViewPort = true
                        loadWithOverviewMode = true
                        setSupportZoom(true)
                        builtInZoomControls = true
                        displayZoomControls = false
                        javaScriptCanOpenWindowsAutomatically = true
                        setSupportMultipleWindows(false)
                        mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                        // Standard mobile browser UA without "; wv" marker for full web login compatibility
                        userAgentString = userAgentString.replace("; wv", "")
                    }

                    webChromeClient = object : WebChromeClient() {
                        override fun onProgressChanged(view: WebView?, newProgress: Int) {
                            viewModel.onPageStateChanged(
                                url = view?.url,
                                title = view?.title,
                                isLoading = newProgress < 100,
                                progress = newProgress,
                                canGoBack = view?.canGoBack() == true,
                                canGoForward = view?.canGoForward() == true
                            )
                        }

                        override fun onReceivedTitle(view: WebView?, title: String?) {
                            viewModel.onPageStateChanged(
                                url = view?.url,
                                title = title,
                                isLoading = state.isPageLoading,
                                progress = state.loadProgress,
                                canGoBack = view?.canGoBack() == true,
                                canGoForward = view?.canGoForward() == true
                            )
                        }
                    }

                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(
                            view: WebView?,
                            request: WebResourceRequest?
                        ): Boolean {
                            val targetUri = request?.url ?: return false
                            val scheme = targetUri.scheme?.lowercase().orEmpty()
                            if (scheme == "http" || scheme == "https") {
                                return false
                            }
                            runCatching {
                                ctx.startActivity(Intent(Intent.ACTION_VIEW, targetUri))
                            }
                            return true
                        }

                        override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                            viewModel.onPageStateChanged(
                                url = url,
                                title = view?.title,
                                isLoading = true,
                                progress = 15,
                                canGoBack = view?.canGoBack() == true,
                                canGoForward = view?.canGoForward() == true
                            )
                        }

                        override fun onPageFinished(view: WebView?, url: String?) {
                            runCatching { CookieManager.getInstance().flush() }
                            viewModel.onPageStateChanged(
                                url = url,
                                title = view?.title,
                                isLoading = false,
                                progress = 100,
                                canGoBack = view?.canGoBack() == true,
                                canGoForward = view?.canGoForward() == true
                            )
                        }
                    }

                    setDownloadListener { url, userAgent, contentDisposition, mimeType, _ ->
                        val cookie = runCatching { CookieManager.getInstance().getCookie(url) }.getOrNull()
                        viewModel.enqueueWebDownload(
                            url = url,
                            userAgent = userAgent,
                            contentDisposition = contentDisposition,
                            mimeType = mimeType,
                            cookie = cookie,
                            referer = this.url
                        )
                    }

                    webViewRef = this
                    loadUrl(state.currentUrl)
                }
            }
        )
    }
}
