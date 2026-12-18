package com.monetka.app

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChatBubble
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.PersonSearch
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal val Ink = Color(0xFF171717)
internal val Gold = Color(0xFFD8A83E)
private val Canvas = Color(0xFFF7F5F0)
internal val Muted = Color(0xFF77736B)

class MainActivity : ComponentActivity() {
    private val authenticated = mutableStateOf(false)
    private val authMessage = mutableStateOf("")
    private val signalStatus = mutableStateOf("Не зарегистрировано")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        SessionStore.initialize(applicationContext)
        authenticated.value = SessionStore.hasSession()
        handleAuthIntent(intent)
        if (authenticated.value) initializeSignalDirectory()
        setContent {
            MaterialTheme {
                MonetkaApp(
                    authenticated = authenticated.value,
                    authMessage = authMessage.value,
                    signalStatus = signalStatus.value,
                    onGoogleSignIn = {
                        try {
                            authMessage.value = ""
                            GoogleOAuth.start(this)
                        } catch (e: Exception) {
                            authMessage.value = e.message ?: "Не удалось открыть Google"
                        }
                    },
                    onSignOut = {
                        SessionStore.clear()
                        authenticated.value = false
                        signalStatus.value = "Не зарегистрировано"
                    }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleAuthIntent(intent)
    }

    private fun initializeSignalDirectory() {
        signalStatus.value = "Подготовка защищённых ключей…"
        kotlinx.coroutines.MainScope().launch {
            val result = runCatching {
                withContext(Dispatchers.IO) {
                    SignalKeyManager.initialize(applicationContext)
                }
            }
            signalStatus.value = result.fold(
                onSuccess = { "Ключи устройства готовы" },
                onFailure = { "Ошибка: ${it.message ?: "не удалось зарегистрировать устройство"}" }
            )
        }
    }

    private fun handleAuthIntent(intent: Intent?) {
        val uri: Uri = intent?.data ?: return
        if (uri.scheme != GoogleOAuth.REDIRECT_SCHEME || uri.host != GoogleOAuth.REDIRECT_HOST || uri.path != "/callback") return
        val error = uri.getQueryParameter("error_description") ?: uri.getQueryParameter("error")
        if (error != null) {
            authMessage.value = "Вход Google не выполнен: $error"
            return
        }
        val code = uri.getQueryParameter("code")
        if (code.isNullOrBlank()) {
            authMessage.value = "Google не вернул код авторизации. Попробуй ещё раз."
            return
        }
        kotlinx.coroutines.MainScope().launch {
            try {
                withContext(Dispatchers.IO) { GoogleOAuth.exchangeCode(code) }
                authenticated.value = true
                authMessage.value = ""
                initializeSignalDirectory()
            } catch (e: Exception) {
                authMessage.value = e.message ?: "Не удалось завершить вход"
            }
        }
    }
}

@Composable
private fun MonetkaApp(
    authenticated: Boolean,
    authMessage: String,
    signalStatus: String,
    onGoogleSignIn: () -> Unit,
    onSignOut: () -> Unit
) {
    var selectedTab by remember { mutableIntStateOf(0) }
    var createdConversation by remember { mutableStateOf("") }

    if (!authenticated) {
        GoogleAuthScreen(message = authMessage, onGoogleSignIn = onGoogleSignIn)
        return
    }

    Surface(modifier = Modifier.fillMaxSize(), color = Canvas) {
        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(modifier = Modifier.size(44.dp).background(Gold, CircleShape), contentAlignment = Alignment.Center) {
                    Text("M", color = Ink, fontSize = 24.sp, fontWeight = FontWeight.Black)
                }
                Spacer(Modifier.width(12.dp))
                Column {
                    Text("Monetka", color = Ink, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                    Text("Твои разговоры. Твои правила.", color = Muted, fontSize = 12.sp)
                }
            }
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                when (selectedTab) {
                    0 -> ChatHomeScreen(createdConversation, onFindPeople = { selectedTab = 1 })
                    1 -> PeopleScreen(onConversationCreated = { id ->
                        createdConversation = id
                        selectedTab = 0
                    })
                    2 -> CommunitiesScreen()
                    else -> SettingsScreen(onSignOut, signalStatus)
                }
            }
            NavigationBar(containerColor = Color.White) {
                NavigationBarItem(selected = selectedTab == 0, onClick = { selectedTab = 0 },
                    icon = { androidx.compose.material3.Icon(Icons.Filled.ChatBubble, contentDescription = "Чаты") }, label = { Text("Чаты") })
                NavigationBarItem(selected = selectedTab == 1, onClick = { selectedTab = 1 },
                    icon = { androidx.compose.material3.Icon(Icons.Filled.PersonSearch, contentDescription = "Люди") }, label = { Text("Люди") })
                NavigationBarItem(selected = selectedTab == 2, onClick = { selectedTab = 2 },
                    icon = { androidx.compose.material3.Icon(Icons.Filled.Groups, contentDescription = "Группы") }, label = { Text("Группы") })
                NavigationBarItem(selected = selectedTab == 3, onClick = { selectedTab = 3 },
                    icon = { androidx.compose.material3.Icon(Icons.Filled.Settings, contentDescription = "Настройки") }, label = { Text("Настройки") })
            }
        }
    }
}

@Composable
private fun ChatsScreen(conversationId: String, onFindPeople: () -> Unit) {
    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 22.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("Сообщения", color = Ink, fontSize = 29.sp, fontWeight = FontWeight.Bold)
        Button(onClick = onFindPeople, modifier = Modifier.fillMaxWidth()) { Text("Найти людей") }
        if (conversationId.isNotBlank()) {
            Box(modifier = Modifier.fillMaxWidth().background(Color.White, RoundedCornerShape(18.dp)).padding(18.dp)) {
                Column {
                    Text("Личный диалог создан", color = Ink, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                    Text("ID: $conversationId", color = Muted, fontSize = 11.sp)
                    Text("Подключение защищённой отправки сообщений — следующий этап.", color = Muted, fontSize = 13.sp)
                }
            }
        } else {
            Box(modifier = Modifier.fillMaxWidth().padding(top = 34.dp).background(Color.White, RoundedCornerShape(22.dp)).padding(24.dp), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(modifier = Modifier.size(64.dp).background(Color(0xFFFFF1D2), CircleShape), contentAlignment = Alignment.Center) {
                        androidx.compose.material3.Icon(Icons.Filled.ChatBubble, contentDescription = null, tint = Gold, modifier = Modifier.size(29.dp))
                    }
                    Text("Пока нет чатов", color = Ink, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 16.dp))
                    Text("Найди человека во вкладке «Люди» и создай личный диалог.", color = Muted, fontSize = 13.sp, modifier = Modifier.padding(top = 7.dp))
                }
            }
        }
    }
}

@Composable
private fun CommunitiesScreen() {
    Column(Modifier.fillMaxSize().padding(22.dp)) {
        Text("Группы и каналы", color = Ink, fontSize = 28.sp, fontWeight = FontWeight.Bold)
        Text("Сообщества Monetka появятся на следующем этапе.", color = Muted, modifier = Modifier.padding(top = 10.dp))
    }
}

@Composable
private fun SettingsScreen(onSignOut: () -> Unit, signalStatus: String) {
    var connectionStatus by remember { mutableStateOf("Не проверено") }
    var checking by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    Column(Modifier.fillMaxSize().padding(22.dp)) {
        Text("Настройки", color = Ink, fontSize = 28.sp, fontWeight = FontWeight.Bold)
        Text("Вход выполнен через Google.", color = Muted, modifier = Modifier.padding(top = 10.dp))
        Text("Защита чатов: $signalStatus", color = Ink, modifier = Modifier.padding(top = 12.dp))
        Text("Подключение к серверу: $connectionStatus", color = Ink, modifier = Modifier.padding(top = 22.dp))
        Button(onClick = {
            scope.launch {
                checking = true
                connectionStatus = try {
                    withContext(Dispatchers.IO) { SupabaseConnection.check() }
                    "Соединение с Supabase успешно"
                } catch (error: Exception) {
                    "Ошибка соединения: ${error.message ?: "неизвестная ошибка"}"
                }
                checking = false
            }
        }, enabled = !checking, modifier = Modifier.padding(top = 10.dp)) {
            if (checking) CircularProgressIndicator(modifier = Modifier.size(18.dp)) else Text("Проверить соединение")
        }
        Button(onClick = onSignOut, modifier = Modifier.padding(top = 16.dp)) { Text("Выйти из аккаунта") }
    }
}
