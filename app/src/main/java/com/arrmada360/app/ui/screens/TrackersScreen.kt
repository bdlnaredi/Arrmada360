package com.arrmada360.app.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.arrmada360.app.api.DlItem
import com.arrmada360.app.api.DownloadClients
import com.arrmada360.app.data.ConfigStore
import com.arrmada360.app.data.ServiceConfig
import com.arrmada360.app.data.ServiceType
import com.arrmada360.app.notify.SeedRules
import com.arrmada360.app.ui.*
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import org.json.JSONObject

/** Per-tracker seeding rule: seed until ratio OR hours, whichever comes first. Stored per tracker host. */
data class HnrRule(val ratio: Double, val hours: Int)

object HnrRules {
    val default = HnrRule(1.0, 72)
    fun get(host: String): HnrRule {
        val o = try { JSONObject(ConfigStore.getString("hnrRules").ifEmpty { "{}" }) } catch (e: Exception) { JSONObject() }
        val r = o.optJSONObject(host) ?: o.optJSONObject("*") ?: return default
        return HnrRule(r.optDouble("ratio", default.ratio), r.optInt("hours", default.hours))
    }
    fun set(host: String, rule: HnrRule) {
        val o = try { JSONObject(ConfigStore.getString("hnrRules").ifEmpty { "{}" }) } catch (e: Exception) { JSONObject() }
        o.put(host, JSONObject().put("ratio", rule.ratio).put("hours", rule.hours))
        ConfigStore.putString("hnrRules", o.toString())
    }
    /** Finished but not yet seeded enough. */
    fun atRisk(d: DlItem, r: HnrRule): Boolean {
        if (!d.done) return false
        val ratioOk = d.ratio >= r.ratio
        val timeOk = d.seedTime >= 0 && d.seedTime >= r.hours * 3600L
        return !ratioOk && !timeOk
    }
}

private data class TRow(val cfg: ServiceConfig, val item: DlItem)

@Composable
fun TrackersScreen(nav: Navigator, back: () -> Unit) {
    val run = rememberRunner()
    var ver by remember { mutableIntStateOf(0) }
    val l = rememberLoadable("trackers", ver) {
        coroutineScope {
            ConfigStore.services.filter { it.type in SeedRules.torrentTypes }.map { c ->
                async { try { DownloadClients.of(c)?.snapshot()?.items?.map { TRow(c, it) } ?: emptyList() } catch (e: Exception) { emptyList() } }
            }.awaitAll().flatten()
        }
    }
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    var editing by remember { mutableStateOf<String?>(null) }
    AppScaffold(title = "Trackers", isRoot = false, onBack = back) { pad ->
        LoadableContent(l, Modifier.padding(pad), empty = { it.isEmpty() }, emptyText = "No torrents found in your torrent clients") { rows ->
            val byTracker = rows.groupBy { it.item.tracker.ifEmpty { "Unknown tracker" } }
                .toList().sortedByDescending { (_, v) -> v.sumOf { it.item.uploaded.coerceAtLeast(0) } }
            val risky = rows.filter { HnrRules.atRisk(it.item, HnrRules.get(it.item.tracker)) }
            val pausedRisky = risky.filter { it.item.paused }
            LazyColumn(contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 40.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        StatTile("Trackers", "${byTracker.size}", Accent, Modifier.weight(1f))
                        StatTile("Uploaded", humanBytes(rows.sumOf { it.item.uploaded.coerceAtLeast(0) }), Good, Modifier.weight(1f))
                        StatTile("H&R risk", "${risky.size}", if (risky.isEmpty()) Good else Bad, Modifier.weight(1f))
                    }
                }
                if (pausedRisky.isNotEmpty()) item {
                    Panel(Modifier.fillMaxWidth(), tint = Bad) {
                        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.Warning, null, tint = Bad); Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text("${pausedRisky.size} paused torrent${if (pausedRisky.size == 1) "" else "s"} haven't finished seeding", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                                Text("Paused torrents can earn hit-and-runs. Resume them until they meet the tracker's rule.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Button(onClick = {
                                run("Resumed ${pausedRisky.size}", { ver++ }) { pausedRisky.groupBy { it.cfg }.forEach { (c, l2) -> DownloadClients.of(c)?.resume(l2.map { it.item.id }) } }
                            }) { Text("Resume") }
                        }
                    }
                }
                item {
                    Text("Totals cover the torrents still in your clients, not your whole account on each tracker. Seeding rules are yours to set per tracker – check each tracker's own rules page.",
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                items(byTracker, key = { it.first }) { (host, list) ->
                    val rule = HnrRules.get(host)
                    val up = list.sumOf { it.item.uploaded.coerceAtLeast(0) }
                    val down = list.sumOf { it.item.downloaded.coerceAtLeast(0) }
                    val atRisk = list.filter { HnrRules.atRisk(it.item, rule) }
                    val expanded = open == host
                    Panel(Modifier.fillMaxWidth(), tint = if (atRisk.isNotEmpty()) Warn else Good, onClick = { open = if (expanded) null else host }) {
                        Column(Modifier.padding(14.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(host, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                    Text("${list.size} torrents · ${list.count { it.item.done && !it.item.paused }} seeding", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                val ratio = if (down > 0) up.toDouble() / down else null
                                Column(horizontalAlignment = Alignment.End) {
                                    Text(ratio?.let { "%.2f".format(it) } ?: "∞", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Black,
                                        color = if ((ratio ?: 9.0) >= 1.0) Good else Warn)
                                    Text("ratio", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 8.dp)) {
                                Pill("↑ ${humanBytes(up)}", Good)
                                Pill("↓ ${humanBytes(down)}", Accent)
                                Pill(if (atRisk.isEmpty()) "No H&R risk" else "${atRisk.size} at risk", if (atRisk.isEmpty()) Good else Bad)
                            }
                            Row(Modifier.padding(top = 6.dp).clickable { editing = host }, verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Filled.Rule, null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(" Rule: seed to ratio %.1f or %d h · tap to change".format(rule.ratio, rule.hours), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            if (expanded) {
                                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                                val shown = (atRisk + list.filter { it !in atRisk }.sortedByDescending { it.item.uploaded }).take(40)
                                shown.forEach { r ->
                                    val d = r.item
                                    val risk = r in atRisk
                                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                        StatusDot(if (risk) Bad else if (d.done) Good else Accent, 8.dp)
                                        Spacer(Modifier.width(8.dp))
                                        Column(Modifier.weight(1f)) {
                                            Text(d.name, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            val seeded = if (d.seedTime >= 0) "${d.seedTime / 3600}h seeded" else ""
                                            Text(listOf("ratio %.2f".format(d.ratio.coerceAtLeast(0.0)), seeded, d.state, r.cfg.name).filter { it.isNotEmpty() }.joinToString(" · "),
                                                style = MaterialTheme.typography.labelSmall, color = if (risk) Bad else MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                                        }
                                        CrossSeedButton(d)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    editing?.let { host ->
        val cur = HnrRules.get(host)
        var ratio by remember { mutableStateOf(cur.ratio.toString()) }
        var hours by remember { mutableStateOf(cur.hours.toString()) }
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text("Seeding rule for $host") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("A finished torrent is safe once it reaches this ratio OR has seeded this long.", style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(ratio, { ratio = it.filter { c -> c.isDigit() || c == '.' }.take(5) }, label = { Text("Ratio") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                    OutlinedTextField(hours, { hours = it.filter { c -> c.isDigit() }.take(5) }, label = { Text("Hours of seeding") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                    Text("e.g. 72 h = 3 days, 336 h = 14 days", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    HnrRules.set(host, HnrRule(ratio.toDoubleOrNull() ?: cur.ratio, hours.toIntOrNull() ?: cur.hours)); editing = null; ver++
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { editing = null }) { Text("Cancel") } },
        )
    }
}

/** Asks cross-seed (through GoatMediaStackarr, or a stand-alone cross-seed) to look for this torrent on your other trackers. */
@Composable
fun CrossSeedButton(d: DlItem) {
    val target = ConfigStore.services.firstOrNull { it.type == ServiceType.GOAT } ?: ConfigStore.services.firstOrNull { it.type == ServiceType.CROSS_SEED }
    if (target == null || !d.done || d.id.length < 32) return
    val run = rememberRunner()
    IconButton(onClick = {
        run("cross-seed is searching your other trackers") {
            if (target.type == ServiceType.GOAT) com.arrmada360.app.api.HubApi(target).crossSeed(d.id, d.name)
            else com.arrmada360.app.api.CrossSeedApi(target).search(d.id)
        }
    }) { Icon(Icons.Filled.CallSplit, "Cross-seed search", tint = Accent2) }
}
