package com.jn90z.hawkeystream

import android.view.View
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.CancellationException

@Composable
fun ColumnScope.OnHockeyScreen() {
    val timeFormat = android.text.format.DateFormat.getTimeFormat(LocalContext.current)
    var games by remember { mutableStateOf(emptyList<OnHockeyGame>()) }
    var leagueFilter by rememberSaveable { mutableStateOf<String?>(null) }
    var leagueMenuOpen by remember { mutableStateOf(false) }
    val leagueGroups = remember(games) {
        games.groupBy { it.league.ifBlank { "Other leagues" } }
    }
    val scheduleListState = rememberLazyListState()
    var status by remember { mutableStateOf("") }
    var refresh by remember { mutableIntStateOf(0) }
    var selected by remember { mutableStateOf<OnHockeyGame?>(null) }
    var playing by remember { mutableStateOf<StreamSource?>(null) }

    LaunchedEffect(refresh) {
        status = "Loading OnHockey schedule…"
        try {
            games = onHockeyGames()
            if (leagueFilter != null && games.none { it.league.ifBlank { "Other leagues" } == leagueFilter }) {
                leagueFilter = null
            }
            status = if (games.isEmpty()) "No games listed on OnHockey" else ""
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            status = "Couldn't load OnHockey. Tap Refresh to try again."
        }
    }

    LaunchedEffect(leagueFilter) {
        scheduleListState.scrollToItem(0)
    }

    val source = playing
    val game = selected
    when {
        source != null -> {
            BackHandler { playing = null }
            TextButton(onClick = { playing = null }) { Text("Back to stream links") }
            Text(source.label, style = MaterialTheme.typography.titleMedium)
            key(source.url) {
                OnHockeyPlayer(source.url, Modifier.fillMaxWidth().weight(1f))
            }
        }
        game != null -> {
            BackHandler { selected = null }
            TextButton(onClick = { selected = null }) { Text("Back to games") }
            Text(game.matchup, style = MaterialTheme.typography.titleLarge)
            if (game.sources.isEmpty()) Text("No player links are available yet.")
            LazyColumn(Modifier.weight(1f)) {
                items(game.sources, key = { it.url }) { stream ->
                    OutlinedButton(
                        onClick = { playing = stream },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(stream.label) }
                }
            }
        }
        else -> {
            Button(onClick = { refresh++ }) { Text("Refresh OnHockey") }
            if (leagueGroups.isNotEmpty()) {
                Box {
                    OutlinedButton(onClick = { leagueMenuOpen = true }) {
                        Text(leagueFilter?.let { "League • $it" } ?: "League • All leagues")
                    }
                    DropdownMenu(
                        expanded = leagueMenuOpen,
                        onDismissRequest = { leagueMenuOpen = false },
                        modifier = Modifier.heightIn(max = 360.dp),
                    ) {
                        DropdownMenuItem(
                            text = { Text("All leagues") },
                            onClick = {
                                leagueFilter = null
                                leagueMenuOpen = false
                            },
                        )
                        for (league in leagueGroups.keys.sorted()) {
                            DropdownMenuItem(
                                text = { Text(league) },
                                onClick = {
                                    leagueFilter = league
                                    leagueMenuOpen = false
                                },
                            )
                        }
                    }
                }
            }
            if (status.isNotEmpty()) Text(status)
            LazyColumn(
                state = scheduleListState,
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                leagueGroups.forEach { (league, entries) ->
                    if (leagueFilter == null || leagueFilter == league) {
                        item(key = "league:$league") {
                            Text(
                                text = league,
                                modifier = Modifier.padding(top = 8.dp),
                                style = MaterialTheme.typography.titleLarge,
                            )
                        }
                        items(entries) { entry ->
                            Card(
                                onClick = { selected = entry },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(Modifier.padding(16.dp)) {
                                    Text(entry.matchup, style = MaterialTheme.typography.titleMedium)
                                    val availability = when {
                                        entry.live -> "Live"
                                        entry.sources.isNotEmpty() -> "Links available"
                                        else -> "Waiting for links"
                                    }
                                    val localTime = entry.startTime?.let { timeFormat.format(java.util.Date.from(it)) }
                                    Text(listOfNotNull(localTime, availability).joinToString(" · "))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun OnHockeyPlayer(url: String, modifier: Modifier) {
    var fullscreen by remember { mutableStateOf<View?>(null) }
    var callback by remember { mutableStateOf<WebChromeClient.CustomViewCallback?>(null) }
    var error by remember { mutableStateOf(false) }
    fun exitFullscreen() {
        fullscreen = null
        callback?.onCustomViewHidden()
        callback = null
    }

    if (error) Text("The embedded page couldn't load. Try another stream link.")
    AndroidView(
        factory = { context ->
            WebView(context).apply {
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.useWideViewPort = true
                settings.loadWithOverviewMode = true
                settings.allowFileAccess = false
                settings.allowContentAccess = false
                settings.javaScriptCanOpenWindowsAutomatically = false
                settings.setSupportMultipleWindows(true)
                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(
                        view: WebView,
                        request: WebResourceRequest,
                    ): Boolean = request.isForMainFrame || request.url.scheme != "https"

                    override fun onReceivedError(
                        view: WebView,
                        request: WebResourceRequest,
                        failure: android.webkit.WebResourceError,
                    ) {
                        if (request.isForMainFrame) error = true
                    }
                }
                webChromeClient = object : WebChromeClient() {
                    override fun onShowCustomView(view: View, hide: CustomViewCallback) {
                        if (fullscreen != null) {
                            hide.onCustomViewHidden()
                            return
                        }
                        fullscreen = view
                        callback = hide
                    }

                    override fun onHideCustomView() = exitFullscreen()
                }
                loadUrl(url, mapOf("Referer" to "https://onhockey.tv/"))
            }
        },
        modifier = modifier,
        onRelease = { view ->
            exitFullscreen()
            view.stopLoading()
            view.destroy()
        },
    )
    fullscreen?.let { video ->
        Dialog(
            onDismissRequest = { exitFullscreen() },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            AndroidView(factory = { video }, modifier = Modifier.fillMaxSize())
        }
    }
}
