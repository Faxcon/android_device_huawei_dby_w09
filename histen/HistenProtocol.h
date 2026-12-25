/*
 * Copyright (C) 2026 Faxcon
 *
 * SPDX-License-Identifier: Apache-2.0
 */

#pragma once

#include <stdint.h>

// One message holds HistenParams and up to HISTEN_MAX_FRAMES stereo float frames at 48 kHz. The service
// answers each message with the same number of frames, without the parameters. A new connection starts
// with a clean state. The output does not change during a connection.

#define HISTEN_SOCKET "dby_histen"

// The values are the ones of Huawei's library.
constexpr int32_t HISTEN_OUTPUT_NONE = 0;
constexpr int32_t HISTEN_OUTPUT_SPEAKER = 1;
constexpr int32_t HISTEN_OUTPUT_HEADPHONES = 2;

struct HistenParams {
    float volumeDb;
    int32_t output;
    // Only for headphones. Mode: 0 automatic, 1 3D, 3 standard (2 is Hi-Fi: not processed).
    // Sound field of the 3D mode: 1 near, 2 front, 3 wide, 4 grand.
    int32_t mode;
    int32_t field;
};

constexpr uint32_t HISTEN_CHANNELS = 2;
constexpr uint32_t HISTEN_SAMPLE_RATE = 48000;
constexpr uint32_t HISTEN_MAX_FRAMES = 2048;
constexpr uint32_t HISTEN_FRAME_SIZE = HISTEN_CHANNELS * sizeof(float);
