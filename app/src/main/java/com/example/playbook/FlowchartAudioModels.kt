package com.example.playbook

/**
 * Waveform synthesis characteristic used by flowchart audio sound packs.
 */
enum class FlowchartAudioWaveform {
    FM_SYNTH,
    CRYSTAL_BELL,
    SQUARE_8BIT,
    MARIMBA_WOOD,
    QUANTUM_CHIRP,
    MINIMAL_CLICK,
    SILENT
}

/**
 * Distinct customizable audio sound packs for multi-app flowchart node execution.
 */
enum class FlowchartAudioSoundPack(
    val id: String,
    val displayName: String,
    val shortBadge: String,
    val description: String,
    val emoji: String,
    val waveform: FlowchartAudioWaveform,
    val baseFrequencyHz: Int,
    val accentColorHex: Long
) {
    CYBER_SYNTH(
        id = "cyber_synth",
        displayName = "Cyber Synth",
        shortBadge = "SYNTH",
        description = "FM synthesis arpeggios & high-tech resonance",
        emoji = "🎛️",
        waveform = FlowchartAudioWaveform.FM_SYNTH,
        baseFrequencyHz = 880,
        accentColorHex = 0xFF38BDF8
    ),
    CRYSTAL_CHIME(
        id = "crystal_chime",
        displayName = "Crystal Chime",
        shortBadge = "CRYSTAL",
        description = "Luminous glass bell harmonics & shimmer",
        emoji = "✨",
        waveform = FlowchartAudioWaveform.CRYSTAL_BELL,
        baseFrequencyHz = 1175,
        accentColorHex = 0xFFA855F7
    ),
    ARCADE_8BIT(
        id = "arcade_8bit",
        displayName = "Arcade 8-Bit",
        shortBadge = "8-BIT",
        description = "Retro chiptune square-waves & blips",
        emoji = "🕹️",
        waveform = FlowchartAudioWaveform.SQUARE_8BIT,
        baseFrequencyHz = 660,
        accentColorHex = 0xFFF59E0B
    ),
    ORGANIC_MARIMBA(
        id = "organic_marimba",
        displayName = "Organic Marimba",
        shortBadge = "MARIMBA",
        description = "Warm wooden mallet strikes with natural resonance",
        emoji = "🪵",
        waveform = FlowchartAudioWaveform.MARIMBA_WOOD,
        baseFrequencyHz = 523,
        accentColorHex = 0xFF10B981
    ),
    QUANTUM_PULSE(
        id = "quantum_pulse",
        displayName = "Quantum Warp",
        shortBadge = "WARP",
        description = "Futuristic frequency warp & sub-pulse",
        emoji = "🌀",
        waveform = FlowchartAudioWaveform.QUANTUM_CHIRP,
        baseFrequencyHz = 740,
        accentColorHex = 0xFFEC4899
    ),
    MINIMAL_TICK(
        id = "minimal_tick",
        displayName = "Minimal Click",
        shortBadge = "CLICK",
        description = "Clean, understated acoustic click",
        emoji = "🔘",
        waveform = FlowchartAudioWaveform.MINIMAL_CLICK,
        baseFrequencyHz = 1420,
        accentColorHex = 0xFF94A3B8
    ),
    MUTED(
        id = "muted",
        displayName = "Muted",
        shortBadge = "MUTED",
        description = "Silent execution without audio feedback",
        emoji = "🔇",
        waveform = FlowchartAudioWaveform.SILENT,
        baseFrequencyHz = 0,
        accentColorHex = 0xFF64748B
    );

    val isAudible: Boolean
        get() = this != MUTED && waveform != FlowchartAudioWaveform.SILENT
}

/**
 * Configuration and tuning parameters for flowchart node execution feedback.
 */
data class FlowchartAudioConfig(
    val soundPack: FlowchartAudioSoundPack = FlowchartAudioSoundPack.CYBER_SYNTH,
    val enabled: Boolean = true,
    val volume: Float = FlowchartAudioDefaults.DEFAULT_VOLUME,
    val pitchMultiplier: Float = FlowchartAudioDefaults.DEFAULT_PITCH_MULTIPLIER,
    val hapticsEnabled: Boolean = true,
    val melodicProgressionEnabled: Boolean = true
) {
    val isEffectivelyAudible: Boolean
        get() = enabled && soundPack.isAudible && volume > 0.02f
}

object FlowchartAudioDefaults {
    const val MIN_VOLUME = 0.10f
    const val MAX_VOLUME = 1.00f
    const val DEFAULT_VOLUME = 0.85f

    const val MIN_PITCH_MULTIPLIER = 0.70f
    const val MAX_PITCH_MULTIPLIER = 1.60f
    const val DEFAULT_PITCH_MULTIPLIER = 1.00f

    val PITCH_PRESETS = listOf(0.80f to "Warm", 1.00f to "Standard", 1.25f to "Bright", 1.50f to "High")

    fun normalizeVolume(value: Float): Float =
        value.coerceIn(MIN_VOLUME, MAX_VOLUME)

    fun normalizePitchMultiplier(value: Float): Float =
        value.coerceIn(MIN_PITCH_MULTIPLIER, MAX_PITCH_MULTIPLIER)
}
