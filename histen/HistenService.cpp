/*
 * Copyright (C) 2026 Faxcon
 *
 * SPDX-License-Identifier: Apache-2.0
 */

#define LOG_TAG "dby_histen"

#include <cutils/sockets.h>
#include <dlfcn.h>
#include <errno.h>
#include <log/log.h>
#include <string.h>
#include <sys/socket.h>
#include <sys/uio.h>
#include <unistd.h>

#include "HistenProtocol.h"

namespace {

// The interface of Huawei's library. Everything about it stays in this class, so that an open
// source implementation can take its place.
class Histen {
  public:
    bool load() {
        if (mPlay != nullptr) return true;
        void* lib = dlopen("libhistenmobile7_0.so", RTLD_NOW);
        if (lib == nullptr) {
            ALOGE("Cannot load Histen: %s", dlerror());
            return false;
        }
        mSetInt = reinterpret_cast<SetInt>(dlsym(lib, "SwsParamsSetInt"));
        mSetFloat = reinterpret_cast<SetFloat>(dlsym(lib, "SwsParamsSetFloat"));
        auto play = reinterpret_cast<Play>(dlsym(lib, "SwsOutProcPlaySamples"));
        if (mSetInt == nullptr || mSetFloat == nullptr || play == nullptr) {
            ALOGE("Histen has no usable interface");
            return false;
        }
        mSetInt(KEY_LOAD, 1);
        mPlay = play;
        return true;
    }

    // Choosing the output clears the samples of the previous stream.
    void start(int32_t output) {
        mSetInt(KEY_OUTPUT, output);
        mSetInt(KEY_ENABLE, 1);
        mSetInt(KEY_PLAYING, 1);
    }

    // For the speakers the library has five tunings and chooses one by the volume. It ignores a value
    // it already has.
    void setVolume(float db) { mSetFloat(KEY_VOLUME_DB, db); }

    void setHeadphones(int32_t mode, int32_t field) {
        mSetInt(KEY_HEADPHONE_MODE, mode);
        mSetInt(KEY_HEADPHONE_FIELD, field);
    }

    void process(float* samples, int frames) {
        mPlay(samples, frames, HISTEN_CHANNELS, FORMAT_PCM_FLOAT);
    }

  private:
    using SetInt = void (*)(int key, int value);
    using SetFloat = void (*)(int key, float value);
    using Play = void (*)(void* samples, int frames, int channels, int format);

    static constexpr int KEY_ENABLE = 0;
    static constexpr int KEY_LOAD = 1;
    static constexpr int KEY_VOLUME_DB = 11;
    static constexpr int KEY_OUTPUT = 12;
    static constexpr int KEY_HEADPHONE_FIELD = 17;
    static constexpr int KEY_HEADPHONE_MODE = 30;
    static constexpr int KEY_PLAYING = 32;
    static constexpr int FORMAT_PCM_FLOAT = 5;

    SetInt mSetInt = nullptr;
    SetFloat mSetFloat = nullptr;
    Play mPlay = nullptr;
};

void serve(Histen& histen, int fd) {
    static float samples[HISTEN_MAX_FRAMES * HISTEN_CHANNELS];
    HistenParams params, last = {};
    iovec iov[] = {{&params, sizeof(params)}, {samples, sizeof(samples)}};
    msghdr msg = {.msg_iov = iov, .msg_iovlen = 2};

    while (true) {
        // MSG_TRUNC returns the real size of the message
        const ssize_t total = TEMP_FAILURE_RETRY(recvmsg(fd, &msg, MSG_TRUNC));
        if (total <= 0) return;
        const ssize_t size = total - static_cast<ssize_t>(sizeof(params));
        if (size <= 0 || size > static_cast<ssize_t>(sizeof(samples)) ||
            size % HISTEN_FRAME_SIZE != 0) {
            ALOGE("Bad message, %zd bytes", total);
            return;
        }
        if (params.output != HISTEN_OUTPUT_SPEAKER && params.output != HISTEN_OUTPUT_HEADPHONES) {
            ALOGE("Bad output %d", params.output);
            return;
        }
        if (params.output == HISTEN_OUTPUT_HEADPHONES &&
            (params.mode != last.mode || params.field != last.field || last.output == 0)) {
            histen.setHeadphones(params.mode, params.field);
        }
        if (params.output != last.output) histen.start(params.output);
        last = params;
        histen.setVolume(params.volumeDb);
        histen.process(samples, size / HISTEN_FRAME_SIZE);
        if (TEMP_FAILURE_RETRY(send(fd, samples, size, MSG_NOSIGNAL)) != size) return;
    }
}

}  // namespace

int main() {
    const int server = android_get_control_socket(HISTEN_SOCKET);
    if (server < 0 || listen(server, 1) != 0) {
        ALOGE("No socket: %s", strerror(errno));
        return 1;
    }

    Histen histen;
    while (true) {
        const int fd = TEMP_FAILURE_RETRY(accept4(server, nullptr, nullptr, SOCK_CLOEXEC));
        if (fd < 0) {
            ALOGE("accept: %s", strerror(errno));
            return 1;
        }
        // The library is loaded when the effect is used for the first time.
        if (histen.load()) {
            ALOGI("Started");
            serve(histen, fd);
            ALOGI("Stopped");
        }
        close(fd);
    }
}
