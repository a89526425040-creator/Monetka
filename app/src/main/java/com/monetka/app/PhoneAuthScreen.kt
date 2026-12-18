package com.monetka.app

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun PhoneAuthScreen(onAuthenticated: () -> Unit) {
    var phone by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var codeSent by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("Введи номер в международном формате, например +31612345678") }
    val scope = rememberCoroutineScope()

    Surface(modifier = Modifier.fillMaxSize(), color = androidx.compose.ui.graphics.Color(0xFFF7F5F0)) {
        Column(
            modifier = Modifier.fillMaxSize().padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text("Monetka", style = MaterialTheme.typography.headlineLarge)
            Text("Регистрация по номеру телефона", modifier = Modifier.padding(top = 8.dp, bottom = 24.dp))
            OutlinedTextField(
                value = phone,
                onValueChange = { phone = it },
                label = { Text("Номер телефона") },
                placeholder = { Text("+31612345678") },
                singleLine = true,
                enabled = !codeSent,
                modifier = Modifier.fillMaxWidth()
            )
            if (codeSent) {
                OutlinedTextField(
                    value = code,
                    onValueChange = { code = it.filter(Char::isDigit).take(8) },
                    label = { Text("Код из SMS") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp)
                )
            }
            Text(message, modifier = Modifier.padding(vertical = 16.dp))
            Button(
                onClick = {
                    scope.launch {
                        busy = true
                        message = "Выполняется запрос..."
                        try {
                            withContext(Dispatchers.IO) {
                                if (codeSent) SupabaseAuth.verifySms(phone.trim(), code.trim())
                                else SupabaseAuth.requestSms(phone.trim())
                            }
                            if (codeSent) onAuthenticated()
                            else {
                                codeSent = true
                                message = "SMS отправлено. Введи полученный код."
                            }
                        } catch (e: Exception) {
                            message = e.message ?: "Не удалось выполнить запрос"
                        } finally {
                            busy = false
                        }
                    }
                },
                enabled = !busy && phone.startsWith("+") && (!codeSent || code.length >= 4),
                modifier = Modifier.fillMaxWidth().height(52.dp),
                shape = RoundedCornerShape(14.dp)
            ) {
                if (busy) CircularProgressIndicator(modifier = Modifier.size(20.dp))
                else Text(if (codeSent) "Подтвердить код" else "Получить SMS-код")
            }
            if (codeSent) {
                TextButton(onClick = { codeSent = false; code = ""; message = "Проверь номер телефона." }) {
                    Text("Изменить номер")
                }
            }
        }
    }
}
