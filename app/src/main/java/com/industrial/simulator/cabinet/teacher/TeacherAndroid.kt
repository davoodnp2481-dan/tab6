package com.industrial.simulator.cabinet.teacher

import android.app.ActivityManager
import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.net.Uri
import android.provider.OpenableColumns
import com.industrial.simulator.cabinet.AndroidTtsEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/* Android-only pieces of the teacher: SQLite storage, assets, installable model files, voices. All local. */

class PrefsKeyValue(context: Context) : KeyValueStore {
    private val p = context.getSharedPreferences("teacher_settings", Context.MODE_PRIVATE)
    override fun get(key: String): String? = p.getString(key, null)
    override fun put(key: String, value: String) { p.edit().putString(key, value).apply() }
}

/** SQLite: the student's learning history and the searchable knowledge base. */
class SqliteTeacherStore(context: Context) : SQLiteOpenHelper(context.applicationContext, "teacher.db", null, 1), TeacherStore {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE topic_stats(topic TEXT PRIMARY KEY, successes INTEGER, errors INTEGER, hints INTEGER, last_seen INTEGER, last_error INTEGER)")
        db.execSQL("CREATE TABLE kv(k TEXT PRIMARY KEY, v TEXT)")
        db.execSQL("CREATE TABLE knowledge(id INTEGER PRIMARY KEY AUTOINCREMENT, topic TEXT, level INTEGER, title TEXT, keywords TEXT, body TEXT, example TEXT, question TEXT, answer TEXT)")
        db.execSQL("CREATE INDEX knowledge_topic ON knowledge(topic)")
    }
    override fun onUpgrade(db: SQLiteDatabase, o: Int, n: Int) {}

    @Synchronized override fun topics(): List<TopicStat> = readableDatabase.rawQuery("SELECT topic,successes,errors,hints,last_seen,last_error FROM topic_stats", null).use { c ->
        buildList { while (c.moveToNext()) add(TopicStat(c.getString(0), c.getInt(1), c.getInt(2), c.getInt(3), c.getLong(4), c.getLong(5))) }
    }

    @Synchronized override fun putTopic(t: TopicStat) {
        writableDatabase.insertWithOnConflict("topic_stats", null, ContentValues().apply {
            put("topic", t.topic); put("successes", t.successes); put("errors", t.errors); put("hints", t.hints); put("last_seen", t.lastSeen); put("last_error", t.lastError)
        }, SQLiteDatabase.CONFLICT_REPLACE)
    }

    @Synchronized override fun get(key: String): String? = readableDatabase.rawQuery("SELECT v FROM kv WHERE k=?", arrayOf(key)).use { if (it.moveToFirst()) it.getString(0) else null }

    @Synchronized override fun put(key: String, value: String) {
        writableDatabase.insertWithOnConflict("kv", null, ContentValues().apply { put("k", key); put("v", value) }, SQLiteDatabase.CONFLICT_REPLACE)
    }

    /** Wipes the learning history only (the knowledge base stays). Called solely from the settings screen. */
    @Synchronized override fun clearAll() {
        writableDatabase.execSQL("DELETE FROM topic_stats")
        writableDatabase.execSQL("DELETE FROM kv WHERE k NOT LIKE 'knowledge_%'")
    }

    /** Loads the knowledge base from SQLite, re-importing the asset file when its content changed. */
    @Synchronized fun knowledge(context: Context): KnowledgeBase {
        val src = context.assets.open("teacher/knowledge/knowledge_fa.txt").bufferedReader(Charsets.UTF_8).use { it.readText() }
        val stamp = src.hashCode().toString()
        if (get("knowledge_hash") != stamp) {
            val parsed = KnowledgeBase.parse(src)
            val db = writableDatabase
            db.beginTransaction()
            try {
                db.execSQL("DELETE FROM knowledge")
                parsed.entries.forEach { e ->
                    db.insert("knowledge", null, ContentValues().apply {
                        put("topic", e.topic); put("level", e.level.ordinal); put("title", e.title); put("keywords", e.keywords.joinToString("،"))
                        put("body", e.text); put("example", e.example); put("question", e.question); put("answer", e.answer)
                    })
                }
                db.setTransactionSuccessful()
            } finally { db.endTransaction() }
            put("knowledge_hash", stamp)
        }
        return readableDatabase.rawQuery("SELECT topic,level,title,keywords,body,example,question,answer FROM knowledge ORDER BY id", null).use { c ->
            KnowledgeBase(buildList {
                while (c.moveToNext()) add(KnowledgeEntry(c.getString(0), Level.values()[c.getInt(1)], c.getString(2), c.getString(3).split('،').filter { it.isNotBlank() },
                    c.getString(4), c.getString(5), c.getString(6), c.getString(7)))
            })
        }
    }
}

data class VoicePack(val id: String, val dir: File, val hasLicense: Boolean)

/** Installable model files live in the app's private folder; nothing is downloaded at run time. */
class TeacherModelManager(private val context: Context) {
    val root = File(context.filesDir, "teacher").apply { mkdirs() }
    val modelsDir = File(root, "models").apply { mkdirs() }
    val voicesDir = File(root, "voices").apply { mkdirs() }

    fun models(): List<File> = modelsDir.listFiles { f -> f.isFile && f.extension.equals("gguf", true) }?.sortedBy { it.name }.orEmpty()

    /** A voice pack is a folder with model.onnx + tokens.txt (+ espeak-ng-data/ for Piper voices) and a licence/MODEL_CARD file. */
    fun voices(): List<VoicePack> = voicesDir.listFiles { f -> f.isDirectory }.orEmpty().filter { d ->
        File(d, "model.onnx").isFile && File(d, "tokens.txt").isFile
    }.map { d -> VoicePack(d.name, d, d.listFiles().orEmpty().any { it.name.startsWith("LICENSE", true) || it.name.startsWith("MODEL_CARD", true) }) }

    /** Copies a file the student picked into the model folder. Returns the saved file or null. */
    fun importModel(uri: Uri): File? = runCatching {
        val name = context.contentResolver.query(uri, null, null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(c.getColumnIndexOrThrow(OpenableColumns.DISPLAY_NAME)) else null } ?: "model.gguf"
        val clean = name.replace(Regex("[^\\p{L}\\p{N}._-]"), "_")
        if (!clean.endsWith(".gguf", true)) return null
        val out = File(modelsDir, clean)
        context.contentResolver.openInputStream(uri)!!.use { i -> out.outputStream().use { o -> i.copyTo(o) } }
        out
    }.getOrNull()

    fun delete(f: File) = f.deleteRecursively()

    // neural-voice crash guard files (see NeuralVoiceSlot)
    val neuralStage get() = File(root, "neural_stage.txt")
    val neuralDiag get() = File(root, "neural_diag.txt")
    val neuralOff get() = File(root, "neural_disabled.txt")
    fun neuralReport(): String? = runCatching { neuralDiag.takeIf { it.isFile }?.readText() }.getOrNull()
    fun neuralLast(): String? = runCatching { File(root, "neural_last.txt").takeIf { it.isFile }?.readText() }.getOrNull()
    fun resetNeural() { neuralDiag.delete(); neuralOff.delete(); neuralStage.delete() }

    val lowMemory: Boolean get() = (context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).let { it.isLowRamDevice || ActivityManager.MemoryInfo().also { m -> it.getMemoryInfo(m) }.totalMem < 3L * 1024 * 1024 * 1024 }
}

/**
 * Local language model through llama.cpp. The native library "madarestan_llama" (JNI: nativeLoad / nativeGenerate /
 * nativeFree) is not part of this build, so [isReady] is false and the teacher runs in light mode. The model is
 * loaded lazily on the first request and freed in [close].
 */
class LlamaCppModel(private val models: TeacherModelManager) : LocalLanguageModel {
    private var handle = 0L
    private val lock = Mutex()
    private val libOk: Boolean by lazy { runCatching { System.loadLibrary("madarestan_llama") }.isSuccess }
    @Volatile private var loadFailed = false
    @Volatile private var lastMs = 0L

    override val isReady: Boolean get() = models.models().isNotEmpty() && libOk && !loadFailed
    override val statusNote: String get() = when {
        models.models().isEmpty() -> "فایل مدل زبانی (GGUF) نصب نشده؛ حالت سبک فعال است."
        !libOk -> "مدل نصب شده، اما این APK بدون کتابخانهٔ llama.cpp ساخته شده (نسخهٔ debug-apk-llm را نصب کنید)؛ حالت سبک فعال است."
        loadFailed -> "بارگذاری مدل ناموفق بود (فایل خراب یا حافظهٔ کم)؛ حالت سبک فعال است."
        else -> "مدل آماده است: ${models.models().first().name}" + if (lastMs > 0) " — آخرین پاسخ ${lastMs / 1000.0} ثانیه" else ""
    }

    /** Small models use the ChatML format; the system line fixes the role. */
    private fun chatml(prompt: String) =
        "<|im_start|>system\nتو استاد برق صنعتی هستی و فقط فارسی ساده جواب می‌دهی.<|im_end|>\n<|im_start|>user\n$prompt<|im_end|>\n<|im_start|>assistant\n"

    override suspend fun generate(prompt: String, maxTokens: Int): String? = withContext(Dispatchers.Default) {
        if (!isReady) return@withContext null
        lock.withLock {
            runCatching {
                if (handle == 0L) {
                    val threads = (Runtime.getRuntime().availableProcessors() - 2).coerceIn(2, 4)
                    val ctx = if (models.lowMemory) 1024 else 2048
                    handle = nativeLoad(models.models().first().absolutePath, threads, ctx)
                    if (handle == 0L) { loadFailed = true; return@runCatching null }
                }
                val t0 = System.currentTimeMillis()
                val out = nativeGenerate(handle, chatml(prompt), maxTokens).trim()
                lastMs = System.currentTimeMillis() - t0
                out.ifEmpty { null }
            }.getOrNull()
        }
    }

    override fun close() { if (handle != 0L) { runCatching { nativeFree(handle) }; handle = 0L } }

    private external fun nativeLoad(path: String, threads: Int, context: Int): Long
    private external fun nativeGenerate(handle: Long, prompt: String, maxTokens: Int): String
    private external fun nativeFree(handle: Long)
}

/** One place that wires the teacher together for the app. Heavy parts are built lazily and off the UI thread. */
class TeacherRuntime private constructor(private val context: Context) {
    val settings = TeacherSettings(PrefsKeyValue(context), voiceOnDefault = false)  // a text teacher: the voice is opt-in
    val models = TeacherModelManager(context)
    private val store by lazy { SqliteTeacherStore(context) }
    val memory by lazy { TeacherMemory(store) }
    val knowledge by lazy { store.knowledge(context) }
    private val personality by lazy {
        Personality(Personality.DEFAULT_NAME, PhraseBank.parse(context.assets.open("teacher/personalities/default_fa.txt").bufferedReader(Charsets.UTF_8).use { it.readText() }))
    }
    val llm: LocalLanguageModel by lazy { LlamaCppModel(models) }

    fun newController(scope: CoroutineScope, greet: Boolean): TeacherController {
        val tts = AndroidTtsEngine(context)
        val voice = TeacherVoice(listOf(tts))
        if (models.lowMemory && settings.value.mode == EngineMode.SMART && !llm.isReady) settings.update { it.copy(mode = EngineMode.LIGHT) }
        return TeacherController(scope, settings, memory, knowledge, personality, voice, llm, greetOnStart = greet,
            profileFor = { id -> com.industrial.simulator.cabinet.Lesson.values().firstOrNull { it.name == id }?.let(LessonProfiles::of) })
    }

    companion object {
        @Volatile private var instance: TeacherRuntime? = null
        fun get(context: Context) = instance ?: synchronized(this) { instance ?: TeacherRuntime(context.applicationContext).also { instance = it } }
    }
}
