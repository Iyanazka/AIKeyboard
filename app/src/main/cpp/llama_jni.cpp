// JNI jembatan antara aplikasi dan llama.cpp untuk menjalankan AI langsung di HP.
#include <jni.h>
#include <android/log.h>
#include <unistd.h>

#include <algorithm>
#include <atomic>
#include <mutex>
#include <string>
#include <vector>

#include "llama.h"
#include "ggml-backend.h"

#define TAG "AiKbLlama"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, TAG, __VA_ARGS__)

static std::mutex g_mutex;
static bool g_backend_ready = false;
static llama_model *g_model = nullptr;
static llama_context *g_ctx = nullptr;
static llama_batch_ext *g_batch = nullptr;
static int g_n_batch = 512;
static std::atomic<bool> g_stop(false);

static void log_cb(enum ggml_log_level level, const char *text, void *) {
    if (level >= GGML_LOG_LEVEL_WARN) __android_log_print(ANDROID_LOG_WARN, TAG, "%s", text);
}

static void free_all() {
    if (g_batch) { llama_batch_ext_free(g_batch); g_batch = nullptr; }
    if (g_ctx) { llama_free(g_ctx); g_ctx = nullptr; }
    if (g_model) { llama_model_free(g_model); g_model = nullptr; }
}

static std::string jstr(JNIEnv *env, jstring s) {
    if (!s) return "";
    const char *c = env->GetStringUTFChars(s, nullptr);
    std::string r(c);
    env->ReleaseStringUTFChars(s, c);
    return r;
}

// Java String -> UTF-8 asli (GetStringUTFChars memakai "modified UTF-8" yang merusak emoji)
static std::string jstr_utf8(JNIEnv *env, jstring s) {
    if (!s) return "";
    jclass strCls = env->FindClass("java/lang/String");
    jmethodID getBytes = env->GetMethodID(strCls, "getBytes", "(Ljava/lang/String;)[B");
    jstring enc = env->NewStringUTF("UTF-8");
    auto arr = (jbyteArray) env->CallObjectMethod(s, getBytes, enc);
    jsize n = env->GetArrayLength(arr);
    std::string out(n, '\0');
    env->GetByteArrayRegion(arr, 0, n, reinterpret_cast<jbyte *>(&out[0]));
    env->DeleteLocalRef(arr);
    env->DeleteLocalRef(enc);
    env->DeleteLocalRef(strCls);
    return out;
}

static void fill_batch(const llama_token *toks, int n, llama_pos pos0, bool logits_last) {
    llama_batch_ext_clear(g_batch);
    for (int i = 0; i < n; i++) {
        int32_t idx = llama_batch_ext_add_token(g_batch, 0, toks[i]);
        llama_pos p = pos0 + i;
        llama_batch_ext_set_pos(g_batch, idx, &p);
    }
    if (logits_last) llama_batch_ext_set_output_logits(g_batch, n - 1, true);
}

extern "C" JNIEXPORT void JNICALL
Java_com_aikeyboard_app_LlamaNative_initBackend(JNIEnv *env, jclass, jstring nativeLibDir) {
    std::lock_guard<std::mutex> lock(g_mutex);
    if (g_backend_ready) return;
    llama_log_set(log_cb, nullptr);
    std::string dir = jstr(env, nativeLibDir);
    ggml_backend_load_all_from_path(dir.c_str());
    llama_backend_init();
    g_backend_ready = true;
    LOGI("backend siap dari %s", dir.c_str());
}

extern "C" JNIEXPORT jint JNICALL
Java_com_aikeyboard_app_LlamaNative_loadModel(JNIEnv *env, jclass, jstring jpath, jint nCtx, jint nThreads) {
    std::lock_guard<std::mutex> lock(g_mutex);
    free_all();
    std::string path = jstr(env, jpath);

    llama_model_params mp = llama_model_default_params();
    g_model = llama_model_load_from_file(path.c_str(), mp);
    if (!g_model) { LOGE("gagal memuat model %s", path.c_str()); return 1; }

    int threads = nThreads > 0 ? nThreads
                               : std::max(2, std::min(4, (int) sysconf(_SC_NPROCESSORS_ONLN) - 2));
    llama_context_params cp = llama_context_default_params();
    cp.n_ctx = (uint32_t) nCtx;
    cp.n_batch = (uint32_t) g_n_batch;
    cp.n_ubatch = (uint32_t) g_n_batch;
    cp.n_threads = threads;
    cp.n_threads_batch = threads;
    g_ctx = llama_init_from_model(g_model, cp);
    if (!g_ctx) { LOGE("gagal membuat context"); free_all(); return 2; }

    g_batch = llama_batch_ext_init(g_ctx);
    if (!g_batch) { LOGE("gagal membuat batch"); free_all(); return 3; }
    LOGI("model dimuat, threads=%d ctx=%d", threads, nCtx);
    return 0;
}

extern "C" JNIEXPORT void JNICALL
Java_com_aikeyboard_app_LlamaNative_unload(JNIEnv *, jclass) {
    std::lock_guard<std::mutex> lock(g_mutex);
    free_all();
}

extern "C" JNIEXPORT void JNICALL
Java_com_aikeyboard_app_LlamaNative_stop(JNIEnv *, jclass) {
    g_stop = true;
}

/**
 * Menjalankan satu tanya-jawab. callback.onToken(byte[]) dipanggil untuk setiap potongan teks (UTF-8).
 * Return: 0 = selesai, angka lain = error.
 */
extern "C" JNIEXPORT jint JNICALL
Java_com_aikeyboard_app_LlamaNative_generate(JNIEnv *env, jclass, jstring jsystem, jstring juser,
                                              jint maxTokens, jfloat temp, jobject callback) {
    std::lock_guard<std::mutex> lock(g_mutex);
    if (!g_model || !g_ctx || !g_batch) return 10;
    g_stop = false;

    jclass cbCls = env->GetObjectClass(callback);
    jmethodID onToken = env->GetMethodID(cbCls, "onToken", "([B)Z");
    if (!onToken) return 11;

    const llama_vocab *vocab = llama_model_get_vocab(g_model);
    std::string sys = jstr_utf8(env, jsystem);
    std::string usr = jstr_utf8(env, juser);

    // format chat sesuai template model
    const char *tmpl = llama_model_chat_template(g_model, nullptr);
    std::vector<llama_chat_message> msgs;
    if (!sys.empty()) msgs.push_back({"system", sys.c_str()});
    msgs.push_back({"user", usr.c_str()});
    std::vector<char> buf(sys.size() * 2 + usr.size() * 2 + 1024);
    int len = llama_chat_apply_template(tmpl, msgs.data(), msgs.size(), true, buf.data(), (int32_t) buf.size());
    if (len > (int) buf.size()) {
        buf.resize(len + 16);
        len = llama_chat_apply_template(tmpl, msgs.data(), msgs.size(), true, buf.data(), (int32_t) buf.size());
    }
    std::string prompt;
    if (len < 0) {
        // template tidak dikenali: pakai format sederhana
        prompt = sys + "\n\nPertanyaan:\n" + usr + "\n\nJawaban:\n";
    } else {
        prompt.assign(buf.data(), len);
    }

    // tokenisasi
    int n = -llama_tokenize(vocab, prompt.c_str(), (int32_t) prompt.size(), nullptr, 0, true, true);
    if (n <= 0) return 12;
    std::vector<llama_token> toks(n);
    if (llama_tokenize(vocab, prompt.c_str(), (int32_t) prompt.size(), toks.data(), n, true, true) < 0) return 13;

    const int n_ctx = (int) llama_n_ctx(g_ctx);
    if ((int) toks.size() > n_ctx - 64) {
        // potong bagian awal pertanyaan yang terlalu panjang
        toks.erase(toks.begin(), toks.begin() + ((int) toks.size() - (n_ctx - 64)));
    }

    llama_memory_clear(llama_get_memory(g_ctx), true);

    // proses prompt per potongan batch
    int pos = 0;
    for (int i = 0; i < (int) toks.size(); i += g_n_batch) {
        int chunk = std::min(g_n_batch, (int) toks.size() - i);
        bool last = (i + chunk) >= (int) toks.size();
        fill_batch(toks.data() + i, chunk, pos, last);
        if (llama_process(g_ctx, LLAMA_PROCESS_TYPE_DECODE, g_batch) != 0) return 14;
        pos += chunk;
        if (g_stop) return 0;
    }

    // sampler
    llama_sampler *smpl = llama_sampler_chain_init(llama_sampler_chain_default_params());
    llama_sampler_chain_add(smpl, llama_sampler_init_penalties(llama_vocab_n_tokens(vocab), 64, 1.1f, 0.0f, 0.0f));
    if (temp <= 0.01f) {
        llama_sampler_chain_add(smpl, llama_sampler_init_greedy());
    } else {
        llama_sampler_chain_add(smpl, llama_sampler_init_top_k(40));
        llama_sampler_chain_add(smpl, llama_sampler_init_min_p(0.05f, 1));
        llama_sampler_chain_add(smpl, llama_sampler_init_temp(temp));
        llama_sampler_chain_add(smpl, llama_sampler_init_dist(LLAMA_DEFAULT_SEED));
    }

    int rc = 0;
    for (int i = 0; i < maxTokens; i++) {
        if (g_stop) break;
        if (pos >= n_ctx - 1) break;
        llama_token t = llama_sampler_sample(smpl, g_ctx, -1);
        if (llama_vocab_is_eog(vocab, t)) break;

        char piece[256];
        int pn = llama_token_to_piece(vocab, t, piece, sizeof(piece), 0, false);
        if (pn > 0) {
            jbyteArray arr = env->NewByteArray(pn);
            env->SetByteArrayRegion(arr, 0, pn, reinterpret_cast<jbyte *>(piece));
            jboolean cont = env->CallBooleanMethod(callback, onToken, arr);
            env->DeleteLocalRef(arr);
            if (env->ExceptionCheck()) { env->ExceptionClear(); rc = 15; break; }
            if (!cont) break;
        }

        fill_batch(&t, 1, pos, true);
        if (llama_process(g_ctx, LLAMA_PROCESS_TYPE_DECODE, g_batch) != 0) { rc = 16; break; }
        pos += 1;
    }
    llama_sampler_free(smpl);
    return rc;
}
