package com.monetka.app

import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ChatBubble
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Send
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun ChatHomeScreen(
    createdConversationId: String,
    onFindPeople: () -> Unit
) {
    var conversations by remember { mutableStateOf<List<MonetkaConversation>>(emptyList()) }
    var selected by remember { mutableStateOf<MonetkaConversation?>(null) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()

    fun refresh() {
        scope.launch {
            loading = true
            error = ""
            try {
                conversations = withContext(Dispatchers.IO) { ChatRepository.loadConversations() }
                if (createdConversationId.isNotBlank()) {
                    selected = conversations.firstOrNull { it.id == createdConversationId }
                }
            } catch (e: Exception) {
                error = e.message ?: "Не удалось загрузить чаты"
            } finally {
                loading = false
            }
        }
    }

    LaunchedEffect(createdConversationId) { refresh() }

    val activeConversation = selected
    if (activeConversation != null) {
        ConversationScreen(
            conversation = activeConversation,
            onBack = { selected = null }
        )
        return
    }

    Column(
        modifier = Modifier.fillMaxSize().padding(horizontal = 22.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Сообщения", color = Ink, fontSize = 29.sp, fontWeight = FontWeight.Bold)
        Button(onClick = onFindPeople, modifier = Modifier.fillMaxWidth()) {
            Text("Найти людей")
        }
        if (loading) {
            Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        } else if (error.isNotBlank()) {
            Text(error, color = MaterialTheme.colorScheme.error)
            Button(onClick = { refresh() }) { Text("Повторить") }
        } else if (conversations.isEmpty()) {
            Card(
                modifier = Modifier.fillMaxWidth().padding(top = 18.dp),
                colors = CardDefaults.cardColors(containerColor = Color.White),
                shape = RoundedCornerShape(22.dp)
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        modifier = Modifier.size(64.dp).background(Color(0xFFFFF1D2), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Filled.ChatBubble, contentDescription = null, tint = Gold)
                    }
                    Text("Пока нет чатов", color = Ink, fontSize = 18.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(top = 16.dp))
                    Text("Найди человека во вкладке «Люди» и создай личный диалог.",
                        color = Muted, fontSize = 13.sp, modifier = Modifier.padding(top = 7.dp))
                }
            }
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(conversations, key = { it.id }) { conversation ->
                    Card(
                        modifier = Modifier.fillMaxWidth().clickable { selected = conversation },
                        colors = CardDefaults.cardColors(containerColor = Color.White),
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier.size(44.dp).background(Color(0xFFFFF1D2), CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(conversation.title.take(1).uppercase(), color = Ink, fontWeight = FontWeight.Bold)
                            }
                            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                                Text(conversation.title, color = Ink, fontWeight = FontWeight.SemiBold)
                                Text(conversation.subtitle, color = Muted, fontSize = 12.sp)
                            }
                            Text("›", color = Gold, fontSize = 26.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ConversationScreen(
    conversation: MonetkaConversation,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var messages by remember(conversation.id) { mutableStateOf<List<MonetkaMessagePreview>>(emptyList()) }
    var decryptedMessages by remember(conversation.id) { mutableStateOf<Map<String, String>>(emptyMap()) }
    var decryptionErrors by remember(conversation.id) { mutableStateOf<Map<String, String>>(emptyMap()) }
    var decryptedImages by remember(conversation.id) { mutableStateOf<Map<String, androidx.compose.ui.graphics.ImageBitmap>>(emptyMap()) }
    var imageLoadErrors by remember(conversation.id) { mutableStateOf<Map<String, String>>(emptyMap()) }
    var expandedImage by remember { mutableStateOf<androidx.compose.ui.graphics.ImageBitmap?>(null) }
    var myUserId by remember(conversation.id) { mutableStateOf("") }
    var loading by remember(conversation.id) { mutableStateOf(true) }
    var refreshInProgress by remember(conversation.id) { mutableStateOf(false) }
    var refreshRequested by remember(conversation.id) { mutableStateOf(false) }
    var sending by remember { mutableStateOf(false) }
    var draft by remember { mutableStateOf("") }
    var error by remember(conversation.id) { mutableStateOf("") }
    var sendError by remember { mutableStateOf("") }

    fun refreshMessages(showLoading: Boolean = true) {
        scope.launch {
            if (refreshInProgress) {
                if (!showLoading) refreshRequested = true
                return@launch
            }
            refreshInProgress = true
            if (showLoading) loading = true
            error = ""
            try {
                val result = withContext(Dispatchers.IO) {
                    val userId = ChatRepository.currentUserId()
                    userId to ChatRepository.loadMessagePreviews(conversation.id)
                }
                myUserId = result.first
                messages = result.second
                val pending = result.second.filter {
                    it.id !in decryptedMessages && it.id !in decryptionErrors
                }
                val decoded = withContext(Dispatchers.IO) {
                    pending.associate { message ->
                        message.id to runCatching {
                            SignalSessionManager.decrypt(context, conversation.id, message, result.first)
                        }
                    }
                }
                decryptedMessages = decryptedMessages + decoded.mapNotNull { (id, value) ->
                    value.getOrNull()?.let { id to it }
                }.toMap()
                decryptionErrors = decryptionErrors + decoded.mapNotNull { (id, value) ->
                    value.exceptionOrNull()?.let { cause ->
                        val detail = cause.message?.replace(Regex("\\s+"), " ")?.take(180).orEmpty()
                        id to ("Ошибка расшифровки (${cause.javaClass.simpleName})" +
                            if (detail.isBlank()) "." else ": $detail")
                    }
                }.toMap()
            } catch (e: Exception) {
                if (showLoading) error = e.message ?: "Не удалось загрузить сообщения"
            } finally {
                if (showLoading) loading = false
                refreshInProgress = false
                if (refreshRequested) {
                    refreshRequested = false
                    refreshMessages(showLoading = false)
                }
            }
        }
    }

    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
        onResult = { uri ->
            if (uri != null) {
                sending = true
                sendError = ""
                scope.launch {
                    try {
                        withContext(Dispatchers.IO) {
                            SignalMediaManager.sendImage(context, conversation.id, uri)
                        }
                        refreshMessages()
                    } catch (e: Exception) {
                        sendError = e.message ?: "Не удалось отправить изображение."
                    } finally {
                        sending = false
                    }
                }
            }
        }
    )

    LaunchedEffect(conversation.id) {
        refreshMessages()
        RealtimeMessageWatcher.watch(
            conversationId = conversation.id,
            onNewMessage = {
                scope.launch {
                    kotlinx.coroutines.delay(250)
                    refreshMessages(showLoading = false)
                }
            }
        )
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().background(Color.White).padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.Filled.ArrowBack, contentDescription = "Назад", tint = Ink)
            }
            Column(Modifier.weight(1f)) {
                Text(conversation.title, color = Ink, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                Text(conversation.subtitle, color = Muted, fontSize = 12.sp)
            }
        }
        when {
            loading -> Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            error.isNotBlank() -> Box(Modifier.weight(1f).fillMaxWidth().padding(20.dp)) {
                Column {
                    Text(error, color = MaterialTheme.colorScheme.error)
                    Button(onClick = { refreshMessages() }, modifier = Modifier.padding(top = 8.dp)) {
                        Text("Повторить")
                    }
                }
            }
            messages.isEmpty() -> Box(Modifier.weight(1f).fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                Text("Это начало вашей переписки. Сообщения отправляются в зашифрованном виде.", color = Muted)
            }
            else -> LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(messages, key = { it.id }) { message ->
                    val mine = message.senderId == myUserId
                    val metadata = decryptedMessages[message.id]
                    if (message.messageType == "media" && metadata != null &&
                        message.id !in decryptionErrors &&
                        message.id !in decryptedImages && message.id !in imageLoadErrors
                    ) {
                        LaunchedEffect(message.id, metadata) {
                            try {
                                val image = withContext(Dispatchers.IO) {
                                    val bytes = SignalMediaManager.decryptImage(context, conversation.id, message, metadata)
                                    decodeImagePreview(bytes)
                                }
                                decryptedImages = decryptedImages + (message.id to image)
                                imageLoadErrors = imageLoadErrors - message.id
                            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                                // LazyColumn may dispose an off-screen item. Cancellation is normal;
                                // do not store it as a permanent image-loading failure.
                                throw cancelled
                            } catch (cause: Exception) {
                                imageLoadErrors = imageLoadErrors + (message.id to
                                    ((cause.message ?: cause.javaClass.simpleName)
                                        .replace(Regex("\\s+"), " ").take(180)))
                            }
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start
                    ) {
                        Card(
                            colors = CardDefaults.cardColors(
                                containerColor = if (mine) Color(0xFFFFE9B8) else Color.White
                            ),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            if (message.messageType == "media") {
                                val image = decryptedImages[message.id]
                                if (image != null) {
                                    Image(
                                        bitmap = image,
                                        contentDescription = "Зашифрованное изображение",
                                        contentScale = ContentScale.Fit,
                                        modifier = Modifier.widthIn(max = 260.dp).heightIn(max = 320.dp)
                                            .padding(6.dp)
                                            .clickable { expandedImage = image }
                                    )
                                } else {
                                    Text(
                                        decryptionErrors[message.id]
                                            ?: imageLoadErrors[message.id]?.let { "Не удалось загрузить изображение: $it" }
                                            ?: "Загрузка изображения…",
                                        color = Muted,
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                        fontSize = 13.sp
                                    )
                                }
                            } else {
                                Text(
                                    decryptedMessages[message.id] ?: decryptionErrors[message.id] ?: "Загрузка…",
                                    color = Ink,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                    fontSize = 13.sp
                                )
                            }
                        }
                    }
                }
            }
        }
        Column(Modifier.fillMaxWidth().background(Color.White).padding(12.dp)) {
            if (sendError.isNotBlank()) {
                Text(sendError, color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
                Spacer(Modifier.size(6.dp))
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Button(
                    enabled = !sending,
                    onClick = {
                        photoPicker.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                        )
                    }
                ) { Text("Фото") }
                Spacer(Modifier.size(6.dp))
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    enabled = !sending,
                    modifier = Modifier.weight(1f),
                    placeholder = { Text("Сообщение") },
                    singleLine = true
                )
                Spacer(Modifier.size(8.dp))
                Button(
                    enabled = draft.isNotBlank() && !sending,
                    onClick = {
                        val text = draft.trim()
                        val messageId = java.util.UUID.randomUUID().toString()
                        sending = true
                        sendError = ""
                        scope.launch {
                            try {
                                val encrypted = withContext(Dispatchers.IO) {
                                    SignalSessionManager.encrypt(context, conversation.id, messageId, text)
                                }
                                withContext(Dispatchers.IO) {
                                    val serverMessageId = ChatRepository.sendEncryptedMessage(conversation.id, messageId, encrypted)
                                    SignalSessionManager.cacheLocalCopy(context, serverMessageId, text)
                                }
                                draft = ""
                                refreshMessages()
                            } catch (e: Exception) {
                                sendError = e.message ?: "Не удалось отправить зашифрованное сообщение."
                            } finally {
                                sending = false
                            }
                        }
                    }
                ) {
                    if (sending) CircularProgressIndicator(modifier = Modifier.size(18.dp))
                    else Icon(Icons.Filled.Send, contentDescription = "Отправить")
                }
            }
        }
    }

    expandedImage?.let { image ->
        Dialog(
            onDismissRequest = { expandedImage = null },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Box(
                modifier = Modifier.fillMaxSize().background(Color.Black),
                contentAlignment = Alignment.Center
            ) {
                Image(
                    bitmap = image,
                    contentDescription = "Изображение в полном размере",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize().padding(12.dp)
                )
                IconButton(
                    onClick = { expandedImage = null },
                    modifier = Modifier.align(Alignment.TopEnd).padding(8.dp)
                        .background(Color(0x66000000), CircleShape)
                ) {
                    Icon(Icons.Filled.Close, contentDescription = "Закрыть просмотр", tint = Color.White)
                }
            }
        }
    }
}

private fun decodeImagePreview(bytes: ByteArray): androidx.compose.ui.graphics.ImageBitmap {
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    var sampleSize = 1
    while (options.outWidth / sampleSize > 1280 || options.outHeight / sampleSize > 1280) {
        sampleSize *= 2
    }
    options.inSampleSize = sampleSize
    options.inJustDecodeBounds = false
    val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        ?: throw IllegalStateException("Не удалось открыть изображение.")
    return bitmap.asImageBitmap()
}
