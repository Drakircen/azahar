// Copyright 2020-2026 Citra Emulator Project / Azahar Emulator Project
// Licensed under GPLv3 or any later version
// Refer to the LICENSE.txt file included.

// Copyright 2019 yuzu Emulator Project
// Licensed under GPLv2 or any later version
// Refer to the misc/licenses/gplv2.txt file included.

#pragma once

#include <functional>
#include <memory>
#include <span>
#include <streambuf>
#include <unordered_map>
#include <vector>

#include <boost/serialization/array.hpp>
#include <boost/serialization/unordered_map.hpp>
#include "common/archives.h"
#include "common/common_types.h"

namespace Common::Compression {

/**
 * Compresses a source memory region with Zstandard and returns the compressed data in a vector.
 *
 * @param source the uncompressed source memory region.
 * @param compression_level the used compression level. Should be between 1 and 22.
 *
 * @return the compressed data.
 */
[[nodiscard]] std::vector<u8> CompressDataZSTD(std::span<const u8> source, s32 compression_level);

/**
 * Compresses a source memory region with Zstandard with the default compression level and returns
 * the compressed data in a vector.
 *
 * @param source the uncompressed source memory region.
 *
 * @return the compressed data.
 */
[[nodiscard]] std::vector<u8> CompressDataZSTDDefault(std::span<const u8> source);

/**
 * Gets the decompressed size of the specified Zstandard compressed memory region.
 *
 * @param compressed the compressed source memory region.
 *
 * @return the size of the decompressed data.
 */
[[nodiscard]] std::size_t GetDecompressedSize(std::span<const u8> compressed);

/**
 * Decompresses a source memory region with Zstandard and returns the uncompressed data in a vector.
 *
 * @param compressed the compressed source memory region.
 *
 * @return the decompressed data.
 */
[[nodiscard]] std::vector<u8> DecompressDataZSTD(std::span<const u8> compressed);

/**
 * Stream buffer that decompresses ZSTD data in fixed-size blocks on demand, avoiding
 * holding the entire decompressed buffer in memory. Supports seeking within the
 * current block and a small trailing window from the previous block.
 */
class ZstdInputStreambuf final : public std::streambuf {
public:
    explicit ZstdInputStreambuf(std::span<const u8> compressed);
    ~ZstdInputStreambuf() override;

    ZstdInputStreambuf(const ZstdInputStreambuf&) = delete;
    ZstdInputStreambuf& operator=(const ZstdInputStreambuf&) = delete;

protected:
    int_type underflow() override;
    pos_type seekoff(off_type offset, std::ios_base::seekdir direction,
                     std::ios_base::openmode which) override;
    pos_type seekpos(pos_type position, std::ios_base::openmode which) override;

private:
    static constexpr std::size_t block_size = 1 << 20;
    static constexpr std::size_t kept_size = 64;

    struct Stream;
    std::unique_ptr<Stream> stream;
    std::span<const u8> input;
    std::size_t input_position = 0;
    std::vector<char> buffer;
    /// Byte offset of buffer[0] in the decompressed stream.
    std::size_t buffer_position = 0;
};

/**
 * Stream buffer that compresses everything written to it into a single ZSTD frame and hands the
 * compressed data over in small pieces, avoiding holding either in memory as a whole.
 */
class ZstdOutputStreambuf final : public std::streambuf {
public:
    /// Receives compressed data, returns false if it could not be stored.
    using Sink = std::function<bool(std::span<const u8>)>;

    explicit ZstdOutputStreambuf(Sink sink, s32 compression_level);
    ~ZstdOutputStreambuf() override;

    ZstdOutputStreambuf(const ZstdOutputStreambuf&) = delete;
    ZstdOutputStreambuf& operator=(const ZstdOutputStreambuf&) = delete;

    /// Writes the end of the frame. The data is incomplete unless this gets called and succeeds.
    [[nodiscard]] bool Finish();

protected:
    int_type overflow(int_type character) override;

private:
    static constexpr std::size_t block_size = 1 << 20;

    /// Compresses the buffered data.
    bool Compress(bool is_last);

    struct Stream;
    std::unique_ptr<Stream> stream;
    Sink sink;
    std::vector<char> buffer;
    std::vector<u8> output;
    bool failed = false;
};

} // namespace Common::Compression

namespace FileUtil {

using ProgressCallback = void(std::size_t, std::size_t);

bool CompressZ3DSFile(const std::string& src_file, const std::string& dst_file,
                      const std::array<u8, 4>& underlying_magic, size_t frame_size,
                      std::function<ProgressCallback>&& update_callback = nullptr,
                      std::unordered_map<std::string, std::vector<u8>> metadata = {});

bool DeCompressZ3DSFile(const std::string& src_file, const std::string& dst_file,
                        std::function<ProgressCallback>&& update_callback = nullptr);

} // namespace FileUtil