package com.jn90z.hawkeystream

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jsoup.Jsoup
import java.net.URI

private const val onHockeyHome = "https://onhockey.tv/"

data class OnHockeyGame(
    val league: String,
    val matchup: String,
    val time: String,
    val live: Boolean,
    val sources: List<StreamSource>,
)

suspend fun onHockeyGames(): List<OnHockeyGame> = withContext(Dispatchers.IO) {
    val schedule = Jsoup.connect("${onHockeyHome}schedule_table.php?_=${System.currentTimeMillis()}")
        .referrer(onHockeyHome)
        .header("X-Requested-With", "XMLHttpRequest")
        .timeout(15_000)
        .get()
    val table = checkNotNull(schedule.selectFirst("#gametable")) {
        "OnHockey returned an unexpected schedule."
    }
    table.select("tbody").flatMap { league ->
        val leagueName = league.selectFirst("tr b")?.text().orEmpty()
        league.select("tr.game").mapNotNull { row ->
            val cells = row.children().filter { it.tagName() == "td" }
            val details = cells.getOrNull(1) ?: return@mapNotNull null
            val matchup = details.ownText()
            if (matchup.isBlank()) return@mapNotNull null
            val sources = details.select(".gamelinks a[target=player_frame][href]").mapNotNull source@{ link ->
                val url = link.absUrl("href")
                val uri = runCatching { URI(url) }.getOrNull() ?: return@source null
                if (uri.scheme != "https" || uri.host != "onhockey.tv" ||
                    uri.userInfo != null || uri.port != -1
                ) return@source null
                val label = listOf(link.attr("title"), link.text())
                    .filter(String::isNotBlank).joinToString(" · ")
                StreamSource(label.ifBlank { "Play stream" }, url)
            }.distinctBy { it.url }
            OnHockeyGame(
                leagueName,
                matchup,
                cells.first().text().replace(" ", ""),
                row.selectFirst(".liveon") != null,
                sources,
            )
        }
    }
}
