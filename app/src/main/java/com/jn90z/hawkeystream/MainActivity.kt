package com.jn90z.hawkeystream

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.URL
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeParseException
import java.util.Date

data class Game(val id: Long, val away: String, val home: String, val status: String, val score: String?, val startTime: Instant?)
data class StreamSource(val label: String, val url: String)

suspend fun games(date: LocalDate): List<Game> = withContext(Dispatchers.IO) {
 val connection = URL("https://api-web.nhle.com/v1/score/$date").openConnection()
 connection.connectTimeout = 10000
 connection.readTimeout = 10000
 val array = JSONObject(connection.getInputStream().bufferedReader().use { it.readText() }).getJSONArray("games")
 (0 until array.length()).map { i ->
  val g = array.getJSONObject(i)
  val a = g.getJSONObject("awayTeam")
  val h = g.getJSONObject("homeTeam")
  val score = if (a.has("score") && h.has("score")) "${a.optInt("score")} - ${h.optInt("score")}" else null
  val startTime = try {
   Instant.parse(g.optString("startTimeUTC"))
  } catch (_: DateTimeParseException) {
   null
  }
  Game(g.getLong("id"), a.getString("abbrev"), h.getString("abbrev"), g.optString("gameState"), score, startTime)
 }
}

class MainActivity : ComponentActivity() {
 override fun onCreate(savedInstanceState: Bundle?) {
  super.onCreate(savedInstanceState)
  setContent { MaterialTheme(colorScheme = darkColorScheme()) { Surface(Modifier.fillMaxSize()) { HockeyApp() } } }
 }
}

@Composable
fun HockeyApp() {
 var tab by remember { mutableIntStateOf(0) }
 Column(Modifier.fillMaxSize().systemBarsPadding().padding(16.dp)) {
  Text("HawkeyStream", style = MaterialTheme.typography.headlineMedium)
  Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
   FilterChip(selected = tab == 0, onClick = { tab = 0 }, label = { Text("OnHockey") })
   FilterChip(selected = tab == 1, onClick = { tab = 1 }, label = { Text("NHL scores") })
  }
  if (tab == 0) {
   Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
    OnHockeyScreen()
   }
  } else {
   Dashboard()
  }
 }
}

@Composable fun Dashboard() {
 val timeFormat = android.text.format.DateFormat.getTimeFormat(LocalContext.current)
 var date by remember { mutableStateOf(LocalDate.now()) }
 var list by remember { mutableStateOf(emptyList<Game>()) }
 var error by remember { mutableStateOf("") }
 var refresh by remember { mutableIntStateOf(0) }
 var url by remember { mutableStateOf("") }
 var playing by remember { mutableStateOf<String?>(null) }
 LaunchedEffect(date, refresh) {
  list = emptyList(); error = "Loading games..."
  try { list = games(date); error = if(list.isEmpty()) "No games scheduled" else "" }
  catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
  catch(e: Exception) { error = "Could not load schedule: ${e.message}" }
 }
 Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
  Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
   OutlinedButton(onClick={date=date.minusDays(1)}) { Text("Previous") }
   Text(date.toString(), modifier=Modifier.weight(1f))
   OutlinedButton(onClick={date=date.plusDays(1)}) { Text("Next") }
  }
  Button(onClick={refresh++}) { Text("Refresh games") }
  if(error.isNotEmpty()) Text(error)
  LazyColumn(Modifier.weight(1f), verticalArrangement=Arrangement.spacedBy(8.dp)) {
   items(list, key={it.id}) { game ->
    Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(16.dp)) {
     Text("${game.away} @ ${game.home}", style=MaterialTheme.typography.titleLarge)
     val detail = game.score ?: game.startTime?.let { timeFormat.format(Date.from(it)) }
     Text(listOfNotNull(game.status, detail).joinToString(" • "))
    } }
   }
  }
  OutlinedTextField(value=url,onValueChange={url=it},label={Text("Authorized HTTPS stream URL")},modifier=Modifier.fillMaxWidth(),singleLine=true)
  Button(enabled=url.startsWith("https://"),onClick={playing=url.trim()}) { Text("Play stream") }
  playing?.let { source ->
   Button(onClick={playing=null}) { Text("Close player") }
   NativePlayer(source)
  }
 }
}

@Composable fun NativePlayer(url: String) {
 val context = LocalContext.current
 val player = remember(url) { ExoPlayer.Builder(context).build().apply { setMediaItem(MediaItem.fromUri(url)); prepare(); playWhenReady=true } }
 DisposableEffect(player) { onDispose { player.release() } }
 AndroidView(factory={PlayerView(it)},update={it.player=player},modifier=Modifier.fillMaxWidth().height(220.dp))
}
