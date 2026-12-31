#include "shrink.h"

#include <algorithm>
#include <cstdint>
#include <cstdio>
#include <cstring>
#include <memory>
#include <mutex>
#include <vector>

#include "bc7enc.h"
#define BCDEC_STATIC
#define BCDEC_IMPLEMENTATION
#include "bcdec.h"

namespace {
constexpr uint32_t kMagic = 0x20534444, kDx10 = 0x30315844, kDxt1 = 0x31545844, kDxt5 = 0x35545844;
constexpr uint32_t kRgba8 = 28, kBc1 = 71, kBc3 = 77, kBc7 = 98;

struct Close {
    void operator()(FILE* file) const { if (file) fclose(file); }
};
using File = std::unique_ptr<FILE, Close>;
using Bytes = std::vector<uint8_t>;

uint32_t get(const uint8_t* data, size_t at) {
    uint32_t value;
    std::memcpy(&value, data + at, 4);
    return value;
}

void encode(const Bytes& pixels, uint32_t width, uint32_t height, Bytes& output) {
    static std::once_flag once;
    std::call_once(once, bc7enc_compress_block_init);
    bc7enc_compress_block_params params;
    bc7enc_compress_block_params_init(&params);
    params.m_max_partitions = 4;
    params.m_uber_level = 0;
    output.resize(size_t((width + 3) / 4) * ((height + 3) / 4) * 16);
    uint8_t* target = output.data();
    for (uint32_t y = 0; y < height; y += 4)
        for (uint32_t x = 0; x < width; x += 4, target += 16) {
            uint8_t block[64];
            for (uint32_t row = 0; row < 4; ++row)
                for (uint32_t column = 0; column < 4; ++column)
                    std::memcpy(block + (row * 4 + column) * 4,
                        &pixels[(size_t(std::min(y + row, height - 1)) * width + std::min(x + column, width - 1)) * 4], 4);
            bc7enc_compress_block(target, block, &params);
        }
}

Bytes half(const Bytes& source, uint32_t width, uint32_t height) {
    const uint32_t w = std::max(1u, width / 2), h = std::max(1u, height / 2);
    Bytes result(size_t(w) * h * 4);
    for (uint32_t y = 0; y < h; ++y)
        for (uint32_t x = 0; x < w; ++x) {
            uint32_t sum[4] = {};
            for (int i = 0; i < 4; ++i) {
                const uint8_t* pixel = &source[(size_t(std::min(y * 2 + i / 2, height - 1)) * width + std::min(x * 2 + i % 2, width - 1)) * 4];
                for (int c = 0; c < 3; ++c) sum[c] += pixel[c] * (pixel[3] + 1);
                sum[3] += pixel[3];
            }
            uint8_t* pixel = &result[(size_t(y) * w + x) * 4];
            for (int c = 0; c < 3; ++c) pixel[c] = uint8_t(std::min(255u, (sum[c] + sum[3] / 2 + 2) / (sum[3] + 4)));
            pixel[3] = uint8_t((sum[3] + 2) / 4);
        }
    return result;
}
}

int shrink_texture(const char* input, const char* output, int limit) {
    File source(fopen(input, "rb"));
    uint8_t header[148] = {};
    if (!source || fread(header, 1, 128, source.get()) != 128 || get(header, 0) != kMagic) return -1;
    uint32_t format = 0;
    const uint32_t code = get(header, 84);
    if (code == kDx10) {
        if (fread(header + 128, 1, 20, source.get()) != 20) return -1;
        format = get(header, 128);
    } else if (code == kDxt1) format = kBc1;
    else if (code == kDxt5) format = kBc3;
    if (format != kBc1 && format != kBc3 && format != kBc7) return 0;
    const uint32_t height = get(header, 12), width = get(header, 16), mips = get(header, 28);
    if (!width || !height || width > 32768 || height > 32768) return -1;
    uint32_t factor = 1;
    while (std::max(width, height) / factor > uint32_t(limit) && std::min(width, height) / (factor * 2) >= 1) factor *= 2;
    if (factor == 1) return 0;

    const uint32_t w = width / factor, h = height / factor, blocks = (width + 3) / 4, stride = blocks * 4;
    const size_t blockSize = format == kBc1 ? 8 : 16;
    Bytes packed(blocks * blockSize), lines(size_t(stride) * 16), pixels(size_t(w) * h * 4);
    std::vector<uint64_t> sums(size_t(w) * 4);
    for (uint32_t y = 0; y < height; y += 4) {
        if (fread(packed.data(), 1, packed.size(), source.get()) != packed.size()) return -1;
        for (uint32_t x = 0; x < blocks; ++x) {
            const uint8_t* block = &packed[x * blockSize];
            uint8_t* target = &lines[size_t(x) * 16];
            if (format == kBc1) bcdec_bc1(block, target, int(stride * 4));
            else if (format == kBc3) bcdec_bc3(block, target, int(stride * 4));
            else bcdec_bc7(block, target, int(stride * 4));
        }
        for (uint32_t line = y; line < std::min(y + 4, height); ++line) {
            const uint32_t row = line / factor;
            if (row >= h) break;
            const uint8_t* pixel = &lines[size_t(line - y) * stride * 4];
            for (uint32_t x = 0; x < w; ++x) {
                uint64_t* sum = &sums[size_t(x) * 4];
                for (uint32_t i = 0; i < factor; ++i, pixel += 4) {
                    const uint32_t weight = pixel[3] + 1u;
                    sum[0] += pixel[0] * weight;
                    sum[1] += pixel[1] * weight;
                    sum[2] += pixel[2] * weight;
                    sum[3] += pixel[3];
                }
            }
            if (line % factor != factor - 1) continue;
            const uint64_t count = uint64_t(factor) * factor;
            uint8_t* target = &pixels[size_t(row) * w * 4];
            for (uint32_t x = 0; x < w; ++x, target += 4) {
                const uint64_t* sum = &sums[size_t(x) * 4];
                const uint64_t weight = sum[3] + count;
                for (int c = 0; c < 3; ++c) target[c] = uint8_t((sum[c] + weight / 2) / weight);
                target[3] = uint8_t((sum[3] + count / 2) / count);
            }
            std::fill(sums.begin(), sums.end(), 0);
        }
    }
    source.reset();

    const bool aligned = w % 4 == 0 && h % 4 == 0;
    uint32_t levels = 1;
    if (mips > 1) while ((std::max(w, h) >> levels) > 0) ++levels;
    uint8_t result[148] = {};
    const auto put = [&](size_t at, uint32_t value) { std::memcpy(result + at, &value, 4); };
    put(0, kMagic);
    put(4, 124);
    put(8, 0x1 | 0x2 | 0x4 | 0x1000 | (aligned ? 0x80000 : 0x8) | (levels > 1 ? 0x20000 : 0));
    put(12, h);
    put(16, w);
    put(20, aligned ? w * h : w * 4);
    put(28, levels);
    put(76, 32);
    put(80, 0x4);
    put(84, kDx10);
    put(108, 0x1000 | (levels > 1 ? 0x400008 : 0));
    put(128, aligned ? kBc7 : kRgba8);
    put(132, 3);
    put(140, 1);
    File target(fopen(output, "wb"));
    if (!target || fwrite(result, 1, 148, target.get()) != 148) return -1;
    Bytes compressed;
    uint32_t levelWidth = w, levelHeight = h;
    for (uint32_t level = 0; level < levels; ++level) {
        if (aligned) encode(pixels, levelWidth, levelHeight, compressed);
        const Bytes& data = aligned ? compressed : pixels;
        if (fwrite(data.data(), 1, data.size(), target.get()) != data.size()) return -1;
        if (level + 1 == levels) break;
        pixels = half(pixels, levelWidth, levelHeight);
        levelWidth = std::max(1u, levelWidth / 2);
        levelHeight = std::max(1u, levelHeight / 2);
    }
    return fclose(target.release()) == 0 ? 1 : -1;
}
