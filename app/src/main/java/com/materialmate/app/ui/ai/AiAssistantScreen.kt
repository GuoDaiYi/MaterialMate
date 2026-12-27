package com.materialmate.app.ui.ai

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.AddComment
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.Cancel
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.ShoppingCart
import androidx.compose.material.icons.outlined.StopCircle
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.materialmate.app.data.ai.AiChatMessage
import com.materialmate.app.data.ai.AiConversationSummary
import com.materialmate.app.data.ai.ChatRole
import com.materialmate.app.data.ai.PendingActionStatus
import com.materialmate.app.data.ai.PendingToolAction
import com.materialmate.app.data.ai.ToolTraceItem
import com.materialmate.app.di.AppContainer
import com.materialmate.app.ui.theme.WorkshopCard
import com.materialmate.app.ui.theme.appStrings
import com.materialmate.app.ui.theme.tnum
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AiAssistantScreen(
    container: AppContainer,
    snackbarHostState: SnackbarHostState,
    sessionNonce: Int = 0,
    onClose: () -> Unit
) {
    val s = appStrings
    val scheme = MaterialTheme.colorScheme
    val viewModel: AiAssistantViewModel = viewModel(factory = AiAssistantViewModel.factory(container))
    val state by viewModel.state.collectAsStateWithLifecycle()

    var inputText by remember { mutableStateOf("") }
    var showSettings by remember { mutableStateOf(false) }
    var showHistory by remember { mutableStateOf(false) }
    var showClearAllDialog by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val aiSnackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(sessionNonce) {
        viewModel.ensureFreshSession(sessionNonce)
    }

    BackHandler(onBack = onClose)

    LaunchedEffect(viewModel, aiSnackbarHostState) {
        viewModel.toastMessages.collect { text ->
            aiSnackbarHostState.showSnackbar(text)
        }
    }

    LaunchedEffect(state.messages.size, state.isThinking) {
        val lastIndex = state.messages.size + (if (state.isThinking) 1 else 0) - 1
        if (lastIndex >= 0) {
            listState.animateScrollToItem(lastIndex)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(scheme.background)
            .statusBarsPadding()
            .imePadding()
    ) {
        // Top header bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onClose, modifier = Modifier.size(48.dp)) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                    contentDescription = s.back,
                    tint = scheme.onBackground
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = s.aiTitle,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = scheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = if (state.config.hasApiKey) {
                        "${state.config.provider.displayName(s.isEnglish)} · ${state.config.model}"
                    } else {
                        s.aiSubtitleUnconfigured
                    },
                    style = MaterialTheme.typography.labelSmall.tnum(),
                    color = if (state.config.hasApiKey) scheme.primary else scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(onClick = { showHistory = true }, modifier = Modifier.size(48.dp)) {
                Icon(
                    imageVector = Icons.Outlined.History,
                    contentDescription = s.aiHistoryTitle,
                    tint = scheme.onBackground
                )
            }
            if (state.messages.isNotEmpty()) {
                IconButton(
                    onClick = { viewModel.startNewConversation() },
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.AddComment,
                        contentDescription = s.aiNewChat,
                        tint = scheme.onBackground
                    )
                }
            }
            IconButton(
                onClick = {
                    viewModel.clearTestResult()
                    showSettings = true
                },
                modifier = Modifier.size(48.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.Settings,
                    contentDescription = s.aiSettingsTitle,
                    tint = scheme.onBackground
                )
            }
        }
        HorizontalDivider(color = scheme.outlineVariant.copy(alpha = 0.65f))

        // Message stream / empty state
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            if (!state.config.hasApiKey && state.messages.isEmpty()) {
                UnconfiguredState(
                    onConfigure = {
                        viewModel.clearTestResult()
                        showSettings = true
                    }
                )
            } else if (state.messages.isEmpty()) {
                WelcomeState(
                    onPickPrompt = { prompt ->
                        viewModel.sendMessage(prompt, s.isEnglish)
                    }
                )
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(items = state.messages, key = { it.id }) { msg ->
                        ChatMessageItem(
                            message = msg,
                            onApprove = { callId -> viewModel.resolveAction(msg.id, callId, true, s.isEnglish) },
                            onReject = { callId -> viewModel.resolveAction(msg.id, callId, false, s.isEnglish) },
                            onApproveAll = { viewModel.resolveAllPendingActions(msg.id, true, s.isEnglish) },
                            onRejectAll = { viewModel.resolveAllPendingActions(msg.id, false, s.isEnglish) }
                        )
                    }
                    if (state.isThinking) {
                        item(key = "thinking") {
                            ThinkingBubble(
                                label = state.progressLabel.ifBlank { s.loading },
                                onStop = { viewModel.cancelInFlight() }
                            )
                        }
                    }
                }
            }
        }

        // IME-aware local Snackbar sits directly above the composer bar so feedback is never covered by the keyboard.
        SnackbarHost(
            hostState = aiSnackbarHostState,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 4.dp)
        ) { data ->
            Snackbar(
                snackbarData = data,
                shape = RoundedCornerShape(14.dp),
                containerColor = scheme.inverseSurface,
                contentColor = scheme.inverseOnSurface,
                actionColor = scheme.inversePrimary
            )
        }

        // Composer bar
        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = scheme.surface,
            border = BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.7f))
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = inputText,
                    onValueChange = { inputText = it },
                    placeholder = {
                        Text(
                            text = s.aiInputPlaceholder,
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    maxLines = 4,
                    shape = RoundedCornerShape(20.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = scheme.primary,
                        unfocusedBorderColor = scheme.outlineVariant
                    ),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(
                        onSend = {
                            if (inputText.isNotBlank() && !state.isThinking) {
                                val toSend = inputText
                                inputText = ""
                                viewModel.sendMessage(toSend, s.isEnglish)
                            }
                        }
                    ),
                    modifier = Modifier.weight(1f)
                )

                val canSend = inputText.isNotBlank() && !state.isThinking
                Surface(
                    onClick = {
                        if (!state.config.hasApiKey) {
                            viewModel.clearTestResult()
                            showSettings = true
                        } else if (canSend) {
                            val toSend = inputText
                            inputText = ""
                            viewModel.sendMessage(toSend, s.isEnglish)
                        }
                    },
                    enabled = !state.config.hasApiKey || canSend,
                    shape = CircleShape,
                    color = if (canSend || !state.config.hasApiKey) scheme.primary else scheme.surfaceContainerHigh,
                    modifier = Modifier.size(48.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (state.config.hasApiKey) {
                                Icons.AutoMirrored.Outlined.Send
                            } else {
                                Icons.Outlined.Key
                            },
                            contentDescription = if (state.config.hasApiKey) s.aiSend else s.aiConfigure,
                            tint = if (canSend || !state.config.hasApiKey) scheme.onPrimary else scheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }
    }

    if (showSettings) {
        AiSettingsSheet(
            config = state.config,
            testingConnection = state.testingConnection,
            testResult = state.testResult,
            fetchingModels = state.fetchingModels,
            fetchedModels = state.fetchedModels,
            fetchModelsError = state.fetchModelsError,
            onDismiss = { showSettings = false },
            onFetchModels = { url, key ->
                viewModel.fetchAvailableModels(url, key, s.isEnglish)
            },
            onClearFetchedModels = { viewModel.clearFetchedModels() },
            onTestConnection = { url, model, key ->
                viewModel.testConnection(url, model, key, s.isEnglish)
            },
            onClearKey = { viewModel.clearApiKey(s.isEnglish) },
            onSave = { provider, url, model, instruction, newKey ->
                viewModel.saveConfig(
                    provider = provider,
                    baseUrl = url,
                    model = model,
                    customInstruction = instruction,
                    newApiKey = newKey,
                    isEnglish = s.isEnglish,
                    onSaved = { showSettings = false }
                )
            }
        )
    }

    if (showHistory) {
        AiConversationHistorySheet(
            conversations = state.conversations,
            activeId = state.activeConversationId,
            onDismiss = { showHistory = false },
            onNewChat = {
                showHistory = false
                viewModel.startNewConversation()
            },
            onSelect = { id ->
                showHistory = false
                viewModel.openConversation(id)
            },
            onDelete = { id -> viewModel.deleteConversation(id, s.isEnglish) },
            onClearAll = { showClearAllDialog = true }
        )
    }

    if (showClearAllDialog) {
        AlertDialog(
            onDismissRequest = { showClearAllDialog = false },
            title = { Text(s.aiClearAllHistoryTitle) },
            text = { Text(s.aiClearAllHistoryBody) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showClearAllDialog = false
                        showHistory = false
                        viewModel.clearAllConversations(s.isEnglish)
                    }
                ) {
                    Text(s.confirm, color = scheme.error, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearAllDialog = false }) {
                    Text(s.cancel)
                }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AiConversationHistorySheet(
    conversations: List<AiConversationSummary>,
    activeId: String?,
    onDismiss: () -> Unit,
    onNewChat: () -> Unit,
    onSelect: (String) -> Unit,
    onDelete: (String) -> Unit,
    onClearAll: () -> Unit
) {
    val s = appStrings
    val scheme = MaterialTheme.colorScheme
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val timeFmt = remember { DateTimeFormatter.ofPattern("MM-dd HH:mm", Locale.ROOT) }
    val zone = remember { ZoneId.systemDefault() }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = scheme.surfaceContainerLow
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Outlined.History,
                    contentDescription = null,
                    tint = scheme.primary,
                    modifier = Modifier.size(21.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = s.aiHistoryTitle,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = scheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
                if (conversations.isNotEmpty()) {
                    TextButton(onClick = onClearAll) {
                        Icon(Icons.Outlined.DeleteSweep, contentDescription = null, tint = scheme.error, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(s.aiClearAllHistory, color = scheme.error)
                    }
                }
            }

            Button(
                onClick = onNewChat,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 46.dp)
            ) {
                Icon(Icons.Outlined.AddComment, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(s.aiNewChat, fontWeight = FontWeight.Bold)
            }

            if (conversations.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 28.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = s.aiHistoryEmpty,
                        style = MaterialTheme.typography.bodyMedium,
                        color = scheme.onSurfaceVariant
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(items = conversations, key = { it.id }) { item ->
                        val isActive = item.id == activeId
                        val tsText = remember(item.updatedAtMillis) {
                            Instant.ofEpochMilli(item.updatedAtMillis).atZone(zone).format(timeFmt)
                        }
                        Surface(
                            onClick = { onSelect(item.id) },
                            shape = RoundedCornerShape(16.dp),
                            color = if (isActive) scheme.primaryContainer.copy(alpha = 0.45f) else scheme.surface,
                            border = BorderStroke(
                                1.dp,
                                if (isActive) scheme.primary.copy(alpha = 0.5f) else scheme.outlineVariant
                            ),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 14.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            text = item.title,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = scheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false)
                                        )
                                        if (isActive) {
                                            Surface(
                                                shape = RoundedCornerShape(999.dp),
                                                color = scheme.primary
                                            ) {
                                                Text(
                                                    text = s.aiCurrentSessionTag,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = scheme.onPrimary,
                                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                                                )
                                            }
                                        }
                                    }
                                    Text(
                                        text = "$tsText · ${s.aiMessageCount(item.messageCount)}",
                                        style = MaterialTheme.typography.labelSmall.tnum(),
                                        color = scheme.onSurfaceVariant
                                    )
                                }
                                IconButton(
                                    onClick = { onDelete(item.id) },
                                    modifier = Modifier.size(44.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.DeleteOutline,
                                        contentDescription = s.delete,
                                        tint = scheme.onSurfaceVariant,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun UnconfiguredState(onConfigure: () -> Unit) {
    val s = appStrings
    val scheme = MaterialTheme.colorScheme
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        WorkshopCard(cornerRadius = 24.dp) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(22.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .clip(CircleShape)
                        .background(scheme.primaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Key,
                        contentDescription = null,
                        tint = scheme.primary,
                        modifier = Modifier.size(28.dp)
                    )
                }
                Text(
                    text = s.aiUnconfiguredTitle,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = scheme.onSurface
                )
                Text(
                    text = s.aiUnconfiguredBody,
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant
                )
                Spacer(Modifier.height(4.dp))
                Button(
                    onClick = onConfigure,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                ) {
                    Icon(Icons.Outlined.Settings, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(s.aiConfigureNow, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun WelcomeState(onPickPrompt: (String) -> Unit) {
    val s = appStrings
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .size(56.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(scheme.primaryContainer),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Outlined.AutoAwesome,
                contentDescription = null,
                tint = scheme.primary,
                modifier = Modifier.size(28.dp)
            )
        }
        Spacer(Modifier.height(14.dp))
        Text(
            text = s.aiWelcomeTitle,
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            color = scheme.onBackground
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = s.aiWelcomeBody,
            style = MaterialTheme.typography.bodySmall,
            color = scheme.onSurfaceVariant
        )
        Spacer(Modifier.height(22.dp))
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            PromptCard(
                icon = Icons.Outlined.BarChart,
                title = s.aiPromptSummaryTitle,
                prompt = s.aiPromptSummaryText,
                onClick = { onPickPrompt(s.aiPromptSummaryText) }
            )
            PromptCard(
                icon = Icons.Outlined.ShoppingCart,
                title = s.aiPromptRestockTitle,
                prompt = s.aiPromptRestockText,
                onClick = { onPickPrompt(s.aiPromptRestockText) }
            )
            PromptCard(
                icon = Icons.Outlined.Inventory2,
                title = s.aiPromptConsumeTitle,
                prompt = s.aiPromptConsumeText,
                onClick = { onPickPrompt(s.aiPromptConsumeText) }
            )
            PromptCard(
                icon = Icons.Outlined.AutoAwesome,
                title = s.aiPromptInboundTitle,
                prompt = s.aiPromptInboundText,
                onClick = { onPickPrompt(s.aiPromptInboundText) }
            )
        }
    }
}

@Composable
private fun PromptCard(
    icon: ImageVector,
    title: String,
    prompt: String,
    onClick: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    WorkshopCard(cornerRadius = 18.dp, onClick = onClick) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(scheme.secondaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, contentDescription = null, tint = scheme.primary, modifier = Modifier.size(18.dp))
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = scheme.onSurface
                )
                Text(
                    text = prompt,
                    style = MaterialTheme.typography.labelSmall,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun ChatMessageItem(
    message: AiChatMessage,
    onApprove: (callId: String) -> Unit,
    onReject: (callId: String) -> Unit,
    onApproveAll: () -> Unit,
    onRejectAll: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    if (message.role == ChatRole.USER) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End
        ) {
            Surface(
                shape = RoundedCornerShape(topStart = 18.dp, topEnd = 6.dp, bottomStart = 18.dp, bottomEnd = 18.dp),
                color = scheme.primary,
                modifier = Modifier.widthIn(max = 300.dp)
            ) {
                Text(
                    text = message.text,
                    style = MaterialTheme.typography.bodyMedium,
                    color = scheme.onPrimary,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                )
            }
        }
    } else {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (message.toolTraces.isNotEmpty()) {
                ToolTraceRow(traces = message.toolTraces)
            }
            if (message.text.isNotBlank()) {
                Surface(
                    shape = RoundedCornerShape(topStart = 6.dp, topEnd = 18.dp, bottomStart = 18.dp, bottomEnd = 18.dp),
                    color = if (message.isError) scheme.errorContainer else scheme.surface,
                    border = BorderStroke(
                        1.dp,
                        if (message.isError) scheme.error.copy(alpha = 0.35f) else scheme.outlineVariant
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    AssistantMarkdownContent(
                        raw = message.text,
                        isError = message.isError,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp)
                    )
                }
            }
            val pendingItems = message.pendingActions.filter { it.status == PendingActionStatus.PENDING }
            val hasExecuting = message.pendingActions.any { it.status == PendingActionStatus.EXECUTING }
            if (pendingItems.size >= 2) {
                BatchActionBar(
                    pendingCount = pendingItems.size,
                    hasDestructive = pendingItems.any { it.isDestructive },
                    isExecuting = hasExecuting,
                    onApproveAll = onApproveAll,
                    onRejectAll = onRejectAll
                )
            }
            message.pendingActions.forEach { action ->
                PendingActionCard(
                    action = action,
                    onApprove = { onApprove(action.callId) },
                    onReject = { onReject(action.callId) }
                )
            }
        }
    }
}

@Composable
private fun BatchActionBar(
    pendingCount: Int,
    hasDestructive: Boolean,
    isExecuting: Boolean,
    onApproveAll: () -> Unit,
    onRejectAll: () -> Unit
) {
    val s = appStrings
    val scheme = MaterialTheme.colorScheme
    val accent = if (hasDestructive) scheme.error else scheme.primary
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = if (hasDestructive) scheme.errorContainer.copy(alpha = 0.5f) else scheme.primaryContainer.copy(alpha = 0.55f),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.4f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = if (hasDestructive) Icons.Outlined.WarningAmber else Icons.Outlined.AutoAwesome,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = if (isExecuting) s.aiBatchRunning else s.aiBatchPendingHeader(pendingCount),
                    style = MaterialTheme.typography.labelLarge.tnum(),
                    fontWeight = FontWeight.Bold,
                    color = scheme.onSurface
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onRejectAll,
                    enabled = !isExecuting,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 42.dp)
                ) {
                    Text(s.aiCancelAll, fontWeight = FontWeight.SemiBold, maxLines = 1)
                }
                Button(
                    onClick = onApproveAll,
                    enabled = !isExecuting,
                    shape = RoundedCornerShape(12.dp),
                    colors = if (hasDestructive) {
                        ButtonDefaults.buttonColors(containerColor = scheme.error, contentColor = scheme.onError)
                    } else {
                        ButtonDefaults.buttonColors()
                    },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 42.dp)
                ) {
                    Text(s.aiConfirmAll, fontWeight = FontWeight.Bold, maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun ToolTraceRow(traces: List<ToolTraceItem>) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        traces.forEach { trace ->
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = scheme.surfaceContainer
            ) {
                Text(
                    text = "${trace.label} · ${trace.summary}",
                    style = MaterialTheme.typography.labelSmall.tnum(),
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                )
            }
        }
    }
}

@Composable
private fun PendingActionCard(
    action: PendingToolAction,
    onApprove: () -> Unit,
    onReject: () -> Unit
) {
    val s = appStrings
    val scheme = MaterialTheme.colorScheme
    val accentColor = if (action.isDestructive) scheme.error else scheme.primary
    val badgeBg = if (action.isDestructive) scheme.errorContainer else scheme.primaryContainer
    val badgeFg = if (action.isDestructive) scheme.onErrorContainer else scheme.onPrimaryContainer

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = scheme.surface,
        border = BorderStroke(1.5.dp, accentColor.copy(alpha = 0.5f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(shape = RoundedCornerShape(999.dp), color = badgeBg) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.WarningAmber,
                            contentDescription = null,
                            tint = badgeFg,
                            modifier = Modifier.size(13.dp)
                        )
                        Text(
                            text = if (action.isDestructive) s.aiRiskDestructive else s.aiRiskNormal,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = badgeFg
                        )
                    }
                }
                Text(
                    text = action.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = scheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
            }

            if (action.summary.isNotBlank()) {
                Text(
                    text = action.summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant
                )
            }

            if (action.details.isNotEmpty()) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = scheme.surfaceContainer
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        action.details.forEach { (k, v) ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = k,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = scheme.onSurfaceVariant
                                )
                                Spacer(Modifier.width(12.dp))
                                Text(
                                    text = v,
                                    style = MaterialTheme.typography.labelSmall.tnum(),
                                    fontWeight = FontWeight.SemiBold,
                                    color = scheme.onSurface
                                )
                            }
                        }
                    }
                }
            }

            when (action.status) {
                PendingActionStatus.PENDING -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = onReject,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 44.dp)
                        ) {
                            Text(s.aiCancelAction, fontWeight = FontWeight.SemiBold)
                        }
                        Button(
                            onClick = onApprove,
                            shape = RoundedCornerShape(12.dp),
                            colors = if (action.isDestructive) {
                                ButtonDefaults.buttonColors(
                                    containerColor = scheme.error,
                                    contentColor = scheme.onError
                                )
                            } else {
                                ButtonDefaults.buttonColors()
                            },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 44.dp)
                        ) {
                            Text(s.aiConfirmAction, fontWeight = FontWeight.Bold)
                        }
                    }
                }
                PendingActionStatus.EXECUTING -> {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        Text(
                            text = s.aiActionExecuting,
                            style = MaterialTheme.typography.labelMedium,
                            color = scheme.onSurfaceVariant
                        )
                    }
                }
                PendingActionStatus.EXECUTED -> {
                    StatusBanner(
                        icon = Icons.Outlined.CheckCircle,
                        label = action.resultMessage ?: s.aiActionExecuted,
                        containerColor = scheme.primaryContainer,
                        contentColor = scheme.onPrimaryContainer
                    )
                }
                PendingActionStatus.REJECTED -> {
                    StatusBanner(
                        icon = Icons.Outlined.Cancel,
                        label = action.resultMessage ?: s.aiActionCancelled,
                        containerColor = scheme.surfaceContainerHigh,
                        contentColor = scheme.onSurfaceVariant
                    )
                }
                PendingActionStatus.FAILED -> {
                    StatusBanner(
                        icon = Icons.Outlined.ErrorOutline,
                        label = action.resultMessage ?: s.aiActionFailed,
                        containerColor = scheme.errorContainer,
                        contentColor = scheme.onErrorContainer
                    )
                }
            }
        }
    }
}

@Composable
private fun StatusBanner(
    icon: ImageVector,
    label: String,
    containerColor: androidx.compose.ui.graphics.Color,
    contentColor: androidx.compose.ui.graphics.Color
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(10.dp),
        color = containerColor
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(icon, contentDescription = null, tint = contentColor, modifier = Modifier.size(16.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = contentColor
            )
        }
    }
}

@Composable
private fun ThinkingBubble(
    label: String,
    onStop: () -> Unit
) {
    val s = appStrings
    val scheme = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = scheme.surfaceContainer
    ) {
        Row(
            modifier = Modifier.padding(start = 12.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            CircularProgressIndicator(modifier = Modifier.size(15.dp), strokeWidth = 2.dp)
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = scheme.onSurfaceVariant
            )
            TextButton(onClick = onStop, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)) {
                Icon(Icons.Outlined.StopCircle, contentDescription = null, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(4.dp))
                Text(s.aiStop)
            }
        }
    }
}

/**
 * Lightweight pure-Compose Markdown block renderer supporting:
 * - Markdown tables (`| a | b |` + `|---|---|`) rendered as clean rounded cards
 * - Horizontal rules (`---` / `***`) rendered as hairline dividers
 * - Headings, bullet lists, inline `**bold**`, and `` `code` ``
 */
private sealed interface MdBlock {
    data class Paragraph(val text: String) : MdBlock
    data object Rule : MdBlock
    data class Table(val headers: List<String>, val rows: List<List<String>>) : MdBlock
}

private fun parseMarkdownBlocks(raw: String): List<MdBlock> {
    val lines = raw.replace("\r\n", "\n").split('\n')
    val blocks = mutableListOf<MdBlock>()
    val paraBuffer = mutableListOf<String>()

    fun flushParagraph() {
        if (paraBuffer.isEmpty()) return
        val joined = paraBuffer.joinToString("\n").trimEnd()
        if (joined.isNotBlank()) blocks += MdBlock.Paragraph(joined)
        paraBuffer.clear()
    }

    fun isTableRow(line: String): Boolean {
        val t = line.trim()
        return t.startsWith("|") && t.contains("|") && t.count { it == '|' } >= 2
    }

    fun isSeparatorRow(line: String): Boolean {
        val t = line.trim().trim('|')
        if (t.isEmpty()) return false
        return t.split('|').all { cell ->
            val c = cell.trim()
            c.isNotEmpty() && c.all { it == '-' || it == ':' }
        }
    }

    fun splitCells(line: String): List<String> =
        line.trim().trim('|').split('|').map { it.trim() }

    var i = 0
    while (i < lines.size) {
        val line = lines[i]
        val trimmed = line.trim()
        when {
            trimmed.matches(Regex("^[-*_]{3,}$")) -> {
                flushParagraph()
                blocks += MdBlock.Rule
                i++
            }
            isTableRow(line) && i + 1 < lines.size && isSeparatorRow(lines[i + 1]) -> {
                flushParagraph()
                val headers = splitCells(line)
                i += 2
                val rows = mutableListOf<List<String>>()
                while (i < lines.size && isTableRow(lines[i]) && !isSeparatorRow(lines[i])) {
                    rows += splitCells(lines[i])
                    i++
                }
                blocks += MdBlock.Table(headers, rows)
            }
            trimmed.isEmpty() -> {
                flushParagraph()
                i++
            }
            else -> {
                paraBuffer += line
                i++
            }
        }
    }
    flushParagraph()
    return blocks
}

@Composable
private fun AssistantMarkdownContent(
    raw: String,
    isError: Boolean,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    val textColor = if (isError) scheme.onErrorContainer else scheme.onSurface
    val blocks = remember(raw) { parseMarkdownBlocks(raw) }
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        blocks.forEach { block ->
            when (block) {
                is MdBlock.Rule -> HorizontalDivider(
                    thickness = 1.dp,
                    color = scheme.outlineVariant.copy(alpha = 0.6f)
                )
                is MdBlock.Paragraph -> {
                    val annotated = remember(block.text) { formatSimpleMarkdown(block.text) }
                    Text(
                        text = annotated,
                        style = MaterialTheme.typography.bodyMedium.tnum(),
                        color = textColor
                    )
                }
                is MdBlock.Table -> {
                    val colCount = maxOf(
                        block.headers.size,
                        block.rows.maxOfOrNull { it.size } ?: 0
                    ).coerceAtLeast(1)
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        color = scheme.surfaceContainer
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            // Header row
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(scheme.surfaceContainerHigh.copy(alpha = 0.6f))
                                    .padding(horizontal = 10.dp, vertical = 7.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                for (c in 0 until colCount) {
                                    Text(
                                        text = formatSimpleMarkdown(block.headers.getOrElse(c) { "" }),
                                        style = MaterialTheme.typography.labelSmall.tnum(),
                                        fontWeight = FontWeight.Bold,
                                        color = scheme.onSurface,
                                        modifier = Modifier.weight(if (c == 0 && colCount == 2) 0.36f else 1f)
                                    )
                                }
                            }
                            block.rows.forEachIndexed { rIdx, row ->
                                if (rIdx > 0) {
                                    HorizontalDivider(
                                        thickness = 0.5.dp,
                                        color = scheme.outlineVariant.copy(alpha = 0.45f)
                                    )
                                }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 10.dp, vertical = 7.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    for (c in 0 until colCount) {
                                        Text(
                                            text = formatSimpleMarkdown(row.getOrElse(c) { "" }),
                                            style = MaterialTheme.typography.labelSmall.tnum(),
                                            color = if (c == 0 && colCount == 2) scheme.onSurfaceVariant else scheme.onSurface,
                                            modifier = Modifier.weight(if (c == 0 && colCount == 2) 0.36f else 1f)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun formatSimpleMarkdown(raw: String): AnnotatedString = buildAnnotatedString {
    val lines = raw.replace("\r\n", "\n").split('\n')
    lines.forEachIndexed { lineIndex, originalLine ->
        if (lineIndex > 0) append('\n')
        var line = originalLine
        val isHeading = line.startsWith("#")
        if (isHeading) {
            line = line.trimStart('#').trimStart()
        } else if (line.startsWith("- ") || line.startsWith("* ")) {
            append("• ")
            line = line.substring(2)
        }
        val lineStart = length
        var i = 0
        while (i < line.length) {
            if (line.startsWith("**", i)) {
                val end = line.indexOf("**", i + 2)
                if (end > i + 2) {
                    val start = length
                    append(line.substring(i + 2, end))
                    addStyle(SpanStyle(fontWeight = FontWeight.Bold), start, length)
                    i = end + 2
                    continue
                }
            }
            if (line[i] == '`') {
                val end = line.indexOf('`', i + 1)
                if (end > i + 1) {
                    val start = length
                    append(line.substring(i + 1, end))
                    addStyle(SpanStyle(fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Medium), start, length)
                    i = end + 1
                    continue
                }
            }
            append(line[i])
            i++
        }
        if (isHeading && length > lineStart) {
            addStyle(SpanStyle(fontWeight = FontWeight.Bold), lineStart, length)
        }
    }
}
