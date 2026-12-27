#include <jni.h>
#include <android/log.h>

#include <atomic>
#include <chrono>
#include <cstdint>
#include <cstring>
#include <mutex>
#include <string>
#include <vector>

#include "llama.h"
#include "ggml-backend.h"

#define LOG_TAG "MangaLensLlama"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, LOG_TAG, __VA_ARGS__)

namespace {

struct EngineState {
    std::mutex mutex;
    bool backend_inited = false;
    llama_model * model = nullptr;
    llama_context * ctx = nullptr;
    const llama_vocab * vocab = nullptr;
    std::string model_path;
    std::string chat_template;
    std::string architecture;
    std::string native_lib_dir;
    std::string cpu_backend_desc;
    int32_t n_ctx = 2048;
    int32_t n_threads = 4;
    int32_t n_threads_batch = 4;
    int64_t last_load_ms = 0;
    int64_t last_prefill_ms = 0;
    int64_t last_decode_ms = 0;
    int32_t last_prompt_tok = 0;
    int32_t last_gen_tok = 0;
    std::string last_stop_reason = "none";
    std::atomic<bool> cancel_requested{false};
};

EngineState g_state;

void llama_log_cb(enum ggml_log_level level, const char * text, void *) {
    if (!text) return;
    // Suppress llama.cpp tensor-loading progress dots so real logs aren't drowned
    if ((text[0] == '.' && (text[1] == '\0' || text[1] == '\n')) || (text[0] == '\n' && text[1] == '\0')) {
        return;
    }
    if (level >= GGML_LOG_LEVEL_ERROR) {
        LOGE("%s", text);
    } else if (level >= GGML_LOG_LEVEL_WARN) {
        LOGW("%s", text);
    }
}

void query_cpu_backend_locked() {
    ggml_backend_dev_t dev = ggml_backend_dev_by_type(GGML_BACKEND_DEVICE_TYPE_CPU);
    if (!dev) {
        g_state.cpu_backend_desc = "none";
        return;
    }
    const char * desc = ggml_backend_dev_description(dev);
    std::string out = (desc && desc[0]) ? std::string(desc) : "CPU";
    ggml_backend_reg_t reg = ggml_backend_dev_backend_reg(dev);
    if (reg) {
        auto get_feats = reinterpret_cast<ggml_backend_get_features_t>(
            ggml_backend_reg_get_proc_address(reg, "ggml_backend_get_features")
        );
        if (get_feats) {
            struct ggml_backend_feature * feats = get_feats(reg);
            std::string feat_list;
            while (feats && feats->name != nullptr) {
                if (!feat_list.empty()) feat_list += ",";
                feat_list += feats->name;
                feats++;
            }
            if (!feat_list.empty()) {
                out += " [" + feat_list + "]";
            }
        }
    }
    g_state.cpu_backend_desc = out;
    LOGI("Active CPU backend: %s", g_state.cpu_backend_desc.c_str());
}

void ensure_backend_locked() {
    if (!g_state.backend_inited) {
        llama_log_set(llama_log_cb, nullptr);
#ifdef GGML_BACKEND_DL
        if (!g_state.native_lib_dir.empty()) {
            LOGI("Loading ggml dynamic backends from %s", g_state.native_lib_dir.c_str());
            ggml_backend_load_all_from_path(g_state.native_lib_dir.c_str());
        } else {
            ggml_backend_load_all();
        }
#endif
        llama_backend_init();
        query_cpu_backend_locked();
        g_state.backend_inited = true;
    }
}

std::string json_escape(const std::string & s) {
    std::string out;
    out.reserve(s.size() + 8);
    for (unsigned char c : s) {
        switch (c) {
            case '\"': out += "\\\""; break;
            case '\\': out += "\\\\"; break;
            case '\b': out += "\\b"; break;
            case '\f': out += "\\f"; break;
            case '\n': out += "\\n"; break;
            case '\r': out += "\\r"; break;
            case '\t': out += "\\t"; break;
            default:
                if (c < 0x20) {
                    char buf[8];
                    snprintf(buf, sizeof(buf), "\\u%04x", c);
                    out += buf;
                } else {
                    out += static_cast<char>(c);
                }
        }
    }
    return out;
}

void unload_locked() {
    if (g_state.ctx) {
        llama_free(g_state.ctx);
        g_state.ctx = nullptr;
    }
    if (g_state.model) {
        llama_model_free(g_state.model);
        g_state.model = nullptr;
    }
    g_state.vocab = nullptr;
    g_state.model_path.clear();
    g_state.chat_template.clear();
    g_state.architecture.clear();
}

std::string jstring_to_utf8(JNIEnv * env, jstring s) {
    if (!s) return "";
    const char * chars = env->GetStringUTFChars(s, nullptr);
    if (!chars) return "";
    std::string out(chars);
    env->ReleaseStringUTFChars(s, chars);
    return out;
}

jstring utf8_to_jstring(JNIEnv * env, const std::string & s) {
    // Use NewByteArray + String UTF-8 constructor to avoid Modified UTF-8 crash on 4-byte emoji/CJK ext
    jclass strCls = env->FindClass("java/lang/String");
    jmethodID ctor = env->GetMethodID(strCls, "<init>", "([BLjava/lang/String;)V");
    jbyteArray bytes = env->NewByteArray(static_cast<jsize>(s.size()));
    if (!bytes) {
        env->DeleteLocalRef(strCls);
        return env->NewStringUTF("");
    }
    if (!s.empty()) {
        env->SetByteArrayRegion(bytes, 0, static_cast<jsize>(s.size()),
                                reinterpret_cast<const jbyte *>(s.data()));
    }
    jstring charset = env->NewStringUTF("UTF-8");
    jstring result = static_cast<jstring>(env->NewObject(strCls, ctor, bytes, charset));
    env->DeleteLocalRef(bytes);
    env->DeleteLocalRef(charset);
    env->DeleteLocalRef(strCls);
    return result;
}

std::string read_meta_val(const llama_model * model, const char * key) {
    char buf[512];
    int32_t n = llama_model_meta_val_str(model, key, buf, sizeof(buf));
    if (n > 0 && static_cast<size_t>(n) < sizeof(buf)) {
        return std::string(buf, n);
    }
    return "";
}

std::string trim_utf8_trailing_incomplete(const std::string & s) {
    if (s.empty()) return s;
    // Strip incomplete UTF-8 lead/continuation tail only if invalid at end
    size_t len = s.size();
    size_t i = len;
    while (i > 0 && (static_cast<unsigned char>(s[i - 1]) & 0xC0) == 0x80) {
        i--;
    }
    if (i == 0) return s;
    unsigned char lead = static_cast<unsigned char>(s[i - 1]);
    size_t expected = 1;
    if ((lead & 0xE0) == 0xC0) expected = 2;
    else if ((lead & 0xF0) == 0xE0) expected = 3;
    else if ((lead & 0xF8) == 0xF0) expected = 4;
    if (len - (i - 1) < expected) {
        return s.substr(0, i - 1);
    }
    return s;
}

bool has_stop_sequence(const std::string & text, const std::vector<std::string> & stops, std::string & cut) {
    for (const auto & st : stops) {
        if (st.empty()) continue;
        size_t pos = text.find(st);
        if (pos != std::string::npos) {
            cut = text.substr(0, pos);
            return true;
        }
    }
    return false;
}

} // namespace

extern "C" {

JNIEXPORT void JNICALL
Java_com_mangalens_app_engine_LlamaBridge_nativeInitBackend(
    JNIEnv * env,
    jobject /* thiz */,
    jstring jlibDir
) {
    std::string libDir = jstring_to_utf8(env, jlibDir);
    std::lock_guard<std::mutex> lock(g_state.mutex);
    if (!libDir.empty() && g_state.native_lib_dir.empty()) {
        g_state.native_lib_dir = libDir;
        LOGI("Configured native lib dir: %s", g_state.native_lib_dir.c_str());
    }
}

JNIEXPORT jboolean JNICALL
Java_com_mangalens_app_engine_LlamaBridge_nativeLoadModel(
    JNIEnv * env,
    jobject /* thiz */,
    jstring jpath,
    jint nCtx,
    jint nThreads,
    jint nThreadsBatch
) {
    std::string path = jstring_to_utf8(env, jpath);
    std::lock_guard<std::mutex> lock(g_state.mutex);
    ensure_backend_locked();

    int32_t threads = nThreads > 0 ? nThreads : 4;
    int32_t threadsBatch = nThreadsBatch > 0 ? nThreadsBatch : threads;
    int32_t ctxSize = nCtx >= 512 ? nCtx : 2048;

    if (g_state.model && g_state.model_path == path && g_state.n_ctx == ctxSize &&
        g_state.n_threads == threads && g_state.n_threads_batch == threadsBatch) {
        g_state.last_load_ms = 0;
        LOGI("Model already loaded: %s", path.c_str());
        return JNI_TRUE;
    }

    unload_locked();

    auto t0 = std::chrono::steady_clock::now();
    llama_model_params mparams = llama_model_default_params();
    mparams.n_gpu_layers = 0;

    llama_model * model = llama_model_load_from_file(path.c_str(), mparams);
    if (!model) {
        LOGE("Failed to load model from %s", path.c_str());
        return JNI_FALSE;
    }

    llama_context_params cparams = llama_context_default_params();
    cparams.n_ctx = static_cast<uint32_t>(ctxSize);
    cparams.n_batch = 512;
    cparams.n_ubatch = 512;
    cparams.n_threads = threads;
    cparams.n_threads_batch = threadsBatch;
    cparams.flash_attn_type = LLAMA_FLASH_ATTN_TYPE_AUTO;
    cparams.no_perf = false;

    llama_context * ctx = llama_init_from_model(model, cparams);
    if (!ctx) {
        LOGE("Failed to initialize context for %s", path.c_str());
        llama_model_free(model);
        return JNI_FALSE;
    }

    g_state.model = model;
    g_state.ctx = ctx;
    g_state.vocab = llama_model_get_vocab(model);
    g_state.model_path = path;
    g_state.n_ctx = ctxSize;
    g_state.n_threads = threads;
    g_state.n_threads_batch = threadsBatch;
    g_state.architecture = read_meta_val(model, "general.architecture");

    const char * tmpl = llama_model_chat_template(model, nullptr);
    g_state.chat_template = tmpl ? std::string(tmpl) : "";

    auto t1 = std::chrono::steady_clock::now();
    auto ms = std::chrono::duration_cast<std::chrono::milliseconds>(t1 - t0).count();
    g_state.last_load_ms = static_cast<int64_t>(ms);
    LOGI("Loaded %s (arch=%s, ctx=%d, threads=%d/%d, backend=%s, tmplLen=%zu) in %lld ms",
         path.c_str(), g_state.architecture.c_str(), ctxSize, threads, threadsBatch,
         g_state.cpu_backend_desc.c_str(), g_state.chat_template.size(), static_cast<long long>(ms));
    return JNI_TRUE;
}

JNIEXPORT void JNICALL
Java_com_mangalens_app_engine_LlamaBridge_nativeUnloadModel(JNIEnv *, jobject) {
    std::lock_guard<std::mutex> lock(g_state.mutex);
    unload_locked();
    LOGI("Model unloaded");
}

JNIEXPORT jboolean JNICALL
Java_com_mangalens_app_engine_LlamaBridge_nativeIsLoaded(JNIEnv *, jobject) {
    std::lock_guard<std::mutex> lock(g_state.mutex);
    return (g_state.model != nullptr && g_state.ctx != nullptr) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jstring JNICALL
Java_com_mangalens_app_engine_LlamaBridge_nativeGetModelInfoJson(JNIEnv * env, jobject) {
    std::lock_guard<std::mutex> lock(g_state.mutex);
    if (!g_state.model) {
        return utf8_to_jstring(env, "{}");
    }
    std::string json = "{\"loaded\":true,\"arch\":\"" + json_escape(g_state.architecture) +
                       "\",\"nCtx\":" + std::to_string(g_state.n_ctx) +
                       ",\"nThreads\":" + std::to_string(g_state.n_threads) +
                       ",\"nThreadsBatch\":" + std::to_string(g_state.n_threads_batch) +
                       ",\"backend\":\"" + json_escape(g_state.cpu_backend_desc) +
                       "\",\"hasTemplate\":" + (g_state.chat_template.empty() ? "false" : "true") + "}";
    return utf8_to_jstring(env, json);
}

JNIEXPORT jstring JNICALL
Java_com_mangalens_app_engine_LlamaBridge_nativeGetLastStatsJson(JNIEnv * env, jobject) {
    std::lock_guard<std::mutex> lock(g_state.mutex);
    double tps = g_state.last_decode_ms > 0
        ? (g_state.last_gen_tok * 1000.0 / static_cast<double>(g_state.last_decode_ms))
        : 0.0;
    char tpsBuf[32];
    snprintf(tpsBuf, sizeof(tpsBuf), "%.2f", tps);
    std::string json = "{\"loadMs\":" + std::to_string(g_state.last_load_ms) +
                       ",\"prefillMs\":" + std::to_string(g_state.last_prefill_ms) +
                       ",\"decodeMs\":" + std::to_string(g_state.last_decode_ms) +
                       ",\"promptTok\":" + std::to_string(g_state.last_prompt_tok) +
                       ",\"genTok\":" + std::to_string(g_state.last_gen_tok) +
                       ",\"tps\":" + tpsBuf +
                       ",\"stopReason\":\"" + json_escape(g_state.last_stop_reason) +
                       "\",\"backend\":\"" + json_escape(g_state.cpu_backend_desc) +
                       "\",\"threads\":" + std::to_string(g_state.n_threads) +
                       ",\"threadsBatch\":" + std::to_string(g_state.n_threads_batch) + "}";
    return utf8_to_jstring(env, json);
}

JNIEXPORT jstring JNICALL
Java_com_mangalens_app_engine_LlamaBridge_nativeGetChatTemplate(JNIEnv * env, jobject) {
    std::lock_guard<std::mutex> lock(g_state.mutex);
    return utf8_to_jstring(env, g_state.chat_template);
}

JNIEXPORT void JNICALL
Java_com_mangalens_app_engine_LlamaBridge_nativeRequestCancel(JNIEnv *, jobject) {
    g_state.cancel_requested.store(true);
}

JNIEXPORT jstring JNICALL
Java_com_mangalens_app_engine_LlamaBridge_nativeApplyChatTemplate(
    JNIEnv * env,
    jobject,
    jstring jsystem,
    jstring juser
) {
    std::lock_guard<std::mutex> lock(g_state.mutex);
    if (!g_state.model) return utf8_to_jstring(env, "");

    std::string sys = jstring_to_utf8(env, jsystem);
    std::string usr = jstring_to_utf8(env, juser);

    std::vector<llama_chat_message> msgs;
    if (!sys.empty()) {
        msgs.push_back({"system", sys.c_str()});
    }
    msgs.push_back({"user", usr.c_str()});

    const char * tmpl = g_state.chat_template.empty() ? nullptr : g_state.chat_template.c_str();
    int32_t needed = llama_chat_apply_template(tmpl, msgs.data(), msgs.size(), true, nullptr, 0);
    if (needed <= 0) {
        return utf8_to_jstring(env, "");
    }
    std::vector<char> buf(static_cast<size_t>(needed) + 16);
    int32_t written = llama_chat_apply_template(tmpl, msgs.data(), msgs.size(), true, buf.data(), static_cast<int32_t>(buf.size()));
    if (written <= 0) {
        return utf8_to_jstring(env, "");
    }
    return utf8_to_jstring(env, std::string(buf.data(), written));
}

JNIEXPORT jstring JNICALL
Java_com_mangalens_app_engine_LlamaBridge_nativeGenerate(
    JNIEnv * env,
    jobject,
    jstring jprompt,
    jint maxTokens,
    jfloat temperature,
    jboolean addBos,
    jobjectArray jstopWords
) {
    std::string prompt = jstring_to_utf8(env, jprompt);
    std::vector<std::string> stops;
    if (jstopWords) {
        jsize count = env->GetArrayLength(jstopWords);
        for (jsize i = 0; i < count; ++i) {
            auto item = static_cast<jstring>(env->GetObjectArrayElement(jstopWords, i));
            stops.push_back(jstring_to_utf8(env, item));
            env->DeleteLocalRef(item);
        }
    }

    g_state.cancel_requested.store(false);
    std::lock_guard<std::mutex> lock(g_state.mutex);
    if (!g_state.model || !g_state.ctx || !g_state.vocab) {
        LOGE("Generate called while model is not loaded");
        return utf8_to_jstring(env, "");
    }

    auto t_start = std::chrono::steady_clock::now();

    // Clear KV cache completely for clean stateless page translation
    llama_memory_clear(llama_get_memory(g_state.ctx), true);

    // Tokenize prompt
    int32_t est = static_cast<int32_t>(prompt.size()) + 128;
    std::vector<llama_token> tokens(est);
    int32_t n_prompt = llama_tokenize(
        g_state.vocab,
        prompt.c_str(),
        static_cast<int32_t>(prompt.size()),
        tokens.data(),
        static_cast<int32_t>(tokens.size()),
        addBos == JNI_TRUE,
        true
    );
    if (n_prompt < 0) {
        tokens.resize(static_cast<size_t>(-n_prompt) + 16);
        n_prompt = llama_tokenize(
            g_state.vocab,
            prompt.c_str(),
            static_cast<int32_t>(prompt.size()),
            tokens.data(),
            static_cast<int32_t>(tokens.size()),
            addBos == JNI_TRUE,
            true
        );
    }
    if (n_prompt <= 0) {
        LOGE("Tokenization failed (n_prompt=%d)", n_prompt);
        return utf8_to_jstring(env, "");
    }
    tokens.resize(static_cast<size_t>(n_prompt));

    int32_t maxGen = maxTokens > 0 ? maxTokens : 512;
    if (n_prompt + 32 >= g_state.n_ctx) {
        LOGE("Prompt too long for context (%d >= %d)", n_prompt, g_state.n_ctx);
        return utf8_to_jstring(env, "");
    }
    if (n_prompt + maxGen > g_state.n_ctx) {
        maxGen = g_state.n_ctx - n_prompt - 1;
    }

    // Build sampler chain (greedy for deterministic clean translation, or mild temp)
    auto sparams = llama_sampler_chain_default_params();
    llama_sampler * smpl = llama_sampler_chain_init(sparams);
    if (temperature <= 0.01f) {
        llama_sampler_chain_add(smpl, llama_sampler_init_greedy());
    } else {
        llama_sampler_chain_add(smpl, llama_sampler_init_top_k(20));
        llama_sampler_chain_add(smpl, llama_sampler_init_top_p(0.85f, 1));
        llama_sampler_chain_add(smpl, llama_sampler_init_temp(temperature));
        llama_sampler_chain_add(smpl, llama_sampler_init_dist(42));
    }

    llama_batch_ext * batch = llama_batch_ext_init(g_state.ctx);
    if (!batch) {
        llama_sampler_free(smpl);
        LOGE("Failed to allocate llama_batch_ext");
        return utf8_to_jstring(env, "");
    }

    // Prefill in chunks of 512 to minimize overhead on longer dialogue pages
    const int32_t chunkSize = 512;
    for (int32_t start = 0; start < n_prompt; start += chunkSize) {
        if (g_state.cancel_requested.load()) {
            llama_batch_ext_free(batch);
            llama_sampler_free(smpl);
            return utf8_to_jstring(env, "");
        }
        int32_t end = std::min(start + chunkSize, n_prompt);
        llama_batch_ext_clear(batch);
        for (int32_t i = start; i < end; ++i) {
            int32_t idx = llama_batch_ext_add_token(batch, 0, tokens[i]);
            if (idx < 0) {
                LOGE("llama_batch_ext_add_token failed: %d", idx);
                llama_batch_ext_free(batch);
                llama_sampler_free(smpl);
                return utf8_to_jstring(env, "");
            }
            llama_pos pos = static_cast<llama_pos>(i);
            llama_batch_ext_set_pos(batch, idx, &pos);
            if (i == n_prompt - 1) {
                llama_batch_ext_set_output_logits(batch, idx, true);
            }
        }
        if (llama_process(g_state.ctx, LLAMA_PROCESS_TYPE_DECODE, batch) != 0) {
            LOGE("Prefill llama_process failed at %d..%d", start, end);
            llama_batch_ext_free(batch);
            llama_sampler_free(smpl);
            return utf8_to_jstring(env, "");
        }
    }

    auto t_prefill = std::chrono::steady_clock::now();
    auto prefill_ms_now = std::chrono::duration_cast<std::chrono::milliseconds>(t_prefill - t_start).count();
    LOGI("Prefill done (%d prompt tok) in %lld ms; decoding max %d tok...",
         n_prompt, static_cast<long long>(prefill_ms_now), maxGen);

    const llama_token eos_tok = llama_vocab_eos(g_state.vocab);
    const llama_token eot_tok = llama_vocab_eot(g_state.vocab);
    std::string output;
    output.reserve(1024);
    int32_t generated = 0;
    std::string stop_reason = "max";
    char pieceBuf[256];

    for (int32_t step = 0; step < maxGen; ++step) {
        if (g_state.cancel_requested.load()) {
            LOGI("Generation cancelled at step %d", step);
            stop_reason = "cancel";
            break;
        }
        llama_token tok = llama_sampler_sample(smpl, g_state.ctx, -1);
        if (llama_vocab_is_eog(g_state.vocab, tok) || tok == eos_tok || (eot_tok >= 0 && tok == eot_tok)) {
            LOGI("Hit EOS/EOG token %d at step %d", tok, step);
            stop_reason = "eos";
            break;
        }
        int32_t n = llama_token_to_piece(g_state.vocab, tok, pieceBuf, sizeof(pieceBuf), 0, true);
        if (n > 0) {
            output.append(pieceBuf, static_cast<size_t>(n));
        } else if (n < 0) {
            std::vector<char> big(static_cast<size_t>(-n) + 4);
            int32_t n2 = llama_token_to_piece(g_state.vocab, tok, big.data(), static_cast<int32_t>(big.size()), 0, true);
            if (n2 > 0) output.append(big.data(), static_cast<size_t>(n2));
        }
        generated++;

        if (generated % 16 == 0) {
            auto elapsed = std::chrono::duration_cast<std::chrono::milliseconds>(
                std::chrono::steady_clock::now() - t_prefill).count();
            LOGI("Decode progress: %d tok in %lld ms (%.2f tok/s)",
                 generated, static_cast<long long>(elapsed),
                 elapsed > 0 ? (generated * 1000.0 / elapsed) : 0.0);
        }

        std::string cut;
        if (!stops.empty() && has_stop_sequence(output, stops, cut)) {
            LOGI("Hit stop word at step %d", step);
            stop_reason = "stop";
            output = cut;
            break;
        }

        llama_batch_ext_clear(batch);
        int32_t idx = llama_batch_ext_add_token(batch, 0, tok);
        if (idx < 0) {
            stop_reason = "error";
            break;
        }
        llama_pos pos = static_cast<llama_pos>(n_prompt + step);
        llama_batch_ext_set_pos(batch, idx, &pos);
        llama_batch_ext_set_output_logits(batch, idx, true);
        if (llama_process(g_state.ctx, LLAMA_PROCESS_TYPE_DECODE, batch) != 0) {
            LOGE("Decode step %d failed", step);
            stop_reason = "error";
            break;
        }
    }

    auto t_end = std::chrono::steady_clock::now();
    auto prefill_ms = std::chrono::duration_cast<std::chrono::milliseconds>(t_prefill - t_start).count();
    auto decode_ms = std::chrono::duration_cast<std::chrono::milliseconds>(t_end - t_prefill).count();
    double tps = decode_ms > 0 ? (generated * 1000.0 / decode_ms) : 0.0;
    g_state.last_prefill_ms = static_cast<int64_t>(prefill_ms);
    g_state.last_decode_ms = static_cast<int64_t>(decode_ms);
    g_state.last_prompt_tok = n_prompt;
    g_state.last_gen_tok = generated;
    g_state.last_stop_reason = stop_reason;
    LOGI("Generated %d tok (prompt=%d tok, stop=%s) prefill=%lldms decode=%lldms (%.2f tok/s) backend=%s",
         generated, n_prompt, stop_reason.c_str(), static_cast<long long>(prefill_ms),
         static_cast<long long>(decode_ms), tps, g_state.cpu_backend_desc.c_str());

    llama_batch_ext_free(batch);
    llama_sampler_free(smpl);

    return utf8_to_jstring(env, trim_utf8_trailing_incomplete(output));
}

} // extern "C"
