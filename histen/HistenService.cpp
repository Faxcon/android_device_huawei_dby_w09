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
        auto play = reinterpret_cast<Play>(dlsym(lib, "SwsOutProcPlaySamples"));
        if (mSetInt == nullptr || play == nullptr) {
            ALOGE("Histen has no usable interface");
            return false;
        }
        mSetInt(KEY_LOAD, 1);
        mPlay = play;
        return true;
    }

    // Choosing the output clears the samples of the previous stream.
    void start() {
        mSetInt(KEY_OUTPUT, OUTPUT_SPEAKER);
        mSetInt(KEY_ENABLE, 1);
        mSetInt(KEY_PLAYING, 1);
    }

    void process(float* samples, int frames) {
        mPlay(samples, frames, HISTEN_CHANNELS, FORMAT_PCM_FLOAT);
    }

  private:
    using SetInt = void (*)(int key, int value);
    using Play = void (*)(void* samples, int frames, int channels, int format);

    static constexpr int KEY_ENABLE = 0;
    static constexpr int KEY_LOAD = 1;
    static constexpr int KEY_OUTPUT = 12;
    static constexpr int KEY_PLAYING = 32;
    static constexpr int OUTPUT_SPEAKER = 1;
    static constexpr int FORMAT_PCM_FLOAT = 5;

    SetInt mSetInt = nullptr;
    Play mPlay = nullptr;
};

void serve(Histen& histen, int fd) {
    static float samples[HISTEN_MAX_FRAMES * HISTEN_CHANNELS];

    histen.start();
    while (true) {
        // MSG_TRUNC returns the real size of the message
        const ssize_t size = TEMP_FAILURE_RETRY(recv(fd, samples, sizeof(samples), MSG_TRUNC));
        if (size <= 0) return;
        if (size > static_cast<ssize_t>(sizeof(samples)) || size % HISTEN_FRAME_SIZE != 0) {
            ALOGE("Bad message, %zd bytes", size);
            return;
        }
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
