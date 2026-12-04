#pragma once

#include <atomic>
#include <cstddef>
#include <memory>
#include <mutex>
#include <utility>
#include <vector>
#include "irideswave/core/Types.h"

namespace irideswave {

/**
 * Control-thread deferred reclamation queue for shared_ptr snapshots read by the audio thread.
 *
 * Real-time safety invariant:
 *   When the control thread swaps out an old shared_ptr via retireSwap(), DeferredReclaimer holds
 *   a reference to the retired object. While the audio thread holds a snapshot copy, use_count() >= 2,
 *   so dropping the snapshot on the audio thread NEVER invokes the destructor or free()/delete.
 *   Destruction happens strictly on the control thread during retire() / collect() once use_count() == 1,
 *   and always outside the internal mutex lock.
 */
class DeferredReclaimer {
public:
    static DeferredReclaimer& instance() {
        static DeferredReclaimer inst;
        return inst;
    }

    DeferredReclaimer(const DeferredReclaimer&) = delete;
    DeferredReclaimer& operator=(const DeferredReclaimer&) = delete;

    IRIDES_CONTROL_THREAD void retire(std::shared_ptr<const void> obj) {
        std::vector<std::shared_ptr<const void>> toDestroy;
        {
            std::lock_guard<std::mutex> lock(mutex_);
            if (obj) {
                retired_.push_back(std::move(obj));
            }
            collectLocked(toDestroy);
        }
        // Destroy reclaimed objects outside mutex_ to avoid lock contention or re-entrant deadlock
        toDestroy.clear();
    }

    IRIDES_CONTROL_THREAD size_t collect() {
        std::vector<std::shared_ptr<const void>> toDestroy;
        {
            std::lock_guard<std::mutex> lock(mutex_);
            collectLocked(toDestroy);
        }
        const size_t reclaimed = toDestroy.size();
        toDestroy.clear();
        return reclaimed;
    }

    IRIDES_CONTROL_THREAD size_t pendingCount() const {
        std::lock_guard<std::mutex> lock(mutex_);
        return retired_.size();
    }

private:
    DeferredReclaimer() = default;

    void collectLocked(std::vector<std::shared_ptr<const void>>& toDestroy) {
        size_t writeIdx = 0;
        for (size_t i = 0; i < retired_.size(); ++i) {
            auto& entry = retired_[i];
            if (!entry || entry.use_count() <= 1) {
                if (entry) {
                    toDestroy.push_back(std::move(entry));
                }
            } else {
                if (writeIdx != i) {
                    retired_[writeIdx] = std::move(entry);
                }
                ++writeIdx;
            }
        }
        retired_.resize(writeIdx);
    }

    mutable std::mutex mutex_;
    std::vector<std::shared_ptr<const void>> retired_;
};

template <typename T>
IRIDES_CONTROL_THREAD inline void retireSwap(std::shared_ptr<T>& slot, std::shared_ptr<T> next) {
    auto old = std::atomic_exchange_explicit(&slot, std::move(next), std::memory_order_acq_rel);
    if (old) {
        DeferredReclaimer::instance().retire(std::move(old));
    } else {
        DeferredReclaimer::instance().collect();
    }
}

} // namespace irideswave
