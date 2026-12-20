#include <jni.h>
#include <cstdint>
#include <cmath>
#include <fstream>
#include <algorithm>
#include <stdexcept>
#include <sys/resource.h>
#include "qwen3_tts.h"
#include "gguf_loader.h"
#include "low_memory_tts.h"

namespace {
struct Engine { route_contee::LowMemoryTts tts; };
std::string utf8(JNIEnv* env,jstring s) {
    if(!s) return {};
    // Java passes UTF-8 bytes for speech; filenames/voice identifiers are ASCII.
    const char* p=env->GetStringUTFChars(s,nullptr);
    if(!p)throw std::runtime_error("Chaîne inaccessible");
    std::string result(p);env->ReleaseStringUTFChars(s,p);return result;
}
void fail(JNIEnv* env,const std::string& error) {env->ThrowNew(env->FindClass("java/io/IOException"),error.c_str());}
void budget() {
    rusage usage{};
    if(getrusage(RUSAGE_SELF,&usage)==0 && usage.ru_maxrss>2200L*1024)
        throw std::runtime_error("Qwen a dépassé le budget mémoire de 2,2 Go");
}
void le16(std::ofstream& out,uint16_t v){out.put(v&255);out.put((v>>8)&255);}
void le32(std::ofstream& out,uint32_t v){le16(out,v&65535);le16(out,v>>16);}
}
extern "C" JNIEXPORT jlong JNICALL Java_com_routecontee_app_QwenEngine_openNative(JNIEnv* env,jclass,jstring folder) {
    Engine* engine=nullptr;
    try {
        qwen3_tts::set_backend_preference(qwen3_tts::backend_preference::cpu);
        qwen3_tts::set_cpu_thread_count(3);
        engine=new Engine();
        if(!engine->tts.load_models(utf8(env,folder),"qwen-talker-0.6b-customvoice-Q4_K_M.gguf"))
            throw std::runtime_error(engine->tts.get_error());
        budget();
        engine->tts.set_progress_callback([](int,int){budget();});
        return reinterpret_cast<jlong>(engine);
    } catch(const std::exception& e){delete engine;fail(env,e.what());return 0;}
}
extern "C" JNIEXPORT void JNICALL Java_com_routecontee_app_QwenEngine_closeNative(JNIEnv*,jclass,jlong ptr) {
    delete reinterpret_cast<Engine*>(ptr);
}
extern "C" JNIEXPORT void JNICALL Java_com_routecontee_app_QwenEngine_generateNative(JNIEnv* env,jclass,jlong ptr,jbyteArray text,jstring voice,jstring path) {
    try {
        auto* engine=reinterpret_cast<Engine*>(ptr);
        if(!engine)throw std::runtime_error("Qwen non chargé");
        jsize size=env->GetArrayLength(text);std::string content(size,'\0');
        env->GetByteArrayRegion(text,0,size,reinterpret_cast<jbyte*>(content.data()));
        qwen3_tts::tts_params params;params.language_id=2061;params.speaker=utf8(env,voice);
        params.n_threads=3;params.max_audio_tokens=384;params.print_progress=false;params.print_timing=false;
        auto audio=engine->tts.synthesize(content,params);
        budget();
        if(!audio.success || audio.audio.empty())throw std::runtime_error(audio.error_msg.empty()?"Aucun son produit":audio.error_msg);
        if(audio.audio.size()>24000*35 || audio.sample_rate!=24000)throw std::runtime_error("Audio Qwen invalide ou trop long");
        std::ofstream out(utf8(env,path),std::ios::binary|std::ios::trunc);
        uint32_t bytes=static_cast<uint32_t>(audio.audio.size()*2);
        out.write("RIFF",4);le32(out,36+bytes);out.write("WAVEfmt ",8);le32(out,16);le16(out,1);le16(out,1);
        le32(out,24000);le32(out,48000);le16(out,2);le16(out,16);out.write("data",4);le32(out,bytes);
        for(float sample:audio.audio)le16(out,static_cast<uint16_t>(static_cast<int16_t>((std::isfinite(sample)?std::clamp(sample,-1.0f,1.0f):0.0f)*32767)));
        out.close();
        if(!out)throw std::runtime_error("Impossible d’enregistrer le son Qwen");
    } catch(const std::exception& e){fail(env,e.what());}
}
