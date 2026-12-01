package com.example.myassistant.ui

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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.myassistant.core.InternetLookups

@Composable
fun InternetLookupsSetting(
    setting: InternetLookups,
    onChange: (InternetLookups) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier.semantics { contentDescription = "Internet lookups" },
        shape = CircleShape,
        color = colors.surfaceVariant,
        border = BorderStroke(1.dp, colors.outline),
    ) {
        Row(Modifier.padding(2.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            listOf(InternetLookups.OFF, InternetLookups.SEARCH_ONLY, InternetLookups.ASK_FIRST).forEach { candidate ->
                val active = candidate == setting
                Surface(color = if (active) PrototypeBlue else Color.Transparent, shape = CircleShape) {
                    Box(
                        Modifier.height(28.dp).clip(CircleShape)
                            .semantics { selected = active }
                            .clickable(role = Role.RadioButton) { onChange(candidate) }
                            .padding(horizontal = 10.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            when (candidate) {
                                InternetLookups.OFF -> "Offline"
                                InternetLookups.SEARCH_ONLY -> "Private"
                                InternetLookups.ASK_FIRST -> "Online"
                            },
                            color = if (active) Color.White else colors.onSurfaceVariant,
                            fontSize = 11.sp,
                        )
                    }
                }
            }
        }
    }
}
