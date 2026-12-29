package com.example.ui.workspace

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.net.http.SslCertificate
import android.webkit.CookieManager
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.ui.CyberLabViewModel
import com.example.ui.WorkspaceMode
import com.example.ui.haptics.rememberCyberLabHaptics
import com.example.ui.theme.JetBrainsMonoFontFamily
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WorkspaceScreen(
    viewModel: CyberLabViewModel,
    onVoiceMicClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val haptics = rememberCyberLabHaptics()
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)

    val mode by viewModel.workspaceMode.collectAsStateWithLifecycle()
    val files by viewModel.files.collectAsStateWithLifecycle()
    val activeFileId by viewModel.activeFileId.collectAsStateWithLifecycle()
    val webTopic by viewModel.webPageTopic.collectAsStateWithLifecycle()
    val docsState by viewModel.docsState.collectAsStateWithLifecycle()
    val followUpAnswer by viewModel.followUpAnswer.collectAsStateWithLifecycle()
    val docSearchHistory by viewModel.docSearchHistory.collectAsStateWithLifecycle()
    val cacheStatus by viewModel.cacheStatus.collectAsStateWithLifecycle()
    val deviceSyncPrefs by viewModel.deviceSyncPrefs.collectAsStateWithLifecycle()
    val isSidebarOpen by viewModel.isSidebarOpen.collectAsStateWithLifecycle()
    val isSidebarHistoryVisible by viewModel.isSidebarHistoryVisible.collectAsStateWithLifecycle()

    val showPowerTools = deviceSyncPrefs.powerUsersEnabled
    val effectiveMode = if (showPowerTools) mode else WorkspaceMode.LIVE_WEB

    val activeFile = files.firstOrNull { it.id == activeFileId } ?: files.first()
    val activeLabel = if (effectiveMode == WorkspaceMode.LIVE_WEB) {
        webTopic
    } else {
        "${activeFile.name} • ${activeFile.topic}"
    }

    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var canGoBack by remember { mutableStateOf(false) }
    var loadProgress by remember { mutableIntStateOf(0) }
    var currentUrl by remember { mutableStateOf("https://draco10101-cyberlab.ai.studio/") }
    var pageError by remember { mutableStateOf<String?>(null) }
    var sslCert by remember { mutableStateOf<SslCertificate?>(null) }
    var showSslDialog by remember { mutableStateOf(false) }
    var showNewFileDialog by remember { mutableStateOf(false) }

    var pendingFileChooserCallback by remember { mutableStateOf<ValueCallback<Array<Uri>>?>(null) }
    val fileChooserLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        pendingFileChooserCallback?.onReceiveValue(uris.toTypedArray())
        pendingFileChooserCallback = null
    }

    BackHandler(enabled = mode == WorkspaceMode.LIVE_WEB && canGoBack) {
        webViewRef?.goBack()
    }

    if (showSslDialog) {
        AlertDialog(
            onDismissRequest = { showSslDialog = false },
            title = { Text("TLS & Connection Inspector") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("URL: $currentUrl", style = MaterialTheme.typography.labelMedium)
                    val issuedTo = sslCert?.issuedTo?.dName ?: "Verified HTTPS Transport"
                    val issuedBy = sslCert?.issuedBy?.dName ?: "System Trust Anchor"
                    Text("Issued To: $issuedTo", style = MaterialTheme.typography.bodySmall)
                    Text("Issued By: $issuedBy", style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {
                TextButton(onClick = { showSslDialog = false }) { Text("Close") }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showSslDialog = false
                        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(currentUrl))
                        context.startActivity(intent)
                    }
                ) {
                    Text("Open External")
                }
            }
        )
    }

    if (showNewFileDialog) {
        var newName by remember { mutableStateOf("") }
        var newLang by remember { mutableStateOf("Kotlin") }
        var newTopic by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showNewFileDialog = false },
            title = { Text("New Workspace File") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = newName,
                        onValueChange = { newName = it },
                        label = { Text("Filename (e.g. token_guard.kt)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = newLang,
                        onValueChange = { newLang = it },
                        label = { Text("Language (Kotlin, TypeScript, Python)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = newTopic,
                        onValueChange = { newTopic = it },
                        label = { Text("Topic for Contextual Docs") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        haptics.confirm()
                        viewModel.createCustomFile(newName, newLang, newTopic)
                        showNewFileDialog = false
                    }
                ) {
                    Text("Create")
                }
            },
            dismissButton = {
                TextButton(onClick = { showNewFileDialog = false }) { Text("Cancel") }
            }
        )
    }

    androidx.compose.runtime.LaunchedEffect(drawerState.isOpen) {
        if (drawerState.isOpen) {
            viewModel.ensureContextualDocsLoaded()
        }
    }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val isWide = maxWidth >= 840.dp

        androidx.compose.runtime.LaunchedEffect(isSidebarOpen, isWide) {
            if (!isWide) {
                if (isSidebarOpen && !drawerState.isOpen) {
                    drawerState.open()
                } else if (!isSidebarOpen && drawerState.isOpen) {
                    drawerState.close()
                }
            } else if (isSidebarOpen) {
                viewModel.ensureContextualDocsLoaded()
            }
        }

        androidx.compose.runtime.LaunchedEffect(drawerState.currentValue, isWide) {
            if (!isWide) {
                when (drawerState.currentValue) {
                    DrawerValue.Open -> if (!isSidebarOpen) viewModel.setSidebarOpen(true)
                    DrawerValue.Closed -> if (isSidebarOpen) viewModel.setSidebarOpen(false)
                }
            }
        }

        val mainContent: @Composable () -> Unit = {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .imePadding()
            ) {
                // Workspace Top Control Bar
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    tonalElevation = 2.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            if (showPowerTools) {
                                SingleChoiceSegmentedButtonRow(modifier = Modifier.weight(1f)) {
                                    SegmentedButton(
                                        selected = effectiveMode == WorkspaceMode.LIVE_WEB,
                                        onClick = {
                                            haptics.select()
                                            viewModel.setWorkspaceMode(WorkspaceMode.LIVE_WEB)
                                        },
                                        shape = SegmentedButtonDefaults.itemShape(0, 2),
                                        icon = {
                                            Icon(Icons.Default.Language, contentDescription = null, modifier = Modifier.size(16.dp))
                                        },
                                        modifier = Modifier.testTag("mode_live_web_button")
                                    ) {
                                        Text("CyberLab Web", maxLines = 1)
                                    }
                                    SegmentedButton(
                                        selected = effectiveMode == WorkspaceMode.CODE_STUDIO,
                                        onClick = {
                                            haptics.select()
                                            viewModel.setWorkspaceMode(WorkspaceMode.CODE_STUDIO)
                                        },
                                        shape = SegmentedButtonDefaults.itemShape(1, 2),
                                        icon = {
                                            Icon(Icons.Default.Code, contentDescription = null, modifier = Modifier.size(16.dp))
                                        },
                                        modifier = Modifier.testTag("mode_code_studio_button")
                                    ) {
                                        Text("Code Studio", maxLines = 1)
                                    }
                                }
                            } else {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("standard_workspace_header")
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Language,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Column {
                                        Text(
                                            text = "CyberLab Portal",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Text(
                                            text = "Voice-enabled docs sidebar ready",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }

                            FilledTonalButton(
                                onClick = {
                                    haptics.tap()
                                    viewModel.ensureContextualDocsLoaded()
                                    val targetOpen = !isSidebarOpen
                                    viewModel.setSidebarOpen(targetOpen)
                                    if (!isWide) {
                                        scope.launch {
                                            if (targetOpen) drawerState.open() else drawerState.close()
                                        }
                                    }
                                },
                                modifier = Modifier.testTag("open_docs_sidebar_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.MenuBook,
                                    contentDescription = "Open contextual documentation sidebar",
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text("Sidebar")
                            }
                        }

                        if (effectiveMode == WorkspaceMode.LIVE_WEB) {
                            Spacer(Modifier.height(8.dp))
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(
                                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                                        MaterialTheme.shapes.small
                                    )
                                    .padding(horizontal = 8.dp, vertical = 2.dp)
                            ) {
                                if (canGoBack) {
                                    IconButton(
                                        onClick = { webViewRef?.goBack() },
                                        modifier = Modifier.testTag("web_back_button")
                                    ) {
                                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Web back")
                                    }
                                }
                                IconButton(
                                    onClick = { showSslDialog = true },
                                    modifier = Modifier.testTag("ssl_inspector_button")
                                ) {
                                    Icon(
                                        Icons.Default.Lock,
                                        contentDescription = "Inspect TLS certificate",
                                        tint = MaterialTheme.colorScheme.secondary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                                Text(
                                    text = currentUrl.removePrefix("https://"),
                                    style = MaterialTheme.typography.labelSmall,
                                    maxLines = 1,
                                    modifier = Modifier
                                        .weight(1f)
                                        .clickable { showSslDialog = true }
                                )
                                IconButton(
                                    onClick = {
                                        pageError = null
                                        webViewRef?.reload()
                                    },
                                    modifier = Modifier.testTag("web_reload_button")
                                ) {
                                    Icon(Icons.Default.Refresh, contentDescription = "Reload page")
                                }
                                IconButton(
                                    onClick = {
                                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(currentUrl)))
                                    },
                                    modifier = Modifier.testTag("web_external_button")
                                ) {
                                    Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = "Open in browser")
                                }
                            }
                        }
                    }
                }

                if (effectiveMode == WorkspaceMode.LIVE_WEB && loadProgress in 1..99) {
                    LinearProgressIndicator(
                        progress = { loadProgress / 100f },
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                // Body Area
                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    if (effectiveMode == WorkspaceMode.LIVE_WEB) {
                        if (pageError != null) {
                            WebOfflineRecoveryView(
                                url = currentUrl,
                                errorMessage = pageError ?: "Unable to reach host",
                                onRetry = {
                                    pageError = null
                                    webViewRef?.loadUrl(currentUrl)
                                },
                                onOpenBrowser = {
                                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(currentUrl)))
                                },
                                onSwitchToStudio = { viewModel.setWorkspaceMode(WorkspaceMode.CODE_STUDIO) }
                            )
                        } else {
                            var isWebViewReady by remember { mutableStateOf(false) }
                            androidx.compose.runtime.LaunchedEffect(Unit) {
                                withFrameMillis { }
                                isWebViewReady = true
                            }
                            if (isWebViewReady) {
                                CyberLabWebView(
                                    initialUrl = "https://draco10101-cyberlab.ai.studio/",
                                    onWebViewCreated = { webViewRef = it },
                                    onProgressChanged = { loadProgress = it },
                                    onUrlChanged = { url, title ->
                                        currentUrl = url
                                        canGoBack = webViewRef?.canGoBack() == true
                                        viewModel.updateWebTopic(title?.takeIf { it.isNotBlank() } ?: url)
                                    },
                                    onPageLoaded = { url, cert ->
                                        sslCert = cert
                                        canGoBack = webViewRef?.canGoBack() == true
                                        viewModel.logWebVisit(url)
                                    },
                                    onError = { msg -> pageError = msg },
                                    onFileChooser = { callback ->
                                        pendingFileChooserCallback = callback
                                        fileChooserLauncher.launch(arrayOf("*/*"))
                                    }
                                )
                            } else {
                                Box(
                                    modifier = Modifier.fillMaxSize(),
                                    contentAlignment = Alignment.Center
                                ) {
                                    CircularProgressIndicator(modifier = Modifier.size(28.dp))
                                }
                            }
                        }
                    } else {
                        // Code & Topic Studio Editor
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(14.dp)
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState())
                            ) {
                                files.forEach { file ->
                                    FilterChip(
                                        selected = file.id == activeFile.id,
                                        onClick = {
                                            haptics.select()
                                            viewModel.selectFile(file.id)
                                        },
                                        label = { Text(file.name) },
                                        modifier = Modifier.testTag("file_chip_${file.id}")
                                    )
                                }
                                FilledTonalButton(
                                    onClick = {
                                        haptics.tap()
                                        showNewFileDialog = true
                                    },
                                    modifier = Modifier.testTag("new_file_button")
                                ) {
                                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("New")
                                }
                            }

                            OutlinedTextField(
                                value = activeFile.topic,
                                onValueChange = { viewModel.updateActiveFileTopic(it) },
                                label = { Text("Active Topic (drives Contextual Docs Sidebar)") },
                                trailingIcon = {
                                    IconButton(
                                        onClick = {
                                            haptics.confirm()
                                            viewModel.refreshContextualDocs(logEvent = true)
                                        },
                                        modifier = Modifier.testTag("analyze_topic_button")
                                    ) {
                                        Icon(
                                            Icons.Default.AutoAwesome,
                                            contentDescription = "Analyze topic with Gemini",
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                },
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("active_topic_input")
                            )

                            OutlinedTextField(
                                value = activeFile.content,
                                onValueChange = { viewModel.updateActiveFileContent(it) },
                                label = { Text("${activeFile.name} (${activeFile.language})") },
                                textStyle = MaterialTheme.typography.bodySmall.copy(
                                    fontFamily = JetBrainsMonoFontFamily
                                ),
                                minLines = 12,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("code_editor_input")
                            )

                            Row(
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Button(
                                    onClick = {
                                        haptics.confirm()
                                        viewModel.refreshContextualDocs(logEvent = true)
                                        viewModel.setSidebarOpen(true)
                                        if (!isWide) {
                                            scope.launch { drawerState.open() }
                                        }
                                    },
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("fetch_contextual_docs_button")
                                ) {
                                    Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text("Fetch Docs & Examples")
                                }
                            }
                        }
                    }
                }
            }
        }

        if (isWide) {
            Row(modifier = Modifier.fillMaxSize()) {
                Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                    mainContent()
                }
                if (isSidebarOpen) {
                    ContextualDocsSidebar(
                        activeLabel = activeLabel,
                        docsState = docsState,
                        followUpAnswer = followUpAnswer,
                        searchHistory = docSearchHistory,
                        isOnline = cacheStatus.isOnline,
                        onRefreshDocs = { viewModel.refreshContextualDocs(logEvent = true, forceNetworkRefresh = true) },
                        onSearchTopic = { viewModel.searchCustomDocTopic(it) },
                        onRevisitHistoryItem = { viewModel.revisitDocSearchHistory(it) },
                        onDeleteHistoryItem = { viewModel.deleteDocSearchHistoryItem(it) },
                        onClearHistory = { viewModel.clearDocSearchHistory() },
                        onInsertSnippet = { viewModel.insertExampleIntoActiveFile(it) },
                        onAskFollowUp = { viewModel.askSidebarQuestion(it) },
                        onCloseDrawer = { viewModel.setSidebarOpen(false) },
                        showHistoryExternal = isSidebarHistoryVisible,
                        onShowHistoryChange = { viewModel.setSidebarHistoryVisible(it) },
                        onVoiceMicClick = onVoiceMicClick,
                        showCodeSnippetActions = showPowerTools,
                        modifier = Modifier.width(360.dp)
                    )
                }
            }
        } else {
            ModalNavigationDrawer(
                drawerState = drawerState,
                gesturesEnabled = true,
                drawerContent = {
                    ModalDrawerSheet(modifier = Modifier.width(330.dp)) {
                        ContextualDocsSidebar(
                            activeLabel = activeLabel,
                            docsState = docsState,
                            followUpAnswer = followUpAnswer,
                            searchHistory = docSearchHistory,
                            isOnline = cacheStatus.isOnline,
                            onRefreshDocs = { viewModel.refreshContextualDocs(logEvent = true, forceNetworkRefresh = true) },
                            onSearchTopic = { viewModel.searchCustomDocTopic(it) },
                            onRevisitHistoryItem = { viewModel.revisitDocSearchHistory(it) },
                            onDeleteHistoryItem = { viewModel.deleteDocSearchHistoryItem(it) },
                            onClearHistory = { viewModel.clearDocSearchHistory() },
                            onInsertSnippet = { snippet ->
                                viewModel.insertExampleIntoActiveFile(snippet)
                                viewModel.setSidebarOpen(false)
                                scope.launch { drawerState.close() }
                            },
                            onAskFollowUp = { viewModel.askSidebarQuestion(it) },
                            onCloseDrawer = {
                                viewModel.setSidebarOpen(false)
                                scope.launch { drawerState.close() }
                            },
                            showHistoryExternal = isSidebarHistoryVisible,
                            onShowHistoryChange = { viewModel.setSidebarHistoryVisible(it) },
                            onVoiceMicClick = onVoiceMicClick,
                            showCodeSnippetActions = showPowerTools
                        )
                    }
                }
            ) {
                mainContent()
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun CyberLabWebView(
    initialUrl: String,
    onWebViewCreated: (WebView) -> Unit,
    onProgressChanged: (Int) -> Unit,
    onUrlChanged: (String, String?) -> Unit,
    onPageLoaded: (String, SslCertificate?) -> Unit,
    onError: (String) -> Unit,
    onFileChooser: (ValueCallback<Array<Uri>>) -> Unit
) {
    val context = LocalContext.current
    AndroidView(
        factory = {
            WebView(context).apply {
                val webView = this
                CookieManager.getInstance().apply {
                    setAcceptCookie(true)
                    setAcceptThirdPartyCookies(webView, true)
                }
                settings.apply {
                    javaScriptEnabled = true
                    domStorageEnabled = true
                    databaseEnabled = true
                    loadWithOverviewMode = true
                    useWideViewPort = true
                    builtInZoomControls = true
                    displayZoomControls = false
                    mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                    mediaPlaybackRequiresUserGesture = false
                    setSupportMultipleWindows(false)
                }
                webChromeClient = object : WebChromeClient() {
                    override fun onProgressChanged(view: WebView?, newProgress: Int) {
                        onProgressChanged(newProgress)
                    }

                    override fun onReceivedTitle(view: WebView?, title: String?) {
                        onUrlChanged(view?.url ?: initialUrl, title)
                    }

                    override fun onShowFileChooser(
                        webView: WebView?,
                        filePathCallback: ValueCallback<Array<Uri>>?,
                        fileChooserParams: FileChooserParams?
                    ): Boolean {
                        if (filePathCallback == null) return false
                        onFileChooser(filePathCallback)
                        return true
                    }
                }
                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(
                        view: WebView?,
                        request: WebResourceRequest?
                    ): Boolean {
                        val url = request?.url?.toString() ?: return false
                        if (url.startsWith("http://") || url.startsWith("https://")) {
                            return false
                        }
                        return try {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                            true
                        } catch (_: Exception) {
                            true
                        }
                    }

                    override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                        if (url != null) onUrlChanged(url, view?.title)
                    }

                    override fun onPageFinished(view: WebView?, url: String?) {
                        if (url != null) onPageLoaded(url, view?.certificate)
                    }

                    override fun onReceivedError(
                        view: WebView?,
                        request: WebResourceRequest?,
                        error: WebResourceError?
                    ) {
                        if (request?.isForMainFrame == true) {
                            onError(error?.description?.toString() ?: "Connection failed")
                        }
                    }
                }
                loadUrl(initialUrl)
                onWebViewCreated(this)
            }
        },
        modifier = Modifier
            .fillMaxSize()
            .testTag("cyberlab_webview")
    )
}

@Composable
private fun WebOfflineRecoveryView(
    url: String,
    errorMessage: String,
    onRetry: () -> Unit,
    onOpenBrowser: () -> Unit,
    onSwitchToStudio: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Image(
            painter = painterResource(id = R.drawable.img_cyberlab_banner),
            contentDescription = "CyberLab offline banner",
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxWidth()
                .height(160.dp)
                .clip(MaterialTheme.shapes.large)
        )
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.medium)
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Unable to Load Live Portal",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Target: $url",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = "Diagnostics: $errorMessage",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Button(
                        onClick = onRetry,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("web_retry_button")
                    ) {
                        Text("Retry")
                    }
                    OutlinedButton(
                        onClick = onOpenBrowser,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("web_open_external_fallback")
                    ) {
                        Text("Browser")
                    }
                }
                FilledTonalButton(
                    onClick = onSwitchToStudio,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Continue in Code Studio & Docs AI")
                }
            }
        }
    }
}
