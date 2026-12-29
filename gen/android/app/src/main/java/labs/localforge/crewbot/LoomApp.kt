package labs.localforge.crewbot

import android.graphics.Color as AndroidColor
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowForward
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

private enum class MobileTab(val label: String) {
    Chats("Chats"),
    Agents("Agents"),
    Settings("Settings"),
}

@Composable
internal fun LoomApp(connectionStore: ServerConnectionStore) {
    val savedConnection = remember { connectionStore.load() }
    val api = remember { MobileApi() }
    val scope = rememberCoroutineScope()
    val mainHandler = remember { Handler(Looper.getMainLooper()) }
    val focusManager = LocalFocusManager.current
    val context = LocalContext.current
    var currentTab by remember { mutableStateOf(if (savedConnection.url.isBlank()) MobileTab.Settings else MobileTab.Chats) }
    var agents by remember { mutableStateOf(emptyList<MobileAgent>()) }
    var providers by remember { mutableStateOf(emptyList<MobileProvider>()) }
    var conversations by remember { mutableStateOf(emptyList<MobileConversation>()) }
    var selectedAgent by remember { mutableStateOf<MobileAgent?>(null) }
    var activeConversation by remember { mutableStateOf<MobileConversation?>(null) }
    var messages by remember { mutableStateOf(emptyList<MobileMessage>()) }
    var draft by remember { mutableStateOf("") }
    var streamingText by remember { mutableStateOf("") }
    var isSending by remember { mutableStateOf(false) }
    var isLoading by remember { mutableStateOf(true) }
    var serviceOnline by remember { mutableStateOf(false) }
    var errorText by remember { mutableStateOf<String?>(null) }
    var serverUrl by remember { mutableStateOf(savedConnection.url) }
    var serverToken by remember { mutableStateOf(savedConnection.token) }
    var connectedServerUrl by remember { mutableStateOf(savedConnection.url) }
    var connectionStatus by remember { mutableStateOf(if (savedConnection.url.isBlank()) "Not connected" else "Connecting…") }
    var isConnecting by remember { mutableStateOf(false) }
    var localNetworkPermissionGranted by remember {
        mutableStateOf(
            Build.VERSION.SDK_INT < 37 ||
                context.checkSelfPermission("android.permission.ACCESS_LOCAL_NETWORK") == PackageManager.PERMISSION_GRANTED,
        )
    }
    var connectAfterPermission by remember { mutableStateOf(false) }

    val localNetworkPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        localNetworkPermissionGranted = granted
        if (!granted) {
            connectAfterPermission = false
            errorText = "Allow Nearby devices access so Loom can reach your desktop server on the local network."
        }
    }

    fun applySnapshot(snapshot: MobileSnapshot) {
        agents = snapshot.agents
        providers = snapshot.providers
        conversations = snapshot.conversations
        selectedAgent = snapshot.agents.firstOrNull { it.id == snapshot.defaultAgentId }
            ?: snapshot.agents.firstOrNull()
    }

    fun connectToServer() {
        if (Build.VERSION.SDK_INT >= 37 && !localNetworkPermissionGranted) {
            connectAfterPermission = true
            localNetworkPermissionLauncher.launch("android.permission.ACCESS_LOCAL_NETWORK")
            return
        }
        val normalizedUrl = try {
            normalizeServerBaseUrl(serverUrl)
        } catch (error: Exception) {
            errorText = error.message ?: "Enter a valid Loom server address."
            return
        }
        serverUrl = normalizedUrl
        connectionStore.save(normalizedUrl, serverToken)
        errorText = null
        serviceOnline = false
        isConnecting = true
        isLoading = true
        connectionStatus = "Connecting…"
        scope.launch {
            try {
                val snapshot = withContext(Dispatchers.IO) {
                    api.configure(normalizedUrl, serverToken)
                    api.testConnection()
                    api.snapshot()
                }
                applySnapshot(snapshot)
                serviceOnline = true
                connectedServerUrl = normalizedUrl
                connectionStatus = "Connected"
            } catch (error: Exception) {
                serviceOnline = false
                connectionStatus = error.message ?: "Could not reach the Loom server."
                errorText = connectionStatus
            } finally {
                isConnecting = false
                isLoading = false
            }
        }
    }

    LaunchedEffect(Unit) {
        if (savedConnection.url.isNotBlank()) connectToServer() else isLoading = false
    }

    LaunchedEffect(localNetworkPermissionGranted, connectAfterPermission) {
        if (localNetworkPermissionGranted && connectAfterPermission) {
            connectAfterPermission = false
            connectToServer()
        }
    }

    fun startNewChat() {
        currentTab = MobileTab.Chats
        activeConversation = null
        messages = emptyList()
        streamingText = ""
        draft = ""
        errorText = null
    }

    fun openConversation(id: String) {
        scope.launch {
            isLoading = true
            errorText = null
            try {
                val detail = withContext(Dispatchers.IO) { api.conversation(id) }
                activeConversation = detail.conversation
                messages = detail.messages
                val savedAgentId = runCatching {
                    JSONObject(detail.conversation.meta ?: "{}").optString("agent_id")
                }.getOrDefault("")
                agents.firstOrNull { it.id == savedAgentId }?.let { selectedAgent = it }
                currentTab = MobileTab.Chats
            } catch (error: Exception) {
                errorText = error.message ?: "That conversation could not be opened."
            } finally {
                isLoading = false
            }
        }
    }

    fun sendMessage(rawText: String) {
        val content = rawText.trim()
        val agent = selectedAgent
        if (content.isEmpty() || agent == null || isSending) return
        focusManager.clearFocus()
        draft = ""
        errorText = null
        isSending = true
        streamingText = ""
        scope.launch {
            var turnError: String? = null
            try {
                val conversation = activeConversation ?: withContext(Dispatchers.IO) {
                    api.createConversation(agent.id)
                }
                if (activeConversation == null) {
                    activeConversation = conversation
                    messages = emptyList()
                }
                messages = messages + MobileMessage(
                    id = "local-${System.currentTimeMillis()}",
                    role = "user",
                    content = content,
                )
                val accumulated = StringBuilder()
                withContext(Dispatchers.IO) {
                    api.streamChat(conversation.id, agent.id, content) { update ->
                        when (update.type) {
                            "delta" -> {
                                accumulated.append(update.text)
                                val latest = accumulated.toString()
                                mainHandler.post { streamingText = latest }
                            }
                            "error" -> turnError = update.message
                        }
                    }
                }
                val detail = withContext(Dispatchers.IO) { api.conversation(conversation.id) }
                messages = detail.messages
                activeConversation = detail.conversation
                conversations = withContext(Dispatchers.IO) { api.conversations() }
                if (!turnError.isNullOrBlank()) errorText = turnError
            } catch (error: Exception) {
                errorText = error.message ?: "Loom could not send that message."
            } finally {
                streamingText = ""
                isSending = false
            }
        }
    }

    val colors = darkColorScheme(
        primary = Color(0xFFBDA7FF),
        onPrimary = Color(0xFF241B42),
        secondary = Color(0xFFE8B582),
        onSecondary = Color(0xFF342212),
        background = Color(0xFF0E0D19),
        onBackground = Color(0xFFF1EEFA),
        surface = Color(0xFF171625),
        onSurface = Color(0xFFF1EEFA),
        surfaceVariant = Color(0xFF242235),
        onSurfaceVariant = Color(0xFFB8B2CA),
        outline = Color(0xFF39364B),
        error = Color(0xFFFFB4AB),
    )

    MaterialTheme(colorScheme = colors) {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            topBar = {
                CrewTopBar(
                    conversation = activeConversation,
                    agent = selectedAgent,
                    onBack = ::startNewChat,
                    onNewChat = ::startNewChat,
                )
            },
            bottomBar = {
                NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                    MobileTab.entries.forEach { tab ->
                        NavigationBarItem(
                            selected = currentTab == tab,
                            onClick = { currentTab = tab },
                            icon = {
                                val image = when (tab) {
                                    MobileTab.Chats -> Icons.Filled.Home
                                    MobileTab.Agents -> Icons.Filled.Person
                                    MobileTab.Settings -> Icons.Filled.Settings
                                }
                                Icon(image, contentDescription = tab.label)
                            },
                            label = { Text(tab.label) },
                        )
                    }
                }
            },
        ) { inset ->
            Column(Modifier.fillMaxSize().padding(inset)) {
                if (errorText != null) {
                    StatusNotice(errorText!!, onDismiss = { errorText = null })
                }
                when (currentTab) {
                    MobileTab.Chats -> ChatWorkspace(
                        activeConversation = activeConversation,
                        agents = agents,
                        conversations = conversations,
                        messages = messages,
                        selectedAgent = selectedAgent,
                        draft = draft,
                        streamingText = streamingText,
                        isLoading = isLoading,
                        isSending = isSending,
                        onDraftChange = { draft = it },
                        onSend = ::sendMessage,
                        onSelectAgent = { selectedAgent = it },
                        onOpenConversation = ::openConversation,
                        onNewChat = ::startNewChat,
                    )
                    MobileTab.Agents -> AgentWorkspace(
                        agents = agents,
                        selectedAgent = selectedAgent,
                        onSelectAgent = {
                            selectedAgent = it
                            startNewChat()
                        },
                    )
                    MobileTab.Settings -> SettingsWorkspace(
                        serviceOnline = serviceOnline,
                        providers = providers,
                        agentCount = agents.size,
                        serverUrl = serverUrl,
                        connectedServerUrl = connectedServerUrl,
                        serverToken = serverToken,
                        connectionStatus = connectionStatus,
                        isConnecting = isConnecting,
                        onServerUrlChange = { serverUrl = it },
                        onServerTokenChange = { serverToken = it },
                        onConnect = ::connectToServer,
                    )
                }
            }
        }
    }
}

@Composable
private fun CrewTopBar(
    conversation: MobileConversation?,
    agent: MobileAgent?,
    onBack: () -> Unit,
    onNewChat: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().statusBarsPadding().heightIn(min = 72.dp)
            .padding(horizontal = 18.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (conversation != null) {
            IconButton(onClick = onBack) {
                Icon(Icons.Filled.ArrowBack, contentDescription = "Back to chats")
            }
            Column(Modifier.weight(1f)) {
                Text(conversation.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(agent?.name ?: "Loom", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            Image(
                painter = painterResource(R.drawable.crewbot_mark),
                contentDescription = "Loom",
                modifier = Modifier.size(42.dp).clip(CircleShape),
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("Loom", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                Text("Connected desktop workspace", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        IconButton(onClick = onNewChat) {
            Icon(Icons.Filled.Add, contentDescription = "Start a new chat")
        }
    }
}

@Composable
private fun ChatWorkspace(
    activeConversation: MobileConversation?,
    agents: List<MobileAgent>,
    conversations: List<MobileConversation>,
    messages: List<MobileMessage>,
    selectedAgent: MobileAgent?,
    draft: String,
    streamingText: String,
    isLoading: Boolean,
    isSending: Boolean,
    onDraftChange: (String) -> Unit,
    onSend: (String) -> Unit,
    onSelectAgent: (MobileAgent) -> Unit,
    onOpenConversation: (String) -> Unit,
    onNewChat: () -> Unit,
) {
    Column(Modifier.fillMaxSize().imePadding()) {
        if (activeConversation == null) {
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 18.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(7.dp), modifier = Modifier.padding(top = 8.dp)) {
                        Text("A little room to think.", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Medium)
                        Text("Choose an agent, start a chat, and keep your work close.", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                    }
                }
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        SectionHeading("YOUR AGENT", "Choose who joins this chat")
                        if (agents.isEmpty()) {
                            EmptyCard("No agents yet", "Add a provider and agent in Loom on desktop to get started.")
                        } else {
                            androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                                items(agents, key = { it.id }) { item ->
                                    FilterChip(
                                        selected = selectedAgent?.id == item.id,
                                        onClick = { onSelectAgent(item) },
                                        label = { Text(item.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                        leadingIcon = { AgentDot(item, 15.dp) },
                                    )
                                }
                            }
                            selectedAgent?.let {
                                AgentSummary(it)
                            }
                        }
                    }
                }
                item {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        SectionHeading("RECENT CHATS", "Pick up where you left off", Modifier.weight(1f))
                        if (conversations.isNotEmpty()) {
                            OutlinedButton(onClick = onNewChat, shape = RoundedCornerShape(18.dp)) { Text("New chat") }
                        }
                    }
                }
                if (isLoading && conversations.isEmpty()) {
                    item { EmptyCard("Opening your workspace…", "Your chats stay on this device.") }
                } else if (conversations.isEmpty()) {
                    item { EmptyCard("Your first chat starts here", "Write a message below and Loom will create a conversation for you.") }
                } else {
                    items(conversations, key = { it.id }) { conversation ->
                        ConversationCard(conversation, onClick = { onOpenConversation(conversation.id) })
                    }
                }
            }
        } else {
            selectedAgent?.let { AgentSummary(it, compact = true) }
            ConversationThread(
                messages = messages,
                streamingText = streamingText,
                modifier = Modifier.weight(1f).fillMaxWidth(),
            )
        }
        MessageComposer(
            value = draft,
            enabled = selectedAgent != null && !isSending,
            isSending = isSending,
            onValueChange = onDraftChange,
            onSend = onSend,
        )
    }
}

@Composable
private fun ConversationThread(messages: List<MobileMessage>, streamingText: String, modifier: Modifier = Modifier) {
    val listState = rememberLazyListState()
    LaunchedEffect(messages.size, streamingText) {
        val last = messages.size + if (streamingText.isNotBlank()) 1 else 0
        if (last > 0) listState.animateScrollToItem(last - 1)
    }
    LazyColumn(
        state = listState,
        modifier = modifier,
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 18.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(13.dp),
    ) {
        items(messages, key = { it.id }) { message -> ChatMessageBubble(message) }
        if (streamingText.isNotBlank()) {
            item(key = "streaming") {
                ChatMessageBubble(MobileMessage("streaming", "assistant", streamingText))
            }
        }
    }
}

@Composable
private fun ChatMessageBubble(message: MobileMessage) {
    val fromUser = message.role == "user"
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (fromUser) Arrangement.End else Arrangement.Start,
        verticalAlignment = Alignment.Top,
    ) {
        if (!fromUser) {
            Image(
                painter = painterResource(R.drawable.crewbot_mark),
                contentDescription = null,
                modifier = Modifier.padding(top = 3.dp, end = 8.dp).size(25.dp).clip(CircleShape),
            )
        }
        Surface(
            color = if (fromUser) Color(0xFF30274A) else MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp, bottomEnd = if (fromUser) 6.dp else 18.dp, bottomStart = if (fromUser) 18.dp else 6.dp),
            border = if (fromUser) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
            modifier = Modifier.widthIn(max = 340.dp).animateContentSize(),
        ) {
            Text(
                text = message.content,
                modifier = Modifier.padding(horizontal = 15.dp, vertical = 12.dp),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

@Composable
private fun MessageComposer(
    value: String,
    enabled: Boolean,
    isSending: Boolean,
    onValueChange: (String) -> Unit,
    onSend: (String) -> Unit,
) {
    val canSend = enabled && value.isNotBlank()
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(24.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.65f)),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
    ) {
        Row(
            modifier = Modifier.padding(start = 16.dp, end = 7.dp, top = 7.dp, bottom = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                enabled = enabled,
                modifier = Modifier.weight(1f).padding(vertical = 10.dp),
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                cursorBrush = androidx.compose.ui.graphics.SolidColor(MaterialTheme.colorScheme.primary),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { if (canSend) onSend(value) }),
                maxLines = 5,
                decorationBox = { inner ->
                    Box {
                        if (value.isEmpty()) {
                            Text(
                                if (enabled) "Message your agent…" else "Add an agent to start chatting",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                style = MaterialTheme.typography.bodyLarge,
                            )
                        }
                        inner()
                    }
                },
            )
            Surface(
                color = if (canSend) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                shape = CircleShape,
                modifier = Modifier.size(42.dp).clickable(enabled = canSend) { onSend(value) },
            ) {
                Box(contentAlignment = Alignment.Center) {
                    if (isSending) {
                        Text("…", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 22.sp)
                    } else {
                        Icon(
                            Icons.Filled.ArrowForward,
                            contentDescription = "Send message",
                            tint = if (canSend) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ConversationCard(conversation: MobileConversation, onClick: () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
    ) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 15.dp), verticalAlignment = Alignment.CenterVertically) {
            Surface(color = Color(0xFF29243D), shape = RoundedCornerShape(14.dp), modifier = Modifier.size(42.dp)) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.Home, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                }
            }
            Spacer(Modifier.width(13.dp))
            Column(Modifier.weight(1f)) {
                Text(conversation.title.ifBlank { "Untitled chat" }, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(3.dp))
                Text(
                    if (conversation.messageCount == 1) "1 message" else "${conversation.messageCount} messages",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Icon(Icons.Filled.ArrowForward, contentDescription = "Open chat", tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun AgentWorkspace(
    agents: List<MobileAgent>,
    selectedAgent: MobileAgent?,
    onSelectAgent: (MobileAgent) -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 20.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("People on your team", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Medium)
                Text("Each agent keeps its own role and model.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (agents.isEmpty()) {
            item { EmptyCard("No agents yet", "Set up a provider and agent in Loom on desktop first.") }
        }
        items(agents, key = { it.id }) { agent ->
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(22.dp),
                border = BorderStroke(1.dp, if (selectedAgent?.id == agent.id) MaterialTheme.colorScheme.primary.copy(alpha = 0.6f) else MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
                modifier = Modifier.fillMaxWidth().clickable { onSelectAgent(agent) },
            ) {
                Column(Modifier.padding(17.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        AgentDot(agent, 42.dp)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(agent.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            Text(agent.providerName.ifBlank { "Compatible provider" }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (selectedAgent?.id == agent.id) Text("Selected", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelMedium)
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
                    Text(agent.model.ifBlank { "Model not specified" }, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
private fun SettingsWorkspace(
    serviceOnline: Boolean,
    providers: List<MobileProvider>,
    agentCount: Int,
    serverUrl: String,
    connectedServerUrl: String,
    serverToken: String,
    connectionStatus: String,
    isConnecting: Boolean,
    onServerUrlChange: (String) -> Unit,
    onServerTokenChange: (String) -> Unit,
    onConnect: () -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 20.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Settings", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Medium)
                Text("Connect to the Loom desktop server that owns your chats and agents.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = serverUrl,
                    onValueChange = onServerUrlChange,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Desktop server address") },
                    placeholder = { Text("http://12.0.0.5:8787") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next),
                )
                OutlinedTextField(
                    value = serverToken,
                    onValueChange = onServerTokenChange,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Server token") },
                    supportingText = { Text("Enter the token configured for the desktop server.") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                )
                Button(onClick = onConnect, enabled = !isConnecting && serverUrl.isNotBlank(), modifier = Modifier.fillMaxWidth()) {
                    Text(if (isConnecting) "Connecting…" else "Connect to Loom")
                }
                Text(
                    "The normal desktop window listens on this computer only. Start Loom's official server mode for LAN access, then enter its IP and token here. Example: http://12.0.0.5:8788.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
        item {
            SettingsCard("Desktop server", if (serviceOnline) "Connected · $connectedServerUrl" else connectionStatus, serviceOnline)
        }
        item {
            SettingsCard("Agents", "$agentCount configured", agentCount > 0)
        }
        item {
            SectionHeading("PROVIDERS", "Connection status")
        }
        if (providers.isEmpty()) {
            item { EmptyCard("No providers configured", "Connect a provider in the desktop app to make it available here.") }
        } else {
            items(providers, key = { it.id }) { provider ->
                SettingsCard(provider.name, if (provider.hasKey) "Connected" else "Needs credentials", provider.hasKey)
            }
        }
        item {
            Text("Chats, agents, and provider settings come from the connected desktop server.", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp))
        }
    }
}

@Composable
private fun SettingsCard(title: String, value: String, good: Boolean) {
    Surface(color = MaterialTheme.colorScheme.surface, shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 15.dp), verticalAlignment = Alignment.CenterVertically) {
            Surface(color = if (good) Color(0xFF233A37) else Color(0xFF3B2C27), shape = CircleShape, modifier = Modifier.size(10.dp)) {}
            Spacer(Modifier.width(12.dp))
            Text(title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            Text(value, style = MaterialTheme.typography.bodySmall, color = if (good) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun AgentSummary(agent: MobileAgent, compact: Boolean = false) {
    Surface(
        color = Color(0xFF191728),
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth().padding(horizontal = if (compact) 14.dp else 0.dp, vertical = if (compact) 6.dp else 0.dp),
    ) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = if (compact) 10.dp else 12.dp), verticalAlignment = Alignment.CenterVertically) {
            AgentDot(agent, if (compact) 25.dp else 30.dp)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(agent.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(
                    listOf(agent.providerName, agent.model).filter(String::isNotBlank).joinToString(" · ").ifBlank { "Your selected agent" },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (compact) Text("ACTIVE", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary)
        }
    }
}

@Composable
private fun AgentDot(agent: MobileAgent, size: androidx.compose.ui.unit.Dp) {
    val agentColor = runCatching { Color(AndroidColor.parseColor(agent.color)) }.getOrDefault(MaterialTheme.colorScheme.primary)
    Surface(color = agentColor.copy(alpha = 0.2f), shape = CircleShape, modifier = Modifier.size(size)) {
        Box(contentAlignment = Alignment.Center) {
            Text(agent.name.firstOrNull()?.uppercase() ?: "A", color = agentColor, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
private fun SectionHeading(title: String, subtitle: String, modifier: Modifier = Modifier) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.secondary, letterSpacing = 1.2.sp, fontWeight = FontWeight.SemiBold)
        Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun EmptyCard(title: String, body: String) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(17.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium)
            Text(body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun StatusNotice(message: String, onDismiss: () -> Unit) {
    Surface(
        color = Color(0xFF39272D),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 5.dp),
    ) {
        Row(Modifier.padding(start = 13.dp, end = 6.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(message, style = MaterialTheme.typography.bodySmall, color = Color(0xFFFFD9DE), modifier = Modifier.weight(1f))
            IconButton(onClick = onDismiss) { Text("×", color = Color(0xFFFFD9DE), fontSize = 20.sp) }
        }
    }
}
