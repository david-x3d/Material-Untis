package dev.x3d.dayline.data.rpc

import dev.x3d.dayline.domain.PeriodException
import dev.x3d.dayline.domain.model.School
import java.io.IOException
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import okhttp3.Call
import okhttp3.Callback
import okhttp3.CookieJar
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response

class SchoolSearchClient(
    http: OkHttpClient,
    private val json: Json,
    private val endpoint: String = DEFAULT_ENDPOINT,
    private val fallback: String = "https://mobile.webuntis.com/ms/schoolquery2",
) {
    // Public directory requests must not send or replace the school session.
    private val directory = http.newBuilder()
        .cookieJar(CookieJar.NO_COOKIES)
        .callTimeout(8, TimeUnit.SECONDS)
        .build()

    suspend fun search(query: String): List<School> {
        val trimmed = query.trim()
        if (trimmed.length < 2) return emptyList()
        // Never forward pasted links (which may contain tokens) to the directory.
        if ("://" in trimmed) return listOfNotNull(schoolFromLink(trimmed))

        val body = JsonRpcRequest(
            id = UUID.randomUUID().toString(),
            method = "searchSchool",
            params = JsonArray(listOf(buildJsonObject { put("search", JsonPrimitive(trimmed)) })),
        )
        val request = Request.Builder()
            .url(endpoint)
            .post(json.encodeToString(JsonRpcRequest.serializer(), body).toRequestBody(JSON_MEDIA))
            .header("Accept", "application/json")
            .build()
        return try {
            lookup(request)
        } catch (_: PeriodException.Network) {
            lookup(request.newBuilder().url(fallback).build())
        }
    }

    private fun schoolFromLink(value: String): School? {
        val url = value.toHttpUrlOrNull() ?: return null
        if (!url.isHttps || !url.host.endsWith(".webuntis.com") || url.port != 443 ||
            url.username.isNotEmpty() || url.password.isNotEmpty()
        ) return null
        val login = url.queryParameter("school")?.trim()?.takeIf { it.isNotBlank() } ?: return null
        return School(displayName = login, loginName = login, host = url.host)
    }

    private suspend fun lookup(request: Request): List<School> = suspendCancellableCoroutine { result ->
        val call = directory.newCall(request)
        result.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                result.resumeWithException(PeriodException.Network(e))
            }

            override fun onResponse(call: Call, response: Response) {
                try {
                    result.resume(response.use { parse(it) })
                } catch (e: PeriodException) {
                    result.resumeWithException(e)
                } catch (e: IOException) {
                    result.resumeWithException(PeriodException.Network(e))
                } catch (e: SerializationException) {
                    result.resumeWithException(PeriodException.Network(e))
                }
            }
        })
    }

    private fun parse(response: Response): List<School> {
        if (response.code == 429) throw PeriodException.Rpc(429, "Too many requests")
        if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
        val parsed = json.decodeFromString(SchoolSearchEnvelope.serializer(), response.body?.string().orEmpty())
        parsed.error?.let { throw PeriodException.Rpc(it.code, it.message ?: "School search failed") }
        val schools = parsed.result?.schools ?: throw IOException("Missing school search result")
        return schools.mapNotNull { it.toSchool() }.distinctBy { it.host to it.loginName }
    }

    private fun SchoolDto.toSchool(): School? {
        val login = loginName?.trim().orEmpty()
        val host = WebUntisClient.normalizeHost(server?.takeIf { it.isNotBlank() } ?: serverUrl.orEmpty())
        if (login.isEmpty() || host.isEmpty()) return null
        return School(
            displayName = displayName?.trim().orEmpty().ifEmpty { login },
            loginName = login,
            host = host,
            address = address.orEmpty(),
        )
    }

    companion object {
        const val DEFAULT_ENDPOINT = "https://schoolsearch.webuntis.com/schoolquery2"
        private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()
    }
}
