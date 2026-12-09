package com.example.myassistant.ir

import android.content.res.AssetManager
import java.io.IOException

internal enum class IrProbeButton(val label: String, private val names: Set<String>) {
    POWER("Power", setOf("power", "pwr", "powertoggle", "poweron", "poweroff", "poweronoff", "on", "off", "onoff", "standby")),
    VOLUME_UP("Volume up", setOf("vol+", "volume+", "volup", "volumeup")),
    ;

    fun matches(signal: IrSignal): Boolean =
        signal.name.lowercase().filter { it.isLetterOrDigit() || it == '+' } in names
}

internal data class IrDiscoveryProbe(val profile: IrRemoteProfile, val signal: IrSignal) {
    val verificationButton: IrSignal?
        get() = profile.signals.firstOrNull {
            it.copy(name = signal.name) != signal && it.name.lowercase().filter { c -> c.isLetterOrDigit() || c in "+-" } in
                setOf("mute", "vol+", "vol-", "volup", "voldn", "voldown", "volumeup", "volumedown")
        }
}

internal fun discoveryProbes(
    category: String,
    button: IrProbeButton,
    profiles: List<IrRemoteProfile>,
): List<IrDiscoveryProbe> {
    val relevant = profiles.filter { category == "All" || it.category.equals(category, ignoreCase = true) }
    val fromProfiles = relevant.mapNotNull { profile ->
        profile.signals.firstOrNull(button::matches)?.let { IrDiscoveryProbe(profile, it) }
    }
    if (button != IrProbeButton.POWER) return fromProfiles.distinctBy { it.signal.copy(name = "") }
    val alternatives = IrDatabase.sweepCandidates(category)
        .filter { button.matches(it.signal) }
        .filterNot { candidate ->
            fromProfiles.any { it.profile.id == candidate.profileId && it.signal == candidate.signal }
        }
        .map { candidate ->
            // Alternate codes are independent of the generic profile's other commands.
            val profile = IrRemoteProfile(
                candidate.profileId, candidate.brand, candidate.category, candidate.brand, listOf(candidate.signal),
            )
            IrDiscoveryProbe(profile, candidate.signal)
        }
    return (fromProfiles + alternatives).distinctBy { it.signal.copy(name = "") }
}

internal class IrCatalog(private val assets: AssetManager) {
    fun profiles(): List<IrRemoteProfile> = IrDatabase.categories.flatMap { category ->
        val folder = "ir_catalog/$category"
        val entries = try {
            assets.list(folder).orEmpty()
        } catch (_: IOException) {
            emptyArray()
        }
        entries.sorted().filter { it.endsWith(".ir") }.mapNotNull { entry ->
            val text = try {
                assets.open("$folder/$entry").bufferedReader().use { it.readText() }
            } catch (_: IOException) {
                return@mapNotNull null
            }
            val name = entry.removeSuffix(".ir").replace('_', ' ')
            val signals = FlipperIrFormat.parse(text)
            if (signals.isEmpty()) null else IrRemoteProfile(
                id = "catalog:$category:$entry",
                name = name,
                category = category,
                brand = name.substringBefore(' '),
                signals = signals,
            )
        }
    }
}

internal data class IrOpticalSample(val target: Int, val surroundings: Int)

internal class IrOpticalResponse(private val baseline: IrOpticalSample) {
    private var direction = 0
    private var consecutive = 0

    /** Require a sustained local change. Whole-frame exposure shifts and brief flashes are common. */
    fun observe(sample: IrOpticalSample): Boolean {
        val surroundingsDelta = sample.surroundings - baseline.surroundings
        val delta = sample.target - baseline.target - surroundingsDelta
        val sign = when {
            kotlin.math.abs(surroundingsDelta) > 18 -> 0
            delta >= 18 -> 1
            delta <= -18 -> -1
            else -> 0
        }
        consecutive = when {
            sign == 0 -> 0
            sign == direction -> consecutive + 1
            else -> 1
        }
        direction = sign
        return consecutive >= 3
    }
}
