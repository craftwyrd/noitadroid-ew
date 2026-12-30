// The rest of KERNEL32, ntdll and the mingw C runtime (msvcrt) that a DLL built by Rust for windows-gnu imports
// (Noita Entangled Worlds' ewext.dll). Files and console output other than stderr aren't there: std uses them only
// for backtraces and messages.
#include <errno.h>
#include <math.h>
#include <pthread.h>
#include <sched.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <strings.h>
#include <sys/random.h>
#include <time.h>

#include "heap.h"
#include "hle.h"
#include "host.h"
#include "kernel32.h"
#include "proc.h"
#include "win32_rust.h"

enum { ERROR_FILE_NOT_FOUND = 2, ERROR_INVALID_HANDLE = 6, ERROR_CALL_NOT_IMPLEMENTED = 120, ERROR_MOD_NOT_FOUND = 126,
       ERROR_ENVVAR_NOT_FOUND = 203, ERROR_TIMEOUT = 1460 };
static void fail(CPU *c, uint32_t err, uint32_t ret) {
    wr32(c->fs_base + TEB_LAST_ERROR, err);
    ret_i32(c, ret);
}

// Thread and fiber local storage: one set of indices. FlsAlloc's callbacks run when a thread ends.
enum { MAX_TLS_INDEX = 1088, TLS_OUT_OF_INDEXES = 0xffffffffu };
static struct { int used; uint32_t callback; } TLS_INDEX[MAX_TLS_INDEX];
static pthread_mutex_t TLS_INDEX_LOCK = PTHREAD_MUTEX_INITIALIZER;
static __thread uint32_t TLS_VALUE[MAX_TLS_INDEX];

static uint32_t tls_alloc(uint32_t callback) {
    pthread_mutex_lock(&TLS_INDEX_LOCK);
    uint32_t i = 0;
    while (i < MAX_TLS_INDEX && TLS_INDEX[i].used) i++;
    if (i < MAX_TLS_INDEX) TLS_INDEX[i].used = 1, TLS_INDEX[i].callback = callback;
    pthread_mutex_unlock(&TLS_INDEX_LOCK);
    return i < MAX_TLS_INDEX ? i : TLS_OUT_OF_INDEXES;  // a freed index's old values in other threads stay: nobody frees
}
static void tls_free(CPU *c, uint32_t i) {
    if (i >= MAX_TLS_INDEX) return ret_i32(c, 0);
    pthread_mutex_lock(&TLS_INDEX_LOCK);
    TLS_INDEX[i].used = 0, TLS_INDEX[i].callback = 0;
    pthread_mutex_unlock(&TLS_INDEX_LOCK);
    ret_i32(c, 1);
}
static void tls_set(CPU *c, uint32_t i, uint32_t v) {
    if (i < MAX_TLS_INDEX) TLS_VALUE[i] = v;
    ret_i32(c, i < MAX_TLS_INDEX);
}
void tls_thread_exit(CPU *c) {
    for (int again = 1, round = 0; again && round < 4; round++) {  // a callback may set others
        again = 0;
        for (uint32_t i = 0; i < MAX_TLS_INDEX; i++) {
            uint32_t v = TLS_VALUE[i], f = TLS_INDEX[i].callback;
            if (!v || !f) continue;
            TLS_VALUE[i] = 0;
            call_guest(c, f, 1, &v);
            again = 1;
        }
    }
}
HOST_STDCALL(kernel32, TlsAlloc, 0) { ret_i32(c, tls_alloc(0)); }
HOST_STDCALL(kernel32, FlsAlloc, 4) { ret_i32(c, tls_alloc(ARG(0))); }
HOST_STDCALL(kernel32, TlsFree, 4) { tls_free(c, ARG(0)); }
HOST_STDCALL(kernel32, FlsFree, 4) { tls_free(c, ARG(0)); }
HOST_STDCALL(kernel32, TlsSetValue, 8) { tls_set(c, ARG(0), ARG(1)); }
HOST_STDCALL(kernel32, FlsSetValue, 8) { tls_set(c, ARG(0), ARG(1)); }
HOST_STDCALL(kernel32, TlsGetValue, 4) { fail(c, 0, ARG(0) < MAX_TLS_INDEX ? TLS_VALUE[ARG(0)] : 0); }  // clears the error
HOST_STDCALL(kernel32, FlsGetValue, 4) { fail(c, 0, ARG(0) < MAX_TLS_INDEX ? TLS_VALUE[ARG(0)] : 0); }
HOST_STDCALL(kernel32, IsThreadAFiber, 0) { ret_i32(c, 0); }

// WaitOnAddress: a waiter checks its value under its address' bucket lock, which a waker takes after changing it.
enum { BUCKETS = 64 };
static struct { pthread_mutex_t m; pthread_cond_t cv; } BUCKET[BUCKETS];
__attribute__((constructor)) static void buckets_init(void) {
    for (int i = 0; i < BUCKETS; i++) pthread_mutex_init(&BUCKET[i].m, NULL), pthread_cond_init(&BUCKET[i].cv, NULL);
}
static uint32_t bucket(uint32_t a) { return (a * 0x9E3779B1u) >> 26; }
HOST_STDCALL(kernel32, WaitOnAddress, 16) {  // (address, value to compare *, size, ms); may return early
    uint32_t a = ARG(0), n = ARG(2), ms = ARG(3), b = bucket(a);
    struct timespec ts;
    clock_gettime(CLOCK_REALTIME, &ts);
    ts.tv_sec += ms / 1000, ts.tv_nsec += (long)(ms % 1000) * 1000000;
    if (ts.tv_nsec >= 1000000000) ts.tv_sec++, ts.tv_nsec -= 1000000000;
    pthread_mutex_lock(&BUCKET[b].m);
    int timeout = 0;
    if (!memcmp(P(a), P(ARG(1)), n)) {
        if (ms == 0xffffffffu) pthread_cond_wait(&BUCKET[b].cv, &BUCKET[b].m);
        else timeout = pthread_cond_timedwait(&BUCKET[b].cv, &BUCKET[b].m, &ts) == ETIMEDOUT;
    }
    pthread_mutex_unlock(&BUCKET[b].m);
    if (timeout) fail(c, ERROR_TIMEOUT, 0);
    else ret_i32(c, 1);
}
static void wake(uint32_t a) {  // all of the bucket: it may hold waiters for other addresses
    pthread_mutex_lock(&BUCKET[bucket(a)].m);
    pthread_cond_broadcast(&BUCKET[bucket(a)].cv);
    pthread_mutex_unlock(&BUCKET[bucket(a)].m);
}
HOST_STDCALL(kernel32, WakeByAddressSingle, 4) { wake(ARG(0)); }
HOST_STDCALL(kernel32, WakeByAddressAll, 4) { wake(ARG(0)); }

// INIT_ONCE: other threads wait for the one that initialises, which holds the lock from Begin to Complete.
static pthread_mutex_t ONCE_LOCK;
__attribute__((constructor)) static void once_init(void) {
    pthread_mutexattr_t a;
    pthread_mutexattr_init(&a);
    pthread_mutexattr_settype(&a, PTHREAD_MUTEX_RECURSIVE);
    pthread_mutex_init(&ONCE_LOCK, &a);
}
HOST_STDCALL(kernel32, InitOnceBeginInitialize, 16) {  // (once, flags, BOOL *pending, void **context)
    pthread_mutex_lock(&ONCE_LOCK);
    int done = rd32(ARG(0)) == 2;
    wr32(ARG(2), !done);
    if (done) pthread_mutex_unlock(&ONCE_LOCK);
    ret_i32(c, 1);
}
HOST_STDCALL(kernel32, InitOnceComplete, 12) {  // (once, flags, context); flag 4: failed
    if (!(ARG(1) & 4)) wr32(ARG(0), 2);
    pthread_mutex_unlock(&ONCE_LOCK);
    ret_i32(c, 1);
}

HOST_STDCALL(kernel32, SwitchToThread, 0) { sched_yield(); ret_i32(c, 1); }
HOST_STDCALL(kernel32, SetThreadStackGuarantee, 4) { ret_i32(c, 1); }
HOST_STDCALL(kernel32, SetThreadErrorMode, 8) {
    if (ARG(1)) wr32(ARG(1), 0);
    ret_i32(c, 1);
}
HOST_STDCALL(bcryptprimitives, ProcessPrng, 8) {  // (buffer, size)
    for (uint32_t p = ARG(0), n = ARG(1); n;) {
        uint32_t k = n < 256 ? n : 256;
        if (getentropy(P(p), k)) { perror("getentropy"); exit(7); }
        p += k, n -= k;
    }
    ret_i32(c, 1);
}

HOST_STDCALL(kernel32, GetEnvironmentVariableW, 12) {  // (name, buffer, size in units)
    char name[256];
    const char *v = utf16_to_utf8(ARG(0), name, sizeof name) ? getenv(name) : NULL;
    if (!v) return fail(c, ERROR_ENVVAR_NOT_FOUND, 0);
    wr32(c->fs_base + TEB_LAST_ERROR, 0);  // an empty value returns 0 too
    ret_i32(c, utf8_to_utf16(v, ARG(1), ARG(2)));
}
HOST_STDCALL(kernel32, lstrlenW, 4) {
    uint32_t n = 0;
    while (ARG(0) && rd16(ARG(0) + 2 * n)) n++;
    ret_i32(c, n);
}

// Modules. LoadLibraryExW finds loaded ones and those the runtime stands in for, not new files (moddll.h).
static uint32_t module_named(uint32_t ws) {
    char name[1024], *b = name;
    if (!utf16_to_utf8(ws, name, sizeof name - 4)) return 0;
    for (char *s = name; *s; s++) if (*s == '/' || *s == '\\') b = s + 1;
    if (!strchr(b, '.')) strcat(b, ".dll");
    uint32_t h = rt_module_base(b);
    return h ? h : hle_module(b);
}
HOST_STDCALL(kernel32, LoadLibraryExW, 12) {
    uint32_t h = module_named(ARG(0));
    if (h) ret_i32(c, h);
    else fail(c, ERROR_MOD_NOT_FOUND, 0);
}
HOST_STDCALL(kernel32, GetModuleHandleExW, 12) {  // (flags, name or, with flag 4, an address; HMODULE *)
    uint32_t h = !ARG(1) ? rd32(PEB_ADDR + PEB_IMAGE_BASE) : ARG(0) & 4 ? rt_module_at(ARG(1)) : module_named(ARG(1));
    wr32(ARG(2), h);
    if (h) ret_i32(c, 1);
    else fail(c, ERROR_MOD_NOT_FOUND, 0);
}

// Standard output and error both go to stderr; they are files, not consoles.
enum { H_STD = 0x7fffff00 };  // + the STD_*_HANDLE's distance from 0
HOST_STDCALL(kernel32, GetStdHandle, 4) { ret_i32(c, H_STD - ARG(0) * 4); }
HOST_STDCALL(kernel32, GetConsoleMode, 8) { fail(c, ERROR_INVALID_HANDLE, 0); }
HOST_STDCALL(kernel32, GetConsoleOutputCP, 0) { ret_i32(c, 65001); }
HOST_STDCALL(kernel32, WriteConsoleW, 20) { fail(c, ERROR_INVALID_HANDLE, 0); }
HOST_STDCALL(ntdll, NtWriteFile, 36) {  // (file, event, apc, context, IO_STATUS_BLOCK *, buffer, size, offset *, key)
    fwrite(P(ARG(5)), 1, ARG(6), stderr);
    wr32(ARG(4), 0);
    wr32(ARG(4) + 4, ARG(6));
    ret_i32(c, 0);
}
HOST_STDCALL(ntdll, RtlNtStatusToDosError, 4) { ret_i32(c, 317); }  // ERROR_MR_MID_NOT_FOUND
HOST_STDCALL(kernel32, FormatMessageW, 28) { fail(c, 317, 0); }

// A mutex or event std or the backtrace printer makes: never contended, so waiting on one returns at once (thread.c).
HOST_STDCALL(kernel32, CreateMutexA, 12) { ret_i32(c, H_UNSHARED); }
HOST_STDCALL(kernel32, ReleaseMutex, 4) { ret_i32(c, 1); }
HOST_STDCALL(kernel32, SetHandleInformation, 12) { ret_i32(c, 1); }

// Backtraces: no frames. Files: none.
HOST_STDCALL(kernel32, RtlCaptureContext, 4) { memset(P(ARG(0)), 0, 716); }  // CONTEXT
HOST_STDCALL(kernel32, Module32FirstW, 8) { fail(c, ERROR_FILE_NOT_FOUND, 0); }
HOST_STDCALL(kernel32, Module32NextW, 8) { fail(c, ERROR_FILE_NOT_FOUND, 0); }
HOST_STDCALL(kernel32, CreateFileW, 28) { fail(c, ERROR_FILE_NOT_FOUND, 0xffffffffu); }
HOST_STDCALL(kernel32, CreateFileMappingA, 24) { fail(c, ERROR_CALL_NOT_IMPLEMENTED, 0); }
HOST_STDCALL(kernel32, MapViewOfFile, 20) { fail(c, ERROR_CALL_NOT_IMPLEMENTED, 0); }
HOST_STDCALL(kernel32, UnmapViewOfFile, 4) { fail(c, ERROR_CALL_NOT_IMPLEMENTED, 0); }
HOST_STDCALL(kernel32, GetFileInformationByHandle, 8) { fail(c, ERROR_INVALID_HANDLE, 0); }
HOST_STDCALL(kernel32, GetFileInformationByHandleEx, 16) { fail(c, ERROR_INVALID_HANDLE, 0); }
HOST_STDCALL(kernel32, GetFullPathNameW, 16) { fail(c, ERROR_CALL_NOT_IMPLEMENTED, 0); }

// msvcrt beyond what MSVCR120 has under the same name (rt.c find_host_fn).
HOST_CDECL(msvcrt, _hypot) { ret_f64(c, hypot(ARG_F64(0), ARG_F64(2))); }
HOST_CDECL(msvcrt, abort) {
    fprintf(stderr, "mod DLL: abort (from %#x)\n", rd32(argp - 4));
    exit(7);
}
HOST_CDECL(msvcrt, vfprintf) {  // (FILE *, format, va_list): mingw's fatal messages, which come before an abort
    fprintf(stderr, "mod DLL: %s\n", ARG_STR(1));
    ret_i32(c, 0);
}
