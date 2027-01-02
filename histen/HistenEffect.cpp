/*
 * Copyright (C) 2026 Faxcon
 *
 * SPDX-License-Identifier: Apache-2.0
 */

#define LOG_TAG "dby_histen_fx"

#include <cutils/sockets.h>
#include <errno.h>
#include <hardware/audio_effect.h>
#include <log/log.h>
#include <string.h>
#include <sys/socket.h>
#include <sys/time.h>
#include <sys/uio.h>
#include <unistd.h>

#include <algorithm>
#include <atomic>
#include <new>

#include "HistenProtocol.h"

namespace {

// Histen needs about 3 ms, sometimes more than 11 ms. The shortest mixer period is 18 ms.
constexpr suseconds_t REPLY_TIMEOUT_US = 15000;
// Connect again if a reply is this late. To load the library the service needs about 50 ms.
constexpr uint32_t MAX_LATE_FRAMES = HISTEN_SAMPLE_RATE / 5;
// After an error, play without the effect for this long before the next try.
constexpr uint32_t RETRY_FRAMES = HISTEN_SAMPLE_RATE / 5;
// Same as in HistenHelper.java. The volume is the one of the music, in 1/100 dB.
constexpr int32_t PARAM_VOLUME = 0;
constexpr int32_t PARAM_HEADPHONE_MODE = 1;
constexpr int32_t PARAM_HEADPHONE_FIELD = 2;
constexpr int32_t HEADPHONE_MODE_HIFI = 2;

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
    const effect_interface_s* itfe;
    effect_config_t config;
    bool enabled;
    int32_t output;
    int fd;
    uint32_t retryFrames;
    // The service still has to answer an older message. lateFrames were played without it since then.
    bool late;
    uint32_t lateFrames;
    bool failed;
    std::atomic<float> volume;
    std::atomic<int32_t> mode;
    std::atomic<int32_t> field;
};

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
    ctx->late = false;
}

void fail(HistenContext* ctx, const char* what) {
    ALOGW_IF(!ctx->failed, "%s: %s, playing without Histen", what, strerror(errno));
    ctx->failed = true;
    disconnect(ctx);
    ctx->retryFrames = RETRY_FRAMES;
}

bool connect(HistenContext* ctx) {
    ctx->fd = socket_local_client(HISTEN_SOCKET, ANDROID_SOCKET_NAMESPACE_RESERVED, SOCK_SEQPACKET);
    if (ctx->fd < 0) {
        fail(ctx, "connect");
        return false;
    }
    const timeval timeout = {.tv_sec = 0, .tv_usec = REPLY_TIMEOUT_US};
    setsockopt(ctx->fd, SOL_SOCKET, SO_RCVTIMEO, &timeout, sizeof(timeout));
    setsockopt(ctx->fd, SOL_SOCKET, SO_SNDTIMEO, &timeout, sizeof(timeout));
    return true;
}

// Returns true if the service is ready for the next message. Never waits: as long as the service is
// busy, it gets no new samples and the audio goes on without the effect.
bool dropLateReply(HistenContext* ctx, uint32_t frames) {
    char byte;
    // SOCK_SEQPACKET: this removes the whole message
    const ssize_t size = recv(ctx->fd, &byte, sizeof(byte), MSG_DONTWAIT);
    if (size > 0) {
        ctx->late = false;
        return true;
    }
    if (size == 0) {
        errno = ECONNRESET;
    } else if (errno == EAGAIN || errno == EINTR) {
        ctx->lateFrames += frames;
        if (ctx->lateFrames < MAX_LATE_FRAMES) return false;
        errno = ETIMEDOUT;
    }
    // A late reply is in the log already, but this is worse
    ctx->failed = false;
    fail(ctx, "late reply");
    return false;
}

// Returns false if the samples must be played as they are.
bool processChunk(HistenContext* ctx, const float* in, float* out, uint32_t frames) {
    const ssize_t size = frames * HISTEN_FRAME_SIZE;

    if (ctx->retryFrames > 0) {
        ctx->retryFrames -= std::min(ctx->retryFrames, frames);
        return false;
    }
    if (ctx->fd < 0 && !connect(ctx)) return false;
    if (ctx->late && !dropLateReply(ctx, frames)) return false;
    HistenParams params = {ctx->volume, ctx->output, ctx->mode, ctx->field};
    iovec iov[] = {{&params, sizeof(params)},
                   {const_cast<float*>(in), static_cast<size_t>(size)}};
    const msghdr msg = {.msg_iov = iov, .msg_iovlen = 2};
    if (sendmsg(ctx->fd, &msg, MSG_NOSIGNAL) != size + static_cast<ssize_t>(sizeof(params))) {
        fail(ctx, "send");
        return false;
    }
    const ssize_t received = recv(ctx->fd, out, size, 0);
    if (received < 0 && (errno == EAGAIN || errno == EINTR)) {
        // Keep the connection, so that only these samples are played without the effect
        ALOGW_IF(!ctx->failed, "Late reply");
        ctx->failed = true;
        ctx->late = true;
        ctx->lateFrames = frames;
        return false;
    }
    if (received != size) {
        if (received >= 0) errno = ECONNRESET;
        fail(ctx, "receive");
        return false;
    }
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
            if (output == ctx->output) break;
            ctx->output = output;
            disconnect(ctx);
            break;
        }
        case EFFECT_CMD_SET_VOLUME:
        case EFFECT_CMD_SET_AUDIO_MODE:
            break;
        default:
            return -EINVAL;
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

    auto* ctx = new (std::nothrow) HistenContext{};
    if (ctx == nullptr) return -ENOMEM;
    ctx->itfe = &kInterface;
    ctx->fd = -1;
    ctx->field = 1;
    setDefaultConfig(ctx);
    *handle = reinterpret_cast<effect_handle_t>(ctx);
    return 0;
}

int32_t releaseEffect(effect_handle_t handle) {
    auto* ctx = reinterpret_cast<HistenContext*>(handle);
    if (ctx == nullptr) return -EINVAL;
    disconnect(ctx);
    delete ctx;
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
