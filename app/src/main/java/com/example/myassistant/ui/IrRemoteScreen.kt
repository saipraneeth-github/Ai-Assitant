package com.example.myassistant.ui

import android.Manifest
import android.content.pm.PackageManager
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
import androidx.compose.foundation.border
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
import androidx.compose.material3.AlertDialog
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
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.myassistant.ir.FlipperIrFormat
import com.example.myassistant.ir.FlipperPreview
import com.example.myassistant.ir.inspectFlipperCapture
import com.example.myassistant.ir.IrDatabase
import com.example.myassistant.ir.IrRemoteProfile
import com.example.myassistant.ir.IrMacroStep
import com.example.myassistant.ir.IrMacro
import com.example.myassistant.ir.IrOpticalSample
import com.example.myassistant.ir.IrProbeButton
import com.example.myassistant.ir.IrSignal

private enum class IrLabTab(val label: String) {
    PAD("Remote"),
    SWEEP("Sweep"),
    FLIPPER("Import"),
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
            viewModel.resetIrSweep()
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
    val carriers = remember(carrierRanges) {
        carrierRanges.joinToString(", ") {
            val low = it.first / 1000
            val high = it.last / 1000
            if (low == high) "$low" else "$low–$high"
        }
    }

    val body: @Composable (Modifier) -> Unit = { bodyModifier ->
        Column(
            modifier = bodyModifier
                .fillMaxSize()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            AssistantSectionTabs(
                options = IrLabTab.entries,
                current = activeTab,
                label = { it.label },
                onSelect = { tab ->
                    if (activeTab == IrLabTab.SWEEP && tab != activeTab) viewModel.stopIrSweep()
                    activeTab = tab
                },
            )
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

            val pageScroll = remember(activeTab) { androidx.compose.foundation.ScrollState(0) }
            Column(Modifier.weight(1f).fillMaxWidth().then(
                if (activeTab == IrLabTab.SWEEP) Modifier else Modifier.verticalScroll(pageScroll),
            )) {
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
                        irSupported = irSupported,
                        carriers = carriers,
                        onStart = { button, delayMs, read -> viewModel.startIrSweep(selectedCategory, button, delayMs, read) },
                        onStop = viewModel::stopIrSweep,
                        onReset = viewModel::resetIrSweep,
                        onStepNext = { button -> viewModel.stepIrSweep(selectedCategory, button) },
                        onMark = viewModel::markIrResponse,
                        onTest = viewModel::testIrMatch,
                        onDismissMatch = viewModel::dismissIrMatch,
                        onSaveMatched = { name ->
                            viewModel.saveMatchedSweep(name) { saved ->
                                selectedProfileId = saved.id
                                activeTab = IrLabTab.PAD
                            }
                        },
                    )
                    IrLabTab.FLIPPER -> FlipperImportTab(
                        hasEmitter = viewModel.irSupported,
                        carrierRanges = viewModel.irCarrierRanges,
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
                }            }
        }
    }

    if (embedded) {
        body(Modifier)
    } else {
        Scaffold(
            containerColor = colors.background,
            topBar = { AssistantHeader("IR Lab", onClose) },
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
    var selectRemote by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    AssistantPageHeading(
        selected.name,
        subtitle = "${selected.category} · ${selected.signals.size} buttons",
    ) {
        TextButton(onClick = { selectRemote = true }) { Text("Change") }
    }
    if (selectRemote) {
        AlertDialog(
            onDismissRequest = { selectRemote = false },
            title = { Text("Choose a remote") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        label = { Text("Search remotes") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    val matches = profiles.filter {
                        it.name.contains(query.trim(), ignoreCase = true) || it.category.contains(query.trim(), ignoreCase = true)
                    }
                    Column(Modifier.heightIn(max = 280.dp).verticalScroll(rememberScrollState())) {
                        if (matches.isEmpty()) Text("No matching remotes.")
                        matches.forEach { profile ->
                            androidx.compose.material3.DropdownMenuItem(
                                text = { Text(profile.name) },
                                trailingIcon = {
                                    if (profile.id == selected.id) AssistantGlyph(AssistantIcon.CHECK, Modifier.size(18.dp))
                                },
                                onClick = { onSelectProfile(profile); selectRemote = false; query = "" },
                            )
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { selectRemote = false }) { Text("Close") } },
        )
    }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = colors.surfaceContainerLow,
        border = BorderStroke(1.dp, colors.outlineVariant),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Controls", style = MaterialTheme.typography.titleMedium)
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
    irSupported: Boolean,
    carriers: String,
    onStart: (IrProbeButton, Long, (() -> IrOpticalSample?)?) -> Unit,
    onStop: () -> Unit,
    onReset: () -> Unit,
    onStepNext: (IrProbeButton) -> Unit,
    onMark: () -> Unit,
    onTest: () -> Unit,
    onDismissMatch: () -> Unit,
    onSaveMatched: (String) -> Unit,
) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var button by rememberSaveable { mutableStateOf(IrProbeButton.POWER) }
    var delayMs by rememberSaveable { androidx.compose.runtime.mutableLongStateOf(2_000L) }
    var cameraEnabled by remember { mutableStateOf(false) }
    var cameraReady by remember { mutableStateOf(false) }
    var cameraMessage by remember { mutableStateOf<String?>(null) }
    var preview by remember { mutableStateOf<IrCameraPreview?>(null) }
    val cameraPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        cameraEnabled = granted
        cameraMessage = if (granted) null else "Camera permission is off. You can mark responses manually."
    }
    val controlsEnabled = !sweepState.running && sweepState.matchPrompt == null

    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) {
                onStop()
                preview?.release()
                cameraEnabled = false
                cameraReady = false
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            onStop()
            preview?.release()
        }
    }
    LaunchedEffect(sweepState.matchPrompt) {
        if (sweepState.matchPrompt != null) {
            cameraEnabled = false
            cameraReady = false
        }
    }

    var showOptions by rememberSaveable { mutableStateOf(false) }
    var chooseCategory by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize()) {
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            AssistantPageHeading(
                if (sweepState.running) "Scanning" else "Find a remote",
                subtitle = if (sweepState.running) "$selectedCategory · ${button.label}"
                else if (irSupported) "Aim your phone at one device."
                else "This phone has no IR emitter.",
            )

            if (!sweepState.running) {
                PrototypeCard {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Appliance", style = MaterialTheme.typography.titleMedium)
                        Box {
                            OutlinedButton(onClick = { chooseCategory = true }, enabled = controlsEnabled) {
                                Text(selectedCategory)
                                AssistantGlyph(AssistantIcon.CHEVRON_DOWN, Modifier.padding(start = 5.dp).size(16.dp))
                            }
                            androidx.compose.material3.DropdownMenu(
                                expanded = chooseCategory,
                                onDismissRequest = { chooseCategory = false },
                            ) {
                                (IrDatabase.categories + "All").forEach { category ->
                                    androidx.compose.material3.DropdownMenuItem(
                                        text = { Text(category) },
                                        onClick = {
                                            chooseCategory = false
                                            onSelectCategory(category)
                                        },
                                    )
                                }
                            }
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("Camera auto-stop", style = MaterialTheme.typography.titleMedium)
                            Text("Pause when the screen or status light changes.", style = MaterialTheme.typography.bodySmall)
                        }
                        androidx.compose.material3.Switch(
                            checked = cameraEnabled,
                            enabled = controlsEnabled && irSupported,
                            modifier = Modifier.semantics { contentDescription = "Camera auto-stop" },
                            onCheckedChange = { checked ->
                                if (!checked) {
                                    cameraEnabled = false
                                    cameraReady = false
                                } else if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                                    PackageManager.PERMISSION_GRANTED
                                ) {
                                    cameraMessage = null
                                    cameraEnabled = true
                                } else {
                                    cameraPermission.launch(Manifest.permission.CAMERA)
                                }
                            },
                        )
                    }
                    TextButton(onClick = { showOptions = !showOptions }, enabled = controlsEnabled) {
                        Text(if (showOptions) "Hide sweep options" else "Sweep options")
                    }
                    if (showOptions) {
                        if (carriers.isNotBlank()) {
                            Text("Emitter bands: $carriers kHz", style = MaterialTheme.typography.bodySmall)
                        }
                        Text("Command", style = MaterialTheme.typography.labelLarge)
                        AssistantSectionTabs(IrProbeButton.entries, button, { it.label }, { button = it; onReset() })
                        Text("Wait after each code", style = MaterialTheme.typography.labelLarge)
                        AssistantSectionTabs(listOf(1_200L, 2_000L, 4_000L), delayMs, { "${it / 1000.0} s" }, { delayMs = it })
                    }
                }
            }
            cameraMessage?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            if (cameraEnabled) {
                Text("Keep the phone steady. Place the appliance’s screen or status light inside the box.")
                Box(Modifier.fillMaxWidth().height(198.dp), contentAlignment = Alignment.Center) {
                    AndroidView(
                        factory = { viewContext ->
                            IrCameraPreview(
                                viewContext,
                                onReady = { cameraReady = true },
                                onError = {
                                    cameraEnabled = false
                                    cameraReady = false
                                    cameraMessage = "Rear camera unavailable. You can mark responses manually."
                                    onStop()
                                },
                            ).also { preview = it }
                        },
                        modifier = Modifier.fillMaxSize(),
                        onReset = null,
                        onRelease = {
                            it.release()
                            if (preview === it) preview = null
                        },
                    )
                    Box(Modifier.fillMaxWidth(0.25f).height(49.dp).border(2.dp, Color.White, RoundedCornerShape(4.dp)))
                }
                if (!cameraReady) Text("Starting camera…")
            }
            if (sweepState.total > 0) {
                PrototypeCard {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Code ${sweepState.index + 1} of ${sweepState.total}", style = MaterialTheme.typography.labelLarge)
                        Text(sweepState.currentProtocol, style = MaterialTheme.typography.labelMedium)
                    }
                    androidx.compose.material3.LinearProgressIndicator(
                        progress = { ((sweepState.index + 1f) / sweepState.total).coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(sweepState.currentBrand, style = MaterialTheme.typography.titleMedium)
                    Text(
                        listOf(sweepState.currentSignalName, sweepState.lastTxInfo).filter { it.isNotBlank() }.joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Column(Modifier.fillMaxWidth().padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (sweepState.canMarkResponse) {
                Button(onClick = onMark, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Text("Device responded")
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (sweepState.running) {
                    OutlinedButton(onClick = onStop, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                        Text("Stop sweep")
                    }
                } else {
                    Button(
                        onClick = {
                            val sample: (() -> IrOpticalSample?)? = if (cameraEnabled) ({ preview?.sample() }) else null
                            onStart(button, delayMs, sample)
                        },
                        enabled = controlsEnabled && irSupported && (!cameraEnabled || cameraReady),
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    ) {
                        Text(if (sweepState.index in 0 until (sweepState.total - 1)) "Continue sweep" else "Start sweep")
                    }
                    OutlinedButton(
                        onClick = { onStepNext(button) },
                        enabled = controlsEnabled && irSupported,
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) { Text("Next code") }
                }
            }
        }

        sweepState.matchPrompt?.let { prompt ->
            var naming by remember(prompt) { mutableStateOf(false) }
            var name by rememberSaveable(prompt) { mutableStateOf("") }
            AlertDialog(
                onDismissRequest = { if (!sweepState.saving) onDismissMatch() },
                title = { Text(if (naming) "Name the device" else "Match found") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (naming) {
                            OutlinedTextField(
                                value = name,
                                onValueChange = { name = it.take(60) },
                                label = { Text("Device name") },
                                singleLine = true,
                                enabled = !sweepState.saving,
                            )
                        } else {
                            Text(prompt)
                            TextButton(onClick = onTest) {
                                Text(sweepState.verificationButton?.let { "Test $it" } ?: "Retest this code")
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(
                        enabled = !sweepState.saving && (!naming || name.isNotBlank()),
                        onClick = { if (naming) onSaveMatched(name) else naming = true },
                    ) { Text(if (naming) "Save device" else "Add device") }
                },
                dismissButton = {
                    TextButton(onClick = onDismissMatch, enabled = !sweepState.saving) { Text("Discard") }
                },
            )
        }
    }
}

@Composable
private fun FlipperImportTab(
    hasEmitter: Boolean,
    carrierRanges: List<IntRange>,
    onImportAndSave: (String, String, String) -> Unit,
    onTestSignal: (IrSignal) -> Unit,
    onNotify: (String) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var remoteName by rememberSaveable { mutableStateOf("") }
    var category by rememberSaveable { mutableStateOf("TV") }
    // Large capture files must stay out of Android's saved-state bundle.
    var irText by remember { mutableStateOf("") }
    var showEditor by rememberSaveable { mutableStateOf(false) }
    var importing by remember { mutableStateOf(false) }
    var preview by remember(irText) { mutableStateOf<FlipperPreview?>(null) }
    LaunchedEffect(irText) {
        val source = irText
        if (source.isNotBlank()) {
            kotlinx.coroutines.delay(150)
            preview = withContext(Dispatchers.Default) { inspectFlipperCapture(source) }
        }
    }
    val parsed = preview?.signals.orEmpty()
    val openIrFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                importing = true
                val loaded = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { reader ->
                            val buffer = CharArray(IR_IMPORT_LIMIT + 1)
                            var count = 0
                            var read = reader.read(buffer, 0, buffer.size)
                            while (read > 0) {
                                count += read
                                if (count == buffer.size) break
                                read = reader.read(buffer, count, buffer.size - count)
                            }
                            if (count > IR_IMPORT_LIMIT) error("File too large")
                            String(buffer, 0, count)
                        }
                    }.getOrNull()
                }
                importing = false
                if (!loaded.isNullOrBlank()) {
                    irText = loaded
                    showEditor = false
                    if (remoteName.isBlank()) remoteName = "Imported remote"
                } else {
                    onNotify("Couldn’t open this file. Choose a valid .ir file under 256,000 characters.")
                }
            }
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        AssistantPageHeading("Import a remote", subtitle = "Learn buttons with a Flipper Zero, then open its .ir file here. Android can send signals but cannot record them through the emitter.")
        PrototypeCard {
            Button(
                onClick = { openIrFile.launch(arrayOf("text/*", "application/octet-stream", "*/*")) },
                enabled = !importing,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) { Text(if (importing) "Reading file…" else "Choose .ir file") }
            TextButton(onClick = { showEditor = !showEditor }) {
                Text(if (showEditor) "Hide signal text" else if (irText.isBlank()) "Paste signal text" else "View signal text")
            }
            if (showEditor) {
                OutlinedTextField(
                    value = irText,
                    onValueChange = {
                        if (it.length <= IR_IMPORT_LIMIT) irText = it
                        else onNotify("Capture too large. Paste up to 256,000 characters.")
                    },
                    label = { Text(".ir signal text") },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 130.dp, max = 260.dp),
                )
            }
        }
        if (irText.isNotBlank()) {
            PrototypeCard {
                Text(
                    when {
                        preview == null -> "Checking signals…"
                        parsed.isEmpty() -> "No supported signals found"
                        else -> "${parsed.size} supported signals"
                    },
                    style = MaterialTheme.typography.titleMedium,
                )
                val skipped = preview?.skipped ?: 0
                if (skipped > 0) Text("$skipped invalid or unsupported buttons will be skipped.")
                if (parsed.isNotEmpty() && !importing) {
                    FlipperButtonPreview(parsed, hasEmitter, carrierRanges, onTestSignal)
                    OutlinedTextField(
                        value = remoteName,
                        onValueChange = { remoteName = it.take(50) },
                        label = { Text("Remote name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = category,
                        onValueChange = { category = it.take(20) },
                        label = { Text("Category") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Button(
                        onClick = { onImportAndSave(remoteName, category, irText) },
                        enabled = remoteName.isNotBlank(),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) { Text("Save remote") }
                }
            }
        }
    }
}

private const val IR_IMPORT_LIMIT = 256_000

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
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var pendingExportId by rememberSaveable { mutableStateOf<String?>(null) }
    var menuId by remember { mutableStateOf<String?>(null) }
    var deleting by remember { mutableStateOf<IrRemoteProfile?>(null) }
    val exportIrFile = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        val target = savedRemotes.firstOrNull { it.id == pendingExportId }
        pendingExportId = null
        if (uri != null && target != null) {
            scope.launch {
                val ok = withContext(Dispatchers.IO) {
                    runCatching {
                        val serialized = FlipperIrFormat.serialize(target.name, target.signals)
                        context.contentResolver.openOutputStream(uri)?.use { it.write(serialized.toByteArray(Charsets.UTF_8)) }
                            ?: error("No output stream")
                    }.isSuccess
                }
                onNotify(if (ok) "Exported ${target.name}.ir" else "Couldn’t export ${target.name}.ir.")
            }
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        AssistantPageHeading("Saved remotes")
        if (savedRemotes.isEmpty()) {
            PrototypeCard {
                Text("No saved remotes yet", style = MaterialTheme.typography.titleMedium)
                Text("Find a device in Sweep or bring in a remote from Import.", style = MaterialTheme.typography.bodySmall)
            }
        }
        savedRemotes.forEach { profile ->
            PrototypeCard {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(profile.name, style = MaterialTheme.typography.titleMedium)
                        Text("${profile.category} · ${profile.signals.size} buttons", style = MaterialTheme.typography.bodySmall)
                    }
                    TextButton(onClick = { onOpen(profile) }) { Text("Open") }
                    Box {
                        AssistantIconAction(AssistantIcon.CHEVRON_DOWN, "More actions for ${profile.name}", { menuId = profile.id })
                        androidx.compose.material3.DropdownMenu(
                            expanded = menuId == profile.id,
                            onDismissRequest = { menuId = null },
                        ) {
                            androidx.compose.material3.DropdownMenuItem(
                                text = { Text("Copy .ir") },
                                onClick = { menuId = null; onCopyFlipper(profile) },
                            )
                            androidx.compose.material3.DropdownMenuItem(
                                text = { Text("Export .ir") },
                                onClick = {
                                    menuId = null
                                    pendingExportId = profile.id
                                    exportIrFile.launch("${profile.id}.ir")
                                },
                            )
                            androidx.compose.material3.DropdownMenuItem(
                                text = { Text("Delete remote", color = MaterialTheme.colorScheme.error) },
                                onClick = { menuId = null; deleting = profile },
                            )
                        }
                    }
                }
            }
        }
        IrMacroSection(macros, onRunMacro, onSaveMacro, onDeleteMacro)
    }

    deleting?.let { target ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Delete ${target.name}?") },
            confirmButton = {
                TextButton(onClick = { onDelete(target); deleting = null }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun IrMacroSection(
    macros: List<IrMacro>,
    onRunMacro: (IrMacro) -> Unit,
    onSaveMacro: (String, List<IrMacroStep>) -> Unit,
    onDeleteMacro: (String) -> Unit,
) {
    var creating by rememberSaveable { mutableStateOf(false) }
    var name by rememberSaveable { mutableStateOf("") }
    var firstTarget by rememberSaveable { mutableStateOf("TV") }
    var firstButton by rememberSaveable { mutableStateOf("Power") }
    var secondTarget by rememberSaveable { mutableStateOf("AC") }
    var secondButton by rememberSaveable { mutableStateOf("Power") }
    var deleteMacro by remember { mutableStateOf<IrMacro?>(null) }

    AssistantPageHeading("Macros", Modifier.padding(top = 8.dp)) {
        TextButton(onClick = { creating = true }) { Text("New macro") }
    }
    if (macros.isEmpty()) {
        Text("Run a sequence of remote buttons together.", style = MaterialTheme.typography.bodySmall)
    }
    macros.forEach { macro ->
        PrototypeCard {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(macro.name, style = MaterialTheme.typography.titleMedium)
                    Text(macro.steps.joinToString(" → ") { "${it.profileQuery} ${it.buttonName}" }, style = MaterialTheme.typography.bodySmall)
                }
                TextButton(onClick = { onRunMacro(macro) }) { Text("Run") }
                AssistantIconAction(AssistantIcon.DELETE, "Delete ${macro.name}", { deleteMacro = macro })
            }
        }
    }

    if (creating) {
        val steps = listOf(
            IrMacroStep(firstTarget.trim(), firstButton.trim(), 350L),
            IrMacroStep(secondTarget.trim(), secondButton.trim(), 350L),
        ).filter { it.profileQuery.isNotEmpty() && it.buttonName.isNotEmpty() }
        AlertDialog(
            onDismissRequest = { creating = false },
            title = { Text("New macro") },
            text = {
                Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(name, { name = it.take(48) }, label = { Text("Macro name") }, singleLine = true)
                    Text("Step 1", style = MaterialTheme.typography.labelLarge)
                    OutlinedTextField(firstTarget, { firstTarget = it.take(24) }, label = { Text("Remote") }, singleLine = true)
                    OutlinedTextField(firstButton, { firstButton = it.take(24) }, label = { Text("Button") }, singleLine = true)
                    Text("Step 2", style = MaterialTheme.typography.labelLarge)
                    OutlinedTextField(secondTarget, { secondTarget = it.take(24) }, label = { Text("Remote") }, singleLine = true)
                    OutlinedTextField(secondButton, { secondButton = it.take(24) }, label = { Text("Button") }, singleLine = true)
                }
            },
            confirmButton = {
                TextButton(
                    onClick = { onSaveMacro(name, steps); name = ""; creating = false },
                    enabled = name.isNotBlank() && steps.isNotEmpty(),
                ) { Text("Save macro") }
            },
            dismissButton = { TextButton(onClick = { creating = false }) { Text("Cancel") } },
        )
    }
    deleteMacro?.let { macro ->
        AlertDialog(
            onDismissRequest = { deleteMacro = null },
            title = { Text("Delete ${macro.name}?") },
            confirmButton = { TextButton(onClick = { onDeleteMacro(macro.id); deleteMacro = null }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { deleteMacro = null }) { Text("Cancel") } },
        )
    }
}
