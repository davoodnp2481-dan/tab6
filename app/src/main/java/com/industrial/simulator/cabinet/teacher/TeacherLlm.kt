package com.industrial.simulator.cabinet.teacher

/**
 * Contract of the local language model (llama.cpp + a GGUF file). The model only WRITES wording; it receives
 * verified facts and can neither read nor change the circuit. When no model is installed [isReady] is false and
 * the teacher keeps working in light mode.
 */
interface LocalLanguageModel {
    val isReady: Boolean
    /** Why it is not ready (shown in settings). */
    val statusNote: String
    /** Loads lazily on first use. Returns null on any failure or timeout. */
    suspend fun generate(prompt: String, maxTokens: Int): String?
    fun close()
}

object TeacherPrompt {
    /** Everything the model may say comes from here; the model is told to use nothing else. */
    fun build(r: TeacherResponse, profile: LearningProfile, level: Level, recent: List<String>, knowledgeText: String?, facts: String = ""): String = buildString {
        appendLine("تو «استاد مدار» هستی، یک مربی صمیمی و دقیق برق صنعتی. فقط به فارسی محاوره‌ای و ساده جواب بده.")
        appendLine("قوانین: فقط از اطلاعات زیر استفاده کن. هیچ ترمینال، قطعه یا عدد جدیدی نساز. اگر اطمینان کم است از «احتمالاً» استفاده کن. حداکثر سه جمله.")
        appendLine("سطح هنرجو: ${level.fa}. تعداد مدارهای موفق: ${profile.completed}.")
        val d = r.diagnosis
        if (d != null) {
            appendLine("یافتهٔ تأییدشده: ${d.title}. محل: ${d.location}. علت: ${d.cause}. شواهد: ${d.evidence.joinToString("؛ ")}. اطمینان: ${(d.confidence * 100).toInt()}٪.")
            appendLine("راه‌حل: ${d.fix}. سرنخ: ${d.hint}.")
        }
        if (facts.isNotBlank()) appendLine("وضعیت واقعی تابلو (تنها منبع مجاز برای نام قطعه و شمارهٔ ترمینال):\n$facts")
        if (knowledgeText != null) appendLine("دانش مرتبط: $knowledgeText")
        appendLine("حالت پاسخ: ${when (r.mode) { TeachMode.HINT -> "فقط یک سرنخ بده و جواب نهایی را نگو"; TeachMode.TEACH -> "مفهوم را توضیح بده"; TeachMode.SOLVE -> "محل خطا و روش اصلاح را بگو"; null -> "کوتاه و دوستانه" }}.")
        if (recent.isNotEmpty()) appendLine("رویدادهای اخیر هنرجو: ${recent.takeLast(6).joinToString("، ")}")
        appendLine("متن پایهٔ آماده (می‌توانی روان‌تر بازنویسی کنی ولی معنا را عوض نکن): ${r.text}")
        append("پاسخ:")
    }

    /** Verified facts for the model: parts, connections, simulation state, the learner's history. Only what really exists. */
    fun facts(s: CircuitSnapshot?, recent: List<String>, memory: TeacherMemory, topic: String?, lastText: String?): String = buildString {
        if (s != null) {
            appendLine("قطعات: " + s.parts.filter { !it.dead }.take(24).joinToString("، ") { "${it.title}(${it.terminals.joinToString("/")})" })
            val w = s.wires.filter { !it.auto }
            appendLine("سیم‌ها (${w.size}): " + w.take(30).joinToString("، ") { "${s.title(it.a)}.${it.at}-${s.title(it.b)}.${it.bt}" + if (it.broken) "[قطع]" else "" })
            s.sim?.let { m ->
                appendLine("شبیه‌سازی: ${if (m.running) "روشن" else "خاموش"}؛ بوبین‌های وصل: ${m.coilsOn.size}؛ خودنگه‌دار: ${m.latched.size}؛ سوخته: ${m.burnt.size}")
                if (m.faults.isNotEmpty()) appendLine("خطاهای موتور شبیه‌سازی: " + m.faults.joinToString("؛ ") { it.message })
            } ?: appendLine("شبیه‌سازی اجرا نشده است.")
        }
        if (topic != null) {
            val x = memory.ext(topic)
            appendLine("سابقهٔ موضوع «$topic»: ${x.repeats} اشتباه، ${x.independent} اصلاح مستقل، ${x.dependent} اصلاح با کمک، آخرین کمک: ${x.lastHint ?: "-"}")
        }
        memory.lastReviewed()?.let { appendLine("آخرین موضوع مرورشده: $it") }
        if (!lastText.isNullOrBlank()) appendLine("آخرین توضیح استاد (تکرار نکن): ${lastText.take(160)}")
    }.trim()

    /** Terminal-like tokens (A1, L2, 13, 96 ...) found in a text. */
    private val tokenRe = Regex("\\b(?:[A-Z]{1,3}\\d{1,2}|PE|PH|SEL|9[5-8]|1[1-4]|2[1-4]|3[1-4]|4[1-4])\\b")

    fun tokens(text: String) = tokenRe.findAll(SpeechNormalizerDigits.ascii(text)).map { it.value }.toSet()

    /**
     * Accepts the model's wording only if it adds no new technical token, stays short and is Persian.
     * Otherwise returns null and the caller keeps the verified template text.
     */
    fun guard(output: String?, base: String, extraAllowed: Set<String> = emptySet(), maxChars: Int = 420): String? {
        val t = output?.trim()?.removePrefix("پاسخ:")?.trim() ?: return null
        if (t.isEmpty() || t.length > maxChars) return null
        val persian = t.count { it in '؀'..'ۿ' }
        if (persian < t.count { it.isLetter() } * 0.7) return null
        val allowed = tokens(base) + extraAllowed
        if (!allowed.containsAll(tokens(t))) return null
        if (t.contains("قطعاً") && !base.contains("قطعاً") && !base.contains("مشکل اینه که")) return null
        return t
    }
}

object SpeechNormalizerDigits {
    fun ascii(s: String) = s.map { when (it) { in '۰'..'۹' -> '0' + (it - '۰'); in '٠'..'٩' -> '0' + (it - '٠'); else -> it } }.joinToString("")
}
