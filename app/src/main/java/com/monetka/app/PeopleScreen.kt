package com.monetka.app

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun PeopleScreen(onConversationCreated: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    var profile by remember { mutableStateOf<MonetkaProfile?>(null) }
    var name by remember { mutableStateOf("") }
    var username by remember { mutableStateOf("") }
    var search by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<MonetkaProfile>>(emptyList()) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("Загружаем профиль…") }

    LaunchedEffect(Unit) {
        try {
            val loaded = withContext(Dispatchers.IO) { SocialRepository.loadMyProfile() }
            profile = loaded
            name = loaded.displayName
            username = loaded.username.orEmpty()
            status = ""
        } catch (e: Exception) { status = e.message ?: "Не удалось загрузить профиль" }
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Люди", color = Ink, fontSize = 28.sp, fontWeight = FontWeight.Bold)
        Text("Твой профиль", color = Ink, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
        OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Имя и фамилия") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = username, onValueChange = { username = it.removePrefix("@") }, label = { Text("Никнейм") }, prefix = { Text("@") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        Button(onClick = {
            scope.launch {
                busy = true
                status = try {
                    withContext(Dispatchers.IO) { SocialRepository.saveMyProfile(name, username) }
                    "Профиль сохранён"
                } catch (e: Exception) { e.message ?: "Не удалось сохранить профиль" }
                busy = false
            }
        }, enabled = !busy && profile != null) { if (busy) CircularProgressIndicator() else Text("Сохранить профиль") }
        if (status.isNotBlank()) Text(status, color = Muted, fontSize = 13.sp)
        Spacer(Modifier.padding(top = 2.dp))
        Text("Найти человека", color = Ink, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
        OutlinedTextField(value = search, onValueChange = { search = it }, label = { Text("Имя или @никнейм") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        Button(onClick = {
            scope.launch {
                busy = true
                try { results = withContext(Dispatchers.IO) { SocialRepository.searchUsers(search) } }
                catch (e: Exception) { status = e.message ?: "Ошибка поиска" }
                busy = false
            }
        }, enabled = !busy && search.trim().length >= 2) { Text("Искать") }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(results, key = { it.id }) { person ->
                Card(
                    modifier = Modifier.fillMaxWidth().clickable(enabled = !busy) {
                        scope.launch {
                            busy = true
                            try {
                                val id = withContext(Dispatchers.IO) { SocialRepository.createDirectConversation(person.id) }
                                onConversationCreated(id)
                            } catch (e: Exception) { status = e.message ?: "Не удалось создать чат" }
                            busy = false
                        }
                    },
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = Color.White)
                ) {
                    Column(Modifier.padding(14.dp)) {
                        Text(person.displayName.ifBlank { "Пользователь Monetka" }, color = Ink, fontWeight = FontWeight.SemiBold)
                        Text(person.username?.let { "@$it" } ?: "Никнейм не задан", color = Muted, fontSize = 13.sp)
                        Text("Нажми, чтобы открыть личный диалог", color = Gold, fontSize = 12.sp)
                    }
                }
            }
        }
    }
}
