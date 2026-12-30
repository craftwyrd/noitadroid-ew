// Guest process environment: PEB, thread stacks, TEBs and static TLS.
#include "proc.h"

#include <pthread.h>
#include <stdio.h>
#include <stdlib.h>
#include <sys/mman.h>

#include "heap.h"

// Static TLS templates (raw data range and zero fill); a module's TLS index is its place here, the exe's is 0.
enum { MAX_TLS = 64 };
static struct { uint32_t start, len, zero; } TLS[MAX_TLS];
static int NTLS;
static pthread_mutex_t TLS_LOCK = PTHREAD_MUTEX_INITIALIZER;  // module loads against thread starts
static int NTHREADS;
__thread CPU *rt_thread_cpu;

void rt_process_init(uint32_t exe_base) {
    wr8(PEB_ADDR + PEB_BEING_DEBUGGED, 0);
    wr32(PEB_ADDR + PEB_IMAGE_BASE, exe_base);
    wr32(PEB_ADDR + PEB_PROCESS_HEAP, PROCESS_HEAP);
    wr32(PEB_ADDR + PEB_OS_MAJOR, 6);     // Windows 7 SP1
    wr32(PEB_ADDR + PEB_OS_MINOR, 1);
    wr16(PEB_ADDR + PEB_OS_BUILD, 7601);
    wr32(PEB_ADDR + PEB_OS_PLATFORM, 2);  // VER_PLATFORM_WIN32_NT

    rt_tls_module(exe_base);
}

static void tls_block(uint32_t teb, int k) {
    uint32_t block = heap_calloc(1, TLS[k].len + TLS[k].zero);
    if (!block) { fprintf(stderr, "out of guest heap for TLS\n"); exit(2); }
    memcpy(P(block), P(TLS[k].start), TLS[k].len);
    wr32(teb + 0x1000 + 4 * k, block);
}

void rt_tls_module(uint32_t base) {
    uint32_t tls = rd32(base + rd32(base + 0x3c) + 24 + 96 + 8 * 9);  // optional header data directory 9: TLS
    if (!tls) return;
    tls += base;
    pthread_mutex_lock(&TLS_LOCK);
    if (NTLS == MAX_TLS) { fprintf(stderr, "too many modules with TLS\n"); exit(2); }
    int k = NTLS++;
    TLS[k].start = rd32(tls);  // IMAGE_TLS_DIRECTORY32 holds VAs
    TLS[k].len = rd32(tls + 4) - TLS[k].start;
    TLS[k].zero = rd32(tls + 16);
    wr32(rd32(tls + 8), k);  // *AddressOfIndex
    for (int n = 0; n < MAX_THREADS; n++)  // the threads that run already
        if (TLS[k].len + TLS[k].zero && rd32(TEBS_LO + TEB_SLOT * n + TEB_SELF)) tls_block(TEBS_LO + TEB_SLOT * n, k);
    pthread_mutex_unlock(&TLS_LOCK);
}

int rt_thread_reserve(void) {
    int n = __atomic_fetch_add(&NTHREADS, 1, __ATOMIC_RELAXED);
    if (n >= MAX_THREADS) { fprintf(stderr, "too many guest threads\n"); exit(2); }
    return n;
}

uint32_t rt_thread_init(CPU *c) { return rt_thread_setup(c, rt_thread_reserve()); }

uint32_t rt_thread_setup(CPU *c, int n) {
    uint32_t guard = STACKS_LO + STACK_SLOT * n, lo = guard + STACK_GUARD, hi = lo + STACK_SIZE;
    if (mprotect(P(guard), STACK_GUARD, PROT_NONE)) { perror("mprotect"); exit(2); }

    uint32_t teb = TEBS_LO + TEB_SLOT * n, tls_array = teb + 0x1000;
    pthread_mutex_lock(&TLS_LOCK);
    wr32(teb + TEB_EXCEPTION_LIST, 0xffffffff);
    wr32(teb + TEB_STACK_BASE, hi);
    wr32(teb + TEB_STACK_LIMIT, lo);
    wr32(teb + TEB_SELF, teb);
    wr32(teb + TEB_PID, GUEST_PID);
    wr32(teb + TEB_TID, THREAD_TID(n));
    wr32(teb + TEB_TLS_POINTER, tls_array);
    wr32(teb + TEB_PEB, PEB_ADDR);
    for (int k = 0; k < NTLS; k++)
        if (TLS[k].len + TLS[k].zero) tls_block(teb, k);
    pthread_mutex_unlock(&TLS_LOCK);
    c->esp = hi;
    c->fs_base = teb;
    rt_thread_cpu = c;
    return teb;
}
