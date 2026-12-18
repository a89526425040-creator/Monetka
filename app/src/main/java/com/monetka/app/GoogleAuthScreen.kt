package com.monetka.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

@Composable
fun GoogleAuthScreen(message: String, onGoogleSignIn: () -> Unit) {
    Surface(modifier = Modifier.fillMaxSize(), color = Color(0xFFF7F5F0)) {
        Column(
            modifier = Modifier.fillMaxSize().padding(28.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Surface(shape = CircleShape, color = Color(0xFFD8A83E)) {
                Text("M", modifier = Modifier.padding(horizontal = 23.dp, vertical = 12.dp), style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Black, color = Color(0xFF171717))
            }
            Text("Monetka", style = MaterialTheme.typography.headlineLarge, modifier = Modifier.padding(top = 18.dp))
            Text("Твои разговоры. Твои правила.", color = Color(0xFF77736B), modifier = Modifier.padding(top = 6.dp, bottom = 30.dp))
            Button(onClick = onGoogleSignIn, modifier = Modifier.fillMaxWidth().height(54.dp), shape = RoundedCornerShape(14.dp)) {
                Text("Продолжить с Google")
            }
            if (message.isNotBlank()) {
                Spacer(Modifier.height(16.dp))
                Text(message, color = Color(0xFF9B342B))
            }
            Text("Вход защищён через Google и Supabase.", color = Color(0xFF77736B), modifier = Modifier.padding(top = 22.dp))
        }
    }
}
