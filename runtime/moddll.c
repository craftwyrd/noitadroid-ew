// Loads mods' recompiled DLLs, and the KERNEL32 and dbghelp functions about modules and memory that they use.
#include "moddll.h"

#include <pthread.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <strings.h>

#include "heap.h"
#include "hle.h"
#include "host.h"
#include "kernel32.h"
#include "proc.h"
#include "sync.h"

__attribute__((weak)) const ModDll MOD_DLLS[1];  // table.c's; test programs have none
__attribute__((weak)) const int MOD_DLL_COUNT;

void vcrt140_init(void);  // vcrt140.c

static const char *base_name(const char *p) {
    for (const char *s = p; *s; s++) if (*s == '/' || *s == '\\') p = s + 1;
    return p;
}

// PE header fields the check needs, from the file.
static int read_header(const char *path, uint32_t *stamp, uint32_t *entry, uint32_t *size) {
    uint8_t h[4096];
    FILE *f = fopen(path, "rb");
    if (!f) return 0;
    size_t n = fread(h, 1, sizeof h, f);
    fclose(f);
    uint32_t nt;
    if (n < 0x40) return 0;
    memcpy(&nt, h + 0x3c, 4);
    if (nt > n - 0x100 || n < 0x140 || memcmp(h + nt, "PE\0\0", 4)) return 0;
    memcpy(stamp, h + nt + 8, 4), memcpy(entry, h + nt + 24 + 16, 4), memcpy(size, h + nt + 24 + 56, 4);
    return 1;
}

uint32_t moddll_load(CPU *c, const char *path, char *err, size_t n) {
    const char *name = base_name(path);
    uint32_t stamp, entry, size;
    if (!read_header(path, &stamp, &entry, &size)) {
        snprintf(err, n, "%s: not a 32-bit Windows DLL", path);
        return 0;
    }
    for (int i = 0; i < MOD_DLL_COUNT; i++) {
        const ModDll *m = &MOD_DLLS[i];
        if (strcasecmp(m->file, name) || m->stamp != stamp || m->size != size || m->entry != m->base + entry) continue;
        if (rt_module_base(m->file) == m->base) return m->base;
        static int ready;
        if (!ready++) vcrt140_init();
        rt_snapshot_code();
        rt_map_pe(path, m->base);
        rt_register_module(m->file, m->base);
        rt_tls_module(m->base);
        rt_bind_imports(m->base);
        fprintf(stderr, "[mina4mac] mod DLL %s at %#x\n", path, m->base);
        uint32_t args[] = {m->base, 1, 0};  // DLL_PROCESS_ATTACH, a dynamic load
        uint32_t tls = rd32(m->base + rd32(m->base + 0x3c) + 24 + 96 + 8 * 9);
        for (uint32_t cb = tls ? rd32(m->base + tls + 12) : 0; cb && rd32(cb); cb += 4) call_guest(c, rd32(cb), 3, args);
        if (!(call_guest(c, m->entry, 3, args) & 0xff)) {
            snprintf(err, n, "%s: DllMain failed", path);
            return 0;
        }
        return m->base;
    }
    snprintf(err, n, "%s: this DLL (or this version of it) isn't in this build", path);
    return 0;
}

// Modules.
static uint32_t module_handle(const char *name) {
    if (!name) return rd32(PEB_ADDR + PEB_IMAGE_BASE);
    char dll[256];
    const char *b = base_name(name);
    snprintf(dll, sizeof dll, "%s%s", b, strchr(b, '.') ? "" : ".dll");
    uint32_t h = rt_module_base(dll);
    return h ? h : hle_module(dll);
}
HOST_STDCALL(kernel32, GetModuleHandleA, 4) {
    uint32_t h = module_handle(ARG_STR(0));
    if (!h) wr32(c->fs_base + TEB_LAST_ERROR, 126);  // ERROR_MOD_NOT_FOUND
    ret_i32(c, h);
}
HOST_STDCALL(kernel32, GetModuleHandleW, 4) {
    char name[1024];
    uint32_t h = !ARG(0) ? module_handle(NULL) : utf16_to_utf8(ARG(0), name, sizeof name) ? module_handle(name) : 0;
    if (!h) wr32(c->fs_base + TEB_LAST_ERROR, 126);
    ret_i32(c, h);
}
HOST_STDCALL(kernel32, GetModuleFileNameA, 12) {  // (module, buffer, size): just the file name
    const char *name = rt_module_name(ARG(0) ? ARG(0) : rd32(PEB_ADDR + PEB_IMAGE_BASE));
    uint32_t cap = ARG(2);
    if (!name || !cap) return ret_i32(c, 0);
    snprintf((char *)P(ARG(1)), cap, "%s", name);
    ret_i32(c, (uint32_t)strlen((char *)P(ARG(1))));
}
HOST_STDCALL(dbghelp, ImageNtHeader, 4) { ret_i32(c, ARG(0) + rd32(ARG(0) + 0x3c)); }
HOST_STDCALL(kernel32, GetStartupInfoW, 4) {
    memset(P(ARG(0)), 0, 68);
    wr32(ARG(0), 68);
}

// VirtualQuery(address, MEMORY_BASIC_INFORMATION *, size). One page at a time; code is execute-read.
HOST_STDCALL(kernel32, VirtualQuery, 12) {
    uint32_t a = ARG(0) & ~0xfffu, m = ARG(1);
    if (ARG(2) < 28) return ret_i32(c, 0);
    uint32_t prot = a >= THUNK_BASE || rt_module_at(ARG(0)) ? 0x20 : virtual_region(ARG(0)) ? 0x40 : 0x04;
    wr32(m, a), wr32(m + 4, a), wr32(m + 8, prot), wr32(m + 12, 0x1000);
    wr32(m + 16, 0x1000), wr32(m + 20, prot), wr32(m + 24, 0x20000);  // MEM_COMMIT, MEM_PRIVATE
    ret_i32(c, 28);
}

// MinHook stops the other threads while it patches code. Here the functions check for hooks themselves, so there is
// nothing to stop: a snapshot shows only the calling thread, which it skips (no threads at all would be an error).
enum { H_SNAPSHOT = 0x7ffffff0, ERROR_NO_MORE_FILES = 18 };
HOST_STDCALL(kernel32, CreateToolhelp32Snapshot, 8) { ret_i32(c, H_SNAPSHOT); }
HOST_STDCALL(kernel32, Thread32First, 8) {  // (snapshot, THREADENTRY32 *)
    uint32_t te = ARG(1);
    memset(P(te + 4), 0, 24);
    wr32(te + 8, rd32(c->fs_base + TEB_TID));
    wr32(te + 12, rd32(c->fs_base + TEB_TID - 4));  // the process: ClientId.UniqueProcess
    ret_i32(c, 1);
}
HOST_STDCALL(kernel32, Thread32Next, 8) { wr32(c->fs_base + TEB_LAST_ERROR, ERROR_NO_MORE_FILES); ret_i32(c, 0); }

HOST_STDCALL(kernel32, HeapCreate, 12) { ret_i32(c, PROCESS_HEAP); }
HOST_STDCALL(kernel32, HeapDestroy, 4) { ret_i32(c, 1); }

// Slim locks and condition variables: a zeroed word, given a sync object (sync.h) on first use.
static Sync *slim(uint32_t p) {
    uint32_t id = __atomic_load_n((uint32_t *)P(p), __ATOMIC_ACQUIRE);
    if (!id) {
        uint32_t fresh = sync_new();
        if (__atomic_compare_exchange_n((uint32_t *)P(p), &id, fresh, 0, __ATOMIC_ACQ_REL, __ATOMIC_ACQUIRE)) id = fresh;
        else sync_free(fresh);
    }
    return sync_get(id);
}
HOST_STDCALL(kernel32, AcquireSRWLockExclusive, 4) { pthread_mutex_lock(&slim(ARG(0))->m); }
HOST_STDCALL(kernel32, ReleaseSRWLockExclusive, 4) { pthread_mutex_unlock(&slim(ARG(0))->m); }
HOST_STDCALL(kernel32, SleepConditionVariableSRW, 16) {  // (condition variable, lock, ms, flags)
    int ok = sync_wait(slim(ARG(0)), &slim(ARG(1))->m, ARG(2));
    if (!ok) wr32(c->fs_base + TEB_LAST_ERROR, 1460);  // ERROR_TIMEOUT
    ret_i32(c, ok);
}
HOST_STDCALL(kernel32, WakeAllConditionVariable, 4) { pthread_cond_broadcast(&slim(ARG(0))->cv); }
