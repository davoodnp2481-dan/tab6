package com.industrial.simulator.cabinet.teacher

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

enum class DetailPref(val fa: String) { AUTO("خودکار"), BASIC("مقدماتی"), MID("متوسط"), ADVANCED("پیشرفته") }
enum class Intervention(val fa: String) { LOW("کم"), MEDIUM("متوسط"), HIGH("زیاد") }
/** LIGHT = rules, knowledge base and templates only. SMART adds the local language model when its file is installed. */
enum class EngineMode(val fa: String) { LIGHT("سبک"), SMART("هوشمند پیشرفته") }

data class TeacherConfig(
    val enabled: Boolean = true,
    /** The teacher comments by itself (text appears in the panel). */
    val autoSpeech: Boolean = true,
    /** Speak the texts aloud with the voice engine. The phone build ships with this off: the teacher is a text teacher. */
    val voiceOn: Boolean = true,
    val muted: Boolean = false,
    val rate: Float = 1.0f,
    val volume: Float = 1f,
    val detail: DetailPref = DetailPref.AUTO,
    val intervention: Intervention = Intervention.MEDIUM,
    val voiceId: String = "auto",
    val mode: EngineMode = EngineMode.LIGHT,
)

/** Tiny key/value contract so settings work with SharedPreferences on the phone and a map in tests. */
interface KeyValueStore {
    fun get(key: String): String?
    fun put(key: String, value: String)
}

class MapKeyValueStore : KeyValueStore {
    private val m = HashMap<String, String>()
    override fun get(key: String) = m[key]
    override fun put(key: String, value: String) { m[key] = value }
}

class TeacherSettings(private val kv: KeyValueStore, private val voiceOnDefault: Boolean = true) {
    private val state = MutableStateFlow(load())
    val config: StateFlow<TeacherConfig> get() = state
    val value: TeacherConfig get() = state.value

    private fun load(): TeacherConfig {
        val d = TeacherConfig()
        fun <T : Enum<T>> e(key: String, all: Array<T>, def: T) = all.firstOrNull { it.name == kv.get("t_$key") } ?: def
        return TeacherConfig(
            enabled = kv.get("t_enabled")?.toBooleanStrictOrNull() ?: d.enabled,
            autoSpeech = kv.get("t_auto")?.toBooleanStrictOrNull() ?: d.autoSpeech,
            voiceOn = kv.get("t_voiceon")?.toBooleanStrictOrNull() ?: voiceOnDefault,
            muted = kv.get("t_muted")?.toBooleanStrictOrNull() ?: d.muted,
            rate = (kv.get("t_rate2")?.toFloatOrNull() ?: d.rate).coerceIn(0.5f, 1.6f),
            volume = (kv.get("t_volume")?.toFloatOrNull() ?: d.volume).coerceIn(0f, 1f),
            detail = e("detail", DetailPref.values(), d.detail),
            intervention = e("intervention", Intervention.values(), d.intervention),
            voiceId = kv.get("t_voice") ?: d.voiceId,
            mode = e("mode", EngineMode.values(), d.mode),
        )
    }

    fun update(f: (TeacherConfig) -> TeacherConfig) {
        val n = f(state.value)
        state.value = n
        kv.put("t_enabled", n.enabled.toString()); kv.put("t_auto", n.autoSpeech.toString()); kv.put("t_voiceon", n.voiceOn.toString()); kv.put("t_muted", n.muted.toString())
        kv.put("t_rate2", n.rate.toString()); kv.put("t_volume", n.volume.toString()); kv.put("t_detail", n.detail.name)
        kv.put("t_intervention", n.intervention.name); kv.put("t_voice", n.voiceId); kv.put("t_mode", n.mode.name)
    }
}
