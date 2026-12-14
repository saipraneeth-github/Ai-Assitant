package com.example.myassistant.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.example.myassistant.core.InternetLookups

/** This controls lookup policy, not network connectivity or where Gemma runs. */
@Composable
fun InternetLookupsSetting(
    setting: InternetLookups,
    onChange: (InternetLookups) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.selectableGroup()) {
        listOf(
            InternetLookups.OFF to "Off",
            InternetLookups.SEARCH_ONLY to "Search providers only",
            InternetLookups.ASK_FIRST to "Ask first",
            InternetLookups.AUTO to "Auto",
        ).forEach { (candidate, label) ->
            val active = candidate == setting
            Row(
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    .selectable(selected = active, role = Role.RadioButton) { onChange(candidate) }
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = active, onClick = null)
                Text(label, Modifier.padding(start = 12.dp), style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}
