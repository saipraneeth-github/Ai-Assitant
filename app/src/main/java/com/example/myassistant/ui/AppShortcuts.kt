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
    private const val ID_LENS = "shortcut_lens"
    private const val ID_COMMUTE = "shortcut_commute"
    private const val ID_IR_LAB = "shortcut_ir_lab"

    fun publish(context: Context) {
        val appContext = context.applicationContext
        val icon = IconCompat.createWithResource(appContext, R.drawable.ic_launcher_foreground)
        val shortcuts = listOf(
            ShortcutInfoCompat.Builder(appContext, ID_INTERPRETER)
                .setShortLabel("Translate")
                .setLongLabel("50/50 Face-to-Face Translate")
                .setIcon(icon)
                .setIntent(
                    Intent(appContext, MainActivity::class.java).apply {
                        action = MainActivity.ACTION_OPEN_INTERPRETER
                    },
                )
                .build(),
            ShortcutInfoCompat.Builder(appContext, ID_LENS)
                .setShortLabel("Private Lens")
                .setLongLabel("Ask about a photo or PDF")
                .setIcon(icon)
                .setIntent(
                    Intent(appContext, MainActivity::class.java).apply {
                        action = MainActivity.ACTION_OPEN_LENS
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
