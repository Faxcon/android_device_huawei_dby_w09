/*
 * Copyright (C) 2026 Faxcon
 *
 * SPDX-License-Identifier: Apache-2.0
 */

#pragma once

#include <stdint.h>

// One message holds the music volume in dB (float) and up to HISTEN_MAX_FRAMES stereo float frames at
// 48 kHz. The service answers each message with the same number of frames, without the volume. A new
// connection starts with a clean state.

#define HISTEN_SOCKET "dby_histen"

constexpr uint32_t HISTEN_CHANNELS = 2;
constexpr uint32_t HISTEN_SAMPLE_RATE = 48000;
constexpr uint32_t HISTEN_MAX_FRAMES = 2048;
constexpr uint32_t HISTEN_FRAME_SIZE = HISTEN_CHANNELS * sizeof(float);
