package com.example.worldmap

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** Сервис ответил кодом ошибки (например, 403 — ключ не принят, 429 — исчерпан лимит). */
class ApiException(val code: Int) : IOException("HTTP $code")

/** HTTPS-запросы к веб-API Google. Вызывать только из фонового потока. */
object GoogleClient {
    private const val TIMEOUT_MS = 15_000

    /** body == null — запрос GET, иначе POST с JSON. */
    @Throws(IOException::class)
    fun request(url: String, body: String? = null, fieldMask: String? = null): String {
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = TIMEOUT_MS
            connection.readTimeout = TIMEOUT_MS
            connection.setRequestProperty("X-Goog-Api-Key", ApiKeys.GOOGLE_MAPS)
            if (fieldMask != null) connection.setRequestProperty("X-Goog-FieldMask", fieldMask)
            if (body != null) {
                connection.requestMethod = "POST"
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json")
                connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
            val code = connection.responseCode
            if (code !in 200..299) throw ApiException(code)
            return connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }
}
