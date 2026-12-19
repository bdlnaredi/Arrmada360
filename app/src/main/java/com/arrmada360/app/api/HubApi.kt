package com.arrmada360.app.api

import com.arrmada360.app.data.ServiceConfig
import com.arrmada360.app.net.ApiException
import com.arrmada360.app.net.Http
import com.arrmada360.app.net.arr
import com.arrmada360.app.net.bool
import com.arrmada360.app.net.dbl
import com.arrmada360.app.net.int
import com.arrmada360.app.net.jsonBody
import com.arrmada360.app.net.long
import com.arrmada360.app.net.obj
import com.arrmada360.app.net.objects
import com.arrmada360.app.net.str
import okhttp3.Request
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

data class HubApp(val id: String, val type: String, val name: String, val url: String, val managed: Boolean, val uptime: Double?, val bars: List<Double?>)
data class HubAttention(val level: String, val text: String)
data class HubSession(val id: String, val user: String, val device: String, val ip: String, val seen: Long, val current: Boolean)
data class HubAudit(val at: Long, val user: String, val action: String, val detail: String)
data class GoatEngine(val key: String, val name: String, val version: String, val ok: Boolean?, val stopped: Boolean)
data class GoatStatus(val vpnState: String, val vpnInfo: String, val engines: List<GoatEngine>, val updates: List<String>)
data class HubLogLine(val t: Long, val level: String, val src: String, val msg: String)

/** Waiting for the 6-digit code from the user's authenticator app (shown as a dialog over the whole app). */
object HubTwoStep {
    var pending by androidx.compose.runtime.mutableStateOf<Pair<ServiceConfig, String>?>(null)
    /** Bumped after a successful code so open screens reload. */
    var signedInVersion by androidx.compose.runtime.mutableIntStateOf(0)
}

class TwoStepNeeded(val service: String) : Exception("Enter the two-step code from your authenticator app to sign in to $service")

/** MediaHub and GoatMediaStackarr (same server underneath): signs in with name + password (+ two-step code) and keeps the session. */
class HubApi(val cfg: ServiceConfig) {
    private val client = Http.client(cfg.trustAllCerts)
    companion object { private val cookies = ConcurrentHashMap<String, String>() }

    private fun savedSid(): String? = cookies[cfg.id] ?: com.arrmada360.app.data.ConfigStore.getSecret("hubSid_" + cfg.id).takeIf { it.startsWith("sid=") }?.also { cookies[cfg.id] = it }
    private fun keepSid(sid: String) { cookies[cfg.id] = sid; com.arrmada360.app.data.ConfigStore.putSecret("hubSid_" + cfg.id, sid) }
    private fun dropSid() { cookies.remove(cfg.id); com.arrmada360.app.data.ConfigStore.putSecret("hubSid_" + cfg.id, "") }

    /** Second step: the code from the authenticator app (or a recovery code). */
    suspend fun finishTwoStep(ticket: String, code: String) {
        val req = Request.Builder().url("${cfg.baseUrl}/api/login/2fa")
            .post(JSONObject().put("ticket", ticket).put("code", code.trim()).toString().jsonBody()).build()
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            client.newCall(req).execute().use { r ->
                val text = r.body?.string().orEmpty()
                if (!r.isSuccessful) throw Exception(try { JSONObject(text).optString("error").ifEmpty { "Code not accepted" } } catch (e: Exception) { "Code not accepted" })
                val sid = r.headers("Set-Cookie").firstOrNull { it.startsWith("sid=") }?.substringBefore(';') ?: throw Exception("Signed in, but no session came back")
                keepSid(sid)
            }
        }
        HubTwoStep.pending = null
        HubTwoStep.signedInVersion++
    }

    private suspend fun signIn(): String {
        val body = JSONObject().put("name", cfg.username).put("password", cfg.password).toString()
        val req = Request.Builder().url("${cfg.baseUrl}/api/login").post(body.jsonBody()).build()
        return kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            client.newCall(req).execute().use { r ->
                val text = r.body?.string().orEmpty()
                if (!r.isSuccessful) throw ApiException(r.code, text)
                val o = JSONObject(text.ifEmpty { "{}" })
                if (o.optBoolean("twofa")) {
                    HubTwoStep.pending = cfg to o.optString("ticket")
                    throw TwoStepNeeded(cfg.name)
                }
                val sid = r.headers("Set-Cookie").firstOrNull { it.startsWith("sid=") }?.substringBefore(';') ?: throw Exception("Signed in, but no session came back")
                keepSid(sid)
                sid
            }
        }
    }

    private suspend fun call(path: String, method: String = "GET", body: JSONObject? = null, retry: Boolean = true): String {
        val sid = savedSid() ?: signIn()
        val b = Request.Builder().url("${cfg.baseUrl}$path").header("Cookie", sid)
        when (method) { "POST" -> b.post((body ?: JSONObject()).toString().jsonBody()); "PUT" -> b.put((body ?: JSONObject()).toString().jsonBody()) }
        return try { Http.exec(client, b.build()) } catch (e: ApiException) {
            if (e.code == 401 && retry) { dropSid(); call(path, method, body, false) }
            else if (e.code == 403) throw Exception("This account isn't an admin on ${cfg.name}")
            else throw e
        }
    }

    suspend fun status(): String {
        val me = JSONObject(call("/api/me"))
        val u = me.obj("user") ?: throw Exception("Sign-in failed")
        return "${cfg.type.label} ${me.str("version")} · signed in as ${u.str("name")}"
    }

    suspend fun version(): String = JSONObject(call("/api/me")).str("version")

    suspend fun apps(): List<HubApp> {
        val svc = JSONArray(call("/api/services")).objects()
        val up = try { JSONObject(call("/api/uptime")) } catch (e: Exception) { JSONObject() }
        return svc.map { s ->
            val u = up.optJSONObject(s.str("id"))
            HubApp(s.str("id"), s.str("type"), s.str("name"), s.str("url"), s.bool("managed"),
                u?.optDouble("pct")?.takeIf { !it.isNaN() },
                u?.optJSONArray("bars")?.let { a -> (0 until a.length()).map { if (a.isNull(it)) null else a.optDouble(it) } } ?: emptyList())
        }
    }

    suspend fun appOk(id: String): Boolean = try { JSONObject(call("/api/status/$id")).optBoolean("ok") } catch (e: Exception) { false }

    suspend fun attention(): List<HubAttention> = JSONArray(call("/api/attention")).objects().map { HubAttention(it.str("level"), it.str("text")) }

    suspend fun sessions(): List<HubSession> = JSONArray(call("/api/sessions?all=1")).objects().map {
        HubSession(it.str("id"), it.str("user"), it.str("device"), it.str("ip"), it.long("seen"), it.bool("current"))
    }

    suspend fun signOut(sessionId: String) { call("/api/sessions/revoke", "POST", JSONObject().put("id", sessionId)) }

    suspend fun audit(): List<HubAudit> = JSONArray(call("/api/audit")).objects().map { HubAudit(it.long("at"), it.str("user"), it.str("action"), it.str("detail")) }

    // ---------------- GoatMediaStackarr only ----------------
    suspend fun goatStatus(): GoatStatus {
        val o = JSONObject(call("/api/goat/status"))
        val v = o.obj("vpn") ?: JSONObject()
        val info = listOf("ip", "publicIp", "region", "country", "server", "port").mapNotNull { k -> v.optString(k).takeIf { it.isNotEmpty() && it != "null" }?.let { "$k: $it" } }.joinToString(" · ")
        return GoatStatus(
            vpnState = if (!v.optBoolean("enabled", true) && v.str("state").isEmpty()) "off" else v.str("state").ifEmpty { if (v.optBoolean("enabled")) "on" else "off" },
            vpnInfo = info,
            engines = o.arr("engines").objects().map { GoatEngine(it.str("key"), it.str("name"), it.str("version"), if (it.isNull("ok") || !it.has("ok")) null else it.optBoolean("ok"), it.bool("stopped")) },
            updates = o.arr("appUpdates").objects().map { u -> listOf(u.str("name"), u.str("app"), u.str("version"), u.str("to")).filter { it.isNotEmpty() }.joinToString(" ") }.filter { it.isNotBlank() },
        )
    }

    suspend fun restart(engineKey: String) { call("/api/goat/restart", "POST", JSONObject().put("engine", engineKey)) }

    suspend fun crossSeed(hash: String, name: String) { call("/api/crossseed/search", "POST", JSONObject().put("hash", hash).put("name", name)) }

    suspend fun logSources(): List<Pair<String, String>> = JSONObject(call("/api/logs/sources")).arr("sources").objects().map { it.str("id") to it.str("name") }

    suspend fun logs(src: String, errorsOnly: Boolean, q: String): List<HubLogLine> {
        val params = buildString {
            append("/api/logs?src=").append(java.net.URLEncoder.encode(src, "UTF-8")).append("&lines=400")
            if (errorsOnly) append("&level=error,warn")
            if (q.isNotBlank()) append("&q=").append(java.net.URLEncoder.encode(q, "UTF-8"))
        }
        return JSONObject(call(params)).arr("lines").objects().map { HubLogLine(it.long("t"), it.str("level"), it.str("src").ifEmpty { it.str("app") }, it.str("msg")) }
    }
}

/** A stand-alone cross-seed daemon (v6+). */
class CrossSeedApi(val cfg: ServiceConfig) {
    private val client = Http.client(cfg.trustAllCerts)
    suspend fun status(): String {
        Http.exec(client, Request.Builder().url("${cfg.baseUrl}/api/ping").header("X-Api-Key", cfg.apiKey).build())
        return "cross-seed is running"
    }
    suspend fun search(infoHash: String) {
        val body = okhttp3.FormBody.Builder().add("infoHash", infoHash).build()
        Http.exec(client, Request.Builder().url("${cfg.baseUrl}/api/webhook").header("X-Api-Key", cfg.apiKey).post(body).build())
    }
}

@Suppress("unused") private fun keep(o: JSONObject) = o.dbl("x") + o.int("x")
