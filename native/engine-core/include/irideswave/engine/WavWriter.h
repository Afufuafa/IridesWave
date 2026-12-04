#pragma once

#include <algorithm>
#include <cstdint>
#include <fstream>
#include <string>
#include <vector>

namespace irideswave {

/**
 * Simple zero-dependency 16-bit PCM stereo WAV writer for offline bouncing & verification tests.
 */
class WavWriter {
public:
    static bool writeStereo16(const std::string& path,
                              const float* interleavedStereo,
                              int32_t numFrames,
                              int32_t sampleRate) {
        std::ofstream out(path, std::ios::binary);
        if (!out.is_open()) return false;

        const uint16_t numChannels = 2;
        const uint16_t bitsPerSample = 16;
        const uint32_t byteRate = static_cast<uint32_t>(sampleRate) * numChannels * (bitsPerSample / 8);
        const uint16_t blockAlign = numChannels * (bitsPerSample / 8);
        const uint32_t dataSize = static_cast<uint32_t>(numFrames) * blockAlign;
        const uint32_t riffSize = 36 + dataSize;

        auto writeU16 = [&](uint16_t v) { out.write(reinterpret_cast<const char*>(&v), 2); };
        auto writeU32 = [&](uint32_t v) { out.write(reinterpret_cast<const char*>(&v), 4); };

        out.write("RIFF", 4);
        writeU32(riffSize);
        out.write("WAVE", 4);

        out.write("fmt ", 4);
        writeU32(16);
        writeU16(1); // PCM
        writeU16(numChannels);
        writeU32(static_cast<uint32_t>(sampleRate));
        writeU32(byteRate);
        writeU16(blockAlign);
        writeU16(bitsPerSample);

        out.write("data", 4);
        writeU32(dataSize);

        std::vector<int16_t> pcm(static_cast<size_t>(numFrames) * 2);
        for (int32_t i = 0; i < numFrames * 2; ++i) {
            const float s = std::clamp(interleavedStereo[i], -1.0f, 1.0f);
            pcm[static_cast<size_t>(i)] = static_cast<int16_t>(s * 32767.0f);
        }
        out.write(reinterpret_cast<const char*>(pcm.data()), static_cast<std::streamsize>(dataSize));
        return out.good();
    }
};

} // namespace irideswave
