package ro.sorin.kgtracker.data

import android.content.Context
import org.json.JSONObject
import java.io.BufferedReader
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate

sealed class FetchResult {
    data class Ok(val json: String, val dashboard: Dashboard) : FetchResult()
    data class Err(val messageRo: String) : FetchResult()
}

object Api {
    private const val RPC_URL =
        "https://vknrcdiizjhthvcfzghi.supabase.co/rest/v1/rpc/widget_dashboard"

    /** Blocking call — run on a background dispatcher/thread. */
    fun fetch(context: Context, date: LocalDate?): FetchResult {
        val key = Prefs.publishableKey(context)
        val code = Prefs.rpcCode(context)
        if (key.isBlank() || code.isBlank())
            return FetchResult.Err("Deschide aplicația și introdu cheia + codul.")
        if (key.startsWith("sb_secret_"))
            return FetchResult.Err("Cheia secretă nu e acceptată. Folosește cheia publishable.")
        return try {
            val body = JSONObject().put("p_cod", code)
            if (date != null) body.put("p_data", date.toString())
            val conn = (URL(RPC_URL).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 10_000
                readTimeout = 15_000
                doOutput = true
                setRequestProperty("apikey", key)
                setRequestProperty("Authorization", "Bearer $key")
                setRequestProperty("Content-Type", "application/json")
            }
            conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val status = conn.responseCode
            val stream = if (status in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader()?.use(BufferedReader::readText) ?: ""
            when {
                status == 401 || status == 403 ->
                    FetchResult.Err("Cheie respinsă de Supabase (HTTP $status).")
                status !in 200..299 ->
                    FetchResult.Err("Supabase a răspuns HTTP $status.")
                text.trim() == "null" || text.isBlank() ->
                    FetchResult.Err("Cod RPC greșit (răspuns null).")
                else -> {
                    val dashboard = parseDashboard(text)
                        ?: return FetchResult.Err("Răspuns neașteptat de la Supabase.")
                    FetchResult.Ok(text, dashboard)
                }
            }
        } catch (e: Exception) {
            FetchResult.Err("Fără conexiune la Supabase (${e.javaClass.simpleName}).")
        }
    }
}
