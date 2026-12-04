#pragma once

#include <atomic>
#include <cstddef>
#include <type_traits>

namespace irideswave {

/**
 * Wait-free Single-Producer Single-Consumer (SPSC) lock-free ring buffer.
 * Used for Control/UI -> Audio commands and Audio -> UI telemetry.
 * Capacity MUST be a power of two.
 */
template <typename T, size_t Capacity>
class LockFreeRingBuffer {
    static_assert((Capacity & (Capacity - 1)) == 0 && Capacity >= 2,
                  "LockFreeRingBuffer Capacity must be a power of two >= 2");
    static_assert(std::is_trivially_copyable<T>::value,
                  "LockFreeRingBuffer elements must be trivially copyable for RT-safety");

public:
    LockFreeRingBuffer() = default;

    bool push(const T& item) noexcept {
        const size_t head = head_.load(std::memory_order_relaxed) & kMask;
        const size_t next = (head + 1) & kMask;
        if (next == (tail_.load(std::memory_order_acquire) & kMask)) {
            return false; // Full
        }
        buffer_[head] = item;
        head_.store(next, std::memory_order_release);
        return true;
    }

    bool pop(T& outItem) noexcept {
        const size_t tail = tail_.load(std::memory_order_relaxed) & kMask;
        if (tail == (head_.load(std::memory_order_acquire) & kMask)) {
            return false; // Empty
        }
        outItem = buffer_[tail];
        tail_.store((tail + 1) & kMask, std::memory_order_release);
        return true;
    }

    bool empty() const noexcept {
        return head_.load(std::memory_order_acquire) ==
               tail_.load(std::memory_order_acquire);
    }

    size_t sizeApprox() const noexcept {
        const size_t h = head_.load(std::memory_order_acquire);
        const size_t t = tail_.load(std::memory_order_acquire);
        return (h - t) & kMask;
    }

    void clear() noexcept {
        tail_.store(head_.load(std::memory_order_acquire), std::memory_order_release);
    }

private:
    static constexpr size_t kMask = Capacity - 1;

    alignas(64) std::atomic<size_t> head_{0};
    alignas(64) std::atomic<size_t> tail_{0};
    T buffer_[Capacity]{};
};

} // namespace irideswave
