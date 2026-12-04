#pragma once

#include <cstdint>

#if defined(__SSE__) || defined(_M_X64) || defined(_M_IX86)
#include <xmmintrin.h>
#endif

namespace irideswave {

/**
 * RAII guard that enables Flush-To-Zero (FTZ) and Denormals-Are-Zero (DAZ)
 * on the audio thread to prevent massive CPU spikes during filter/reverb tails.
 */
class ScopedNoDenormals {
public:
    ScopedNoDenormals() noexcept {
#if defined(__aarch64__)
        uint64_t fpcr = 0;
        asm volatile("mrs %0, fpcr" : "=r"(fpcr));
        savedFpcr_ = fpcr;
        fpcr |= (1ULL << 24); // FZ bit
        asm volatile("msr fpcr, %0" : : "r"(fpcr));
#elif defined(__SSE__) || defined(_M_X64) || defined(_M_IX86)
        savedMxcsr_ = _mm_getcsr();
        // Bit 15 = FTZ, Bit 6 = DAZ
        _mm_setcsr(savedMxcsr_ | 0x8040u);
#endif
    }

    ~ScopedNoDenormals() noexcept {
#if defined(__aarch64__)
        asm volatile("msr fpcr, %0" : : "r"(savedFpcr_));
#elif defined(__SSE__) || defined(_M_X64) || defined(_M_IX86)
        _mm_setcsr(savedMxcsr_);
#endif
    }

    ScopedNoDenormals(const ScopedNoDenormals&) = delete;
    ScopedNoDenormals& operator=(const ScopedNoDenormals&) = delete;

private:
#if defined(__aarch64__)
    uint64_t savedFpcr_{0};
#elif defined(__SSE__) || defined(_M_X64) || defined(_M_IX86)
    unsigned int savedMxcsr_{0};
#endif
};

} // namespace irideswave
