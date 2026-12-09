package com.example.myassistant.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.myassistant.ir.FlipperIrFormat
import com.example.myassistant.ir.IrDatabase
import com.example.myassistant.ir.IrRemoteProfile
import com.example.myassistant.ir.IrMacroStep
import com.example.myassistant.ir.IrMacro
import com.example.myassistant.ir.IrSignal

private enum class IrLabTab(val label: String) {
    PAD("Remote"),
    SWEEP("Sweep"),
    FLIPPER(".ir File"),
    SAVED("Saved"),
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun IrRemoteScreen(
    viewModel: AssistantViewModel,
    initialSweepCategory: String? = null,
    embedded: Boolean = false,
    onClose: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val clipboard = LocalClipboardManager.current
    val irSupported = viewModel.irSupported
    val carrierRanges = viewModel.irCarrierRanges
    val savedRemotes by viewModel.irSavedRemotes.collectAsState()
    val irMacros by viewModel.irMacros.collectAsState()
    val statusMessage by viewModel.irStatusMessage.collectAsState()
    val sweepState by viewModel.irSweepState.collectAsState()

    var activeTab by rememberSaveable {
        mutableStateOf(if (initialSweepCategory != null) IrLabTab.SWEEP else IrLabTab.PAD)
    }
    var selectedCategory by rememberSaveable {
        mutableStateOf(initialSweepCategory ?: "TV")
    }
    var selectedProfileId by rememberSaveable { mutableStateOf(IrDatabase.builtInProfiles.first().id) }

    LaunchedEffect(Unit) { viewModel.refreshIrRemotes() }
    LaunchedEffect(initialSweepCategory) {
        if (initialSweepCategory != null) {
            selectedCategory = initialSweepCategory
            activeTab = IrLabTab.SWEEP
        }
    }
    DisposableEffect(Unit) {
        onDispose { viewModel.stopIrSweep() }
    }
    if (!embedded) {
        BackHandler {
            viewModel.stopIrSweep()
            onClose()
        }
    }

    val allProfiles = remember(savedRemotes) { savedRemotes + IrDatabase.builtInProfiles }
    val selectedProfile = remember(allProfiles, selectedProfileId) {
        allProfiles.firstOrNull { it.id == selectedProfileId } ?: allProfiles.first()
    }
    val carrierLabel = remember(irSupported, carrierRanges) {
        if (irSupported) {
            val khz = carrierRanges.joinToString(", ") { "${it.first / 1000}–${it.last / 1000} kHz" }
                .ifEmpty { "36–40 kHz" }
            "IR ACTIVE · $khz"
        } else {
            "NO HARDWARE IR · .IR LAB"
        }
    }

    val body: @Composable (Modifier) -> Unit = { bodyModifier ->
        Column(
            modifier = bodyModifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (embedded) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("IR Blaster Lab", style = MaterialTheme.typography.titleLarge, color = colors.onBackground)
                    Surface(
                        shape = CircleShape,
                        color = if (irSupported) colors.secondaryContainer else colors.surfaceVariant,
                        border = BorderStroke(
                            1.dp,
                            if (irSupported) colors.secondary.copy(alpha = 0.35f) else colors.outlineVariant,
                        ),
                    ) {
                        Text(
                            text = carrierLabel,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = PrototypeMono,
                            fontWeight = FontWeight.SemiBold,
                            color = if (irSupported) colors.onSecondaryContainer else colors.onSurfaceVariant,
                        )
                    }
                }
            }
            Surface(
                shape = CircleShape,
                color = colors.surfaceContainerHigh,
                border = BorderStroke(1.dp, colors.outlineVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(Modifier.padding(3.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    IrLabTab.entries.forEach { tab ->
                        val active = activeTab == tab
                        Surface(
                            onClick = { activeTab = tab },
                            shape = CircleShape,
                            color = if (active) colors.primary else Color.Transparent,
                            modifier = Modifier.weight(1f),
                        ) {
                            Box(
                                modifier = Modifier.height(32.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = tab.label,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                                    color = if (active) colors.onPrimary else colors.onSurfaceVariant,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                        }
                    }
                }
            }

            statusMessage?.let { msg ->
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = colors.primaryContainer,
                    border = BorderStroke(1.dp, colors.primary.copy(alpha = 0.35f)),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = msg,
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = PrototypeMono,
                            color = colors.onPrimaryContainer,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = viewModel::clearIrStatus) {
                            Text("OK")
                        }
                    }
                }
            }

            when (activeTab) {
                IrLabTab.PAD -> RemotePadTab(
                    profiles = allProfiles,
                    selected = selectedProfile,
                    onSelectProfile = { selectedProfileId = it.id },
                    onTransmit = { sig -> viewModel.transmitIrSignal(selectedProfile.name, sig) },
                    onSaveCopy = {
                        val isBuiltIn = IrDatabase.profileById(selectedProfile.id) != null
                        val copyProfile = if (isBuiltIn) {
                            selectedProfile.copy(
                                id = "${selectedProfile.id}_custom",
                                name = "${selectedProfile.name} (Custom)",
                            )
                        } else {
                            selectedProfile
                        }
                        viewModel.saveIrProfile(copyProfile)
                    },
                )

                IrLabTab.SWEEP -> AutoSweepTab(
                    selectedCategory = selectedCategory,
                    onSelectCategory = {
                        viewModel.resetIrSweep()
                        selectedCategory = it
                    },
                    sweepState = sweepState,
                    onStart = { delayMs -> viewModel.startIrSweep(selectedCategory, delayMs) },
                    onUniversalBlast = { viewModel.universalBlastIr(selectedCategory) },
                    onStop = viewModel::stopIrSweep,
                    onStepNext = { viewModel.stepIrSweep(selectedCategory) },
                    onSaveMatched = { name ->
                        viewModel.saveMatchedSweep(name) { saved ->
                            selectedProfileId = saved.id
                            activeTab = IrLabTab.PAD
                        }
                    },
                )

                IrLabTab.FLIPPER -> FlipperImportTab(
                    onImportAndSave = { name, cat, text ->
                        viewModel.importFlipperIr(name, cat, text) { saved ->
                            selectedProfileId = saved.id
                            activeTab = IrLabTab.PAD
                        }
                    },
                    onTestSignal = { sig -> viewModel.transmitIrSignal("Flipper Test", sig) },
                    onNotify = viewModel::notifyIrStatus,
                )

                IrLabTab.SAVED -> SavedRemotesTab(
                    macros = irMacros,
                    onRunMacro = viewModel::runIrMacro,
                    onSaveMacro = viewModel::saveIrMacro,
                    onDeleteMacro = viewModel::deleteIrMacro,
                    savedRemotes = savedRemotes,
                    onOpen = {
                        selectedProfileId = it.id
                        activeTab = IrLabTab.PAD
                    },
                    onCopyFlipper = {
                        val exported = FlipperIrFormat.serialize(it.name, it.signals)
                        clipboard.setText(AnnotatedString(exported))
                        viewModel.notifyIrStatus("Copied ${it.name} (${it.signals.size} signals) in Flipper .ir format.")
                    },
                    onDelete = { viewModel.deleteIrRemote(it.id) },
                    onNotify = viewModel::notifyIrStatus,
                )
            }
        }
    }

    if (embedded) {
        body(Modifier)
    } else {
        Scaffold(
            containerColor = colors.background,
            topBar = {
                Surface(color = colors.background) {
                    Column(Modifier.statusBarsPadding()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .semantics { contentDescription = "Back to assistant" }
                                    .clickable(role = Role.Button) {
                                        viewModel.stopIrSweep()
                                        onClose()
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                AssistantGlyph(AssistantIcon.BACK, Modifier.size(20.dp), colors.onBackground)
                            }
                            Column(Modifier.weight(1f)) {
                                Text("IR Blaster Lab", style = MaterialTheme.typography.titleMedium, color = colors.onBackground)
                                Text(
                                    text = carrierLabel,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontFamily = PrototypeMono,
                                    color = if (irSupported) colors.secondary else colors.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        HorizontalDivider(color = colors.outlineVariant)
                    }
                }
            },
        ) { padding ->
            body(Modifier.padding(padding).navigationBarsPadding())
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RemotePadTab(
    profiles: List<IrRemoteProfile>,
    selected: IrRemoteProfile,
    onSelectProfile: (IrRemoteProfile) -> Unit,
    onTransmit: (IrSignal) -> Unit,
    onSaveCopy: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = colors.surfaceContainerHigh,
        border = BorderStroke(1.dp, colors.outlineVariant),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("SELECT DEVICE PROFILE", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                profiles.forEach { profile ->
                    FilterChip(
                        selected = profile.id == selected.id,
                        onClick = { onSelectProfile(profile) },
                        label = { Text(profile.name, fontSize = 11.sp) },
                    )
                }
            }
        }
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = colors.surfaceContainerHigh,
        border = BorderStroke(1.dp, colors.outlineVariant),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(selected.name, style = MaterialTheme.typography.titleMedium)
                    Text(
                        "${selected.category} · ${selected.brand} · ${selected.signals.size} signals",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                    )
                }
                TextButton(onClick = onSaveCopy) { Text("Save copy") }
            }

            HorizontalDivider(color = colors.outlineVariant)

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                selected.signals.chunked(3).forEach { rowSignals ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        rowSignals.forEach { signal ->
                            val isPower = signal.name.contains("power", ignoreCase = true)
                            Button(
                                onClick = { onTransmit(signal) },
                                shape = RoundedCornerShape(14.dp),
                                colors = if (isPower) {
                                    ButtonDefaults.buttonColors(containerColor = colors.error, contentColor = colors.onError)
                                } else {
                                    ButtonDefaults.buttonColors(containerColor = colors.primaryContainer, contentColor = colors.onPrimaryContainer)
                                },
                                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 6.dp, vertical = 8.dp),
                                modifier = Modifier.weight(1f).heightIn(min = 52.dp),
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(
                                        text = signal.name,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 12.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = "${signal.protocol.wireName} ${signal.frequency / 1000}k",
                                        fontSize = 9.sp,
                                        fontFamily = PrototypeMono,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                        repeat(3 - rowSignals.size) {
                            Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AutoSweepTab(
    selectedCategory: String,
    onSelectCategory: (String) -> Unit,
    sweepState: IrSweepUiState,
    onStart: (Long) -> Unit,
    onUniversalBlast: () -> Unit,
    onStop: () -> Unit,
    onStepNext: () -> Unit,
    onSaveMatched: (String) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    var customName by rememberSaveable(selectedCategory) { mutableStateOf("My $selectedCategory") }
    var delayMs by rememberSaveable { mutableStateOf(650L) }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = colors.surfaceContainerHigh,
        border = BorderStroke(1.dp, colors.outlineVariant),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("FLIPPER-STYLE UNIVERSAL AUTO-SWEEP", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
            Text(
                "Point your phone's top IR blaster at the appliance and start sweeping. Tap \"It Worked\" as soon as the device reacts.",
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )

            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                (IrDatabase.categories + "All").forEach { cat ->
                    FilterChip(
                        selected = selectedCategory == cat,
                        onClick = { onSelectCategory(cat) },
                        label = { Text(cat, fontSize = 12.sp) },
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Step delay:", style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                listOf(400L, 650L, 1000L).forEach { ms ->
                    FilterChip(
                        selected = delayMs == ms,
                        onClick = { delayMs = ms },
                        label = { Text("${ms}ms", fontSize = 11.sp) },
                    )
                }
            }

            if (sweepState.total > 0) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = colors.surfaceVariant.copy(alpha = 0.55f),
                ) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "Code ${sweepState.index + 1} / ${sweepState.total}: ${sweepState.currentBrand}",
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Text(
                            text = "${sweepState.currentSignalName} · ${sweepState.currentProtocol}",
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = PrototypeMono,
                            color = colors.onSurfaceVariant,
                        )
                        if (sweepState.lastTxInfo.isNotBlank()) {
                            Text(
                                text = sweepState.lastTxInfo,
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = PrototypeMono,
                                color = colors.primary,
                            )
                        }
                    }
                }
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!sweepState.running) {
                    Button(
                        onClick = { onStart(delayMs) },
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Text("Start Auto-Sweep")
                    }
                    OutlinedButton(
                        onClick = onStepNext,
                        modifier = Modifier.heightIn(min = 48.dp),
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Text("Step 1")
                    }
                } else {
                    Button(
                        onClick = onStop,
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = colors.error),
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Text("Stop Sweep")
                    }
                }
            }

            if (!sweepState.running) {
                OutlinedButton(
                    onClick = onUniversalBlast,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Text("Universal 1-Tap Blast ($selectedCategory All Brands)", fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }

            if (sweepState.lastMatchedProfileId != null) {
                HorizontalDivider(color = colors.outlineVariant)
                OutlinedTextField(
                    value = customName,
                    onValueChange = { customName = it.take(50) },
                    label = { Text("Save matched remote as") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                )
                Button(
                    onClick = {
                        onStop()
                        onSaveMatched(customName)
                    },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = colors.secondary, contentColor = colors.onSecondary),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Text("It Worked — Save Remote")
                }
            }
        }
    }
}

@Composable
private fun FlipperImportTab(
    onImportAndSave: (String, String, String) -> Unit,
    onTestSignal: (IrSignal) -> Unit,
    onNotify: (String) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    var remoteName by rememberSaveable { mutableStateOf("Living Room TV") }
    var category by rememberSaveable { mutableStateOf("TV") }
    var irText by rememberSaveable {
        mutableStateOf(
            """
            Filetype: IR signals file
            Version: 1
            #
            name: Power
            type: parsed
            protocol: NEC
            address: 04 00 00 00
            command: 08 00 00 00
            #
            name: Mute
            type: parsed
            protocol: NEC
            address: 04 00 00 00
            command: 09 00 00 00
            """.trimIndent(),
        )
    }
    val parsed = remember(irText) { FlipperIrFormat.parse(irText) }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = colors.surfaceContainerHigh,
        border = BorderStroke(1.dp, colors.outlineVariant),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("FLIPPER ZERO .IR IMPORTER & SIGNAL TESTER", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = remoteName,
                    onValueChange = { remoteName = it.take(50) },
                    label = { Text("Remote name") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp),
                )
                OutlinedTextField(
                    value = category,
                    onValueChange = { category = it.take(20) },
                    label = { Text("Category") },
                    singleLine = true,
                    modifier = Modifier.weight(0.6f),
                    shape = RoundedCornerShape(12.dp),
                )
            }
            val context = LocalContext.current
            val scope = rememberCoroutineScope()
            val openIrFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
                if (uri != null) {
                    scope.launch {
                        val loaded = withContext(Dispatchers.IO) {
                            runCatching {
                                context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use {
                                    it.readText().take(256_000)
                                }
                            }.getOrNull()
                        }
                        if (!loaded.isNullOrBlank()) {
                            irText = loaded
                        } else {
                            onNotify("Couldn't read that .ir file.")
                        }
                    }
                }
            }
            OutlinedButton(
                onClick = { openIrFile.launch(arrayOf("text/*", "application/octet-stream", "*/*")) },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
            ) {
                Text("Load .ir File from Device")
            }
            OutlinedTextField(
                value = irText,
                onValueChange = { irText = it },
                label = { Text("Paste Flipper .ir file contents (parsed or raw)") },
                modifier = Modifier.fillMaxWidth().heightIn(min = 160.dp),
                shape = RoundedCornerShape(12.dp),
            )
            Text(
                text = "Detected ${parsed.size} valid IR signal${if (parsed.size == 1) "" else "s"}",
                style = MaterialTheme.typography.bodySmall,
                color = if (parsed.isNotEmpty()) colors.secondary else colors.error,
            )
            if (parsed.isNotEmpty()) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { onTestSignal(parsed.first()) },
                        modifier = Modifier.weight(1f).heightIn(min = 46.dp),
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Text("Test First (${parsed.first().name})")
                    }
                    Button(
                        onClick = { onImportAndSave(remoteName, category, irText) },
                        modifier = Modifier.weight(1f).heightIn(min = 46.dp),
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Text("Save Remote")
                    }
                }
            }
        }
    }
}

@Composable
private fun SavedRemotesTab(
    macros: List<IrMacro>,
    onRunMacro: (IrMacro) -> Unit,
    onSaveMacro: (String, List<IrMacroStep>) -> Unit,
    onDeleteMacro: (String) -> Unit,
    savedRemotes: List<IrRemoteProfile>,
    onOpen: (IrRemoteProfile) -> Unit,
    onCopyFlipper: (IrRemoteProfile) -> Unit,
    onDelete: (IrRemoteProfile) -> Unit,
    onNotify: (String) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    var macroName by remember { mutableStateOf("") }
    var step1Target by remember { mutableStateOf("TV") }
    var step1Button by remember { mutableStateOf("Power") }
    var step2Target by remember { mutableStateOf("AC") }
    var step2Button by remember { mutableStateOf("Power") }

    Surface(
        modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
        shape = RoundedCornerShape(20.dp),
        color = colors.surfaceContainerHigh,
        border = BorderStroke(1.dp, colors.outlineVariant),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("IR Macros (Multi-Step)", style = MaterialTheme.typography.titleSmall)
            if (macros.isNotEmpty()) {
                macros.forEach { macro ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(macro.name, style = MaterialTheme.typography.bodyMedium)
                            Text(
                                macro.steps.joinToString(" -> ") { "${it.profileQuery}:${it.buttonName}" },
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant,
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Button(onClick = { onRunMacro(macro) }, shape = RoundedCornerShape(10.dp)) { Text("Run") }
                            TextButton(onClick = { onDeleteMacro(macro.id) }) { Text("Del", color = colors.error) }
                        }
                    }
                }
                HorizontalDivider(color = colors.outlineVariant)
            }
            OutlinedTextField(
                value = macroName,
                onValueChange = { macroName = it.take(48) },
                label = { Text("New macro name (e.g. Room Off)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(value = step1Target, onValueChange = { step1Target = it.take(24) }, label = { Text("Step 1 Target") }, singleLine = true, modifier = Modifier.weight(1f))
                OutlinedTextField(value = step1Button, onValueChange = { step1Button = it.take(24) }, label = { Text("Button") }, singleLine = true, modifier = Modifier.weight(1f))
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(value = step2Target, onValueChange = { step2Target = it.take(24) }, label = { Text("Step 2 Target") }, singleLine = true, modifier = Modifier.weight(1f))
                OutlinedTextField(value = step2Button, onValueChange = { step2Button = it.take(24) }, label = { Text("Button") }, singleLine = true, modifier = Modifier.weight(1f))
            }
            Button(
                onClick = {
                    val steps = listOf(
                        IrMacroStep(step1Target.trim(), step1Button.trim(), 350L),
                        IrMacroStep(step2Target.trim(), step2Button.trim(), 350L),
                    ).filter { it.profileQuery.isNotEmpty() && it.buttonName.isNotEmpty() }
                    if (macroName.isNotBlank() && steps.isNotEmpty()) {
                        onSaveMacro(macroName, steps)
                        macroName = ""
                    }
                },
                enabled = macroName.isNotBlank(),
                shape = RoundedCornerShape(10.dp),
            ) {
                Text("Save Macro")
            }
        }
    }
    if (savedRemotes.isEmpty()) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            color = colors.surfaceVariant.copy(alpha = 0.45f),
            border = BorderStroke(1.dp, colors.outlineVariant),
        ) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("No saved IR remotes yet", style = MaterialTheme.typography.titleSmall)
                Text(
                    "Use Remote Pad -> Save copy, Auto-Sweep -> It Worked, or Flipper .ir -> Save Remote to build your personal IR library.",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
            }
        }
        return
    }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var pendingExportId by rememberSaveable { mutableStateOf<String?>(null) }
    val exportIrFile = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        val exportId = pendingExportId
        pendingExportId = null
        val target = savedRemotes.firstOrNull { it.id == exportId }
        if (uri != null && target != null) {
            scope.launch {
                val ok = withContext(Dispatchers.IO) {
                    runCatching {
                        val serialized = FlipperIrFormat.serialize(target.name, target.signals)
                        context.contentResolver.openOutputStream(uri)?.use { out ->
                            out.write(serialized.toByteArray(Charsets.UTF_8))
                        } ?: error("Null output stream")
                    }.isSuccess
                }
                onNotify(if (ok) "Exported ${target.name}.ir" else "Couldn't export ${target.name}.ir.")
            }
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        savedRemotes.forEach { profile ->
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                color = colors.surfaceContainerHigh,
                border = BorderStroke(1.dp, colors.outlineVariant),
            ) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(profile.name, style = MaterialTheme.typography.titleMedium)
                    Text(
                        "${profile.category} · ${profile.brand} · ${profile.signals.size} signals",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Button(onClick = { onOpen(profile) }, shape = RoundedCornerShape(10.dp)) {
                            Text("Open")
                        }
                        OutlinedButton(onClick = { onCopyFlipper(profile) }, shape = RoundedCornerShape(10.dp)) {
                            Text("Copy .ir")
                        }
                        OutlinedButton(
                            onClick = {
                                pendingExportId = profile.id
                                exportIrFile.launch("${profile.id}.ir")
                            },
                            shape = RoundedCornerShape(10.dp),
                        ) {
                            Text("Export .ir")
                        }
                        TextButton(onClick = { onDelete(profile) }) {
                            Text("Delete", color = colors.error)
                        }
                    }
                }
            }
        }
    }
}
