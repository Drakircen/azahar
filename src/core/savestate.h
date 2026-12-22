// Copyright 2020-2026 Citra Emulator Project / Azahar Emulator Project
// Licensed under GPLv2 or any later version
// Refer to the misc/licenses/gplv2.txt file included.

#pragma once

#include <string>
#include <vector>
#include "common/common_types.h"

namespace Core {

struct SaveStateInfo {
    u32 slot;
    u64 time;
    enum class ValidationStatus {
        OK,
        RevisionMismatch,
        BuildMismatch,
    } status;
    std::string build_name;
    std::string build_version;
};

constexpr u32 SaveStateSlotCount = 11; // Maximum count of savestate slots

// Hidden slots, used by the Android frontend to continue where a game was left
constexpr u32 SnapshotSlot = 99;
constexpr u32 SnapshotRestoreSlot = 98;

std::vector<SaveStateInfo> ListSaveStates(u64 program_id, u64 movie_id);

SaveStateInfo GetSaveStateInfo(u64 program_id, u64 movie_id, u32 slot);

/// Moves a state to another slot, replacing the state there. Returns false if there was none.
bool MoveSaveState(u64 program_id, u64 movie_id, u32 from, u32 to);

void DeleteSaveState(u64 program_id, u64 movie_id, u32 slot);

} // namespace Core
