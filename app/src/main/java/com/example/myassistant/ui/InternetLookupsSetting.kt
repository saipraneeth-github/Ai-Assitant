package com.example.myassistant.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.myassistant.core.InternetLookups

/**
 * Simplified Auto vs Offline-only selector (used in Settings).
 * In Auto mode the AI automatically stays offline for local/personal tasks and uses web only when needed.
 */
@Composable
fun InternetLookupsSetting(
    setting: InternetLookups,
    onChange: (InternetLookups) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val isAuto = setting != InternetLookups.OFF
    Surface(
        modifier = modifier.semantics { contentDescription = "Internet lookups" },
        shape = CircleShape,
        color = colors.surfaceVariant,
        border = BorderStroke(1.dp, colors.outlineVariant),
    ) {
        Row(
            modifier = Modifier.padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            listOf(
                InternetLookups.AUTO to "Auto (AI decides)",
                InternetLookups.OFF to "Offline only",
            ).forEach { (candidate, label) ->
                val active = (candidate == InternetLookups.AUTO && isAuto) ||
                    (candidate == InternetLookups.OFF && !isAuto)
                val bg by animateColorAsState(
                    targetValue = if (active) colors.primary else Color.Transparent,
                    animationSpec = tween(180),
                    label = "lookup-bg",
                )
                val fg by animateColorAsState(
                    targetValue = if (active) colors.onPrimary else colors.onSurfaceVariant,
                    animationSpec = tween(180),
                    label = "lookup-fg",
                )
                Surface(color = bg, shape = CircleShape, modifier = Modifier.weight(1f)) {
                    Box(
                        modifier = Modifier
                            .height(32.dp)
                            .clip(CircleShape)
                            .semantics { selected = active }
                            .clickable(role = Role.RadioButton) { onChange(candidate) }
                            .padding(horizontal = 12.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = label,
                            color = fg,
                            fontSize = 12.sp,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}
