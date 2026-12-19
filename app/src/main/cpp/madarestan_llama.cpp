// JNI bridge between TeacherAndroid.kt (LlamaCppModel) and llama.cpp. Offline, CPU only.
// The model only produces text; nothing here can touch the circuit.
#include <jni.h>
#include <android/log.h>
#include <string>
#include <vector>
#include "llama.h"

#define TAG "madarestan_llama"
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, TAG, __VA_ARGS__)

struct Handle {
    llama_model *model = nullptr;
    const llama_vocab *vocab = nullptr;
    int threads = 2;
    int n_ctx = 1024;
};

// keep only complete UTF-8 sequences (a token may end in the middle of a Persian letter)
static std::string utf8_trim(const std::string &s) {
    size_t n = s.size();
    if (n == 0) return s;
    size_t i = n;
    int back = 0;
    while (i > 0 && back < 4 && (static_cast<unsigned char>(s[i - 1]) & 0xC0) == 0x80) { i--; back++; }
    if (i == 0) return "";
    unsigned char lead = static_cast<unsigned char>(s[i - 1]);
    int need = lead >= 0xF0 ? 4 : lead >= 0xE0 ? 3 : lead >= 0xC0 ? 2 : 1;
    if (lead < 0x80) return s;
    return (back + 1 >= need) ? s : s.substr(0, i - 1);
}

extern "C" JNIEXPORT jlong JNICALL
Java_com_industrial_simulator_cabinet_teacher_LlamaCppModel_nativeLoad(JNIEnv *env, jobject, jstring jpath, jint threads, jint ctx) {
    const char *path = env->GetStringUTFChars(jpath, nullptr);
    llama_backend_init();
    llama_model_params mp = llama_model_default_params();
    mp.n_gpu_layers = 0;
    mp.use_mmap = true;                 // pages the weights in from storage: low RAM use
    llama_model *model = llama_model_load_from_file(path, mp);
    env->ReleaseStringUTFChars(jpath, path);
    if (!model) { LOGE("model load failed"); return 0; }
    auto *h = new Handle();
    h->model = model;
    h->vocab = llama_model_get_vocab(model);
    h->threads = threads;
    h->n_ctx = ctx;
    return reinterpret_cast<jlong>(h);
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_industrial_simulator_cabinet_teacher_LlamaCppModel_nativeGenerate(JNIEnv *env, jobject, jlong handle, jstring jprompt, jint maxTokens) {
    auto *h = reinterpret_cast<Handle *>(handle);
    if (!h) return env->NewStringUTF("");
    const char *p = env->GetStringUTFChars(jprompt, nullptr);
    std::string prompt(p);
    env->ReleaseStringUTFChars(jprompt, p);

    // a fresh context per answer: no stale cache, memory is released right after
    llama_context_params cp = llama_context_default_params();
    cp.n_ctx = h->n_ctx;
    cp.n_batch = 512;
    cp.n_threads = h->threads;
    cp.n_threads_batch = h->threads;
    llama_context *ctx = llama_init_from_model(h->model, cp);
    if (!ctx) { LOGE("context failed"); return env->NewStringUTF(""); }

    int n = -llama_tokenize(h->vocab, prompt.c_str(), (int) prompt.size(), nullptr, 0, true, true);
    std::vector<llama_token> toks(n > 0 ? n : 0);
    if (n <= 0 || llama_tokenize(h->vocab, prompt.c_str(), (int) prompt.size(), toks.data(), (int) toks.size(), true, true) < 0
        || (int) toks.size() + maxTokens > h->n_ctx || (int) toks.size() > cp.n_batch) {
        LOGE("prompt does not fit (tokens=%d)", n);
        llama_free(ctx);
        return env->NewStringUTF("");
    }

    llama_sampler *smpl = llama_sampler_chain_init(llama_sampler_chain_default_params());
    llama_sampler_chain_add(smpl, llama_sampler_init_top_k(40));
    llama_sampler_chain_add(smpl, llama_sampler_init_top_p(0.9f, 1));
    llama_sampler_chain_add(smpl, llama_sampler_init_temp(0.4f));
    llama_sampler_chain_add(smpl, llama_sampler_init_dist(1234));

    std::string out;
    llama_batch batch = llama_batch_get_one(toks.data(), (int) toks.size());
    llama_token tok;
    for (int i = 0; i < maxTokens; i++) {
        if (llama_decode(ctx, batch) != 0) { LOGE("decode failed"); break; }
        tok = llama_sampler_sample(smpl, ctx, -1);
        if (llama_vocab_is_eog(h->vocab, tok)) break;
        char buf[256];
        int len = llama_token_to_piece(h->vocab, tok, buf, sizeof(buf), 0, true);
        if (len > 0) out.append(buf, len);
        batch = llama_batch_get_one(&tok, 1);
    }
    llama_sampler_free(smpl);
    llama_free(ctx);
    return env->NewStringUTF(utf8_trim(out).c_str());
}

extern "C" JNIEXPORT void JNICALL
Java_com_industrial_simulator_cabinet_teacher_LlamaCppModel_nativeFree(JNIEnv *, jobject, jlong handle) {
    auto *h = reinterpret_cast<Handle *>(handle);
    if (!h) return;
    llama_model_free(h->model);
    delete h;
}
