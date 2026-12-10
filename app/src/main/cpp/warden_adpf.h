// Android ADPF (APerformanceHintManager) CPU frequency boost for hot game threads.
#ifndef WARDEN_ADPF_H_
#define WARDEN_ADPF_H_

#include <cstdint>

namespace warden::adpf {

// Registers the calling thread (e.g. Eclipse::Update, DragonAge::Render, GPU Commands)
// to be boosted by the Android Performance Hint Session. Safe to call from any thread.
void RegisterCurrentThread();

// Reports a completed guest frame duration (ns) against the target frame period (ns).
void ReportFrame(int64_t actual_duration_ns, int64_t target_duration_ns);

// Closes the active hint session (e.g. on shutdown).
void Shutdown();

}  // namespace warden::adpf

#endif  // WARDEN_ADPF_H_
