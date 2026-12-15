package com.example.myassistant.ui

internal fun List<ModelStatus>.selectedInstalled(selectedId: String): Boolean =
    any { it.info.id == selectedId && it.installed }

internal fun bundleStatusLabel(selected: Boolean, installed: Boolean, loaded: Boolean): String = when {
    selected && loaded && !installed -> "Loaded · file missing"
    selected && loaded -> "Loaded"
    selected && installed -> "Selected · idle"
    selected -> "Selected · missing"
    installed -> "Installed"
    else -> "Missing"
}
