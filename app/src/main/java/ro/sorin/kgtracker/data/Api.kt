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

sealed class DumpResult {
    data class Ok(val json: String) : DumpResult()
    data class Err(val messageRo: String) : DumpResult()
}

object Api {
    private const val BASE_URL =
        "https://vknrcdiizjhthvcfzghi.supabase.co/rest/v1/rpc/"

    /** Raw RPC outcome: response body, or a Romanian error message. */
    private sealed class Rpc {
        data class Body(val text: String) : Rpc()
        data class Err(val messageRo: String) : Rpc()
    }

    /** Blocking call — run on a background dispatcher/thread. */
    private fun rpc(context: Context, function: String, body: JSONObject): Rpc {
        val key = Prefs.publishableKey(context)
        val code = Prefs.rpcCode(context)
        if (key.isBlank() || code.isBlank())
            return Rpc.Err("Deschide aplicația și introdu cheia + codul.")
        if (key.startsWith("sb_secret_"))
            return Rpc.Err("Cheia secretă nu e acceptată. Folosește cheia publishable.")
        return try {
            body.put("p_cod", code)
            val conn = (URL(BASE_URL + function).openConnection() as HttpURLConnection).apply {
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
                    Rpc.Err("Cheie respinsă de Supabase (HTTP $status).")
                status !in 200..299 ->
                    // e.g. 404 while widget_dump does not exist yet: the
                    // caller falls back to widget_dashboard.
                    Rpc.Err("Supabase a răspuns HTTP $status.")
                text.trim() == "null" || text.isBlank() ->
                    Rpc.Err("Cod RPC greșit (răspuns null).")
                else -> Rpc.Body(text)
            }
        } catch (e: Exception) {
            Rpc.Err("Fără conexiune la Supabase (${e.javaClass.simpleName}).")
        }
    }

    /**
     * v2.6 primary path: 45-day raw dump, aggregation client-side.
     * Blocking — background thread.
     */
    fun fetchDump(context: Context): DumpResult =
        when (val r = rpc(context, "widget_dump", JSONObject())) {
            is Rpc.Err -> DumpResult.Err(r.messageRo)
            is Rpc.Body ->
                if (parseDump(r.text) != null) DumpResult.Ok(r.text)
                else DumpResult.Err("Răspuns neașteptat de la Supabase (dump).")
        }

    /**
     * v2.11: istoricul complet, un rând pe zi, pentru vederea „tot”.
     * null la orice eroare (și cât timp funcția nu există în Supabase):
     * pagina arată atunci doar cele 45 de zile din dump.
     * Blocking — background thread.
     */
    fun fetchIstoric(context: Context): String? =
        (rpc(context, "widget_istoric", JSONObject()) as? Rpc.Body)
            ?.text?.takeIf { isIstoric(it) }

    /**
     * Fallback path: per-day summary computed in SQL. Used while
     * widget_dump does not exist yet, or if it fails for any reason.
     * Blocking — background thread.
     */
    fun fetch(context: Context, date: LocalDate?): FetchResult {
        val body = JSONObject()
        if (date != null) body.put("p_data", date.toString())
        return when (val r = rpc(context, "widget_dashboard", body)) {
            is Rpc.Err -> FetchResult.Err(r.messageRo)
            is Rpc.Body -> {
                val dashboard = parseDashboard(r.text)
                    ?: return FetchResult.Err("Răspuns neașteptat de la Supabase.")
                FetchResult.Ok(r.text, dashboard)
            }
        }
    }
}
