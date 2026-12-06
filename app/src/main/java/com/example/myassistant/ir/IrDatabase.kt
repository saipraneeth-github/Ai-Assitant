package com.example.myassistant.ir

/**
 * Curated universal IR device profiles and Flipper-style auto-sweep catalogs across TVs, ACs,
 * ceiling/pedestal fans, audio receivers/soundbars, and projectors/set-top boxes.
 */
object IrDatabase {

    val builtInProfiles: List<IrRemoteProfile> = listOf(
        IrRemoteProfile(
            id = "tv_samsung",
            name = "Samsung TV",
            category = "TV",
            brand = "Samsung",
            signals = listOf(
                IrSignal("Power", IrProtocol.Samsung32, 0x07, 0x02),
                IrSignal("Mute", IrProtocol.Samsung32, 0x07, 0x0F),
                IrSignal("Vol+", IrProtocol.Samsung32, 0x07, 0x07),
                IrSignal("Vol-", IrProtocol.Samsung32, 0x07, 0x0B),
                IrSignal("Ch+", IrProtocol.Samsung32, 0x07, 0x12),
                IrSignal("Ch-", IrProtocol.Samsung32, 0x07, 0x10),
                IrSignal("Input", IrProtocol.Samsung32, 0x07, 0x01),
                IrSignal("Up", IrProtocol.Samsung32, 0x07, 0x60),
                IrSignal("Down", IrProtocol.Samsung32, 0x07, 0x61),
                IrSignal("Left", IrProtocol.Samsung32, 0x07, 0x65),
                IrSignal("Right", IrProtocol.Samsung32, 0x07, 0x62),
                IrSignal("OK", IrProtocol.Samsung32, 0x07, 0x68),
                IrSignal("Home", IrProtocol.Samsung32, 0x07, 0x79),
                IrSignal("Back", IrProtocol.Samsung32, 0x07, 0x58),
            ),
        ),
        IrRemoteProfile(
            id = "tv_lg",
            name = "LG TV",
            category = "TV",
            brand = "LG",
            signals = listOf(
                IrSignal("Power", IrProtocol.NEC, 0x04, 0x08),
                IrSignal("Mute", IrProtocol.NEC, 0x04, 0x09),
                IrSignal("Vol+", IrProtocol.NEC, 0x04, 0x02),
                IrSignal("Vol-", IrProtocol.NEC, 0x04, 0x03),
                IrSignal("Ch+", IrProtocol.NEC, 0x04, 0x00),
                IrSignal("Ch-", IrProtocol.NEC, 0x04, 0x01),
                IrSignal("Input", IrProtocol.NEC, 0x04, 0x0B),
                IrSignal("Up", IrProtocol.NEC, 0x04, 0x40),
                IrSignal("Down", IrProtocol.NEC, 0x04, 0x41),
                IrSignal("Left", IrProtocol.NEC, 0x04, 0x07),
                IrSignal("Right", IrProtocol.NEC, 0x04, 0x06),
                IrSignal("OK", IrProtocol.NEC, 0x04, 0x44),
                IrSignal("Home", IrProtocol.NEC, 0x04, 0x7C),
                IrSignal("Back", IrProtocol.NEC, 0x04, 0x28),
            ),
        ),
        IrRemoteProfile(
            id = "tv_sony",
            name = "Sony Bravia TV",
            category = "TV",
            brand = "Sony",
            signals = listOf(
                IrSignal("Power", IrProtocol.SIRC, 0x01, 0x15),
                IrSignal("Mute", IrProtocol.SIRC, 0x01, 0x14),
                IrSignal("Vol+", IrProtocol.SIRC, 0x01, 0x12),
                IrSignal("Vol-", IrProtocol.SIRC, 0x01, 0x13),
                IrSignal("Ch+", IrProtocol.SIRC, 0x01, 0x10),
                IrSignal("Ch-", IrProtocol.SIRC, 0x01, 0x11),
                IrSignal("Input", IrProtocol.SIRC, 0x01, 0x25),
                IrSignal("Up", IrProtocol.SIRC, 0x01, 0x74),
                IrSignal("Down", IrProtocol.SIRC, 0x01, 0x75),
                IrSignal("Left", IrProtocol.SIRC, 0x01, 0x34),
                IrSignal("Right", IrProtocol.SIRC, 0x01, 0x33),
                IrSignal("OK", IrProtocol.SIRC, 0x01, 0x65),
                IrSignal("Home", IrProtocol.SIRC, 0x01, 0x60),
                IrSignal("Back", IrProtocol.SIRC15, 0x97, 0x23),
            ),
        ),
        IrRemoteProfile(
            id = "tv_xiaomi_tcl",
            name = "Xiaomi / Mi / OnePlus / TCL TV",
            category = "TV",
            brand = "Xiaomi / TCL",
            signals = listOf(
                IrSignal("Power", IrProtocol.NECext, 0x7F80, 0x02),
                IrSignal("Mute", IrProtocol.NECext, 0x7F80, 0x0F),
                IrSignal("Vol+", IrProtocol.NECext, 0x7F80, 0x1A),
                IrSignal("Vol-", IrProtocol.NECext, 0x7F80, 0x1E),
                IrSignal("Input", IrProtocol.NECext, 0x7F80, 0x04),
                IrSignal("Up", IrProtocol.NECext, 0x7F80, 0x0B),
                IrSignal("Down", IrProtocol.NECext, 0x7F80, 0x0D),
                IrSignal("Left", IrProtocol.NECext, 0x7F80, 0x10),
                IrSignal("Right", IrProtocol.NECext, 0x7F80, 0x11),
                IrSignal("OK", IrProtocol.NECext, 0x7F80, 0x0C),
                IrSignal("Home", IrProtocol.NECext, 0x7F80, 0x13),
                IrSignal("Back", IrProtocol.NECext, 0x7F80, 0x09),
            ),
        ),
        IrRemoteProfile(
            id = "tv_philips",
            name = "Philips TV",
            category = "TV",
            brand = "Philips",
            signals = listOf(
                IrSignal("Power", IrProtocol.RC6, 0x00, 0x0C),
                IrSignal("Mute", IrProtocol.RC6, 0x00, 0x0D),
                IrSignal("Vol+", IrProtocol.RC6, 0x00, 0x10),
                IrSignal("Vol-", IrProtocol.RC6, 0x00, 0x11),
                IrSignal("Ch+", IrProtocol.RC6, 0x00, 0x20),
                IrSignal("Ch-", IrProtocol.RC6, 0x00, 0x21),
                IrSignal("Input", IrProtocol.RC6, 0x00, 0x38),
                IrSignal("Up", IrProtocol.RC6, 0x00, 0x58),
                IrSignal("Down", IrProtocol.RC6, 0x00, 0x59),
                IrSignal("Left", IrProtocol.RC6, 0x00, 0x5A),
                IrSignal("Right", IrProtocol.RC6, 0x00, 0x5B),
                IrSignal("OK", IrProtocol.RC6, 0x00, 0x5C),
            ),
        ),
        IrRemoteProfile(
            id = "tv_generic_nec",
            name = "Generic / Hisense / BPL TV",
            category = "TV",
            brand = "Generic NEC",
            signals = listOf(
                IrSignal("Power", IrProtocol.NEC, 0x00, 0x12),
                IrSignal("Mute", IrProtocol.NEC, 0x00, 0x10),
                IrSignal("Vol+", IrProtocol.NEC, 0x00, 0x1A),
                IrSignal("Vol-", IrProtocol.NEC, 0x00, 0x1E),
                IrSignal("Ch+", IrProtocol.NEC, 0x00, 0x1B),
                IrSignal("Ch-", IrProtocol.NEC, 0x00, 0x1F),
                IrSignal("Input", IrProtocol.NEC, 0x00, 0x14),
                IrSignal("OK", IrProtocol.NEC, 0x00, 0x0D),
            ),
        ),
        IrRemoteProfile(
            id = "fan_bldc",
            name = "BLDC Ceiling Fan (Atomberg / Orient)",
            category = "Fan",
            brand = "Atomberg / Generic",
            signals = listOf(
                IrSignal("Power", IrProtocol.NEC, 0x00, 0x45),
                IrSignal("Speed+", IrProtocol.NEC, 0x00, 0x46),
                IrSignal("Speed-", IrProtocol.NEC, 0x00, 0x47),
                IrSignal("Boost", IrProtocol.NEC, 0x00, 0x44),
                IrSignal("Timer", IrProtocol.NEC, 0x00, 0x40),
                IrSignal("LED", IrProtocol.NEC, 0x00, 0x43),
                IrSignal("Sleep", IrProtocol.NEC, 0x00, 0x09),
            ),
        ),
        IrRemoteProfile(
            id = "ac_universal",
            name = "AC Universal (LG / Voltas / Daikin Alt)",
            category = "AC",
            brand = "Universal AC",
            signals = listOf(
                IrSignal("Power", IrProtocol.NEC, 0x88, 0x00),
                IrSignal("Cool", IrProtocol.NEC, 0x88, 0x08),
                IrSignal("Temp+", IrProtocol.NEC, 0x88, 0x0A),
                IrSignal("Temp-", IrProtocol.NEC, 0x88, 0x0B),
                IrSignal("Fan", IrProtocol.NEC, 0x88, 0x05),
                IrSignal("Swing", IrProtocol.NEC, 0x88, 0x13),
            ),
        ),
        IrRemoteProfile(
            id = "audio_sony",
            name = "Sony Audio / Soundbar",
            category = "Audio",
            brand = "Sony",
            signals = listOf(
                IrSignal("Power", IrProtocol.SIRC15, 0x10, 0x15),
                IrSignal("Mute", IrProtocol.SIRC15, 0x10, 0x14),
                IrSignal("Vol+", IrProtocol.SIRC15, 0x10, 0x12),
                IrSignal("Vol-", IrProtocol.SIRC15, 0x10, 0x13),
                IrSignal("Input", IrProtocol.SIRC15, 0x10, 0x25),
            ),
        ),
        IrRemoteProfile(
            id = "audio_nec",
            name = "Soundbar / Speaker (NEC)",
            category = "Audio",
            brand = "JBL / Boat / Generic",
            signals = listOf(
                IrSignal("Power", IrProtocol.NEC, 0x00, 0x00),
                IrSignal("Mute", IrProtocol.NEC, 0x00, 0x02),
                IrSignal("Vol+", IrProtocol.NEC, 0x00, 0x04),
                IrSignal("Vol-", IrProtocol.NEC, 0x00, 0x06),
                IrSignal("Play/Pause", IrProtocol.NEC, 0x00, 0x05),
                IrSignal("Input", IrProtocol.NEC, 0x00, 0x01),
            ),
        ),
        IrRemoteProfile(
            id = "projector_epson_benq",
            name = "Projector (Epson / BenQ)",
            category = "Projector",
            brand = "Epson / BenQ",
            signals = listOf(
                IrSignal("Power", IrProtocol.NECext, 0x5583, 0x90),
                IrSignal("Source", IrProtocol.NECext, 0x5583, 0x92),
                IrSignal("Mute", IrProtocol.NECext, 0x5583, 0x93),
                IrSignal("Vol+", IrProtocol.NECext, 0x5583, 0x94),
                IrSignal("Vol-", IrProtocol.NECext, 0x5583, 0x95),
                IrSignal("BenQ Power", IrProtocol.NEC, 0x00, 0x02),
            ),
        ),
        IrRemoteProfile(
            id = "stb_indian",
            name = "Set-Top Box (Tata Play / Airtel / Jio)",
            category = "STB",
            brand = "DTH / STB",
            signals = listOf(
                IrSignal("Power", IrProtocol.NECext, 0x00FF, 0x0A),
                IrSignal("Mute", IrProtocol.NECext, 0x00FF, 0x0C),
                IrSignal("Vol+", IrProtocol.NECext, 0x00FF, 0x12),
                IrSignal("Vol-", IrProtocol.NECext, 0x00FF, 0x13),
                IrSignal("Ch+", IrProtocol.NECext, 0x00FF, 0x14),
                IrSignal("Ch-", IrProtocol.NECext, 0x00FF, 0x15),
                IrSignal("OK", IrProtocol.NECext, 0x00FF, 0x1C),
            ),
        ),
    )

    val categories: List<String> = listOf("TV", "Fan", "AC", "Audio", "Projector", "STB")

    /**
     * Ordered universal power/toggle sweep list for Flipper-style automatic device discovery.
     */
    fun sweepCandidates(category: String): List<IrSweepCandidate> {
        val normalized = category.trim()
        val fromProfiles = builtInProfiles
            .filter { normalized.equals("All", true) || it.category.equals(normalized, ignoreCase = true) }
            .mapNotNull { profile ->
                val pwr = profile.signals.firstOrNull { it.name.contains("power", ignoreCase = true) }
                    ?: profile.signals.firstOrNull()
                    ?: return@mapNotNull null
                IrSweepCandidate(profile.brand, profile.category, profile.id, pwr)
            }

        val extraTv = if (normalized.equals("TV", true) || normalized.equals("All", true)) {
            listOf(
                IrSweepCandidate("Hisense", "TV", "tv_generic_nec", IrSignal("Power", IrProtocol.NECext, 0xBF00, 0x0D)),
                IrSweepCandidate("TCL Alt", "TV", "tv_xiaomi_tcl", IrSignal("Power", IrProtocol.NECext, 0xF000, 0xD5)),
                IrSweepCandidate("OnePlus / Haier", "TV", "tv_xiaomi_tcl", IrSignal("Power", IrProtocol.NECext, 0x40BE, 0x0A)),
                IrSweepCandidate("Toshiba", "TV", "tv_generic_nec", IrSignal("Power", IrProtocol.NEC, 0x40, 0x12)),
                IrSweepCandidate("Panasonic", "TV", "tv_generic_nec", IrSignal("Power", IrProtocol.NECext, 0x4004, 0x01)),
                IrSweepCandidate("Sony 15-bit", "TV", "tv_sony", IrSignal("Power", IrProtocol.SIRC15, 0x01, 0x15)),
                IrSweepCandidate("Philips RC5", "TV", "tv_philips", IrSignal("Power", IrProtocol.RC5, 0x00, 0x0C)),
                IrSweepCandidate("Samsung Alt", "TV", "tv_samsung", IrSignal("Power", IrProtocol.Samsung32, 0x07, 0xE6)),
                IrSweepCandidate("Generic TV 0x00/0x08", "TV", "tv_generic_nec", IrSignal("Power", IrProtocol.NEC, 0x00, 0x08)),
                IrSweepCandidate("Vu / Micromax", "TV", "tv_generic_nec", IrSignal("Power", IrProtocol.NEC, 0x00, 0x10)),
            )
        } else emptyList()

        val extraFan = if (normalized.equals("Fan", true) || normalized.equals("All", true)) {
            listOf(
                IrSweepCandidate("Orient / Havells", "Fan", "fan_bldc", IrSignal("Power", IrProtocol.NEC, 0x80, 0x12)),
                IrSweepCandidate("Crompton", "Fan", "fan_bldc", IrSignal("Power", IrProtocol.NEC, 0x01, 0x01)),
                IrSweepCandidate("Atomberg Alt", "Fan", "fan_bldc", IrSignal("Power", IrProtocol.NEC, 0x00, 0x01)),
                IrSweepCandidate("Atomberg 0x10", "Fan", "fan_bldc", IrSignal("Power", IrProtocol.NEC, 0x00, 0x10)),
                IrSweepCandidate("Usha / Polycab", "Fan", "fan_bldc", IrSignal("Power", IrProtocol.NEC, 0x00, 0x12)),
                IrSweepCandidate("Generic Fan 0xFF", "Fan", "fan_bldc", IrSignal("Power", IrProtocol.NEC, 0xFF, 0x45)),
                IrSweepCandidate("BLDC Fan Ext", "Fan", "fan_bldc", IrSignal("Power", IrProtocol.NECext, 0x00FF, 0x45)),
            )
        } else emptyList()

        val extraAc = if (normalized.equals("AC", true) || normalized.equals("All", true)) {
            listOf(
                IrSweepCandidate("Voltas / BlueStar", "AC", "ac_universal", IrSignal("Power", IrProtocol.NEC, 0x80, 0x00)),
                IrSweepCandidate("Midea / Carrier", "AC", "ac_universal", IrSignal("Power", IrProtocol.NECext, 0xB24D, 0xBF)),
                IrSweepCandidate("Midea / Carrier Off", "AC", "ac_universal", IrSignal("Power", IrProtocol.NECext, 0xB24D, 0x7B)),
                IrSweepCandidate("Samsung AC", "AC", "ac_universal", IrSignal("Power", IrProtocol.Samsung32, 0x02, 0x00)),
                IrSweepCandidate("Daikin / Hitachi", "AC", "ac_universal", IrSignal("Power", IrProtocol.NEC, 0x11, 0xDA)),
                IrSweepCandidate("LG AC Off", "AC", "ac_universal", IrSignal("Power", IrProtocol.NEC, 0x88, 0xC0)),
                IrSweepCandidate("Haier / Godrej AC", "AC", "ac_universal", IrSignal("Power", IrProtocol.NEC, 0x00, 0x08)),
            )
        } else emptyList()

        val extraStb = if (normalized.equals("STB", true) || normalized.equals("All", true)) {
            listOf(
                IrSweepCandidate("Tata Play RC6", "STB", "stb_indian", IrSignal("Power", IrProtocol.RC6, 0x00, 0x0C)),
                IrSweepCandidate("Airtel STB", "STB", "stb_indian", IrSignal("Power", IrProtocol.NECext, 0x01FE, 0x00)),
                IrSweepCandidate("Airtel Xstream", "STB", "stb_indian", IrSignal("Power", IrProtocol.NECext, 0x807F, 0x00)),
                IrSweepCandidate("Jio STB", "STB", "stb_indian", IrSignal("Power", IrProtocol.NECext, 0x7F80, 0x02)),
                IrSweepCandidate("Dish / d2h", "STB", "stb_indian", IrSignal("Power", IrProtocol.NEC, 0x00, 0x12)),
            )
        } else emptyList()

        return fromProfiles + extraTv + extraFan + extraAc + extraStb
    }

    fun profileById(id: String): IrRemoteProfile? = builtInProfiles.firstOrNull { it.id == id }
}
