/*
 * Copyright (C) 2026 Faxcon
 *
 * SPDX-License-Identifier: Apache-2.0
 *
 * Histen effect client with a latency-tolerant transport.
 *
 * The shipped client treated a late reply as a dead connection: 10 ms socket timeout, then close(),
 * then 200 ms of dry audio (RETRY_FRAMES) before the next connect. Measured on DBY-W09 the service
 * needs 2.74 ms on average but up to 11.33 ms for the worst buffer (EffectHal::threadLoop in
 * dumpsys media.audio_flinger), so the tail crossed the limit every ~49 s and the speakers played
 * unprocessed audio for 5 buffers, which is heard as stutter.
 *
 * What changed here:
 *   1. REPLY_TIMEOUT_US is 18 ms, above the measured tail and inside the 20 ms mix period.
 *   2. A timeout no longer closes the socket. The reply that arrives late is dropped in order
 *      before the next buffer, so the frame stream stays aligned and the connection survives; only
 *      the buffer whose processing was late is played dry.
 *   3. The 200 ms dry window is kept for the first connection only, because that one has to wait
 *      for the service to dlopen Huawei's library (~50 ms). A reconnect after a real socket error
 *      plays 40 ms dry.
 *   4. A connection is only re-established after three late replies in a row (60 ms), or on a real
 *      socket error, and the statistics are logged every 10 s so the behaviour can be verified.
 */

#define LOG_TAG "dby_histen_fx"

#include <errno.h>
#include <hardware/audio_effect.h>
#include <log/log.h>
#include <stdlib.h>
#include <string.h>
#include <poll.h>
#include <stddef.h>
#include <stdio.h>
#include <sys/socket.h>
#include <sys/time.h>
#include <sys/uio.h>
#include <sys/un.h>
#include <time.h>
#include <unistd.h>

#include <algorithm>

#include "HistenProtocol.h"

namespace {

// The output mix processes 960 frames per period, that is 20 ms at 48 kHz, and the effect chain has
// to answer inside it. 18 ms sits above the measured worst case (11.33 ms) and below the period.
constexpr suseconds_t REPLY_TIMEOUT_US = 18000;
// Backstop only: the service socket never blocks us for this long on purpose.
constexpr suseconds_t SOCKET_TIMEOUT_US = 100000;
// A reply of a request we already gave up on is in flight: give it one buffer to arrive, otherwise
// the stream is out of step and the connection has to be rebuilt.
constexpr suseconds_t DISCARD_TIMEOUT_US = 20000;
constexpr const char* ANDROID_SOCKET_DIR = "/dev/socket";
// The first serve() call of the service loads Huawei's library, which takes about 50 ms: warm the
// first connection up with 200 ms of dry audio instead of betting on the reply timeout.
constexpr uint32_t WARMUP_FRAMES = HISTEN_SAMPLE_RATE / 5;
// After a broken connection the library is already loaded, so two buffers of dry audio are enough.
constexpr uint32_t RECONNECT_FRAMES = HISTEN_SAMPLE_RATE / 25;
// Three late replies in a row (60 ms) are not a spike any more: the connection is dead.
constexpr int kMaxTimeoutsInARow = 3;
// Same as in HistenHelper.java. The volume is the one of the music, in 1/100 dB.
constexpr int32_t PARAM_VOLUME = 0;
constexpr int32_t PARAM_HEADPHONE_MODE = 1;
constexpr int32_t PARAM_HEADPHONE_FIELD = 2;
constexpr int32_t HEADPHONE_MODE_HIFI = 2;
constexpr int64_t STATS_PERIOD_US = 10 * 1000000LL;

const effect_descriptor_t kDescriptor = {
        // SL_IID_VOLUME. AudioFlinger suspends the effects of the output mix as soon as the session of
        // a track has an effect, and the volume listener of the stock audio_effects.xml is in every
        // session. It makes an exception for this type, see EffectChain::isEffectEligibleForSuspend().
        .type = {0x09e8ede0, 0xddde, 0x11db, 0xb4f6, {0x00, 0x02, 0xa5, 0xd5, 0xc5, 0x1b}},
        // 2b9d6e52-7c84-4d0e-8f3a-51c0d7e4b902
        .uuid = {0x2b9d6e52, 0x7c84, 0x4d0e, 0x8f3a, {0x51, 0xc0, 0xd7, 0xe4, 0xb9, 0x02}},
        .apiVersion = EFFECT_CONTROL_API_VERSION,
        .flags = EFFECT_FLAG_TYPE_INSERT | EFFECT_FLAG_INSERT_LAST | EFFECT_FLAG_DEVICE_IND,
        .cpuLoad = 50,
        .memoryUsage = 32,
        .name = "Histen",
        .implementor = "Faxcon",
};

struct HistenContext {
    const effect_interface_s* itfe;  // Must stay first: the handle is this pointer.
    effect_config_t config;
    bool enabled;
    int32_t output;
    int fd;
    // Buffers that are played dry before the effect is used again.
    uint32_t retryFrames;
    // Requests that timed out and whose replies still have to be dropped to keep the stream aligned.
    uint32_t abandoned;
    int timeoutsInARow;
    bool failed;  // Only to log the recovery once.
    bool warmup;  // The next connection has to wait for the library load.
    // Single words written by the control thread and read once per buffer.
    float volume;
    int32_t mode;
    int32_t field;
    // Statistics; only the effect thread touches them after creation.
    uint32_t chunks;
    uint32_t timeouts;
    uint32_t reconnects;
    int64_t maxLatencyUs;
    int64_t nextStatsUs;
};

int64_t nowUs() {
    timespec ts;
    clock_gettime(CLOCK_MONOTONIC, &ts);
    return static_cast<int64_t>(ts.tv_sec) * 1000000 + ts.tv_nsec / 1000;
}

// The stock system offers the headphone modes only for wired headphones.
int32_t outputOf(uint32_t device) {
    switch (device) {
        case AUDIO_DEVICE_OUT_SPEAKER:
            return HISTEN_OUTPUT_SPEAKER;
        case AUDIO_DEVICE_OUT_USB_HEADSET:
        case AUDIO_DEVICE_OUT_USB_DEVICE:
            return HISTEN_OUTPUT_HEADPHONES;
        default:
            return HISTEN_OUTPUT_NONE;
    }
}

void disconnect(HistenContext* ctx) {
    if (ctx->fd >= 0) close(ctx->fd);
    ctx->fd = -1;
    // A new connection starts with a clean state, so no reply of the old one can be waited for.
    ctx->abandoned = 0;
    ctx->timeoutsInARow = 0;
}

// Something other than a late reply went wrong: the socket cannot be trusted any more.
void fail(HistenContext* ctx, const char* what) {
    ALOGW_IF(!ctx->failed, "%s: %s, playing without Histen", what, strerror(errno));
    ctx->failed = true;
    ctx->reconnects++;
    disconnect(ctx);
    ctx->retryFrames = RECONNECT_FRAMES;
}

// init creates the socket the service listens on in the filesystem namespace, so the address is a
// path under /dev/socket. The same name is also tried in the abstract namespace, which is what
// libcutils' RESERVED mode builds, because that is a one-line difference if the .rc ever changes.
int openSocket(const char* path, bool abstract, int* error) {
    const int fd = socket(AF_UNIX, SOCK_SEQPACKET | SOCK_CLOEXEC, 0);
    if (fd < 0) {
        *error = errno;
        return -1;
    }
    sockaddr_un addr = {};
    addr.sun_family = AF_UNIX;
    const size_t length = strlen(path);
    if (length + 1 >= sizeof(addr.sun_path)) {
        *error = ENAMETOOLONG;
        close(fd);
        return -1;
    }
    if (abstract) {
        addr.sun_path[0] = '\0';  // A leading NUL selects the abstract namespace.
        memcpy(addr.sun_path + 1, path, length);
    } else {
        memcpy(addr.sun_path, path, length);
    }
    const socklen_t size = static_cast<socklen_t>(
            offsetof(sockaddr_un, sun_path) + (abstract ? length + 1 : length + 1));
    if (connect(fd, reinterpret_cast<const sockaddr*>(&addr), size) != 0) {
        *error = errno;
        close(fd);
        return -1;
    }
    return fd;
}

bool connect(HistenContext* ctx) {
    char path[96];
    snprintf(path, sizeof(path), "%s/%s", ANDROID_SOCKET_DIR, HISTEN_SOCKET);
    int pathError = 0;
    int abstractError = 0;
    ctx->fd = openSocket(path, false, &pathError);
    if (ctx->fd < 0) ctx->fd = openSocket(path, true, &abstractError);
    if (ctx->fd < 0) {
        ALOGW("%s: path=%s abstract=%s", path, strerror(pathError), strerror(abstractError));
        errno = pathError;
        fail(ctx, "connect");
        return false;
    }
    // The waits themselves are bounded by poll(), these are only a backstop.
    const timeval timeout = {.tv_sec = 0, .tv_usec = SOCKET_TIMEOUT_US};
    setsockopt(ctx->fd, SOL_SOCKET, SO_RCVTIMEO, &timeout, sizeof(timeout));
    setsockopt(ctx->fd, SOL_SOCKET, SO_SNDTIMEO, &timeout, sizeof(timeout));
    ctx->timeoutsInARow = 0;
    if (ctx->warmup) {
        // Accepting the connection is what makes the service load the library.
        ctx->warmup = false;
        ctx->retryFrames = WARMUP_FRAMES;
    }
    return true;
}

// Wait until a reply is there. SOCK_SEQPACKET keeps the message boundaries, so poll() reporting a
// readable socket means one whole reply can be taken without blocking. On timeout errno is EAGAIN,
// like a socket receive timeout, and the caller decides what a late reply means.
bool waitReply(int fd, suseconds_t timeoutUs) {
    pollfd entry = {.fd = fd, .events = POLLIN, .revents = 0};
    for (;;) {
        const int ready = poll(&entry, 1, static_cast<int>((timeoutUs + 999) / 1000));
        if (ready > 0) return true;
        if (ready < 0 && errno == EINTR) continue;
        if (ready == 0) errno = EAGAIN;
        return false;
    }
}

// Drop one reply of a request we gave up on. SOCK_SEQPACKET keeps the message boundaries, so a short
// buffer throws away exactly one whole reply.
bool discardAbandoned(HistenContext* ctx) {
    char scratch[64];
    while (ctx->abandoned > 0) {
        if (!waitReply(ctx->fd, DISCARD_TIMEOUT_US)) return false;
        const ssize_t got = recv(ctx->fd, scratch, sizeof(scratch), 0);
        if (got < 0) {
            if (errno == EINTR) continue;
            return false;
        }
        ctx->abandoned--;
    }
    return true;
}

// Returns false if the samples must be played as they are.
bool processChunk(HistenContext* ctx, const float* in, float* out, uint32_t frames) {
    const ssize_t size = static_cast<ssize_t>(frames) * HISTEN_FRAME_SIZE;
    ctx->chunks++;

    if (ctx->retryFrames > 0) {
        ctx->retryFrames -= std::min(ctx->retryFrames, frames);
        return false;
    }
    if (ctx->fd < 0 && !connect(ctx)) return false;
    if (ctx->retryFrames > 0) return false;  // Warm-up after the connection was made.

    // Replies are consumed in the order the requests were sent: get rid of the abandoned ones first,
    // otherwise every following buffer would be shifted by one and the audio would repeat itself.
    if (ctx->abandoned > 0 && !discardAbandoned(ctx)) {
        fail(ctx, "discard");
        return false;
    }

    HistenParams params = {ctx->volume, ctx->output, ctx->mode, ctx->field};
    iovec iov[] = {{&params, sizeof(params)},
                   {const_cast<float*>(in), static_cast<size_t>(size)}};
    const msghdr msg = {.msg_iov = iov, .msg_iovlen = 2};
    if (sendmsg(ctx->fd, &msg, MSG_NOSIGNAL) != size + static_cast<ssize_t>(sizeof(params))) {
        fail(ctx, "send");
        return false;
    }

    const int64_t sent = nowUs();
    // The reply is waited for with poll(), not with a socket receive timeout: the timeout is the
    // policy here, and a signal interrupting the wait must not look like a dead connection.
    const ssize_t got = waitReply(ctx->fd, REPLY_TIMEOUT_US)
            ? recv(ctx->fd, out, static_cast<size_t>(size), 0)
            : -1;
    const int64_t latency = nowUs() - sent;
    if (got != size) {
        if (got < 0 && (errno == EAGAIN || errno == EWOULDBLOCK)) {
            ctx->timeouts++;
            if (++ctx->timeoutsInARow >= kMaxTimeoutsInARow) {
                ALOGW("Late reply %lld us, %d in a row", static_cast<long long>(latency),
                      ctx->timeoutsInARow);
                fail(ctx, "receive");
            } else {
                // The reply is still on its way. Let it come, drop it before the next buffer, and
                // keep the connection: only this one buffer is played dry.
                ctx->abandoned++;
                ALOGW("Late reply after %lld us, one buffer dry (%u so far)",
                      static_cast<long long>(latency), ctx->timeouts);
            }
            return false;
        }
        fail(ctx, "receive");
        return false;
    }

    if (latency > ctx->maxLatencyUs) ctx->maxLatencyUs = latency;
    ctx->timeoutsInARow = 0;
    ALOGI_IF(ctx->failed, "Playing with Histen again");
    ctx->failed = false;
    return true;
}

int32_t effectProcess(effect_handle_t self, audio_buffer_t* in, audio_buffer_t* out) {
    auto* ctx = reinterpret_cast<HistenContext*>(self);
    if (ctx == nullptr || in == nullptr || in->raw == nullptr || out == nullptr ||
        out->raw == nullptr || in->frameCount != out->frameCount || in->frameCount == 0) {
        return -EINVAL;
    }
    if (!ctx->enabled) return -ENODATA;

    const int64_t now = nowUs();
    if (now >= ctx->nextStatsUs) {
        ALOGD("chunks=%u late=%u reconnects=%u max=%lldus", ctx->chunks, ctx->timeouts,
              ctx->reconnects, static_cast<long long>(ctx->maxLatencyUs));
        ctx->nextStatsUs = now + STATS_PERIOD_US;
    }

    const bool process = ctx->output == HISTEN_OUTPUT_SPEAKER ||
                         (ctx->output == HISTEN_OUTPUT_HEADPHONES && ctx->mode != HEADPHONE_MODE_HIFI);
    const bool accumulate = ctx->config.outputCfg.accessMode == EFFECT_BUFFER_ACCESS_ACCUMULATE;
    float chunk[HISTEN_MAX_FRAMES * HISTEN_CHANNELS];
    for (uint32_t done = 0; done < in->frameCount;) {
        const uint32_t frames =
                std::min<uint32_t>(in->frameCount - done, HISTEN_MAX_FRAMES);
        const uint32_t samples = frames * HISTEN_CHANNELS;
        const float* src = in->f32 + done * HISTEN_CHANNELS;
        float* dst = out->f32 + done * HISTEN_CHANNELS;

        if (process && processChunk(ctx, src, chunk, frames)) src = chunk;
        if (accumulate) {
            for (uint32_t i = 0; i < samples; i++) dst[i] += src[i];
        } else if (src != dst) {
            memmove(dst, src, samples * sizeof(float));
        }
        done += frames;
    }
    return 0;
}

int setConfig(HistenContext* ctx, const effect_config_t* config) {
    const buffer_config_t& in = config->inputCfg;
    const buffer_config_t& out = config->outputCfg;
    if (in.samplingRate != HISTEN_SAMPLE_RATE || out.samplingRate != HISTEN_SAMPLE_RATE ||
        in.channels != AUDIO_CHANNEL_OUT_STEREO || out.channels != AUDIO_CHANNEL_OUT_STEREO ||
        in.format != AUDIO_FORMAT_PCM_FLOAT || out.format != AUDIO_FORMAT_PCM_FLOAT) {
        ALOGW("Not supported: %u Hz, channels 0x%x, format 0x%x", in.samplingRate, in.channels,
              in.format);
        return -EINVAL;
    }
    ctx->config = *config;
    return 0;
}

void setDefaultConfig(HistenContext* ctx) {
    ctx->config = {};
    for (buffer_config_t* cfg : {&ctx->config.inputCfg, &ctx->config.outputCfg}) {
        cfg->samplingRate = HISTEN_SAMPLE_RATE;
        cfg->channels = AUDIO_CHANNEL_OUT_STEREO;
        cfg->format = AUDIO_FORMAT_PCM_FLOAT;
        cfg->mask = EFFECT_CONFIG_ALL;
    }
    ctx->config.inputCfg.accessMode = EFFECT_BUFFER_ACCESS_READ;
    ctx->config.outputCfg.accessMode = EFFECT_BUFFER_ACCESS_WRITE;
}

int setParameter(HistenContext* ctx, uint32_t size, const void* data) {
    int32_t param, value;
    const auto* p = static_cast<const effect_param_t*>(data);
    if (p == nullptr || size < sizeof(*p) + sizeof(param) + sizeof(value) ||
        p->psize != sizeof(param) || p->vsize != sizeof(value)) {
        return -EINVAL;
    }
    memcpy(&param, p->data, sizeof(param));
    memcpy(&value, p->data + sizeof(param), sizeof(value));
    switch (param) {
        case PARAM_VOLUME:
            ctx->volume = value / 100.0f;
            return 0;
        case PARAM_HEADPHONE_MODE:
            if (value < 0 || value > 3) return -EINVAL;
            ctx->mode = value;
            return 0;
        case PARAM_HEADPHONE_FIELD:
            if (value < 1 || value > 4) return -EINVAL;
            ctx->field = value;
            return 0;
        default:
            return -EINVAL;
    }
}

int32_t effectCommand(effect_handle_t self, uint32_t cmd, uint32_t cmdSize, void* cmdData,
                      uint32_t* replySize, void* replyData) {
    auto* ctx = reinterpret_cast<HistenContext*>(self);
    if (ctx == nullptr) return -EINVAL;
    const bool intReply =
            replySize != nullptr && *replySize == sizeof(int32_t) && replyData != nullptr;

    switch (cmd) {
        case EFFECT_CMD_INIT:
            if (!intReply) return -EINVAL;
            *static_cast<int32_t*>(replyData) = 0;
            break;
        case EFFECT_CMD_SET_CONFIG:
            if (cmdData == nullptr || cmdSize != sizeof(effect_config_t) || !intReply) {
                return -EINVAL;
            }
            *static_cast<int32_t*>(replyData) =
                    setConfig(ctx, static_cast<const effect_config_t*>(cmdData));
            break;
        case EFFECT_CMD_GET_CONFIG:
            if (replyData == nullptr || replySize == nullptr ||
                *replySize != sizeof(effect_config_t)) {
                return -EINVAL;
            }
            *static_cast<effect_config_t*>(replyData) = ctx->config;
            break;
        case EFFECT_CMD_RESET:
            disconnect(ctx);
            break;
        case EFFECT_CMD_ENABLE:
        case EFFECT_CMD_DISABLE:
            if (!intReply) return -EINVAL;
            ctx->enabled = cmd == EFFECT_CMD_ENABLE;
            ctx->retryFrames = 0;
            disconnect(ctx);
            *static_cast<int32_t*>(replyData) = 0;
            break;
        case EFFECT_CMD_SET_PARAM:
            if (!intReply) return -EINVAL;
            *static_cast<int32_t*>(replyData) = setParameter(ctx, cmdSize, cmdData);
            break;
        case EFFECT_CMD_SET_DEVICE: {
            if (cmdData == nullptr || cmdSize != sizeof(uint32_t)) return -EINVAL;
            const int32_t output = outputOf(*static_cast<const uint32_t*>(cmdData));
            // AudioFlinger repeats the command for device changes it considers relevant. Keeping the
            // connection when nothing changed avoids throwing away the state of the service.
            if (output != ctx->output) {
                ctx->output = output;
                disconnect(ctx);
            }
            break;
        }
        case EFFECT_CMD_SET_VOLUME:
        case EFFECT_CMD_SET_AUDIO_MODE:
            break;
        default:
            // The framework sends more commands than this library implements (on this ROM code 21
            // arrives right after the volume parameter at chain setup). Refusing them makes the
            // framework treat the effect as broken, so acknowledge them and return no data.
            if (replyData != nullptr && replySize != nullptr) {
                memset(replyData, 0, *replySize);
            }
            break;
    }
    return 0;
}

int32_t effectGetDescriptor(effect_handle_t self, effect_descriptor_t* descriptor) {
    if (self == nullptr || descriptor == nullptr) return -EINVAL;
    *descriptor = kDescriptor;
    return 0;
}

const effect_interface_s kInterface = {effectProcess, effectCommand, effectGetDescriptor, nullptr};

int32_t createEffect(const effect_uuid_t* uuid, int32_t /*sessionId*/, int32_t /*ioId*/,
                     effect_handle_t* handle) {
    if (uuid == nullptr || handle == nullptr) return -EINVAL;
    if (memcmp(uuid, &kDescriptor.uuid, sizeof(*uuid)) != 0) return -ENOENT;

    // calloc instead of the C++ allocator: this library keeps no dependency on libc++, exactly like
    // the shipped one, so audioserver loads it without pulling another runtime in.
    auto* ctx = static_cast<HistenContext*>(calloc(1, sizeof(HistenContext)));
    if (ctx == nullptr) return -ENOMEM;
    ctx->itfe = &kInterface;
    ctx->fd = -1;
    ctx->field = 1;
    ctx->warmup = true;
    ctx->nextStatsUs = nowUs() + STATS_PERIOD_US;
    setDefaultConfig(ctx);
    *handle = reinterpret_cast<effect_handle_t>(ctx);
    return 0;
}

int32_t releaseEffect(effect_handle_t handle) {
    auto* ctx = reinterpret_cast<HistenContext*>(handle);
    if (ctx == nullptr) return -EINVAL;
    disconnect(ctx);
    free(ctx);
    return 0;
}

int32_t getDescriptor(const effect_uuid_t* uuid, effect_descriptor_t* descriptor) {
    if (uuid == nullptr || descriptor == nullptr) return -EINVAL;
    if (memcmp(uuid, &kDescriptor.uuid, sizeof(*uuid)) != 0) return -ENOENT;
    *descriptor = kDescriptor;
    return 0;
}

}  // namespace

extern "C" __attribute__((visibility("default"))) audio_effect_library_t
        AUDIO_EFFECT_LIBRARY_INFO_SYM = {
                .tag = AUDIO_EFFECT_LIBRARY_TAG,
                .version = EFFECT_LIBRARY_API_VERSION,
                .name = "Histen",
                .implementor = "Faxcon",
                .create_effect = createEffect,
                .release_effect = releaseEffect,
                .get_descriptor = getDescriptor,
};
