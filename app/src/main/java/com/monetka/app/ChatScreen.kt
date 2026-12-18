package com.monetka.app

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ChatBubble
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
    var messages by remember(conversation.id) { mutableStateOf<List<MonetkaMessagePreview>>(emptyList()) }
    var myUserId by remember(conversation.id) { mutableStateOf("") }
    var loading by remember(conversation.id) { mutableStateOf(true) }
    var error by remember(conversation.id) { mutableStateOf("") }

    LaunchedEffect(conversation.id) {
        try {
            val result = withContext(Dispatchers.IO) {
                Pair(ChatRepository.currentUserId(), ChatRepository.loadMessagePreviews(conversation.id))
            }
            myUserId = result.first
            messages = result.second
        } catch (e: Exception) {
            error = e.message ?: "Не удалось загрузить сообщения"
        } finally {
            loading = false
        }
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
                Text(error, color = MaterialTheme.colorScheme.error)
            }
            messages.isEmpty() -> Box(Modifier.weight(1f).fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                Text("Это начало вашей переписки.", color = Muted)
            }
            else -> LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(messages, key = { it.id }) { message ->
                    val mine = message.senderId == myUserId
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
                            Text(
                                "Зашифрованное сообщение · ${message.messageType}",
                                color = Ink,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                fontSize = 13.sp
                            )
                        }
                    }
                }
            }
        }
        Column(Modifier.fillMaxWidth().background(Color.White).padding(12.dp)) {
            Text(
                "Отправка будет включена после настройки и проверки Signal Protocol. Пока приложение не отправляет открытый текст.",
                color = Muted,
                fontSize = 12.sp
            )
            Spacer(Modifier.size(8.dp))
            OutlinedTextField(
                value = "",
                onValueChange = {},
                enabled = false,
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("Сообщение пока недоступно") },
                readOnly = true,
                singleLine = true
            )
        }
    }
}
