package ru.mesh.expressive.data.repository

import android.content.Context
import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.Protocol
import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.toRequestBody
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import ru.mesh.expressive.data.local.CdzCookieJar
import ru.mesh.expressive.data.local.CdzSessionBootstrap
import ru.mesh.expressive.data.local.CookieJarStore
import ru.mesh.expressive.data.local.SessionManager
import ru.mesh.expressive.data.remote.CdzReadApi
import ru.mesh.expressive.data.remote.CdzRefreshPayload
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.Base64
import java.util.concurrent.TimeUnit

class CdzSolveException(message: String) : Exception(message)

/**
 * Клиент нативного решения ЦДЗ (`uchebnik.mos.ru`) — порт MESHFOSS
 * `CdzNativeClient` на OkHttp/Retrofit expressive.
 *
 * Здесь есть start-attempt / answer / complete_attempt: это осознанное
 * решение владельца проекта, нативный решатель должен уметь отправлять
 * ответы. Сеть не логируется, токены и cookie не попадают в журнал.
 */
class CdzSolveClient private constructor(
    private val appContext: Context,
    private val sessionManager: SessionManager,
    val pageUrl: String,
) {

    companion object {
        const val BASE = "https://uchebnik.mos.ru"
        private const val SECURE = "$BASE/webtests/exam/rest/secure"
        private const val UA =
            "Mozilla/5.0 (X11; Linux x86_64; rv:160.0) Gecko/20100101 Firefox/160.0"

        private val CHALLENGE = Regex("/exam/challenge/([0-9]+)")

        /** Достаёт реальную страницу задания из launcher/activity_url, включая двойное URL-кодирование. */
        fun derivePageUrl(startUrl: String): String? {
            var current = startUrl.trim()
            repeat(5) {
                if (challengeOf(current) != null) return current
                val rawQuery = runCatching { URI(current).rawQuery }.getOrNull()
                    ?: current.substringAfter('?', "").substringBefore('#').takeIf { '?' in current }
                    ?: return null
                val params = LinkedHashMap<String, String>()
                rawQuery.split('&').forEach { pair ->
                    if (pair.isBlank()) return@forEach
                    val key = decodeQueryPart(pair.substringBefore('='))
                    val value = decodeQueryPart(pair.substringAfter('=', ""))
                    if (key.isNotBlank()) params[key] = value
                }
                var activity = params.remove("activity_url")
                    ?: params.remove("activityUrl")
                    ?: return current.takeIf { challengeOf(it) != null }
                repeat(3) {
                    if (activity.startsWith("http://") || activity.startsWith("https://")) return@repeat
                    activity = decodeQueryPart(activity)
                }
                if (!activity.startsWith("http://") && !activity.startsWith("https://")) return null
                val rest = params.entries.joinToString("&") { (key, value) ->
                    "${URLEncoder.encode(key, "UTF-8")}=${URLEncoder.encode(value, "UTF-8")}"
                }
                current = activity + if (rest.isBlank()) "" else {
                    (if ('?' in activity) "&" else "?") + rest
                }
            }
            return current
        }

        /** Query-параметры launcher-ссылки в API-теле должны быть декодированы, а не %XX-строкой. */
        internal fun queryParam(url: String, name: String): String {
            val rawQuery = runCatching { URI(url).rawQuery }.getOrNull()
                ?: url.substringAfter('?', "").substringBefore('#')
            return rawQuery.split('&').firstNotNullOfOrNull { pair ->
                if (decodeQueryPart(pair.substringBefore('=')) == name) {
                    decodeQueryPart(pair.substringAfter('=', ""))
                } else null
            }.orEmpty()
        }

        private fun decodeQueryPart(value: String): String =
            runCatching { URLDecoder.decode(value, "UTF-8") }.getOrDefault(value)

        fun challengeOf(url: String): String? =
            CHALLENGE.find(url)?.groupValues?.getOrNull(1)?.takeIf { it.isNotBlank() }

        suspend fun create(
            context: Context,
            sessionManager: SessionManager,
            startUrl: String,
        ): CdzSolveClient {
            val pageUrl = derivePageUrl(startUrl)
                ?: startUrl.takeIf { challengeOf(it) != null }
                ?: throw CdzSolveException("В ссылке запуска нет задания ЦДЗ.")
            if (challengeOf(pageUrl) == null) {
                throw CdzSolveException("В ссылке запуска нет задания ЦДЗ.")
            }
            return CdzSolveClient(context.applicationContext, sessionManager, pageUrl)
        }
    }

    private val gson: Gson = GsonBuilder().setLenient().create()

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            // uchebnik.mos.ru intermittently rejects negotiated HTTP/2 with HTTP 505.
            // Pin this client to HTTP/1.1; other app APIs keep normal negotiation.
            .protocols(listOf(Protocol.HTTP_1_1))
            .followRedirects(false)
            .followSslRedirects(false)
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    private val api: CdzReadApi by lazy {
        Retrofit.Builder()
            .baseUrl("$BASE/")
            .client(httpClient)
            .addConverterFactory(GsonConverterFactory.create(gson))
            .build()
            .create(CdzReadApi::class.java)
    }

    private val jar = LinkedHashMap<String, String>()
    private var auth: SessionAuth? = null

    private data class SessionAuth(
        val token: String,
        val userId: String,
        val profileId: String,
        val profileJson: String
    )

    private data class RefreshResult(val token: String?, val profileId: String?)

    suspend fun ensureSession(): Boolean = withContext(Dispatchers.IO) {
        if (auth != null) return@withContext true
        if (jar.isEmpty()) {
            jar.putAll(CookieJarStore.collect(appContext, sessionManager))
        }
        if (jar.isEmpty()) {
            throw CdzSolveException("Нет cookie-сессии МЭШ. Войдите заново через QR или cookie.")
        }
        auth = establishSession(pageUrl) ?: auth
        if (auth == null) {
            throw CdzSolveException("Не удалось обновить сессию uchebnik.mos.ru.")
        }
        persistCookies()
        true
    }

    /**
     * Принудительный refresh перед отправкой ответа/завершением.
     *
     * AccessTokenEom живёт 15 минут. MESHFOSS 2.7.3 обновлял сессию перед
     * каждым сохранением; без этого сервер на устаревшем токене отвечает
     * 500, а не 401, и автоматический retry не срабатывает.
     */
    suspend fun refreshSession(): Boolean = withContext(Dispatchers.IO) {
        if (jar.isEmpty()) {
            jar.putAll(CookieJarStore.collect(appContext, sessionManager))
        }
        if (jar.isEmpty()) return@withContext false
        auth = establishSession(pageUrl) ?: auth
        persistCookies()
        auth != null
    }

    private fun persistCookies() {
        if (jar.isNotEmpty()) {
            sessionManager.authCookies = gson.toJson(jar)
        }
    }

    private suspend fun establishSession(referer: String): SessionAuth? {
        // Как в MESHFOSS 2.7.3: сначала пробуем уже имеющийся aupd_token/токен
        // сессии. refresh ниже заменит его на accessTokenEom, если сервер
        // ответит; иначе останется рабочий запасной вариант.
        var eomToken: String? = null
        var profileIdOverride: String? = null

        // QR/cookie-вход уже содержит Session-*: дешёвый refresh.
        // Если же Session-* нет или refresh не вернул свежий accessTokenEom,
        // сбрасываем протухшие Session-* и поднимаем библиотечную SSO-сессию.
        var sessionRefreshed = false
        if (CdzCookieJar.hasSessionCookies(jar)) {
            val refreshed = refreshOnce(referer)
            if (refreshed != null && !refreshed.token.isNullOrBlank()) {
                eomToken = refreshed.token
                if (!refreshed.profileId.isNullOrBlank()) profileIdOverride = refreshed.profileId
                sessionRefreshed = true
            }
        }

        if (!sessionRefreshed) {
            jar.remove("Session-Id-External")
            jar.remove("Session-Eom-Profile")
            val boot = CdzSessionBootstrap.bootstrap(cookies = jar, client = httpClient)
            if (boot != null) {
                jar.putAll(boot.cookies)
                if (!boot.token.isNullOrBlank()) eomToken = boot.token
                val refreshed = refreshOnce(referer)
                if (refreshed != null) {
                    if (!refreshed.token.isNullOrBlank()) eomToken = refreshed.token
                    if (!refreshed.profileId.isNullOrBlank()) profileIdOverride = refreshed.profileId
                }
            }
        }

        val token: String? = eomToken
            ?: jar["aupd_token"]?.takeIf { it.isNotBlank() }
            ?: sessionManager.authToken
                ?.removePrefix("Bearer ")
                ?.trim()
                ?.takeIf { it.isNotBlank() }

        persistCookies()
        val accessToken = token?.takeIf { it.isNotBlank() } ?: return null
        val claims = claimsOf(accessToken)
        val userId = claims.string("usr")
            .ifBlank { claims.string("sub") }
            .ifBlank { jar["obr_id"].orEmpty() }
        val profiles = profilesOf(claims)
        val preferredId = profileIdOverride?.takeIf { it.isNotBlank() }
        val profile = if (preferredId != null) {
            profiles.firstOrNull { it.string("id") == preferredId }
                ?: profiles.firstOrNull { it.string("type") == "student" }
                ?: profiles.firstOrNull()
        } else {
            profiles.firstOrNull { it.string("type") == "student" }
                ?: profiles.firstOrNull()
        }
        val claimProfileId = preferredId ?: profile?.string("id").orEmpty()
        val profileId = claimProfileId.ifBlank {
            sessionManager.studentId.takeIf { it > 0L }?.toString()
                ?: sessionManager.profileId
        }
        val profileJson = if (profile != null && profile.string("id").isNotBlank()) {
            profile.toString()
        } else {
            JsonObject().apply {
                addProperty("id", profileId)
                addProperty("type", "student")
            }.toString()
        }
        return SessionAuth(
            token = accessToken,
            userId = userId,
            profileId = profileId,
            profileJson = profileJson
        )
    }

    private suspend fun refreshOnce(referer: String): RefreshResult? {
        val refreshHeaders = buildMap {
            put("User-Agent", UA)
            put("Accept", "application/json;charset=UTF-8")
            put("Content-Type", "application/json")
            put("X-Mes-Subsystem", "testw")
            put("Origin", BASE)
            put("Referer", referer)
            if (jar.isNotEmpty()) put("Cookie", CdzCookieJar.header(jar))
        }
        val response = api.refresh(
            headers = refreshHeaders,
            body = "null".toRequestBody("application/json".toMediaType())
        )
        CdzCookieJar.store(response.headers().values("Set-Cookie"), jar)
        if (!response.isSuccessful) {
            response.errorBody()?.close()
            return null
        }
        val raw = response.body()?.string().orEmpty()
        val payload = parseRefreshPayload(raw)
        val token = payload?.accessTokenEom?.takeIf { it.isNotBlank() }
        return RefreshResult(token, payload?.profileId)
    }

    /** Cookie нативной CDZ-сессии для скачивания видео и файлов. */
    fun cookieHeader(): String = CdzCookieJar.header(jar)

    private fun headers(
        referer: String,
        contentType: String? = "application/json",
    ): Map<String, String> {
        val current = auth ?: throw CdzSolveException("Сессия не установлена.")
        return buildMap {
            put("User-Agent", UA)
            put("Accept", "application/json;charset=UTF-8")
            // GET и JSON-POST идут с application/json, как в MESHFOSS 2.7.3.
            // Для multipart тип с boundary выставляет сам RequestBody.
            if (contentType != null) put("Content-Type", contentType)
            put("User-Id", current.userId)
            put("Profile-Id", current.profileId)
            put("Profile", current.profileJson)
            put("Authorization", "Bearer ${current.token}")
            put("X-Mes-Subsystem", "testw")
            put("Origin", BASE)
            put("Referer", referer)
            if (jar.isNotEmpty()) put("Cookie", CdzCookieJar.header(jar))
        }
    }

    private fun param(name: String): String = queryParam(pageUrl, name)

    /** Повторяет запрос один раз после переустановки сессии при 401/403/500. */
    private suspend fun <T> withSessionRetry(
        call: suspend () -> retrofit2.Response<T>
    ): retrofit2.Response<T> {
        ensureSession()
        var response = call()
        if (response.code() == 401 || response.code() == 403 || response.code() == 500) {
            response.errorBody()?.close()
            auth = null
            jar.remove("Session-Id-External")
            jar.remove("Session-Eom-Profile")
            ensureSession()
            response = call()
        }
        persistCookies()
        return response
    }

    suspend fun challengeInfo(challenge: String): JsonObject =
        withContext(Dispatchers.IO) {
            val response = withSessionRetry {
                api.challengeInfo(challenge, headers(pageUrl))
            }
            // MESHFOSS 2.7.3 не считает ошибку info фатальной: сервер иногда
            // отвечает 500 на метаданные, но сама попытка стартует нормально.
            // Поэтому отдаём то, что пришло, а решение об ошибке принимает
            // start-attempt с понятным сообщением.
            val text = if (response.isSuccessful) {
                response.body()?.string().orEmpty()
            } else {
                response.errorBody()?.string().orEmpty()
            }
            runCatching { JsonParser.parseString(text).asJsonObject }
                .getOrDefault(JsonObject())
        }

    suspend fun startAttempt(challenge: String): JsonObject =
        withContext(Dispatchers.IO) {
            // The launcher screen may remain open long enough for the 15-minute
            // EOM access token to expire. Refresh immediately before creating an attempt.
            refreshSession()
            val personId = sessionManager.personId.takeIf { it > 0L }
                ?: sessionManager.studentId.takeIf { it > 0L }
                ?: sessionManager.profileId.toLongOrNull()?.takeIf { it > 0L }
                ?: jar["obr_id"]?.toLongOrNull()
                ?: 0L
            val actor = JsonObject().apply {
                addProperty("objectType", "Agent")
                add("account", JsonObject().apply { addProperty("name", "77:$personId") })
            }
            val body = JsonObject().apply {
                addProperty("actorParam", actor.toString())
                addProperty("registrationParam", param("registration"))
                addProperty(
                    "activityIdParam",
                    param("activityId").ifBlank { "$BASE/exam/challenge/$challenge" }
                )
                addProperty(
                    "resultOverviewUrl",
                    "$BASE/exam/challenge/$challenge/attempt/{attemptId}"
                )
                addProperty(
                    "resultManagementUrl",
                    "$BASE/exam/challenge/$challenge/context/{assignmentContextId}/attempt/{attemptId}"
                )
                addProperty("context", param("context"))
                addProperty("contextCorrupted", false)
            }.toString()
            val response = withSessionRetry {
                api.startAttempt(
                    challenge = challenge,
                    headers = headers(pageUrl),
                    body = body.toRequestBody("application/json".toMediaType())
                )
            }
            if (!response.isSuccessful) {
                val errorText = response.errorBody()?.string().orEmpty()
                val serverMessage = runCatching {
                    val error = JsonParser.parseString(errorText).asJsonObject
                    listOf("message", "error", "detail", "description")
                        .firstNotNullOfOrNull { key ->
                            error.get(key)?.takeIf { it.isJsonPrimitive }?.asString
                                ?.takeIf { it.isNotBlank() }
                        }
                }.getOrNull()
                val suffix = serverMessage?.take(240)?.let { ": $it" }.orEmpty()
                throw CdzSolveException("Не удалось начать попытку (HTTP ${response.code()})$suffix.")
            }
            JsonParser.parseString(response.body()?.string().orEmpty()).asJsonObject
        }

    /** Один ответ уходит на сервер только явным действием «Сохранить». */
    suspend fun sendAnswer(taskId: Long, attemptId: Long, answer: JsonObject) =
        withContext(Dispatchers.IO) {
            refreshSession()
            val payload = JsonObject().apply {
                addProperty("challenge_task_id", taskId)
                addProperty("challenge_attempt_id", attemptId)
                add("answer", answer)
            }.toString()
            val part = MultipartBody.Part.createFormData(
                "request",
                "blob",
                payload.toRequestBody("application/json".toMediaType())
            )
            val response = withSessionRetry {
                api.sendAnswer(
                    headers = headers(pageUrl, contentType = null),
                    request = part
                )
            }
            if (!response.isSuccessful) {
                response.errorBody()?.close()
                throw CdzSolveException("Не удалось сохранить ответ (HTTP ${response.code()}).")
            }
            response.body()?.close()
        }

    suspend fun completeAttempt(challenge: String) = withContext(Dispatchers.IO) {
        refreshSession()
        val body = JsonObject().apply {
            addProperty("challenge_id", challenge.toIntOrNull() ?: 0)
        }.toString()
        val response = withSessionRetry {
            api.completeAttempt(
                challenge = challenge,
                headers = headers(pageUrl),
                body = body.toRequestBody("application/json".toMediaType())
            )
        }
        if (!response.isSuccessful) {
            response.errorBody()?.close()
            throw CdzSolveException("Не удалось завершить попытку (HTTP ${response.code()}).")
        }
        response.body()?.close()
    }

    suspend fun attemptResult(challenge: String, attemptId: Long): JsonObject =
        withContext(Dispatchers.IO) {
            val response = withSessionRetry {
                api.resultRaw(challenge, attemptId, headers(pageUrl))
            }
            if (!response.isSuccessful) {
                response.errorBody()?.close()
                throw CdzSolveException("Не удалось получить результат (HTTP ${response.code()}).")
            }
            JsonParser.parseString(response.body()?.string().orEmpty()).asJsonObject
        }

    /**
     * Метаданные материала CMS (нужны для прямых ссылок на видео).
     *
     * Это read-only GET; ошибка не фатальна — при сбое используем исходный URL.
     */
    suspend fun materialMetadata(materialId: String): JsonObject? =
        withContext(Dispatchers.IO) {
            if (materialId.isBlank()) return@withContext null
            val response = runCatching {
                withSessionRetry {
                    api.material(materialId, headers("$BASE/material/$materialId"))
                }
            }.getOrNull() ?: return@withContext null
            if (!response.isSuccessful) {
                response.errorBody()?.close()
                return@withContext null
            }
            runCatching {
                JsonParser.parseString(response.body()?.string().orEmpty()).asJsonObject
            }.getOrNull()
        }

    /** История попыток: assignments/my -> context/{id}/result. */
    suspend fun attemptHistory(challenge: String): JsonObject =
        withContext(Dispatchers.IO) {
            val mine = withSessionRetry {
                api.assignmentsMy(challenge, headers(pageUrl))
            }
            if (!mine.isSuccessful) {
                mine.errorBody()?.close()
                throw CdzSolveException("Не удалось получить историю (HTTP ${mine.code()}).")
            }
            val mineJson = JsonParser.parseString(mine.body()?.string().orEmpty()).asJsonObject
            val contextId = mineJson.get("assignment")
                ?.takeIf { it.isJsonObject }
                ?.asJsonObject
                ?.get("assignment_context_id")
                ?.takeIf { it.isJsonPrimitive }
                ?.asLong ?: 0L
            val attempts = JsonArray()
            if (contextId > 0L) {
                val history = withSessionRetry {
                    api.assignmentContextResult(contextId, headers(pageUrl))
                }
                if (history.isSuccessful) {
                    val historyJson =
                        JsonParser.parseString(history.body()?.string().orEmpty()).asJsonObject
                    historyJson.get("user_results")
                        ?.takeIf { it.isJsonArray }
                        ?.asJsonArray
                        ?.forEach { group ->
                            val obj = group.takeIf { it.isJsonObject }?.asJsonObject
                                ?: return@forEach
                            val list = obj.get("attempts")
                                ?.takeIf { it.isJsonArray }
                                ?.asJsonArray ?: return@forEach
                            list.forEach { attempts.add(it) }
                        }
                } else {
                    history.errorBody()?.close()
                }
            }
            mineJson.add("attempts", attempts)
            mineJson
        }

    private fun parseRefreshPayload(raw: String): CdzRefreshPayload? {
        val text = raw.trim()
        if (text.isBlank()) return null
        if (looksLikeJwt(text)) return CdzRefreshPayload(accessTokenEom = text)
        return runCatching {
            val element = JsonParser.parseString(text)
            when {
                element.isJsonPrimitive && element.asJsonPrimitive.isString -> {
                    val value = element.asString.trim()
                    if (looksLikeJwt(value)) CdzRefreshPayload(accessTokenEom = value) else null
                }
                element.isJsonObject -> gson.fromJson(element, CdzRefreshPayload::class.java)
                else -> null
            }
        }.getOrNull()
    }

    private fun claimsOf(token: String): JsonObject {
        val part = token.substringAfter('.', "").substringBefore('.')
        if (part.isBlank()) return JsonObject()
        val padded = part + "=".repeat((4 - part.length % 4) % 4)
        return runCatching {
            val json = String(Base64.getUrlDecoder().decode(padded), Charsets.UTF_8)
            JsonParser.parseString(json).asJsonObject
        }.getOrDefault(JsonObject())
    }

    private fun profilesOf(claims: JsonObject): List<JsonObject> {
        val profiles = runCatching { claims.getAsJsonArray("prf") }.getOrNull()
            ?: return emptyList()
        return profiles.mapNotNull { profile ->
            if (profile.isJsonObject) profile.asJsonObject else null
        }
    }

    private fun JsonObject.string(key: String): String {
        val value = get(key) ?: return ""
        return if (value.isJsonPrimitive) {
            value.asString.trim()
        } else {
            ""
        }
    }

    private fun looksLikeJwt(value: String): Boolean =
        value.count { it == '.' } == 2 && value.length > 40
}