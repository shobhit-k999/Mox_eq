package dev.mox.eq.core

import dev.mox.eq.BuildConfig
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** Reads releases and developer messages of this app's public GitHub repository. Nothing is sent. */
object Online {
    class Release(val version: String, val notes: String, val link: String)
    class Message(val date: String, val title: String, val text: String)

    val configured: Boolean get() = BuildConfig.REPO_ID.isNotEmpty()

    fun isNewer(remote: String, local: String): Boolean {
        fun parts(v: String) = v.trim().removePrefix("v").split('.').map { it.takeWhile(Char::isDigit).toIntOrNull() ?: 0 }
        val a = parts(remote); val b = parts(local)
        for (i in 0 until maxOf(a.size, b.size)) {
            val d = a.getOrElse(i) { 0 } - b.getOrElse(i) { 0 }
            if (d != 0) return d > 0
        }
        return false
    }

    /** Null when the address does not exist, for example before the first release. Blocking. */
    private fun get(path: String, accept: String = "application/vnd.github+json"): String? {
        val c = URL("https://api.github.com/repositories/${BuildConfig.REPO_ID}/$path").openConnection() as HttpURLConnection
        c.connectTimeout = 8000; c.readTimeout = 8000
        c.setRequestProperty("User-Agent", "MOX-EQ")
        c.setRequestProperty("Accept", accept)
        try {
            if (c.responseCode == 404) return null
            check(c.responseCode == 200) { "HTTP ${c.responseCode}" }
            return c.inputStream.bufferedReader().use { r ->
                val out = StringBuilder(); val buf = CharArray(4096)
                while (true) { val n = r.read(buf); if (n < 0) break; out.append(buf, 0, n); check(out.length <= 200_000) { "reply too large" } }
                out.toString()
            }
        } finally { c.disconnect() }
    }

    fun latest(): Release? {
        val o = JSONObject(get("releases/latest") ?: return null)
        var link = o.optString("html_url")
        val files = o.optJSONArray("assets") ?: JSONArray()
        for (i in 0 until files.length()) {
            val f = files.getJSONObject(i)
            if (f.optString("name").endsWith(".apk")) { link = f.optString("browser_download_url"); break }
        }
        return Release(o.optString("tag_name"), o.optString("body").take(2000), link)
    }

    fun messages(): List<Message> {
        val a = JSONArray(get("contents/messages.json", "application/vnd.github.raw+json") ?: return emptyList())
        return (0 until minOf(a.length(), 30)).map { i ->
            val o = a.getJSONObject(i)
            Message(o.optString("date"), o.optString("title"), o.optString("text").take(2000))
        }
    }
}
