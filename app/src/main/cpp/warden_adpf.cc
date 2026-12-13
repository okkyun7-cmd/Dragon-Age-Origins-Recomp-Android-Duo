#include "warden_adpf.h"

#include <dlfcn.h>
#include <sys/syscall.h>
#include <unistd.h>

#include <algorithm>
#include <atomic>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <mutex>
#include <string>
#include <vector>

#include "xenia/base/logging.h"

namespace warden::adpf {
namespace {

struct APerformanceHintManager;
struct APerformanceHintSession;

using GetManagerFn = APerformanceHintManager* (*)();
using CreateSessionFn = APerformanceHintSession* (*)(APerformanceHintManager*, const int32_t*,
                                                     size_t, int64_t);
using UpdateTargetFn = int (*)(APerformanceHintSession*, int64_t);
using ReportActualFn = int (*)(APerformanceHintSession*, int64_t);
using CloseSessionFn = void (*)(APerformanceHintSession*);

struct Api {
  bool loaded = false;
  bool available = false;
  GetManagerFn get_manager = nullptr;
  CreateSessionFn create_session = nullptr;
  UpdateTargetFn update_target = nullptr;
  ReportActualFn report_actual = nullptr;
  CloseSessionFn close_session = nullptr;
  APerformanceHintManager* manager = nullptr;
};

bool EnabledByOption() {
  static const bool enabled = [] {
    const char* dir = std::getenv("WARDEN_FILES_DIR");
    if (!dir) {
      return true;
    }
    if (FILE* file = std::fopen((std::string(dir) + "/adpf-boost").c_str(), "r")) {
      char word[16] = {};
      const bool off = std::fscanf(file, "%15s", word) == 1 && std::strcmp(word, "off") == 0;
      std::fclose(file);
      if (off) {
        XELOGI("ADPF: CPU boost off (files/adpf-boost)");
        return false;
      }
    }
    return true;
  }();
  return enabled;
}

Api& GetApi() {
  static Api api;
  if (!api.loaded) {
    api.loaded = true;
    void* lib = dlopen("libandroid.so", RTLD_NOW | RTLD_LOCAL);
    void* handle = lib ? lib : RTLD_DEFAULT;
    api.get_manager =
        reinterpret_cast<GetManagerFn>(dlsym(handle, "APerformanceHint_getManager"));
    api.create_session =
        reinterpret_cast<CreateSessionFn>(dlsym(handle, "APerformanceHint_createSession"));
    api.update_target = reinterpret_cast<UpdateTargetFn>(
        dlsym(handle, "APerformanceHint_updateTargetWorkDuration"));
    api.report_actual = reinterpret_cast<ReportActualFn>(
        dlsym(handle, "APerformanceHint_reportActualWorkDuration"));
    api.close_session =
        reinterpret_cast<CloseSessionFn>(dlsym(handle, "APerformanceHint_closeSession"));
    if (api.get_manager && api.create_session && api.update_target && api.report_actual &&
        api.close_session) {
      api.manager = api.get_manager();
      api.available = api.manager != nullptr;
    }
    XELOGI("ADPF: performance hint manager {}", api.available ? "available" : "unavailable");
  }
  return api;
}

std::mutex g_mutex;
std::vector<int32_t> g_tids;
bool g_dirty = false;
APerformanceHintSession* g_session = nullptr;
int64_t g_last_target_ns = 0;

}  // namespace

void RegisterCurrentThread() {
  if (!EnabledByOption()) {
    return;
  }
  const int32_t tid = int32_t(syscall(SYS_gettid));
  if (tid <= 0) {
    return;
  }
  std::lock_guard<std::mutex> lock(g_mutex);
  if (std::find(g_tids.begin(), g_tids.end(), tid) != g_tids.end()) {
    return;
  }
  if (g_tids.size() >= 6) {
    return;
  }
  g_tids.push_back(tid);
  g_dirty = true;
}

void ReportFrame(int64_t actual_duration_ns, int64_t target_duration_ns) {
  if (!EnabledByOption() || actual_duration_ns <= 0 || target_duration_ns <= 0) {
    return;
  }
  // Ignore pause/loading stalls so the hint session doesn't receive multi-second spikes.
  if (actual_duration_ns > 150'000'000LL) {
    return;
  }
  std::lock_guard<std::mutex> lock(g_mutex);
  if (g_tids.empty()) {
    return;
  }
  Api& api = GetApi();
  if (!api.available) {
    return;
  }
  if (g_dirty || !g_session) {
    if (g_session) {
      api.close_session(g_session);
      g_session = nullptr;
    }
    // A thread that has exited would make the new session fail; drop it.
    g_tids.erase(std::remove_if(g_tids.begin(), g_tids.end(),
                                [](int32_t tid) {
                                  const std::string task =
                                      "/proc/self/task/" + std::to_string(tid);
                                  return access(task.c_str(), F_OK) != 0;
                                }),
                 g_tids.end());
    if (g_tids.empty()) {
      return;
    }
    g_session = api.create_session(api.manager, g_tids.data(), g_tids.size(), target_duration_ns);
    g_last_target_ns = target_duration_ns;
    g_dirty = false;
    if (g_session) {
      XELOGI("ADPF: hint session active for {} threads (target {:.1f} ms)", g_tids.size(),
             double(target_duration_ns) / 1e6);
    } else {
      return;
    }
  }
  if (target_duration_ns != g_last_target_ns) {
    api.update_target(g_session, target_duration_ns);
    g_last_target_ns = target_duration_ns;
  }
  api.report_actual(g_session, actual_duration_ns);
}

void Shutdown() {
  std::lock_guard<std::mutex> lock(g_mutex);
  if (g_session) {
    Api& api = GetApi();
    if (api.close_session) {
      api.close_session(g_session);
    }
    g_session = nullptr;
  }
  // Keep g_tids (see the header): the next ReportFrame reopens the session for them.
  g_dirty = true;
  g_last_target_ns = 0;
}

}  // namespace warden::adpf
