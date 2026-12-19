package com.arrmada360.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.arrmada360.app.api.GoatEngine
import com.arrmada360.app.api.HubApi
import com.arrmada360.app.data.ServiceConfig
import com.arrmada360.app.data.ServiceType
import com.arrmada360.app.data.display
import com.arrmada360.app.ui.*
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
fun HubScreen(cfg: ServiceConfig, nav: Navigator, isRoot: Boolean, back: () -> Unit) {
    val api = remember(cfg) { HubApi(cfg) }
    val goat = cfg.type == ServiceType.GOAT
    var tab by rememberSaveable(cfg.id) { mutableIntStateOf(0) }
    val tabs = buildList {
        add(BottomTab("Overview", Icons.Filled.Dashboard))
        if (goat) add(BottomTab("Stack", Icons.Filled.Layers))
        if (goat) add(BottomTab("Logs", Icons.Filled.Description))
        add(BottomTab("Activity", Icons.Filled.History))
        add(BottomTab("Server", Icons.Filled.Dns))
    }
    AppScaffold(title = cfg.display(), isRoot = isRoot, onBack = back, badge = cfg.type, badgeName = cfg.name,
        bottomTabs = tabs, selectedBottom = tab, onBottom = { tab = it }) { pad ->
        Box(Modifier.padding(pad)) {
            when (tabs.getOrNull(tab)?.label) {
                "Overview" -> HubOverview(api)
                "Stack" -> GoatStack(api)
                "Logs" -> GoatLogs(api)
                "Activity" -> HubActivity(api)
                else -> GenericServerTab(cfg, nav) {
                    item {
                        Text("Arrmada360 signs in to ${cfg.type.label} with your name and password, like the web page does. If two-step sign-in is on, Arrmada360 asks for your code and then stays signed in for about 30 days.",
                            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun HubOverview(api: HubApi) {
    val att = rememberLoadable(api.cfg, "hub-att", com.arrmada360.app.api.HubTwoStep.signedInVersion, autoRefreshMs = 60000) { api.attention() }
    val apps = rememberLoadable(api.cfg, "hub-apps", com.arrmada360.app.api.HubTwoStep.signedInVersion, autoRefreshMs = 60000) { api.apps() }
    val ver = rememberLoadable(api.cfg, "hub-ver") { api.version() }
    LoadableContent(apps) { list ->
        LazyColumn(contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 40.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                val issues = att.data.orEmpty()
                val bad = issues.count { it.level == "bad" }
                Panel(Modifier.fillMaxWidth(), tint = if (bad > 0) Bad else if (issues.isNotEmpty()) Warn else Good) {
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(if (issues.isEmpty()) Icons.Filled.CheckCircle else Icons.Filled.Warning, null, tint = if (bad > 0) Bad else if (issues.isNotEmpty()) Warn else Good, modifier = Modifier.size(34.dp))
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(if (issues.isEmpty()) "Everything looks good" else "${issues.size} thing${if (issues.size == 1) "" else "s"} need attention",
                                style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Text("${api.cfg.type.label} ${ver.data.orEmpty()} · ${list.size} apps", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
            items(att.data.orEmpty()) { a ->
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background((if (a.level == "bad") Bad else Warn).copy(alpha = 0.14f)).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(if (a.level == "bad") Icons.Filled.Error else Icons.Filled.Warning, null, tint = if (a.level == "bad") Bad else Warn, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(a.text, style = MaterialTheme.typography.bodySmall)
                }
            }
            item { SectionTitle("Apps") }
            items(list, key = { it.id }) { a ->
                val ok = rememberLoadable(api.cfg, "hub-ok-" + a.id, autoRefreshMs = 60000) { api.appOk(a.id) }
                Panel(Modifier.fillMaxWidth(), tint = if (ok.data == false) Bad else Good) {
                    Column(Modifier.padding(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            PulseDot(when (ok.data) { true -> Good; false -> Bad; null -> Color.Gray }, pulsing = ok.data == true)
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(a.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                Text(a.type + if (a.managed) " · built in" else "", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            a.uptime?.let { Pill("%.1f%% up".format(it), if (it >= 99) Good else if (it >= 95) Warn else Bad) }
                        }
                        if (a.bars.any { it != null }) {
                            Spacer(Modifier.height(8.dp))
                            Row(Modifier.fillMaxWidth().height(12.dp), horizontalArrangement = Arrangement.spacedBy(1.dp)) {
                                a.bars.takeLast(48).forEach { b ->
                                    Box(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(2.dp)).background(
                                        when { b == null -> MaterialTheme.colorScheme.surfaceVariant; b >= 0.99 -> Good; b >= 0.5 -> Warn; else -> Bad }))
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
private fun GoatStack(api: HubApi) {
    val l = rememberLoadable(api.cfg, "goat-status", com.arrmada360.app.api.HubTwoStep.signedInVersion, autoRefreshMs = 30000) { api.goatStatus() }
    val run = rememberRunner()
    var confirm by remember { mutableStateOf<GoatEngine?>(null) }
    LoadableContent(l) { st ->
        LazyColumn(contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 40.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                val on = st.vpnState.lowercase() in setOf("up", "on", "connected", "ok", "running")
                Panel(Modifier.fillMaxWidth(), tint = if (on) Good else if (st.vpnState == "off") Accent else Bad) {
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(if (on) Icons.Filled.VpnLock else Icons.Filled.VpnKeyOff, null, tint = if (on) Good else Warn, modifier = Modifier.size(32.dp))
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text("VPN: ${st.vpnState}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            if (st.vpnInfo.isNotEmpty()) Text(st.vpnInfo, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("Only the download apps go through the VPN", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
            if (st.updates.isNotEmpty()) item {
                Panel(Modifier.fillMaxWidth(), tint = Accent2) {
                    Column(Modifier.padding(12.dp)) {
                        Text("App updates", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        st.updates.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall) }
                    }
                }
            }
            item { SectionTitle("Built-in apps") }
            items(st.engines, key = { it.key }) { e ->
                Panel(Modifier.fillMaxWidth(), tint = if (e.stopped) Color.Gray else if (e.ok == false) Bad else Good) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        StatusDot(if (e.stopped) Color.Gray else when (e.ok) { true -> Good; false -> Bad; null -> Warn })
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(e.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            Text(listOf(e.version, if (e.stopped) "stopped" else if (e.ok == false) "not answering" else "running").filter { it.isNotEmpty() }.joinToString(" · "),
                                style = MaterialTheme.typography.labelSmall, color = if (e.ok == false) Bad else MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        TextButton(onClick = { confirm = e }) { Icon(Icons.Filled.RestartAlt, null); Text(" Restart") }
                    }
                }
            }
        }
    }
    confirm?.let { e ->
        AlertDialog(
            onDismissRequest = { confirm = null }, title = { Text("Restart ${e.name}?") },
            text = { Text("It will be unavailable for a few seconds while it starts again.") },
            confirmButton = { TextButton(onClick = { confirm = null; run("Restarting ${e.name}", { l.load(true) }) { api.restart(e.key) } }) { Text("Restart") } },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("Cancel") } },
        )
    }
}

private val tFmt = DateTimeFormatter.ofPattern("d MMM HH:mm:ss")

@Composable
private fun GoatLogs(api: HubApi) {
    val sources = rememberLoadable(api.cfg, "goat-logsrc", com.arrmada360.app.api.HubTwoStep.signedInVersion) { listOf("all" to "All apps") + api.logSources() }
    var src by rememberSaveable { mutableIntStateOf(0) }
    var errors by rememberSaveable { mutableStateOf(false) }
    var q by rememberSaveable { mutableStateOf("") }
    var submitted by rememberSaveable { mutableStateOf("") }
    LoadableContent(sources) { srcs ->
        val id = srcs.getOrNull(src)?.first ?: "all"
        val l = rememberLoadable(api.cfg, "goat-logs", id, errors, submitted, autoRefreshMs = 15000) { api.logs(id, errors, submitted) }
        Column {
            ChipRow(srcs.map { it.second }, src, { src = it }, Modifier.padding(top = 6.dp))
            Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(q, { q = it }, singleLine = true, placeholder = { Text("Search logs") }, modifier = Modifier.weight(1f),
                    keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSearch = { submitted = q }),
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Search))
                Spacer(Modifier.width(8.dp))
                FilterChip(errors, { errors = !errors }, label = { Text("Problems") })
            }
            LoadableContent(l, empty = { it.isEmpty() }, emptyText = "No log lines") { lines ->
                SelectionContainer {
                    LazyColumn(Modifier.fillMaxSize().padding(8.dp).clip(RoundedCornerShape(14.dp)).background(Color(0xFF0B0D12)), contentPadding = PaddingValues(8.dp), reverseLayout = true) {
                        items(lines.reversed()) { ln ->
                            val c = when (ln.level) { "error" -> Color(0xFFFF7A7A); "warn" -> Color(0xFFFFC857); else -> Color(0xFFD7DCE5) }
                            Text(
                                (if (ln.t > 0) Instant.ofEpochMilli(ln.t).atZone(ZoneId.systemDefault()).format(tFmt) + "  " else "") +
                                    (if (ln.src.isNotEmpty()) "[${ln.src}] " else "") + ln.msg,
                                color = c, fontFamily = FontFamily.Monospace, fontSize = 11.sp, lineHeight = 15.sp, modifier = Modifier.padding(vertical = 1.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HubActivity(api: HubApi) {
    val run = rememberRunner()
    val sess = rememberLoadable(api.cfg, "hub-sess", com.arrmada360.app.api.HubTwoStep.signedInVersion) { api.sessions() }
    val audit = rememberLoadable(api.cfg, "hub-audit", com.arrmada360.app.api.HubTwoStep.signedInVersion) { api.audit() }
    LazyColumn(contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 40.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        item { SectionTitle("Signed-in devices") }
        val s = sess.data
        if (s == null) item { Text(sess.error ?: "Loading…", style = MaterialTheme.typography.bodySmall, color = if (sess.error != null) Bad else MaterialTheme.colorScheme.onSurfaceVariant) }
        else items(s, key = { "s" + it.id }) { d ->
            Panel(Modifier.fillMaxWidth(), tint = if (d.current) Good else Accent) {
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Devices, null, tint = Accent); Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text("${d.user} · ${d.device}", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${d.ip} · last seen ${if (d.seen > 0) Instant.ofEpochMilli(d.seen).atZone(ZoneId.systemDefault()).format(tFmt) else "?"}" + if (d.current) " · this app" else "",
                            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (!d.current) TextButton(onClick = { run("Signed out", { sess.load(true) }) { api.signOut(d.id) } }) { Text("Sign out", color = Bad) }
                }
            }
        }
        item { SectionTitle("Activity log") }
        val a = audit.data
        if (a == null) item { Text(audit.error ?: "Loading…", style = MaterialTheme.typography.bodySmall) }
        else items(a.take(150)) { e ->
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                Text(Instant.ofEpochMilli(e.at).atZone(ZoneId.systemDefault()).format(tFmt), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(110.dp))
                Column(Modifier.weight(1f)) {
                    Text("${e.user}: ${e.action}", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold)
                    if (e.detail.isNotEmpty()) Text(e.detail, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
fun CrossSeedScreen(cfg: ServiceConfig, nav: Navigator, isRoot: Boolean, back: () -> Unit) {
    AppScaffold(title = cfg.display(), isRoot = isRoot, onBack = back, badge = cfg.type, badgeName = cfg.name) { pad ->
        Box(Modifier.padding(pad)) {
            GenericServerTab(cfg, nav) {
                item {
                    Panel(Modifier.fillMaxWidth().padding(12.dp), tint = Accent2) {
                        Column(Modifier.padding(14.dp)) {
                            Text("How to use it", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            Text("Open Dashboard → Server → Trackers, expand a tracker and tap the split-arrow button next to a finished torrent. cross-seed then looks for the same release on your other trackers and adds matches to your client.",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            TextButton(onClick = { nav.push(Route.Trackers) }) { Text("Open Trackers →") }
                        }
                    }
                }
            }
        }
    }
}
