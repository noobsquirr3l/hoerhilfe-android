// Direkter Weg zu Mikrofon und Kopfhörer über Oboe. Rechnet nichts selbst, reicht nur Häppchen durch.
#include <jni.h>
#include <oboe/Oboe.h>

#include <sched.h>
#include <semaphore.h>

#include <algorithm>
#include <array>
#include <atomic>
#include <cerrno>
#include <ctime>
#include <memory>
#include <string>
#include <vector>

namespace {

constexpr int64_t kNanosPerMilli = 1'000'000;

/** Ringpuffer für genau einen schreibenden und einen lesenden Thread, ohne Sperren. */
class Ring {
public:
    int32_t filled() const {
        return static_cast<int32_t>(written_.load(std::memory_order_acquire) - read_.load(std::memory_order_acquire));
    }
    int32_t push(const int16_t *source, int32_t count) {
        count = std::min(count, kSize - filled());
        const uint32_t start = written_.load(std::memory_order_relaxed);
        for (int32_t index = 0; index < count; index++) values_[(start + index) % kSize] = source[index];
        written_.store(start + count, std::memory_order_release);
        return count;
    }
    int32_t pull(int16_t *target, int32_t count) {
        count = std::min(count, filled());
        const uint32_t start = read_.load(std::memory_order_relaxed);
        for (int32_t index = 0; index < count; index++) target[index] = values_[(start + index) % kSize];
        read_.store(start + count, std::memory_order_release);
        return count;
    }

private:
    static constexpr int32_t kSize = 16384;
    std::array<int16_t, kSize> values_{};
    std::atomic<uint32_t> written_{0};
    std::atomic<uint32_t> read_{0};
};

/**
 * Android ruft den Ton ab, wenn es ihn braucht. Nur so gibt es den schnellen Weg: Wer selbst liest und schreibt,
 * bekommt ihn nie (TRANSFER_SYNC in AudioTrack.cpp). In den Aufrufen wird deshalb nur kopiert, nie gewartet.
 */
struct Sound : oboe::AudioStreamDataCallback, oboe::AudioStreamErrorCallback {
    Ring heard;
    Ring toPlay;
    sem_t arrived{};
    std::atomic<bool> playing{false};
    std::atomic<bool> lost{false};
    std::atomic<int32_t> underruns{0};
    bool runningDry = false;  // nur im Kopfhörer-Aufruf

    Sound() { sem_init(&arrived, 0, 0); }
    ~Sound() override { sem_destroy(&arrived); }

    oboe::DataCallbackResult onAudioReady(oboe::AudioStream *stream, void *data, int32_t frames) override {
        auto *samples = static_cast<int16_t *>(data);
        if (stream->getDirection() == oboe::Direction::Input) {
            heard.push(samples, frames);
            sem_post(&arrived);
            return oboe::DataCallbackResult::Continue;
        }
        const int32_t count = playing.load() ? toPlay.pull(samples, frames) : 0;
        std::fill(samples + count, samples + frames, 0);
        // Mehrere leere Aufrufe hintereinander sind ein Aussetzer, nicht mehrere.
        const bool dry = playing.load() && count < frames;
        if (dry && !runningDry) underruns++;
        runningDry = dry;
        return oboe::DataCallbackResult::Continue;
    }

    void onErrorAfterClose(oboe::AudioStream *, oboe::Result) override {
        lost = true;
        sem_post(&arrived);
    }

    /** Wartet, bis count Werte da sind. false: nach anderthalb Sekunden immer noch nicht. */
    bool waitFor(int32_t count) {
        timespec until{};
        clock_gettime(CLOCK_REALTIME, &until);
        until.tv_sec += 1;
        until.tv_nsec += 500 * kNanosPerMilli;
        until.tv_sec += until.tv_nsec / 1'000'000'000;
        until.tv_nsec %= 1'000'000'000;
        while (heard.filled() < count) {
            if (lost) return false;
            if (sem_timedwait(&arrived, &until) != 0 && errno != EINTR) return heard.filled() >= count;
        }
        return true;
    }
};

struct DirectSound {
    std::shared_ptr<Sound> sound = std::make_shared<Sound>();
    std::shared_ptr<oboe::AudioStream> microphone;
    std::shared_ptr<oboe::AudioStream> speaker;
    std::vector<int16_t> buffer;

    ~DirectSound() {
        if (microphone) microphone->close();
        if (speaker) speaker->close();
    }
};

void fail(JNIEnv *env, const std::string &what, oboe::Result result) {
    env->ThrowNew(env->FindClass("java/lang/IllegalStateException"), (what + ": " + oboe::convertToText(result)).c_str());
}

oboe::AudioStreamBuilder commonBuilder(int32_t sampleRate) {
    oboe::AudioStreamBuilder builder;
    builder.setPerformanceMode(oboe::PerformanceMode::LowLatency)
        ->setSharingMode(oboe::SharingMode::Exclusive)
        ->setFormat(oboe::AudioFormat::I16)
        ->setFormatConversionAllowed(true)
        ->setChannelCount(oboe::ChannelCount::Mono)
        ->setChannelConversionAllowed(true)
        ->setSampleRate(sampleRate)
        ->setSampleRateConversionQuality(oboe::SampleRateConversionQuality::Medium);
    return builder;
}

std::string describe(const oboe::AudioStream &stream) {
    std::string text = stream.usesAAudio() ? "AAudio" : "OpenSL";
    text += stream.getSharingMode() == oboe::SharingMode::Exclusive ? ", exklusiv" : ", geteilt";
    text += stream.getPerformanceMode() == oboe::PerformanceMode::LowLatency ? ", schnell" : ", langsam";
    return text;
}

DirectSound *from(jlong handle) { return reinterpret_cast<DirectSound *>(handle); }

}  // namespace

extern "C" {

JNIEXPORT jlong JNICALL Java_playground_hoerhilfe_DirectSoundPath_open(
        JNIEnv *env, jobject, jint sampleRate, jint frameSize, jint microphoneId, jint headphonesId, jboolean performanceSource) {
    auto direct = std::make_unique<DirectSound>();
    direct->buffer.resize(frameSize);

    auto speakerBuilder = commonBuilder(sampleRate);
    speakerBuilder.setDirection(oboe::Direction::Output)
        ->setUsage(oboe::Usage::Media)
        ->setContentType(oboe::ContentType::Speech)
        ->setDataCallback(direct->sound)
        ->setErrorCallback(direct->sound)
        ->setDeviceId(headphonesId);
    auto result = speakerBuilder.openStream(direct->speaker);
    if (result != oboe::Result::OK) { fail(env, "Kopfhörer", result); return 0; }

    auto microphoneBuilder = commonBuilder(sampleRate);
    microphoneBuilder.setDirection(oboe::Direction::Input)
        ->setInputPreset(performanceSource ? oboe::InputPreset::VoicePerformance : oboe::InputPreset::VoiceRecognition)
        ->setDataCallback(direct->sound)
        ->setErrorCallback(direct->sound)
        ->setDeviceId(microphoneId);
    result = microphoneBuilder.openStream(direct->microphone);
    if (result != oboe::Result::OK) { fail(env, "Mikrofon", result); return 0; }

    result = direct->speaker->requestStart();
    if (result != oboe::Result::OK) { fail(env, "Kopfhörer starten", result); return 0; }
    result = direct->microphone->requestStart();
    if (result != oboe::Result::OK) { fail(env, "Mikrofon starten", result); return 0; }
    // Die ersten 100 ms wegwerfen, beim Anlaufen kommt der Ton stoßweise.
    for (int round = 0; round < 10; round++) {
        if (!direct->sound->waitFor(frameSize)) { fail(env, "Mikrofon liefert nichts", oboe::Result::ErrorTimeout); return 0; }
        direct->sound->heard.pull(direct->buffer.data(), frameSize);
    }
    while (direct->sound->heard.pull(direct->buffer.data(), frameSize) > 0) {}
    return reinterpret_cast<jlong>(direct.release());
}

/** Nur für den aufrufenden Thread. Erlaubt Android die Kerne gerade nicht, bleibt alles, wie es war. */
JNIEXPORT jboolean JNICALL Java_playground_hoerhilfe_FastCores_prefer(JNIEnv *env, jobject, jintArray cores) {
    cpu_set_t wanted;
    CPU_ZERO(&wanted);
    std::vector<jint> numbers(env->GetArrayLength(cores));
    env->GetIntArrayRegion(cores, 0, static_cast<jsize>(numbers.size()), numbers.data());
    for (const jint core : numbers) CPU_SET(core, &wanted);
    return sched_setaffinity(0, sizeof(wanted), &wanted) == 0;
}

JNIEXPORT void JNICALL Java_playground_hoerhilfe_DirectSoundPath_close(JNIEnv *, jobject, jlong handle) {
    delete from(handle);
}

/** Wartet auf size Werte. 0, wenn das Mikrofon nichts mehr liefert. */
JNIEXPORT jint JNICALL Java_playground_hoerhilfe_DirectSoundPath_read(
        JNIEnv *env, jobject, jlong handle, jshortArray samples, jint offset, jint size) {
    auto *direct = from(handle);
    const int32_t wanted = std::min(size, static_cast<jint>(direct->buffer.size()));
    if (!direct->sound->waitFor(wanted)) return 0;
    direct->sound->heard.pull(direct->buffer.data(), wanted);
    env->SetShortArrayRegion(samples, offset, wanted, direct->buffer.data());
    return wanted;
}

JNIEXPORT void JNICALL Java_playground_hoerhilfe_DirectSoundPath_write(
        JNIEnv *env, jobject, jlong handle, jshortArray samples, jint size) {
    auto *direct = from(handle);
    const int32_t wanted = std::min(size, static_cast<jint>(direct->buffer.size()));
    env->GetShortArrayRegion(samples, 0, wanted, direct->buffer.data());
    direct->sound->toPlay.push(direct->buffer.data(), wanted);
    direct->sound->playing = true;
}

JNIEXPORT jint JNICALL Java_playground_hoerhilfe_DirectSoundPath_underruns(JNIEnv *, jobject, jlong handle) {
    return from(handle)->sound->underruns;
}

/** Vorrat in Werten: was noch auf das Rechnen und was noch auf den Kopfhörer wartet. */
JNIEXPORT jint JNICALL Java_playground_hoerhilfe_DirectSoundPath_waiting(JNIEnv *, jobject, jlong handle) {
    return from(handle)->sound->heard.filled() + from(handle)->sound->toPlay.filled();
}

/** Vom Mikrofon bis zum Kopfhörer in Millisekunden, -1 wenn Android keine Zeitstempel liefert. */
JNIEXPORT jint JNICALL Java_playground_hoerhilfe_DirectSoundPath_delay(JNIEnv *, jobject, jlong handle) {
    auto *direct = from(handle);
    auto captured = direct->microphone->getTimestamp(CLOCK_MONOTONIC);
    auto played = direct->speaker->getTimestamp(CLOCK_MONOTONIC);
    if (!captured || !played) return -1;
    const double nanosPerFrame = 1e9 / direct->speaker->getSampleRate();
    // Das zuletzt gelesene Sample: wann kam es am Mikrofon an, wann ist es am Kopfhörer?
    const int64_t lastRead = direct->microphone->getFramesRead() - direct->sound->heard.filled();
    const int64_t lastWritten = direct->speaker->getFramesWritten() + direct->sound->toPlay.filled();
    const double captureTime = captured.value().timestamp + (lastRead - captured.value().position) * nanosPerFrame;
    const double playTime = played.value().timestamp + (lastWritten - played.value().position) * nanosPerFrame;
    const double milliseconds = (playTime - captureTime) / kNanosPerMilli;
    return milliseconds >= 0 && milliseconds < 2000 ? static_cast<jint>(milliseconds) : -1;
}

JNIEXPORT jstring JNICALL Java_playground_hoerhilfe_DirectSoundPath_describe(JNIEnv *env, jobject, jlong handle) {
    const std::string in = describe(*from(handle)->microphone);
    const std::string out = describe(*from(handle)->speaker);
    return env->NewStringUTF((in == out ? in : "Mikrofon " + in + "; Kopfhörer " + out).c_str());
}

}  // extern "C"
