package pt.rasto.app.data

import android.content.Context
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import pt.rasto.app.R
import pt.rasto.app.Strings

class ApiError(val code: Int, val body: String) : IOException("HTTP $code")

val json = Json {
    ignoreUnknownKeys = true
    encodeDefaults = false
}

operator fun JsonElement?.get(key: String): JsonElement? = (this as? JsonObject)?.let { it[key] }

val JsonElement?.str: String?
    get() = (this as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content?.trim()?.ifEmpty { null }
val JsonElement?.num: Double?
    get() = str?.toDoubleOrNull()
val JsonElement?.list: List<JsonElement>
    get() = (this as? JsonArray) ?: emptyList()

object Http {
    internal var client = OkHttpClient.Builder().callTimeout(45, TimeUnit.SECONDS).build()

    fun init(context: Context) {
        client =
            client
                .newBuilder()
                .cache(Cache(File(context.cacheDir, "http"), 30L * 1024 * 1024))
                .build()
    }

    suspend fun text(
        url: String,
        headers: Map<String, String> = emptyMap(),
        body: String? = null,
    ): String {
        val request =
            Request.Builder()
                .url(url)
                .header("User-Agent", "Rasto/0.1 (Android)")
                .apply { headers.forEach { (k, v) -> header(k, v) } }
                .apply {
                    if (body != null) post(body.toRequestBody("application/json".toMediaType()))
                }
                .build()
        val response = suspendCancellableCoroutine { cont ->
            val call = client.newCall(request)
            cont.invokeOnCancellation { call.cancel() }
            call.enqueue(
                object : Callback {
                    override fun onFailure(call: Call, e: IOException) {
                        if (!cont.isCancelled) cont.resumeWithException(e)
                    }

                    override fun onResponse(call: Call, response: Response) =
                        cont.resume(response) { _, r, _ -> r.close() }
                }
            )
        }
        return withContext(Dispatchers.IO) {
            response.use {
                val t = it.body.string()
                if (it.isSuccessful) t else throw ApiError(it.code, t)
            }
        }
    }

    suspend fun json(
        url: String,
        headers: Map<String, String> = emptyMap(),
        body: String? = null,
    ): JsonElement {
        val t = text(url, headers, body)
        return withContext(Dispatchers.Default) {
            if (t.isBlank()) JsonNull else Json.parseToJsonElement(t)
        }
    }
}

/** A short explanation of a failure, to show to the person using the app. */
fun Throwable.friendly(source: String): String =
    when (this) {
        is ApiError ->
            when (code) {
                401,
                403 -> Strings[R.string.error_access, source]
                404,
                204 -> Strings[R.string.error_no_data, source]
                429 -> Strings[R.string.error_limit, source]
                in 500..599 -> Strings[R.string.error_server, source, code]
                else -> Strings[R.string.error_code, source, code]
            }
        is IOException -> Strings[R.string.error_offline, source]
        else -> Strings[R.string.error_unexpected, source]
    }
