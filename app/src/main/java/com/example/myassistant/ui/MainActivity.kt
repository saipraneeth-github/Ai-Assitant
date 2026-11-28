package com.example.myassistant.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme

/**
 * Launcher activity. Compose draws the whole UI; the platform theme only styles the window
 * before Compose loads. The ViewModel reads the object graph from MyAssistantApp.container.
 */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                AssistantScreen()
            }
        }
    }
}
