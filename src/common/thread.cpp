// Copyright 2013 Dolphin Emulator Project / 2014 Citra Emulator Project
// Licensed under GPLv2 or any later version
// Refer to the misc/licenses/gplv2.txt file included.

#include <algorithm>
#include <fstream>
#include <string>
#include <fmt/format.h>

#include "common/error.h"
#include "common/logging/log.h"
#include "common/thread.h"
#ifdef __APPLE__
#include <mach/mach.h>
#elif defined(_WIN32)
#include <windows.h>
#include "common/string_util.h"
#else
#if defined(__Bitrig__) || defined(__DragonFly__) || defined(__FreeBSD__) || defined(__OpenBSD__)
#include <pthread_np.h>
#else
#include <pthread.h>
#endif
#include <sched.h>
#endif
#ifndef _WIN32
#include <unistd.h>
#endif
#ifdef __linux__
#include <sys/resource.h>
#include <sys/syscall.h>
#endif

#ifdef __FreeBSD__
#define cpu_set_t cpuset_t
#endif

namespace Common {

#ifdef _WIN32

void SetCurrentThreadPriority(ThreadPriority new_priority) {
    auto handle = GetCurrentThread();
    int windows_priority = 0;
    switch (new_priority) {
    case ThreadPriority::Low:
        windows_priority = THREAD_PRIORITY_BELOW_NORMAL;
        break;
    case ThreadPriority::Normal:
        windows_priority = THREAD_PRIORITY_NORMAL;
        break;
    case ThreadPriority::High:
        windows_priority = THREAD_PRIORITY_ABOVE_NORMAL;
        break;
    case ThreadPriority::VeryHigh:
        windows_priority = THREAD_PRIORITY_HIGHEST;
        break;
    case ThreadPriority::Critical:
        windows_priority = THREAD_PRIORITY_TIME_CRITICAL;
        break;
    default:
        windows_priority = THREAD_PRIORITY_NORMAL;
        break;
    }
    SetThreadPriority(handle, windows_priority);
}

#else

void SetCurrentThreadPriority(ThreadPriority new_priority) {
    pthread_t this_thread = pthread_self();

    const auto scheduling_type = SCHED_OTHER;
    s32 max_prio = sched_get_priority_max(scheduling_type);
    s32 min_prio = sched_get_priority_min(scheduling_type);
    u32 level = std::max(static_cast<u32>(new_priority) + 1, 4U);

    struct sched_param params;
    if (max_prio > min_prio) {
        params.sched_priority = min_prio + ((max_prio - min_prio) * level) / 4;
    } else {
        params.sched_priority = min_prio - ((min_prio - max_prio) * level) / 4;
    }

    pthread_setschedparam(this_thread, scheduling_type, &params);
}

#endif

#ifdef _MSC_VER

// Sets the debugger-visible name of the current thread.
void SetCurrentThreadName(const char* name) {
    SetThreadDescription(GetCurrentThread(), UTF8ToUTF16W(name).data());
}

#else // !MSVC_VER, so must be POSIX threads

// MinGW with the POSIX threading model does not support pthread_setname_np
#if !defined(_WIN32) || defined(_MSC_VER)
void SetCurrentThreadName(const char* name) {
#ifdef __APPLE__
    pthread_setname_np(name);
#elif defined(__Bitrig__) || defined(__DragonFly__) || defined(__FreeBSD__) || defined(__OpenBSD__)
    pthread_set_name_np(pthread_self(), name);
#elif defined(__NetBSD__)
    pthread_setname_np(pthread_self(), "%s", (void*)name);
#elif defined(__linux__)
    // Linux limits thread names to 15 characters and will outright reject any
    // attempt to set a longer name with ERANGE.
    std::string truncated(name, std::min(strlen(name), static_cast<std::size_t>(15)));
    if (int e = pthread_setname_np(pthread_self(), truncated.c_str())) {
        errno = e;
        LOG_ERROR(Common, "Failed to set thread name to '{}': {}", truncated, GetLastErrorMsg());
    }
#else
    pthread_setname_np(pthread_self(), name);
#endif
}
#endif

#if defined(_WIN32)
void SetCurrentThreadName(const char*) {
    // Do Nothing on MingW
}
#endif

#endif

#ifdef __linux__

namespace {

std::mutex frame_thread_mutex;
std::vector<s32> frame_threads;
std::atomic<u32> frame_thread_generation{};

s32 GetCurrentThreadId() {
    return static_cast<s32>(syscall(SYS_gettid));
}

} // Anonymous namespace

void MakeCurrentThreadBackground() {
    // On Linux the priority of a single thread is its nice value.
    constexpr int background_nice = 10;
    if (setpriority(PRIO_PROCESS, static_cast<id_t>(GetCurrentThreadId()), background_nice) != 0) {
        LOG_WARNING(Common, "Failed to lower the thread priority: {}", GetLastErrorMsg());
    }

    // The affinity is inherited from the thread that created this one.
    cpu_set_t cpus;
    CPU_ZERO(&cpus);
    for (long cpu = 0; cpu < std::min<long>(sysconf(_SC_NPROCESSORS_CONF), CPU_SETSIZE); ++cpu) {
        CPU_SET(cpu, &cpus);
    }
    sched_setaffinity(0, sizeof(cpus), &cpus);
}

FrameThreadScope::FrameThreadScope() {
    std::scoped_lock lock{frame_thread_mutex};
    frame_threads.push_back(GetCurrentThreadId());
    ++frame_thread_generation;
}

FrameThreadScope::~FrameThreadScope() {
    std::scoped_lock lock{frame_thread_mutex};
    const auto it = std::find(frame_threads.begin(), frame_threads.end(), GetCurrentThreadId());
    if (it != frame_threads.end()) {
        frame_threads.erase(it);
    }
    ++frame_thread_generation;
}

std::vector<s32> GetFrameThreadIds() {
    std::scoped_lock lock{frame_thread_mutex};
    return frame_threads;
}

u32 GetFrameThreadGeneration() {
    return frame_thread_generation;
}

void MoveFrameThreadsToFastCpus() {
    const long cpu_count = std::min<long>(sysconf(_SC_NPROCESSORS_CONF), CPU_SETSIZE);
    std::vector<long> frequencies;
    for (long cpu = 0; cpu < cpu_count; ++cpu) {
        std::ifstream file{
            fmt::format("/sys/devices/system/cpu/cpu{}/cpufreq/cpuinfo_max_freq", cpu)};
        long frequency{};
        if (!(file >> frequency)) {
            LOG_WARNING(Common, "Could not read the maximum frequency of CPU {}", cpu);
            return;
        }
        frequencies.push_back(frequency);
    }
    if (frequencies.empty()) {
        return;
    }

    cpu_set_t cpus;
    CPU_ZERO(&cpus);
    const long slowest = *std::min_element(frequencies.begin(), frequencies.end());
    for (std::size_t cpu = 0; cpu < frequencies.size(); ++cpu) {
        if (frequencies[cpu] > slowest) {
            CPU_SET(cpu, &cpus);
        }
    }
    if (CPU_COUNT(&cpus) == 0) {
        return; // All the same
    }

    for (const s32 thread : GetFrameThreadIds()) {
        if (sched_setaffinity(thread, sizeof(cpus), &cpus) != 0) {
            LOG_WARNING(Common, "Failed to move a thread to the fast CPUs: {}", GetLastErrorMsg());
        }
    }
    LOG_INFO(Common, "Moved the frame threads to {} fast CPUs", CPU_COUNT(&cpus));
}

#else

void MakeCurrentThreadBackground() {
#ifdef _WIN32
    SetCurrentThreadPriority(ThreadPriority::Low);
#endif
}

FrameThreadScope::FrameThreadScope() = default;
FrameThreadScope::~FrameThreadScope() = default;

std::vector<s32> GetFrameThreadIds() {
    return {};
}

u32 GetFrameThreadGeneration() {
    return 0;
}

void MoveFrameThreadsToFastCpus() {}

#endif

} // namespace Common
