/*
 * LedgerLift benchmark timer helper.
 *
 * Linked directly into the COBOL benchmark driver so one journal batch can be
 * timed with a monotonic high-resolution clock on both POSIX and Windows.
 * GnuCOBOL calls BENCHCLK (uppercase C symbol) with a PIC S9(18) COMP-5
 * parameter passed by reference.
 */
#ifndef _WIN32
#define _POSIX_C_SOURCE 199309L
#endif

#ifdef _WIN32
#include <windows.h>
#define BENCH_EXPORT __declspec(dllexport)
#else
#include <time.h>
#define BENCH_EXPORT
#endif

BENCH_EXPORT long long benchclk_ns(void) {
#ifdef _WIN32
    static LARGE_INTEGER freq;
    LARGE_INTEGER now;
    if (freq.QuadPart == 0) {
        QueryPerformanceFrequency(&freq);
    }
    QueryPerformanceCounter(&now);
    return (now.QuadPart / freq.QuadPart) * 1000000000LL
        + ((now.QuadPart % freq.QuadPart) * 1000000000LL) / freq.QuadPart;
#else
    struct timespec ts;
    clock_gettime(CLOCK_MONOTONIC, &ts);
    return (long long) ts.tv_sec * 1000000000LL + ts.tv_nsec;
#endif
}

BENCH_EXPORT int BENCHCLK(long long *out) {
    if (out != 0) {
        *out = benchclk_ns();
    }
    return 0;
}

BENCH_EXPORT int benchclk(long long *out) {
    return BENCHCLK(out);
}
