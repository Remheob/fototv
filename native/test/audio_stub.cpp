#include "audio_engine.h"
#include "log_sink.h"
#include <cstdio>
struct AudioEngine { int packets = 0; };
extern "C" {
void audio_engine_set_default_stream_values(int, int) {}
bool audio_engine_configure(AudioEngine*, int, int, int, bool, bool, bool, bool, bool) { return true; }
void audio_engine_set_client_gain(AudioEngine*, float) {}
void audio_engine_on_format(AudioEngine*, int, int) {}
bool audio_engine_start(AudioEngine*) { return true; }
void audio_engine_pause(AudioEngine*) {}
bool audio_engine_get_debug(AudioEngine*, void*, size_t) { return false; }
void audio_engine_destroy(AudioEngine* e) { delete e; }
void audio_engine_decode(AudioEngine* e, const uint8_t*, int, int, int64_t) { e->packets++; }
}
AudioEngine* audio_engine_create(std::shared_ptr<LogSink>, int, int) { return new AudioEngine; }
