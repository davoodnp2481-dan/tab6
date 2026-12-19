package com.industrial.simulator.cabinet.teacher

import kotlinx.coroutines.*
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

enum class AvatarState(val fa: String) {
    LISTENING("در حال انتظار و مشاهده"), ANALYZING("در حال تحلیل"), EXPLAINING("در حال توضیح"),
    WARNING("هشدار"), ENCOURAGING("تشویق"), MUTED("سکوت"),
}

data class TeacherUiState(
    val avatar: AvatarState = AvatarState.LISTENING,
    val lastText: String = "",
    val speaking: Boolean = false,
    val diagnoses: List<Diagnosis> = emptyList(),
    val voiceNotice: String? = null,
    val engineLabel: String = "",
    val smartReady: Boolean = false,
    val smartNote: String = "",
    /** A question was asked and the learner may type an answer. */
    val awaitingAnswer: Boolean = false,
    /** Counts every shown sentence, so the screen can restart its speech animation even for equal text. */
    val seq: Int = 0,
    /** The two answer buttons ("yes, I know" / "no, explain") are offered under the last sentence. */
    val options: Boolean = false,
)

/**
 * The coordinator. Everything that arrives from the screen is put in a channel (never blocking the UI), and one
 * worker coroutine does the heavy work: observe -> diagnose -> decide -> speak/highlight. The UI only reads
 * [ui] and [highlights].
 */
class TeacherController(
    private val scope: CoroutineScope,
    val settings: TeacherSettings,
    val memory: TeacherMemory,
    val knowledge: KnowledgeBase,
    personality: Personality,
    voice: VoiceEngine,
    private val llm: LocalLanguageModel? = null,
    private val profileFor: (String?) -> LessonProfile? = { null },
    private val clock: () -> Long = System::currentTimeMillis,
    /** false when the screen already speaks its own introduction (lessons). */
    private val greetOnStart: Boolean = true,
) {
    private sealed class In {
        data class Snap(val s: CircuitSnapshot) : In()
        data class Probe(val id: Int?, val t: String?, val hot: Boolean) : In()
        data class Select(val id: Int?) : In()
        data class Terminal(val id: Int?, val t: String?) : In()
        data class Assess(val checks: List<CheckSnap>, val hints: Int, val lesson: String?) : In()
        data class Help(val kind: HelpKind, val selected: Int?, val external: ((Int) -> String?)?, val text: String? = null) : In()
        object Start : In()
        object Tick : In()
    }

    private val rules = TeacherRules { settings.value.intervention }
    private val uiState = MutableStateFlow(TeacherUiState())
    val ui: StateFlow<TeacherUiState> get() = uiState
    val highlightController = TeacherHighlightController(clock)
    val highlights get() = highlightController.active

    private val observer = TeacherObserver(clock, profileFor)
    private val dialogue = TeacherDialogue(personality, knowledge, clock())
    private val brain = TeacherBrain({ settings.value }, memory, knowledge, dialogue, rules, clock)
    private val speech = TeacherSpeechManager(voice, rules, { settings.value }, clock) { speaking, cur ->
        uiState.value = uiState.value.let { s ->
            s.copy(speaking = speaking, avatar = when {
                speaking -> when (cur?.tone) { Tone.ALERT -> AvatarState.WARNING; Tone.ENCOURAGING -> AvatarState.ENCOURAGING; else -> AvatarState.EXPLAINING }
                settings.value.muted -> AvatarState.MUTED; else -> AvatarState.LISTENING })
        }
        if (!speaking) highlightController.speechFinished()
    }
    private val inbox = Channel<In>(64, BufferOverflow.DROP_OLDEST)
    @Volatile private var snap: CircuitSnapshot? = null
    private var lastSimSignature = 0
    private val pending = ArrayList<TeacherEvent>()
    private var worker: Job? = null
    private var ticker: Job? = null
    private val voiceRef = voice

    fun start() {
        if (worker != null) return
        worker = scope.launch(Dispatchers.Default) { loop() }
        ticker = scope.launch(Dispatchers.Default) { var n = 0; while (isActive) { delay(1000); inbox.trySend(In.Tick); if (++n % 3 == 0) refreshVoice() } }
        refreshVoice()
        inbox.trySend(In.Start)
    }

    private fun refreshVoice() {
        val st = (voiceRef as? TeacherVoice)?.status()
        uiState.value = uiState.value.copy(voiceNotice = st?.notice, engineLabel = st?.engineLabel.orEmpty(),
            smartReady = llm?.isReady == true, smartNote = llm?.statusNote ?: "مدل زبانی نصب نشده؛ حالت سبک فعال است.")
    }

    // ---- inputs: all non-blocking ------------------------------------------------------------------------------

    /** Cabinet or simulation changed. Identical simulation frames are skipped before they reach the worker. */
    fun onSnapshot(s: CircuitSnapshot) {
        val sig = s.sim?.signature ?: 0
        if (sig == lastSimSignature && snap != null && snap?.parts == s.parts && snap?.wires == s.wires) return
        lastSimSignature = sig
        inbox.trySend(In.Snap(s))
    }
    /** The learner selected a part / picked a first terminal. Only changes are processed, so recomposition cannot flood the teacher. */
    fun onSelect(id: Int?) { inbox.trySend(In.Select(id)) }
    fun onTerminal(id: Int?, terminal: String?) { inbox.trySend(In.Terminal(id, terminal)) }
    fun onProbe(id: Int?, terminal: String?, hot: Boolean) { inbox.trySend(In.Probe(id, terminal, hot)) }
    fun onAssessment(checks: List<CheckSnap>, hintsUsed: Int, lesson: String?) { inbox.trySend(In.Assess(checks, hintsUsed, lesson)) }
    fun request(kind: HelpKind, selectedPart: Int? = null, external: ((Int) -> String?)? = null) {
        when (kind) {
            HelpKind.STOP -> { speech.stop(); highlightController.clear() }
            HelpKind.MUTE -> { settings.update { it.copy(muted = true) }; inbox.trySend(In.Help(kind, selectedPart, external)) }
            HelpKind.UNMUTE -> { settings.update { it.copy(muted = false) }; inbox.trySend(In.Help(kind, selectedPart, external)) }
            HelpKind.REPEAT -> { speech.repeatLast(); uiState.value = uiState.value.let { it.copy(seq = it.seq + 1, options = it.lastText.isNotBlank()) } }
            HelpKind.KNOWN -> { uiState.value = uiState.value.copy(options = false); inbox.trySend(In.Help(kind, selectedPart, external)) }
            else -> inbox.trySend(In.Help(kind, selectedPart, external))
        }
    }

    /** The learner typed an answer to the teacher's question (no speech recognition; plain text). */
    fun answer(text: String) { inbox.trySend(In.Help(HelpKind.ANSWER, null, null, text)) }

    /** Speak a text the screen already has (e.g. the lesson introduction) through the same single voice. */
    fun say(text: String, tone: Tone = Tone.FRIENDLY, priority: Priority = Priority.DIRECT) {
        uiState.value = uiState.value.let { it.copy(lastText = text, seq = it.seq + 1, options = true) }
        speech.submit(text, tone, priority, direct = true)
    }

    fun stopSpeaking() {
        speech.stop(); highlightController.clear(); presentJob?.cancel()
        uiState.value = uiState.value.copy(speaking = false, avatar = if (settings.value.muted) AvatarState.MUTED else AvatarState.LISTENING)
    }
    fun lastDiagnosis(): Diagnosis? = uiState.value.diagnoses.firstOrNull()

    // ---- worker ------------------------------------------------------------------------------------------------

    private suspend fun loop() {
        for (m in inbox) {
            try { handle(m) } catch (c: CancellationException) { throw c } catch (_: Throwable) { /* the teacher must never crash the lab */ }
        }
    }

    private suspend fun handle(m: In) {
        when (m) {
            In.Start -> if (greetOnStart) process(listOf(TeacherEvent(EventType.SESSION_START, clock())))
                else brain.onEvent(TeacherEvent(EventType.SESSION_START, clock()), null, emptyList(), null)   // counts the session, says nothing
            In.Tick -> {
                speech.tick(); highlightController.prune()
                val settleMs = rules.settleMs
                if (pending.isNotEmpty() && clock() - pending.last().timestamp >= settleMs) flushPending()
                if (settings.value.enabled) observer.idle(rules.idleAfterMs, rules.idleRepeatMs)?.let { if (snap?.sim?.running != true) process(listOf(it)) }
            }
            is In.Snap -> {
                snap = m.s
                val events = observer.onSnapshot(m.s)
                refreshDiagnoses()
                val urgent = events.filter { it.severity == Severity.CRITICAL || it.eventType in INSTANT }
                val later = events - urgent.toSet()
                if (urgent.isNotEmpty()) process(urgent)
                if (later.isNotEmpty()) { pending += later; setAvatar(AvatarState.ANALYZING) }
            }
            is In.Probe -> process(listOf(observer.onProbe(m.id, m.t, m.hot)))
            is In.Select -> observer.onSelect(m.id)?.let { remember(it) }
            is In.Terminal -> observer.onTerminal(m.id, m.t)?.let { remember(it) }
            is In.Assess -> process(listOf(observer.onAssessment(m.checks, memory.hintsFor(m.lesson ?: "free"), m.lesson)))
            is In.Help -> help(m)
        }
    }

    private fun refreshDiagnoses() {
        val s = snap ?: return
        val d = TeacherDiagnostic.analyze(s, observer.context, profileFor(s.lessonId))
        if (d.map { it.id } != uiState.value.diagnoses.map { it.id }) uiState.value = uiState.value.copy(diagnoses = d)
    }

    private suspend fun flushPending() {
        val batch = pending.toList(); pending.clear()
        // the most important event of the burst speaks; the rest only feed memory and statistics
        process(batch)
    }

    /** The last events, kept for the language model's context (worker thread only). */
    private val recentEvents = ArrayDeque<String>()
    private fun remember(e: TeacherEvent) {
        recentEvents.addLast(listOfNotNull(e.eventType.name, e.metadata["title"] ?: e.componentType, e.terminal, e.currentState).joinToString(" "))
        while (recentEvents.size > 10) recentEvents.removeFirst()
    }

    private suspend fun process(events: List<TeacherEvent>) {
        events.forEach { remember(it) }
        val s = snap
        val diags = uiState.value.diagnoses
        val lesson = profileFor(s?.lessonId)
        val responses = events.map { brain.onEvent(it, s, diags, lesson) }
        val best = responses.filter { it.speak }.minWithOrNull(compareBy<TeacherResponse> { it.priority.rank }.thenBy { -it.estimatedMs })
        if (best == null) {
            setAvatar(if (settings.value.muted) AvatarState.MUTED else AvatarState.LISTENING)
            // muted or gated critical warnings still appear as text so the student can read them
            responses.filter { it.priority == Priority.CRITICAL && it.text.isNotBlank() }.firstOrNull()?.let { show(it) }
            return
        }
        deliver(best)
    }

    private suspend fun help(m: In.Help) {
        val r = brain.onHelp(m.kind, snap, uiState.value.diagnoses, profileFor(snap?.lessonId), m.selected, m.external, m.text)
        uiState.value = uiState.value.copy(awaitingAnswer = brain.awaitingAnswer)
        if (r.text.isNotBlank()) deliver(r) else setAvatar(AvatarState.LISTENING)
    }

    private fun show(r: TeacherResponse) {
        uiState.value = uiState.value.let { it.copy(lastText = r.text, seq = it.seq + 1, options = true) }
        if (r.highlights.isNotEmpty()) highlightController.show(r.highlights, r.diagnosis?.title)
    }

    private suspend fun deliver(r0: TeacherResponse) {
        var r = r0
        val cfg = settings.value
        // optional rewording by the local model; critical messages stay deterministic and instant
        if (cfg.mode == EngineMode.SMART && llm?.isReady == true && r.priority.rank >= Priority.DIRECT.rank && r.reaction != Reaction.GREETING) {
            val level = brain.level()
            val kb = r.topic?.let { knowledge.explain(it, level)?.text }
            val facts = TeacherPrompt.facts(snap, recentEvents.toList(), memory, r.topic, uiState.value.lastText)
            val prompt = TeacherPrompt.build(r, memory.profile(), r.topic?.let { memory.topicLevel(it, level) } ?: level, recentEvents.toList(), kb, facts)
            val out = withTimeoutOrNull(12000) { llm.generate(prompt, 160) }
            TeacherPrompt.guard(out, r.text + " " + (kb ?: "") + " " + facts, snapTokens(snap))?.let { r = r.copy(text = it) }
        }
        show(r)
        setAvatar(when (r.tone) { Tone.ALERT -> AvatarState.WARNING; Tone.ENCOURAGING -> AvatarState.ENCOURAGING; else -> AvatarState.EXPLAINING })
        if (!r.speak) return
        if (!cfg.voiceOn) {   // text only: shown in the panel, remembered as said; the avatar "talks" for the reading time
            brain.markSpoken(r)
            presentJob?.cancel()
            presentJob = scope.launch {
                uiState.value = uiState.value.copy(speaking = true)
                delay((r.text.length * 55L).coerceIn(3000L, 14000L))
                uiState.value = uiState.value.copy(speaking = false, avatar = if (settings.value.muted) AvatarState.MUTED else AvatarState.LISTENING)
                highlightController.speechFinished()
            }
            return
        }
        val res = speech.submit(r.text, r.tone, r.priority, r.key.ifEmpty { r.text }, r.direct, force = r.direct)
        if (res == TeacherSpeechManager.Result.SPOKEN || res == TeacherSpeechManager.Result.QUEUED) brain.markSpoken(r)
        refreshVoice()
    }

    private var presentJob: Job? = null

    private fun snapTokens(s: CircuitSnapshot?): Set<String> = s?.parts?.flatMap { it.terminals }?.toSet().orEmpty()

    private fun setAvatar(a: AvatarState) { if (!uiState.value.speaking || a == AvatarState.WARNING) uiState.value = uiState.value.copy(avatar = a) }

    /** Called from the app when the student clears the learning history. */
    fun clearMemory() { memory.clear() }

    fun close() {
        worker?.cancel(); ticker?.cancel(); inbox.close()
        speech.release(); llm?.close()
    }

    companion object {
        private val INSTANT = setOf(EventType.CIRCUIT_COMPLETED, EventType.ATTEMPT_FAILED, EventType.SIM_STARTED)
    }
}
