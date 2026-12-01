package ir.miaad.optionheatmap.core.network

import ir.miaad.optionheatmap.core.monitor.ClientTypeInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** ClientType endpoint used only by SmartMoneyEngine. No response cache is kept. */
class ClientTypeApi {
    suspend fun getClientType(insCode: String): ClientTypeInfo = withContext(Dispatchers.IO) {
        val url = URL("https://cdn.tsetmc.com/api/ClientType/GetClientType/$insCode/1/0")
        val connection = url.openConnection() as HttpURLConnection
        connection.requestMethod = "GET"
        connection.connectTimeout = 6_000
        connection.readTimeout = 6_000
        connection.setRequestProperty("Accept", "application/json")
        connection.setRequestProperty("User-Agent", "Mozilla/5.0 OptionHeatmap Android")
        try {
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (status !in 200..299) throw IOException("TSETMC ClientType HTTP $status: ${body.take(160)}")
            if (body.isBlank()) throw IOException("پاسخ ClientType خالی است")
            val root = JSONObject(body)
            val data = root.optJSONObject("clientType") ?: root
            fun number(vararg keys: String): Double {
                for (key in keys) {
                    if (!data.has(key) || data.isNull(key)) continue
                    val value = data.optDouble(key, Double.NaN)
                    if (value.isFinite()) return value
                }
                return 0.0
            }
            ClientTypeInfo(
                buyI = number("buy_I_Volume", "Buy_I_Volume"),
                sellI = number("sell_I_Volume", "Sell_I_Volume"),
                buyN = number("buy_N_Volume", "Buy_N_Volume"),
                sellN = number("sell_N_Volume", "Sell_N_Volume"),
                buyICount = number("buy_CountI", "Buy_CountI"),
                sellICount = number("sell_CountI", "Sell_CountI")
            )
        } finally {
            connection.disconnect()
        }
    }
}
