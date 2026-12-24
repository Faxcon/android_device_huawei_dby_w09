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
#include <unistd.h>

#include <algorithm>
#include <new>

#include "HistenProtocol.h"

namespace {

// Longer than Histen needs and shorter than the shortest mixer period (18 ms).
constexpr suseconds_t REPLY_TIMEOUT_US = 10000;
// After an error, play without the effect for this long before the next try.
constexpr uint32_t RETRY_FRAMES = 2 * HISTEN_SAMPLE_RATE;

const effect_descriptor_t kDescriptor = {
        // f7a4ee1c-3f0b-4c1e-9a55-6d1b6b0f7a01
        .type = {0xf7a4ee1c, 0x3f0b, 0x4c1e, 0x9a55, {0x6d, 0x1b, 0x6b, 0x0f, 0x7a, 0x01}},
        // 2b9d6e52-7c84-4d0e-8f3a-51c0d7e4b902
        .uuid = {0x2b9d6e52, 0x7c84, 0x4d0e, 0x8f3a, {0x51, 0xc0, 0xd7, 0xe4, 0xb9, 0x02}},
        .apiVersion = EFFECT_CONTROL_API_VERSION,
        .flags = EFFECT_FLAG_TYPE_INSERT | EFFECT_FLAG_INSERT_LAST | EFFECT_FLAG_DEVICE_IND,
        .cpuLoad = 50,
        .memoryUsage = 32,
        .name = "Histen (speaker)",
        .implementor = "Faxcon",
};

struct HistenContext {
    const effect_interface_s* itfe;
    effect_config_t config;
    bool enabled;
    bool speaker;
    int fd;
    uint32_t retryFrames;
};

void disconnect(HistenContext* ctx) {
    if (ctx->fd >= 0) close(ctx->fd);
    ctx->fd = -1;
}

void fail(HistenContext* ctx, const char* what) {
    ALOGW("%s: %s, playing without Histen", what, strerror(errno));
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

// Returns false if the samples must be played as they are.
bool processChunk(HistenContext* ctx, const float* in, float* out, uint32_t frames) {
    const ssize_t size = frames * HISTEN_FRAME_SIZE;

    if (ctx->retryFrames > 0) {
        ctx->retryFrames -= std::min(ctx->retryFrames, frames);
        return false;
    }
    if (ctx->fd < 0 && !connect(ctx)) return false;
    if (send(ctx->fd, in, size, MSG_NOSIGNAL) != size) {
        fail(ctx, "send");
        return false;
    }
    if (recv(ctx->fd, out, size, 0) != size) {
        fail(ctx, "receive");
        return false;
    }
    return true;
}

int32_t effectProcess(effect_handle_t self, audio_buffer_t* in, audio_buffer_t* out) {
    auto* ctx = reinterpret_cast<HistenContext*>(self);
    if (ctx == nullptr || in == nullptr || in->raw == nullptr || out == nullptr ||
        out->raw == nullptr || in->frameCount != out->frameCount || in->frameCount == 0) {
        return -EINVAL;
    }
    if (!ctx->enabled) return -ENODATA;

    const bool accumulate = ctx->config.outputCfg.accessMode == EFFECT_BUFFER_ACCESS_ACCUMULATE;
    float chunk[HISTEN_MAX_FRAMES * HISTEN_CHANNELS];
    for (uint32_t done = 0; done < in->frameCount;) {
        const uint32_t frames =
                std::min<uint32_t>(in->frameCount - done, HISTEN_MAX_FRAMES);
        const uint32_t samples = frames * HISTEN_CHANNELS;
        const float* src = in->f32 + done * HISTEN_CHANNELS;
        float* dst = out->f32 + done * HISTEN_CHANNELS;

        if (ctx->speaker && processChunk(ctx, src, chunk, frames)) src = chunk;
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
        case EFFECT_CMD_SET_DEVICE:
            if (cmdData == nullptr || cmdSize != sizeof(uint32_t)) return -EINVAL;
            ctx->speaker = *static_cast<const uint32_t*>(cmdData) == AUDIO_DEVICE_OUT_SPEAKER;
            disconnect(ctx);
            break;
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
