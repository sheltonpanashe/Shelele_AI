package com.shelele.ai

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Send
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val Background = Color(0xFF07111F)
private val SurfaceDark = Color(0xFF111F32)
private val Cyan = Color(0xFF48DFFF)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            SheleleDashboard()
        }
    }
}

@Composable
fun SheleleDashboard() {
    var message by remember { mutableStateOf("") }

    MaterialTheme(
        colorScheme = darkColorScheme(
            background = Background,
            surface = SurfaceDark,
            primary = Cyan
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(Background)
                .padding(22.dp)
        ) {
            Spacer(Modifier.height(24.dp))

            Text(
                "SHELELE",
                color = Cyan,
                fontSize = 30.sp,
                fontWeight = FontWeight.ExtraBold
            )

            Text(
                "YOUR PERSONAL AI ASSISTANT",
                color = Color.LightGray,
                fontSize = 11.sp,
                letterSpacing = 2.sp
            )

            Spacer(Modifier.height(45.dp))

            Box(
                modifier = Modifier
                    .size(150.dp)
                    .align(Alignment.CenterHorizontally)
                    .background(SurfaceDark, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Text("S", color = Cyan, fontSize = 76.sp,
                    fontWeight = FontWeight.Bold)
            }

            Spacer(Modifier.height(24.dp))

            Text(
                "Hello! I'm Shelele.",
                color = Color.White,
                fontSize = 25.sp,
                fontWeight = FontWeight.Bold
            )

            Text(
                "Your intelligent assistant is getting ready.",
                color = Color.LightGray,
                fontSize = 14.sp
            )

            Spacer(Modifier.height(28.dp))

            Card(
                colors = CardDefaults.cardColors(
                    containerColor = SurfaceDark
                ),
                shape = RoundedCornerShape(18.dp)
            ) {
                Column(Modifier.padding(18.dp)) {
                    Text("ASSISTANT STATUS", color = Cyan,
                        fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(12.dp))
                    Text("● Ready for activation",
                        color = Color.White)
                    Text("● Online AI: Not connected",
                        color = Color.LightGray)
                    Text("● Offline commands: Coming soon",
                        color = Color.LightGray)
                }
            }

            Spacer(Modifier.weight(1f))

            OutlinedTextField(
                value = message,
                onValueChange = { message = it },
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("Talk to Shelele...") },
                trailingIcon = {
                    IconButton(onClick = {
                        message = ""
                    }) {
                        Icon(Icons.Default.Send, "Send",
                            tint = Cyan)
                    }
                },
                shape = RoundedCornerShape(18.dp)
            )

            Spacer(Modifier.height(12.dp))

            Button(
                onClick = {},
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Cyan,
                    contentColor = Background
                )
            ) {
                Icon(Icons.Default.Mic, "Microphone")
                Spacer(Modifier.width(8.dp))
                Text("ACTIVATE SHELELE")
            }
        }
    }
}
