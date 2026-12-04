package com.irideswave.model

import kotlin.math.abs

enum class ChordTexture(val labelZh: String, val labelEn: String) {
    BLOCK("柱式长和弦", "Block Chords"),
    POP_COMP("流行节奏伴奏", "Pop Comping"),
    ARPEGGIO_UP("上行分解琶音", "Arpeggio Up"),
    ARPEGGIO_DOWN("下行分解琶音", "Arpeggio Down"),
    ARPEGGIO_UP_DOWN("波浪往返琶音", "Arpeggio Wave"),
    BROKEN_8TH("八分分解伴奏", "Broken 8ths"),
    WALTZ_3_4("华尔兹三拍", "Waltz 3/4"),
    PAD_SUSTAIN("宽广铺底长音", "Lush Pad"),
    STAB_SYNC("切分电音律动", "Syncopated Stabs");

    companion object {
        fun parse(raw: String?): ChordTexture {
            val s = raw?.trim()?.lowercase().orEmpty()
            return when {
                s.contains("arp_down") || s.contains("down") -> ARPEGGIO_DOWN
                s.contains("wave") || s.contains("up_down") || s.contains("updown") -> ARPEGGIO_UP_DOWN
                s.contains("arp") -> ARPEGGIO_UP
                s.contains("pop") || s.contains("comp") -> POP_COMP
                s.contains("broken") || s.contains("8th") -> BROKEN_8TH
                s.contains("waltz") || s.contains("3/4") -> WALTZ_3_4
                s.contains("pad") || s.contains("sustain") -> PAD_SUSTAIN
                s.contains("stab") || s.contains("sync") -> STAB_SYNC
                else -> BLOCK
            }
        }
    }
}

enum class BassStyle(val labelZh: String, val labelEn: String) {
    ROOT_HOLD("稳重根音长音", "Root Hold"),
    OCTAVE_BOUNCE("八度弹跳", "Octave Bounce"),
    POP_SYNCOPATED("流行切分低音", "Pop Syncopated"),
    EIGHTH_DRIVE("八分驱动摇滚", "8th Drive"),
    WALKING("爵士行走贝斯", "Walking Bass"),
    SUB_808("808 现代律动", "Sub 808");

    companion object {
        fun parse(raw: String?): BassStyle {
            val s = raw?.trim()?.lowercase().orEmpty()
            return when {
                s.contains("oct") || s.contains("bounce") -> OCTAVE_BOUNCE
                s.contains("sync") || s.contains("pop") -> POP_SYNCOPATED
                s.contains("8") && !s.contains("808") || s.contains("drive") || s.contains("rock") -> EIGHTH_DRIVE
                s.contains("walk") || s.contains("jazz") -> WALKING
                s.contains("808") || s.contains("trap") || s.contains("sub") -> SUB_808
                else -> ROOT_HOLD
            }
        }
    }
}

enum class DrumGrooveStyle(val labelZh: String, val labelEn: String) {
    POP("现代流行 Pop", "Modern Pop"),
    ROCK("热血摇滚 Rock", "Rock / J-Rock"),
    HIPHOP("嘻哈 Boom-Bap", "Hip-Hop"),
    TRAP("现代 Trap", "Trap"),
    EDM_HOUSE("电子 Four-on-Floor", "EDM / House"),
    LOFI("慵懒 Lo-Fi", "Lo-Fi Chill"),
    BALLAD("抒情慢歌 Ballad", "Slow Ballad"),
    ANIME("二次元疾走 Anime", "Anime Fast");

    companion object {
        fun parse(raw: String?): DrumGrooveStyle {
            val s = raw?.trim()?.lowercase().orEmpty()
            return when {
                s.contains("anime") || s.contains("jrock") || s.contains("j-rock") -> ANIME
                s.contains("rock") -> ROCK
                s.contains("trap") -> TRAP
                s.contains("hip") || s.contains("boom") -> HIPHOP
                s.contains("edm") || s.contains("house") || s.contains("dance") -> EDM_HOUSE
                s.contains("lofi") || s.contains("lo-fi") || s.contains("chill") -> LOFI
                s.contains("ballad") || s.contains("slow") -> BALLAD
                else -> POP
            }
        }
    }
}

data class ChordProgressionPreset(
    val id: String,
    val nameZh: String,
    val nameEn: String,
    val chords: List<String>,
    val beatsPerChord: Double = 4.0,
    val suggestedTexture: ChordTexture = ChordTexture.POP_COMP
)

/**
 * Deterministic Music-Theory Chord, Bassline & Drum Groove Generator.
 * Shared by BOTH Irides Assistant's low-token generator tools (`generate_chords`,
 * `generate_bassline`, `generate_drum_pattern`) AND the user-facing Frontend Generator UI!
 */
object ChordGrooveGenerator {

    val presets: List<ChordProgressionPreset> = listOf(
        ChordProgressionPreset("canon", "经典卡农 (1-5-6-3-4-1-4-5)", "Canon in C", listOf("C", "G", "Am", "Em", "F", "C", "F", "G"), 4.0, ChordTexture.ARPEGGIO_UP),
        ChordProgressionPreset("royal_road", "日系王道 (4-5-3-6)", "Royal Road (4-5-3-6)", listOf("Fmaj7", "G7", "Em7", "Am7"), 4.0, ChordTexture.POP_COMP),
        ChordProgressionPreset("pop_1564", "万能流行 (1-5-6-4)", "Pop Anthem (1-5-6-4)", listOf("C", "G", "Am", "F"), 4.0, ChordTexture.POP_COMP),
        ChordProgressionPreset("cpop_6451", "国风抒情 (6-4-5-1)", "C-Pop Emotional (6-4-5-1)", listOf("Am7", "Fmaj7", "G", "Cmaj7"), 4.0, ChordTexture.BROKEN_8TH),
        ChordProgressionPreset("anime_456", "燃向二次元 (4-5-6-6)", "Anime Lift (4-5-6)", listOf("Fmaj7", "G", "Am", "Em7"), 4.0, ChordTexture.STAB_SYNC),
        ChordProgressionPreset("lofi_2516", "Lo-Fi 爵士 (2-5-1-6)", "Lo-Fi Jazz (ii-V-I-vi)", listOf("Dm9", "G13", "Cmaj9", "A7"), 4.0, ChordTexture.BLOCK),
        ChordProgressionPreset("city_pop", "都市 City Pop", "City Pop", listOf("Fmaj7", "E7", "Am7", "Gm7"), 4.0, ChordTexture.STAB_SYNC),
        ChordProgressionPreset("sad_minor", "暗夜小调 (i-bVI-bIII-bVII)", "Dark Minor", listOf("Am", "F", "C", "G"), 4.0, ChordTexture.PAD_SUSTAIN),
        ChordProgressionPreset("cinematic", "史诗影视 (i-bVI-bVII-i)", "Cinematic Epic", listOf("Dm", "Bb", "C", "Dm"), 4.0, ChordTexture.PAD_SUSTAIN),
        ChordProgressionPreset("waltz", "圆舞曲抒情 (3/4)", "Romantic Waltz", listOf("C", "Am", "F", "G7"), 3.0, ChordTexture.WALTZ_3_4)
    )

    data class ParsedChord(
        val rootPc: Int,        // 0..11 (C=0..B=11)
        val bassPc: Int,        // slash bass pitch class (defaults to rootPc)
        val intervals: List<Int> // semitones from rootPc (e.g. [0, 4, 7, 11])
    )

    fun parseChordSymbol(symbol: String): ParsedChord {
        val clean = symbol.trim()
        if (clean.isEmpty()) return ParsedChord(0, 0, listOf(0, 4, 7))
        val slashParts = clean.split('/')
        val main = slashParts[0].trim()
        val bassStr = slashParts.getOrNull(1)?.trim()

        val (rootPc, consumed) = parsePitchClass(main)
        val bassPc = if (!bassStr.isNullOrEmpty()) parsePitchClass(bassStr).first else rootPc
        val q = main.substring(consumed).trim()
        val ql = q.lowercase()

        val isDim = ql.startsWith("dim") || ql.startsWith("o") || ql.startsWith("°")
        val isAug = ql.startsWith("aug") || ql.startsWith("+")
        val isSus2 = ql.contains("sus2")
        val isSus4 = ql.contains("sus4") || (ql.contains("sus") && !isSus2)
        val isMinor = !isDim && !isAug && !isSus2 && !isSus4 &&
            ((q.startsWith("m") && !q.startsWith("maj", ignoreCase = false)) ||
                ql.startsWith("min") || q.startsWith("-"))
        val isMaj7 = ql.contains("maj7") || ql.contains("maj9") || ql.contains("maj11") || ql.contains("maj13") || q.contains("M7") || q.contains("Δ")
        val hasFlat5 = ql.contains("b5") || ql.contains("-5") || isDim
        val hasSharp5 = ql.contains("#5") || ql.contains("+5") || isAug

        val third = when {
            isSus2 -> 2
            isSus4 -> 5
            isMinor || isDim -> 3
            else -> 4
        }
        val fifth = when {
            hasFlat5 -> 6
            hasSharp5 -> 8
            else -> 7
        }

        val intervals = mutableListOf(0, third, fifth)
        when {
            ql.contains("dim7") -> intervals.add(9)
            isMaj7 -> intervals.add(11)
            ql.contains("7") || ql.contains("9") || ql.contains("11") || ql.contains("13") -> {
                if (!ql.contains("add9") && !ql.contains("add11")) {
                    intervals.add(10)
                }
            }
            ql.contains("6") -> intervals.add(9)
        }
        if (ql.contains("9") || ql.contains("add9")) intervals.add(14)
        if (ql.contains("11") || ql.contains("add11")) intervals.add(17)
        if (ql.contains("13")) intervals.add(21)

        return ParsedChord(rootPc, bassPc, intervals.distinct().sorted())
    }

    private fun parsePitchClass(s: String): Pair<Int, Int> {
        if (s.isEmpty()) return 0 to 0
        val base = when (s[0].uppercaseChar()) {
            'C' -> 0
            'D' -> 2
            'E' -> 4
            'F' -> 5
            'G' -> 7
            'A' -> 9
            'B' -> 11
            else -> return 0 to 0
        }
        var consumed = 1
        var pc = base
        if (s.length > 1) {
            when (s[1]) {
                '#', '♯' -> { pc = (pc + 1) % 12; consumed = 2 }
                'b', '♭' -> { pc = (pc + 11) % 12; consumed = 2 }
            }
        }
        return pc to consumed
    }

    /**
     * Converts a parsed chord into concrete MIDI pitches around `baseOctave` (default 4 -> C4=60),
     * optionally using minimal-distance smooth voice-leading from `prevVoicing`.
     */
    fun voiceChord(
        chord: ParsedChord,
        baseOctave: Int = 4,
        prevVoicing: List<Int>? = null,
        voiceLeading: Boolean = true
    ): List<Int> {
        val baseC = (baseOctave.coerceIn(2, 6) + 1) * 12
        val raw = chord.intervals.map { (baseC + chord.rootPc + it).coerceIn(36, 96) }
        if (!voiceLeading || prevVoicing.isNullOrEmpty()) return raw.sorted()

        val prevCenter = prevVoicing.average()
        return raw.map { pitch ->
            val candidates = listOf(pitch - 12, pitch, pitch + 12).filter { it in 45..88 }
            candidates.minByOrNull { abs(it - prevCenter) } ?: pitch
        }.distinct().sorted()
    }

    fun generateChords(
        chords: List<String>,
        beatsPerChord: Double = 4.0,
        texture: ChordTexture = ChordTexture.POP_COMP,
        octave: Int = 4,
        velocity: Float = 0.78f,
        voiceLeading: Boolean = true,
        addRootBass: Boolean = false
    ): List<MidiNoteModel> {
        val cleanChords = chords.map { it.trim() }.filter { it.isNotEmpty() }
        if (cleanChords.isEmpty()) return emptyList()
        val span = beatsPerChord.coerceIn(0.5, 16.0)
        val vel = velocity.coerceIn(0.20f, 1.0f)
        val out = mutableListOf<MidiNoteModel>()
        var prevVoicing: List<Int>? = null

        cleanChords.forEachIndexed { idx, sym ->
            val parsed = parseChordSymbol(sym)
            val voicing = voiceChord(parsed, baseOctave = octave, prevVoicing = prevVoicing, voiceLeading = voiceLeading)
            prevVoicing = voicing
            val start = idx * span
            val bassNote = ((octave.coerceIn(2, 5)) * 12 + parsed.bassPc).coerceIn(36, 60)

            fun addStack(atBeat: Double, dur: Double, v: Float, pitches: List<Int> = voicing) {
                if (atBeat >= start + span - 1e-4) return
                val clampedDur = dur.coerceAtMost((start + span) - atBeat).coerceAtLeast(0.125)
                pitches.forEachIndexed { pi, p ->
                    val humanVel = (v * (1.0f - pi * 0.03f)).coerceIn(0.18f, 1.0f)
                    out.add(MidiNoteModel(pitch = p, startBeat = atBeat, durationBeats = clampedDur, velocity = humanVel))
                }
            }

            if (addRootBass && texture != ChordTexture.WALTZ_3_4) {
                out.add(MidiNoteModel(pitch = bassNote, startBeat = start, durationBeats = (span - 0.05).coerceAtLeast(0.25), velocity = (vel * 0.92f).coerceIn(0.2f, 1f)))
            }

            when (texture) {
                ChordTexture.BLOCK -> addStack(start, span * 0.94, vel)
                ChordTexture.PAD_SUSTAIN -> {
                    val wide = (voicing + listOf(bassNote)).distinct().sorted()
                    addStack(start, span * 0.98, vel * 0.85f, wide)
                }
                ChordTexture.POP_COMP -> {
                    // Musical pop rhythm: beat 0 (1.5b), beat 1.5 (1.0b), beat 2.5 (1.5b)
                    val hits = listOf(Triple(0.0, 1.4, vel), Triple(1.5, 0.95, vel * 0.84f), Triple(2.5, 1.4, vel * 0.90f))
                    for ((off, d, hv) in hits) {
                        if (off < span - 0.1) addStack(start + off, d, hv)
                    }
                }
                ChordTexture.STAB_SYNC -> {
                    val hits = listOf(
                        Triple(0.0, 0.45, vel),
                        Triple(0.75, 0.40, vel * 0.86f),
                        Triple(1.5, 0.45, vel * 0.92f),
                        Triple(2.25, 0.45, vel * 0.82f),
                        Triple(3.0, 0.70, vel * 0.95f)
                    )
                    for ((off, d, hv) in hits) {
                        if (off < span - 0.1) addStack(start + off, d, hv)
                    }
                }
                ChordTexture.ARPEGGIO_UP, ChordTexture.ARPEGGIO_DOWN, ChordTexture.ARPEGGIO_UP_DOWN -> {
                    val seq = when (texture) {
                        ChordTexture.ARPEGGIO_UP -> voicing
                        ChordTexture.ARPEGGIO_DOWN -> voicing.reversed()
                        else -> if (voicing.size >= 3) voicing + voicing.dropLast(1).drop(1).reversed() else voicing
                    }
                    val step = 0.5
                    var t = 0.0
                    var k = 0
                    while (t < span - 1e-4) {
                        val p = seq[k % seq.size]
                        val accent = if (k % 4 == 0) 1.0f else 0.84f
                        out.add(MidiNoteModel(pitch = p, startBeat = start + t, durationBeats = (step * 0.95).coerceAtMost(span - t), velocity = (vel * accent).coerceIn(0.2f, 1f)))
                        t += step
                        k++
                    }
                }
                ChordTexture.BROKEN_8TH -> {
                    val upper = if (voicing.size > 1) voicing.drop(1) else voicing
                    val low = voicing.first()
                    var t = 0.0
                    var k = 0
                    while (t < span - 1e-4) {
                        val dur = 0.48.coerceAtMost(span - t)
                        if (k % 2 == 0) {
                            out.add(MidiNoteModel(pitch = low, startBeat = start + t, durationBeats = dur, velocity = vel))
                        } else {
                            addStack(start + t, dur, vel * 0.80f, upper)
                        }
                        t += 0.5
                        k++
                    }
                }
                ChordTexture.WALTZ_3_4 -> {
                    out.add(MidiNoteModel(pitch = bassNote, startBeat = start, durationBeats = 0.95.coerceAtMost(span), velocity = vel))
                    if (span >= 2.0) addStack(start + 1.0, 0.85, vel * 0.78f)
                    if (span >= 3.0) addStack(start + 2.0, 0.85, vel * 0.74f)
                }
            }
        }
        return out.sortedBy { it.startBeat }
    }

    fun generateBassline(
        chords: List<String>,
        beatsPerChord: Double = 4.0,
        style: BassStyle = BassStyle.POP_SYNCOPATED,
        octave: Int = 2,
        velocity: Float = 0.86f
    ): List<MidiNoteModel> {
        val cleanChords = chords.map { it.trim() }.filter { it.isNotEmpty() }
        if (cleanChords.isEmpty()) return emptyList()
        val span = beatsPerChord.coerceIn(0.5, 16.0)
        val vel = velocity.coerceIn(0.25f, 1.0f)
        val baseC = (octave.coerceIn(1, 3) + 1) * 12
        val out = mutableListOf<MidiNoteModel>()

        cleanChords.forEachIndexed { idx, sym ->
            val parsed = parseChordSymbol(sym)
            val nextParsed = parseChordSymbol(cleanChords[(idx + 1) % cleanChords.size])
            val root = (baseC + parsed.bassPc).coerceIn(28, 55)
            val fifth = (root + 7).coerceAtMost(60)
            val octUp = (root + 12).coerceAtMost(64)
            val nextRoot = (baseC + nextParsed.bassPc).coerceIn(28, 55)
            val approach = if (nextRoot > root) (nextRoot - 1).coerceIn(28, 60) else (nextRoot + 1).coerceIn(28, 60)
            val start = idx * span

            fun add(off: Double, dur: Double, p: Int, v: Float = vel) {
                if (off >= span - 1e-4) return
                out.add(MidiNoteModel(pitch = p, startBeat = start + off, durationBeats = dur.coerceAtMost(span - off).coerceAtLeast(0.125), velocity = v.coerceIn(0.2f, 1f)))
            }

            when (style) {
                BassStyle.ROOT_HOLD -> add(0.0, span * 0.94, root, vel)
                BassStyle.OCTAVE_BOUNCE -> {
                    var t = 0.0
                    var k = 0
                    while (t < span - 1e-4) {
                        add(t, 0.44, if (k % 2 == 0) root else octUp, if (k % 2 == 0) vel else vel * 0.84f)
                        t += 0.5
                        k++
                    }
                }
                BassStyle.POP_SYNCOPATED -> {
                    add(0.0, 1.4, root, vel)
                    add(1.5, 0.9, root, vel * 0.86f)
                    add(2.5, 0.9, fifth, vel * 0.84f)
                    add(3.5, 0.45, approach, vel * 0.80f)
                }
                BassStyle.EIGHTH_DRIVE -> {
                    var t = 0.0
                    var k = 0
                    while (t < span - 1e-4) {
                        val p = if (t >= span - 0.55) approach else root
                        add(t, 0.44, p, if (k % 2 == 0) vel else vel * 0.82f)
                        t += 0.5
                        k++
                    }
                }
                BassStyle.WALKING -> {
                    val third = (root + (parsed.intervals.getOrNull(1) ?: 4)).coerceIn(28, 60)
                    add(0.0, 0.92, root, vel)
                    add(1.0, 0.92, third, vel * 0.86f)
                    add(2.0, 0.92, fifth, vel * 0.88f)
                    add(3.0, 0.92, approach, vel * 0.84f)
                }
                BassStyle.SUB_808 -> {
                    add(0.0, 1.75, root, vel)
                    add(2.5, 1.25, root, vel * 0.92f)
                }
            }
        }
        return out.sortedBy { it.startBeat }
    }

    /**
     * Generates a GM-mapped drum groove (36=Kick, 38=Snare, 39=Clap, 42=CHat, 46=OHat, 45/47/50=Toms, 49=Crash, 51=Ride).
     */
    fun generateDrumPattern(
        style: DrumGrooveStyle = DrumGrooveStyle.POP,
        bars: Int = 4,
        beatsPerBar: Double = 4.0,
        addFillOnLastBar: Boolean = true,
        velocity: Float = 0.88f
    ): List<MidiNoteModel> {
        val safeBars = bars.coerceIn(1, 16)
        val bpb = beatsPerBar.coerceIn(2.0, 8.0)
        val vel = velocity.coerceIn(0.3f, 1.0f)
        val out = mutableListOf<MidiNoteModel>()

        fun hit(beat: Double, pitch: Int, v: Float, dur: Double = 0.25) {
            out.add(MidiNoteModel(pitch = pitch, startBeat = beat, durationBeats = dur, velocity = (v * vel).coerceIn(0.18f, 1f)))
        }

        for (bar in 0 until safeBars) {
            val base = bar * bpb
            val isLast = addFillOnLastBar && bar == safeBars - 1 && safeBars >= 2
            if (bar == 0) hit(base, 49, 0.88f, 1.5) // Opening crash

            when (style) {
                DrumGrooveStyle.POP -> {
                    hit(base + 0.0, 36, 1.0f); hit(base + 2.5, 36, 0.90f)
                    hit(base + 1.0, 38, 0.94f); hit(base + 3.0, 38, 0.96f)
                    for (step in 0 until (bpb * 2).toInt()) {
                        val b = base + step * 0.5
                        hit(b, if (step == 7) 46 else 42, if (step % 2 == 0) 0.78f else 0.56f)
                    }
                }
                DrumGrooveStyle.ROCK, DrumGrooveStyle.ANIME -> {
                    hit(base + 0.0, 36, 1.0f); hit(base + 1.5, 36, 0.88f); hit(base + 2.0, 36, 0.94f)
                    if (style == DrumGrooveStyle.ANIME) hit(base + 2.5, 36, 0.90f)
                    hit(base + 1.0, 38, 0.98f); hit(base + 3.0, 38, 1.0f)
                    val rideOrHat = if (style == DrumGrooveStyle.ANIME) 51 else 42
                    for (step in 0 until (bpb * 2).toInt()) {
                        hit(base + step * 0.5, rideOrHat, if (step % 2 == 0) 0.84f else 0.66f)
                    }
                }
                DrumGrooveStyle.EDM_HOUSE -> {
                    for (q in 0 until bpb.toInt()) {
                        hit(base + q, 36, 1.0f)
                        hit(base + q + 0.5, 46, 0.76f)
                    }
                    hit(base + 1.0, 39, 0.92f); hit(base + 3.0, 39, 0.94f)
                }
                DrumGrooveStyle.HIPHOP -> {
                    hit(base + 0.0, 36, 1.0f); hit(base + 1.75, 36, 0.82f); hit(base + 2.5, 36, 0.92f)
                    hit(base + 1.0, 38, 0.94f); hit(base + 3.0, 38, 0.96f)
                    for (step in 0 until (bpb * 2).toInt()) {
                        val swing = if (step % 2 == 1) 0.06 else 0.0
                        hit(base + step * 0.5 + swing, 42, if (step % 2 == 0) 0.74f else 0.50f)
                    }
                }
                DrumGrooveStyle.TRAP -> {
                    hit(base + 0.0, 36, 1.0f); hit(base + 2.25, 36, 0.92f); hit(base + 3.5, 36, 0.86f)
                    hit(base + 2.0, 38, 0.96f); hit(base + 2.0, 39, 0.84f)
                    for (step in 0 until (bpb * 4).toInt()) {
                        if (step % 2 == 0 || step in 10..15) {
                            hit(base + step * 0.25, 42, if (step % 4 == 0) 0.78f else 0.52f, 0.18)
                        }
                    }
                }
                DrumGrooveStyle.LOFI -> {
                    hit(base + 0.0, 36, 0.86f); hit(base + 2.5, 36, 0.76f)
                    hit(base + 1.0, 38, 0.78f); hit(base + 3.0, 38, 0.80f)
                    for (step in 0 until (bpb * 2).toInt()) {
                        val swing = if (step % 2 == 1) 0.08 else 0.0
                        hit(base + step * 0.5 + swing, 42, if (step % 2 == 0) 0.56f else 0.38f)
                    }
                }
                DrumGrooveStyle.BALLAD -> {
                    hit(base + 0.0, 36, 0.88f); hit(base + 2.5, 36, 0.74f)
                    hit(base + 2.0, 38, 0.80f)
                    for (step in 0 until (bpb * 2).toInt()) {
                        hit(base + step * 0.5, 42, if (step % 2 == 0) 0.62f else 0.42f)
                    }
                }
            }

            if (isLast && bpb >= 4.0) {
                // Crisp 1-beat tom + snare pickup fill at the end of the phrase
                hit(base + 3.0, 50, 0.86f, 0.25)
                hit(base + 3.25, 47, 0.88f, 0.25)
                hit(base + 3.5, 45, 0.90f, 0.25)
                hit(base + 3.75, 38, 0.96f, 0.25)
            }
        }
        return out.sortedBy { it.startBeat }
    }
}
