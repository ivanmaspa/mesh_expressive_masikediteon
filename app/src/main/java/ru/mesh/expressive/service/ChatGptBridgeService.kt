package ru.mesh.expressive.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.os.Build
import android.net.Uri
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import ru.mesh.expressive.R
import ru.mesh.expressive.data.local.SessionManager
import ru.mesh.expressive.data.repository.CdzSolveClient
import java.util.concurrent.TimeUnit

/**
 * Outbound-only bridge: Android polls a relay. No inbound phone port is opened,
 * and МЭШ session material never leaves SessionManager/CdzSolveClient.
 */
class ChatGptBridgeService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val http by lazy { OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS).readTimeout(35, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS).build() }
    private lateinit var sessions: SessionManager

    override fun onCreate() {
        super.onCreate()
        sessions = SessionManager(this)
        createChannel()
        startForeground(NOTIFICATION_ID, notification("Мост ChatGPT включён"))
        scope.launch { pollLoop() }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) stopSelf()
        return START_STICKY
    }

    private suspend fun pollLoop() {
        while (scope.isActive) {
            val base = sessions.chatGptRelayUrl?.trimEnd('/')
            val token = sessions.chatGptPairToken
            if (base.isNullOrBlank() || token.isNullOrBlank()) {
                updateNotification("Настройте адрес и код сопряжения")
                delay(5000)
                continue
            }
            try {
                val req = Request.Builder().url("$base/v1/device/next")
                    .header("Authorization", "Bearer $token").get().build()
                http.newCall(req).execute().use { response ->
                    if (!response.isSuccessful) error("Relay HTTP ${response.code}")
                    val root = JsonParser.parseString(response.body?.string().orEmpty()).asJsonObject
                    val command = root.getAsJsonObject("command")
                    if (command != null && !command.entrySet().isEmpty()) {
                        updateNotification("Выполняется запрос ChatGPT")
                        val id = command.get("id").asString
                        val result = runCatching { execute(command) }
                        val payload = JsonObject().apply {
                            if (result.isSuccess) add("result", result.getOrNull() ?: JsonObject())
                            else addProperty("error", result.exceptionOrNull()?.message ?: "Command failed")
                        }
                        val body = payload.toString().toRequestBody("application/json".toMediaType())
                        val post = Request.Builder().url("$base/v1/device/$id/result")
                            .header("Authorization", "Bearer $token").post(body).build()
                        http.newCall(post).execute().use { posted ->
                            if (!posted.isSuccessful) error("Relay result HTTP ${posted.code}")
                        }
                        updateNotification("Мост ChatGPT активен")
                    }
                }
            } catch (_: Exception) {
                updateNotification("Нет связи с сервером-посредником")
            }
            delay(2500)
        }
    }

    private suspend fun execute(command: JsonObject): JsonObject {
        val op = command.get("operation")?.asString ?: error("Missing operation")
        val args = command.getAsJsonObject("payload") ?: JsonObject()
        if (op == "cdz_list") {
            val assignments = sessions.cachedHomeworkList.orEmpty()
                .filter { it.hasDigitalTest && !it.digitalTestUrl.isNullOrBlank() }
                .map { item ->
                    JsonObject().apply {
                        addProperty("subject", item.subject)
                        addProperty("description", item.description)
                        addProperty("date", item.date)
                        addProperty("due_date", item.dueDate)
                        addProperty("url", item.digitalTestUrl)
                    }
                }
            return JsonObject().apply {
                add("assignments", com.google.gson.Gson().toJsonTree(assignments).asJsonArray)
                addProperty("source", "app_cache")
            }
        }
        val url = args.get("challenge_url")?.asString ?: error("Missing challenge_url")
        val client = CdzSolveClient.create(this, sessions, url)
        val parsedPage = Uri.parse(client.pageUrl)
        require(parsedPage.scheme == "https" && parsedPage.host == "uchebnik.mos.ru") {
            "Разрешён только официальный домен uchebnik.mos.ru"
        }
        val challenge = CdzSolveClient.challengeOf(client.pageUrl)
            ?: error("Invalid challenge URL")
        client.ensureSession()
        return when (op) {
            "cdz_get" -> client.challengeInfo(challenge)
            "cdz_start" -> client.startAttempt(challenge)
            "cdz_save_answers" -> {
                val attempt = args.get("attempt_id")?.asLong ?: error("Missing attempt_id")
                val answers = args.getAsJsonArray("answers") ?: error("Missing answers")
                var saved = 0
                answers.forEach { element ->
                    val item = element.asJsonObject
                    val taskId = item.get("task_id")?.asLong ?: error("Each answer needs task_id")
                    val answer = item.getAsJsonObject("answer") ?: error("Each answer needs answer object")
                    client.sendAnswer(taskId, attempt, answer)
                    saved++
                }
                JsonObject().apply { addProperty("saved", saved) }
            }
            "cdz_complete" -> {
                client.completeAttempt(challenge)
                JsonObject().apply { addProperty("completed", true) }
            }
            "cdz_result" -> {
                val attempt = args.get("attempt_id")?.asLong ?: error("Missing attempt_id")
                client.attemptResult(challenge, attempt)
            }
            else -> error("Unsupported operation: $op")
        }
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(NotificationChannel(
                CHANNEL_ID, "ChatGPT bridge", NotificationManager.IMPORTANCE_LOW
            ))
        }
    }

    private fun notification(message: String): Notification =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_notify_sync_noanim)
            .setContentTitle("МЭШ Expressive · ChatGPT")
            .setContentText(message).setOngoing(true).build()

    private fun updateNotification(message: String) {
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification(message))
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_STOP = "ru.mesh.expressive.bridge.STOP"
        private const val CHANNEL_ID = "chatgpt_bridge"
        private const val NOTIFICATION_ID = 7314
    }
}
