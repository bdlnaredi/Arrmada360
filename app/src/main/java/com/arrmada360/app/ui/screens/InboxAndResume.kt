package com.arrmada360.app.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.arrmada360.app.api.TautulliApi
import com.arrmada360.app.data.ConfigStore
import com.arrmada360.app.data.Inbox
import com.arrmada360.app.data.ServiceType
import com.arrmada360.app.ui.*
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val inboxFmt = DateTimeFormatter.ofPattern("EEE d MMM, HH:mm")

@Composable
fun InboxScreen(nav: Navigator, back: () -> Unit) {
    val ctx = LocalContext.current
    LaunchedEffect(Unit) { Inbox.markRead() }
    val items = Inbox.items()
    var q by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf(false) }
    AppScaffold(title = "Notifications", isRoot = false, onBack = back, actions = {
        if (items.isNotEmpty()) IconButton(onClick = { confirm = true }) { Icon(Icons.Filled.DeleteSweep, "Clear all") }
    }) { pad ->
        Column(Modifier.padding(pad)) {
            if (items.isEmpty()) { EmptyBox("No notifications yet. Turn alerts on in Settings → Notifications."); return@Column }
            OutlinedTextField(q, { q = it }, singleLine = true, placeholder = { Text("Search notifications") }, leadingIcon = { Icon(Icons.Filled.Search, null) },
                shape = androidx.compose.foundation.shape.RoundedCornerShape(50), modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp))
            val shown = items.filter { q.isBlank() || it.title.contains(q, true) || it.text.contains(q, true) }
            val zone = ZoneId.systemDefault()
            LazyColumn(contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 40.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                shown.groupBy { Instant.ofEpochMilli(it.at).atZone(zone).toLocalDate() }.forEach { (day, list) ->
                    item(key = "d$day") { SectionTitle(relativeDay(day)) }
                    items(list, key = { it.at.toString() + it.title }) { n ->
                        val svc = n.serviceId?.let { ConfigStore.get(it) }
                        Panel(Modifier.fillMaxWidth(), tint = svc?.type?.tint ?: Accent, onClick = {
                            val link = n.link ?: svc?.let { "arrmada360://service/${it.id}" }
                            if (link != null) ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link)).setPackage(ctx.packageName).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP))
                        }) {
                            Row(Modifier.padding(12.dp), verticalAlignment = Alignment.Top) {
                                if (svc != null) ServiceLogo(svc.type, 28.dp, svc.name) else Icon(Icons.Filled.Notifications, null, tint = Accent)
                                Spacer(Modifier.width(10.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(n.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                    Text(n.text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 6, overflow = TextOverflow.Ellipsis)
                                    Text(Instant.ofEpochMilli(n.at).atZone(zone).format(inboxFmt), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false }, title = { Text("Clear all notifications?") },
        confirmButton = { TextButton(onClick = { Inbox.clear(); confirm = false }) { Text("Clear", color = Bad) } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancel") } },
    )
}

/** "Continue watching" row from Plex (via Tautulli) on the Movies / TV tabs. */
@Composable
fun ContinueWatchingRow(isMovie: Boolean) {
    val taut = ConfigStore.services.firstOrNull { it.type == ServiceType.TAUTULLI } ?: return
    val ctx = LocalContext.current
    val api = remember(taut) { TautulliApi(taut) }
    val l = rememberLoadable(taut, "resume") { api.continueWatching() }
    val mid = rememberLoadable(taut, "plexmid") { try { api.plexMachineId() } catch (e: Exception) { "" } }
    val list = l.data.orEmpty().filter { it.movie == isMovie }
    if (list.isEmpty()) return
    Column {
        SectionTitle("Continue watching")
        LazyRow(contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            items(list, key = { it.ratingKey + it.user }) { r ->
                Column(Modifier.width(118.dp).clickable {
                    val m = mid.data.orEmpty()
                    val url = if (m.isNotEmpty()) "https://app.plex.tv/desktop/#!/server/$m/details?key=%2Flibrary%2Fmetadata%2F${r.ratingKey}" else "https://app.plex.tv/desktop"
                    try { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } catch (e: Exception) { }
                }) {
                    Box {
                        Poster(r.thumb, Modifier.fillMaxWidth(), fallback = r.title)
                        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(6.dp)) { ProgressBar(r.percent / 100f, Color(0xFFE5A00D), height = 4.dp) }
                        Icon(Icons.Filled.PlayCircle, "Resume in Plex", tint = Color.White, modifier = Modifier.align(Alignment.Center).size(38.dp))
                    }
                    Text(r.title, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
                    Text(listOf(r.subtitle, r.user).filter { it.isNotBlank() }.joinToString(" · "), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

private typealias Color = androidx.compose.ui.graphics.Color
