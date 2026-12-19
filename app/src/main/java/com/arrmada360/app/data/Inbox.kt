package com.arrmada360.app.data

import androidx.compose.runtime.mutableIntStateOf
import org.json.JSONArray
import org.json.JSONObject

data class InboxItem(val at: Long, val title: String, val text: String, val link: String?, val serviceId: String?)

/** Every notification Arrmada360 shows is also kept here, so nothing is lost after it's swiped away. */
object Inbox {
    private const val KEY = "inbox"
    private const val MAX = 200
    private val ver = mutableIntStateOf(0)

    @Synchronized
    fun add(title: String, text: String, link: String?, serviceId: String?) {
        val a = try { JSONArray(ConfigStore.getString(KEY).ifEmpty { "[]" }) } catch (e: Exception) { JSONArray() }
        val out = JSONArray().put(JSONObject().put("at", System.currentTimeMillis()).put("title", title).put("text", text)
            .put("link", link ?: "").put("svc", serviceId ?: ""))
        for (i in 0 until minOf(a.length(), MAX - 1)) out.put(a.optJSONObject(i))
        ConfigStore.putString(KEY, out.toString())
        ver.intValue++
    }

    fun items(): List<InboxItem> {
        ver.intValue
        val a = try { JSONArray(ConfigStore.getString(KEY).ifEmpty { "[]" }) } catch (e: Exception) { JSONArray() }
        return (0 until a.length()).mapNotNull { a.optJSONObject(it) }.map {
            InboxItem(it.optLong("at"), it.optString("title"), it.optString("text"), it.optString("link").ifEmpty { null }, it.optString("svc").ifEmpty { null })
        }
    }

    val unread: Int get() { ver.intValue; val seen = ConfigStore.getString("inboxSeen").toLongOrNull() ?: 0L; return items().count { it.at > seen } }
    fun markRead() { ConfigStore.putString("inboxSeen", System.currentTimeMillis().toString()); ver.intValue++ }
    fun clear() { ConfigStore.putString(KEY, "[]"); ver.intValue++ }
}
