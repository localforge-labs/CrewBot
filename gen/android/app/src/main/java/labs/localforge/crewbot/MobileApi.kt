package labs.localforge.crewbot

import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

internal data class MobileAgent(
    val id: String,
    val name: String,
    val model: String,
    val providerName: String,
    val color: String,
    val isSpecial: Boolean,
)

internal data class MobileProvider(
    val id: String,
    val name: String,
    val hasKey: Boolean,
)

internal data class MobileConversation(
    val id: String,
    val title: String,
    val messageCount: Int,
    val meta: String?,
)

internal data class MobileMessage(
    val id: String,
    val role: String,
    val content: String,
)

internal data class MobileSnapshot(
    val agents: List<MobileAgent>,
    val providers: List<MobileProvider>,
    val conversations: List<MobileConversation>,
    val defaultAgentId: String?,
)

internal data class MobileConversationContent(
    val conversation: MobileConversation,
    val messages: List<MobileMessage>,
)

internal data class StreamUpdate(
    val type: String,
    val text: String = "",
    val message: String = "",
)

internal class MobileApi {
    @Volatile private var baseUrl: String = ""
    @Volatile private var serverToken: String = ""

    fun configure(url: String, token: String) {
        baseUrl = normalizeServerBaseUrl(url)
        serverToken = token.trim()
    }

    fun testConnection() {
        if (request("/api/ping").trim() != "crewbot") {
            throw IOException("That address did not respond as a Loom server.")
        }
    }

    fun snapshot(): MobileSnapshot {
        val root = JSONObject(request("/api/state"))
        val agents = root.optJSONArray("agents").asList { value ->
            MobileAgent(
                id = value.optString("id"),
                name = value.optString("name", "Agent"),
                model = value.optString("model"),
                providerName = value.optString("provider_name"),
                color = value.optString("color", "#B9A6FF"),
                isSpecial = value.optBoolean("is_special"),
            )
        }.filterNot { it.isSpecial }
        val providers = root.optJSONArray("providers").asList { value ->
            MobileProvider(
                id = value.optString("id"),
                name = value.optString("name", "Provider"),
                hasKey = value.optBoolean("has_key"),
            )
        }
        val conversations = conversationList(request("/api/conversations"))
        val settings = root.optJSONObject("settings") ?: JSONObject()
        return MobileSnapshot(
            agents = agents,
            providers = providers,
            conversations = conversations,
            defaultAgentId = settings.optString("default_agent_id").takeIf(String::isNotBlank),
        )
    }

    fun conversations(): List<MobileConversation> = conversationList(request("/api/conversations"))

    fun conversation(id: String): MobileConversationContent {
        val root = JSONObject(request("/api/conversations/${id.encodePathSegment()}"))
        val raw = root.optJSONObject("conversation") ?: JSONObject()
        val messages = root.optJSONArray("messages").asList { value ->
            MobileMessage(
                id = value.optString("id"),
                role = value.optString("role", "assistant"),
                content = value.optString("content"),
            )
        }
        return MobileConversationContent(raw.toConversation(), messages)
    }

    fun createConversation(agentId: String): MobileConversation {
        val payload = JSONObject().put("title", "New chat").put("agent_id", agentId)
        val root = JSONObject(request("/api/conversations", "POST", payload.toString()))
        return (root.optJSONObject("conversation") ?: JSONObject()).toConversation()
    }

    fun streamChat(
        conversationId: String,
        agentId: String,
        content: String,
        onUpdate: (StreamUpdate) -> Unit,
    ) {
        val connection = newConnection("/api/chat")
        connection.requestMethod = "POST"
        connection.connectTimeout = 10_000
        connection.readTimeout = 0
        connection.doOutput = true
        connection.setRequestProperty("Accept", "text/event-stream")
        connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
        val payload = JSONObject()
            .put("conversation_id", conversationId)
            .put("agent_id", agentId)
            .put("content", content)
            .put("display", content)
        var sawDone = false
        try {
            connection.outputStream.bufferedWriter(Charsets.UTF_8).use { it.write(payload.toString()) }
            val code = connection.responseCode
            if (code !in 200..299) throw IOException(errorMessage(connection))
            connection.inputStream.bufferedReader(Charsets.UTF_8).use { reader ->
                val frame = mutableListOf<String>()
                fun dispatch() {
                    frame.asSequence()
                        .filter { it.startsWith("data:") }
                        .map { it.removePrefix("data:").trim() }
                        .filter(String::isNotEmpty)
                        .forEach { raw ->
                            val event = runCatching { JSONObject(raw) }.getOrNull() ?: return@forEach
                            val type = event.optString("type")
                            if (type == "done") sawDone = true
                            onUpdate(
                                StreamUpdate(
                                    type = type,
                                    text = event.optString("text"),
                                    message = event.optString("message"),
                                ),
                            )
                        }
                    frame.clear()
                }
                while (true) {
                    val line = reader.readLine() ?: break
                    if (line.isBlank()) dispatch() else frame += line
                }
                if (frame.isNotEmpty()) dispatch()
            }
            if (!sawDone) onUpdate(StreamUpdate("error", message = "The response ended before Loom finished."))
        } finally {
            connection.disconnect()
        }
    }

    private fun request(path: String, method: String = "GET", body: String? = null): String {
        val connection = newConnection(path)
        connection.requestMethod = method
        connection.connectTimeout = 5_000
        connection.readTimeout = 15_000
        if (body != null) {
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
        }
        try {
            if (body != null) connection.outputStream.bufferedWriter(Charsets.UTF_8).use { it.write(body) }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val response = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (code !in 200..299) throw IOException(parseError(response, code))
            return response
        } finally {
            connection.disconnect()
        }
    }

    private fun newConnection(path: String): HttpURLConnection {
        val configuredUrl = baseUrl
        if (configuredUrl.isBlank()) throw IOException("Enter the Loom desktop server address in Settings.")
        val connection = URL(configuredUrl + path).openConnection() as HttpURLConnection
        val token = serverToken
        if (token.isNotBlank()) {
            val credentials = Base64.encodeToString("crewbot:$token".toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
            connection.setRequestProperty("Authorization", "Basic $credentials")
        }
        return connection
    }

    private fun errorMessage(connection: HttpURLConnection): String {
        val code = connection.responseCode
        return parseError(connection.errorStream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty(), code)
    }

    private fun parseError(body: String, code: Int): String = when (code) {
        401 -> "The Loom server rejected the token. Check the token in Settings."
        403 -> "The Loom server denied this request."
        else -> runCatching {
            JSONObject(body).optString("error").ifBlank { "Loom server returned $code." }
        }.getOrDefault("Loom server returned $code.")
    }

    private fun conversationList(response: String): List<MobileConversation> {
        val array = JSONObject(response).optJSONArray("conversations")
        return array.asList { it.toConversation() }
    }
}

private fun JSONObject.toConversation() = MobileConversation(
    id = optString("id"),
    title = optString("title", "New chat"),
    messageCount = optInt("message_count"),
    meta = optString("meta").takeIf { it.isNotBlank() && it != "null" },
)

private fun <T> JSONArray?.asList(transform: (JSONObject) -> T): List<T> {
    val array = this ?: return emptyList()
    return (0 until array.length()).mapNotNull { index -> array.optJSONObject(index)?.let(transform) }
}

private fun String.encodePathSegment(): String = java.net.URLEncoder.encode(this, "UTF-8")
