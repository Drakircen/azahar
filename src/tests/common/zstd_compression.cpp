// Copyright 2026 Citra Emulator Project / Azahar Emulator Project
// Licensed under GPLv3 or any later version
// Refer to the LICENSE.txt file included.

#include <algorithm>
#include <istream>
#include <ostream>
#include <random>
#include <vector>
#include <catch2/catch_test_macros.hpp>
#include "common/common_types.h"
#include "common/zstd_compression.h"

namespace {

/// Half random and half zeroes, like the memory of a game.
std::vector<u8> MakeData(std::size_t size) {
    std::mt19937 random{1234};
    std::vector<u8> data(size);
    for (std::size_t i = 0; i < size / 2; ++i) {
        data[i] = static_cast<u8>(random());
    }
    return data;
}

} // Anonymous namespace

TEST_CASE("ZstdOutputStreambuf[common]", "[common]") {
    using namespace Common::Compression;

    std::vector<u8> compressed;
    const auto store = [&compressed](std::span<const u8> piece) {
        compressed.insert(compressed.end(), piece.begin(), piece.end());
        return true;
    };

    SECTION("What is written can be read again") {
        // Around the size of the internal buffer, and larger than it
        for (const std::size_t size : {0, 1, (1 << 20) - 1, 1 << 20, (1 << 20) + 1, 5'000'000}) {
            compressed.clear();
            const auto data = MakeData(size);
            ZstdOutputStreambuf output{store, 1};
            {
                std::ostream stream{&output};
                // Mix single bytes with large blocks
                std::size_t position = 0;
                for (; position < std::min<std::size_t>(size, 100); ++position) {
                    stream.put(static_cast<char>(data[position]));
                }
                stream.write(reinterpret_cast<const char*>(data.data() + position),
                             static_cast<std::streamsize>(size - position));
                REQUIRE(stream.good());
            }
            REQUIRE(output.Finish());

            ZstdInputStreambuf input{compressed};
            std::istream stream{&input};
            std::vector<u8> result(size);
            stream.read(reinterpret_cast<char*>(result.data()), static_cast<std::streamsize>(size));
            REQUIRE(stream.gcount() == static_cast<std::streamsize>(size));
            REQUIRE(result == data);
            REQUIRE(stream.get() == std::istream::traits_type::eof());
        }
    }

    SECTION("Failing to store the data is reported") {
        ZstdOutputStreambuf output{[](std::span<const u8>) { return false; }, 1};
        const auto data = MakeData(5'000'000);
        std::ostream stream{&output};
        stream.write(reinterpret_cast<const char*>(data.data()),
                     static_cast<std::streamsize>(data.size()));
        REQUIRE(!stream.good());
        REQUIRE(!output.Finish());
    }
}
