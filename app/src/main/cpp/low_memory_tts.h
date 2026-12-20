#pragma once

#include <cstdlib>
#include <string>
#include "qwen3_tts.h"

namespace route_contee {
// The pinned runtime resolves CustomVoice speakers before its lazy reload.
// Reload at the wrapper boundary after a low-memory synthesis, so Ryan/Serena
// remain available across all chunks without keeping talker and vocoder loaded.
class LowMemoryTts {
public:
    bool load_models(const std::string & folder,const std::string & model) {
        if(setenv("QWEN3_TTS_LOW_MEM","1",1)!=0) {
            error_="Impossible d’activer le mode mémoire réduite";return false;
        }
        folder_=folder;model_=model;needs_reload_=false;
        return tts_.load_models(folder_,model_);
    }
    void set_progress_callback(qwen3_tts::tts_progress_callback_t callback){tts_.set_progress_callback(callback);}
    std::string get_error() const {return error_.empty()?tts_.get_error():error_;}
    qwen3_tts::tts_result synthesize(const std::string & text,const qwen3_tts::tts_params & params) {
        if(needs_reload_ && !tts_.load_models(folder_,model_)) {
            qwen3_tts::tts_result result;result.error_msg=tts_.get_error();return result;
        }
        needs_reload_=true;
        return tts_.synthesize(text,params);
    }
private:
    qwen3_tts::Qwen3TTS tts_;
    std::string folder_,model_,error_;
    bool needs_reload_=false;
};
}
