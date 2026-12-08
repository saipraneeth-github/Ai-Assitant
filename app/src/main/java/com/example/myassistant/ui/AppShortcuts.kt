package com.example.myassistant.ui

import android.content.Context
import android.content.Intent
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import com.example.myassistant.R

/**
 * Publishes dynamic Android launcher shortcuts (long-press app icon or pin to Home screen)
 * for one-tap access to 50/50 Interpreter, Commute Mode, and Flipper IR Lab (Phase 8).
 */
internal object AppShortcuts {
    private const val ID_INTERPRETER = "shortcut_interpreter"
    private const val ID_COMMUTE = "shortcut_commute"
    private const val ID_IR_LAB = "shortcut_ir_lab"

    fun publish(context: Context) {
        val appContext = context.applicationContext
        val icon = IconCompat.createWithResource(appContext, R.drawable.ic_launcher_foreground)
        val shortcuts = listOf(
            ShortcutInfoCompat.Builder(appContext, ID_INTERPRETER)
                .setShortLabel("Interpreter")
                .setLongLabel("50/50 Face-to-Face Interpreter")
                .setIcon(icon)
                .setIntent(
                    Intent(appContext, MainActivity::class.java).apply {
                        action = MainActivity.ACTION_OPEN_INTERPRETER
                    },
                )
                .build(),
            ShortcutInfoCompat.Builder(appContext, ID_COMMUTE)
                .setShortLabel("Commute")
                .setLongLabel("Hands-Free Commute Mode")
                .setIcon(icon)
                .setIntent(
                    Intent(appContext, MainActivity::class.java).apply {
                        action = MainActivity.ACTION_OPEN_COMMUTE
                    },
                )
                .build(),
            ShortcutInfoCompat.Builder(appContext, ID_IR_LAB)
                .setShortLabel("IR Lab")
                .setLongLabel("Flipper IR Remote & Macros")
                .setIcon(icon)
                .setIntent(
                    Intent(appContext, MainActivity::class.java).apply {
                        action = MainActivity.ACTION_OPEN_IR
                    },
                )
                .build(),
        )
        runCatching {
            ShortcutManagerCompat.setDynamicShortcuts(appContext, shortcuts)
        }
    }
}
