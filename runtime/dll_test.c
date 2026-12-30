// A mod's DLL, recompiled: NoitaPatcher's nsew_native.dll merges rectangles. Loads it as the game would, feeds it
// pseudo-random rectangles and prints what it returns, to compare with the DLL itself on Windows (tools/dlltest.ps1).
//   dll_test <noita.exe> <nsew_native.dll> <base> <entry>     (tools/dlltest.py)
#include <stdio.h>
#include <stdlib.h>

#include "heap.h"
#include "host.h"
#include "proc.h"
#include "rt.h"

static uint32_t SEED = 1;
static uint32_t rnd(uint32_t n) {
    SEED = SEED * 1103515245u + 12345u;
    return ((SEED >> 16) & 0x7fff) % n;
}

static CPU C = {.fpu_cw = 0x27f};
static uint32_t BASE;
static uint32_t call(const char *name, int n, uint32_t a, uint32_t b) {
    uint32_t f = rt_export(BASE, name), args[] = {a, b};
    if (!f) { fprintf(stderr, "no export %s\n", name); exit(2); }
    return call_guest(&C, f, n, args);
}

// Hooks every function named on the command line the way MinHook does, with a detour that calls the original.
static uint64_t HITS;
static uint32_t TRAMPOLINES[4096], TARGETS[4096], NHOOKS;
static void detour(CPU *c) {  // registers and stack pass through untouched
    uint32_t a = rt_hook_addr;
    HITS++;
    for (uint32_t i = 0; i < NHOOKS; i++)
        if (TARGETS[i] == a) { guest_call(c, TRAMPOLINES[i]); return; }
    fprintf(stderr, "detour of an unknown function %#x\n", a);
    exit(1);
}
static void hook(uint32_t f, uint32_t copied, uint32_t mem) {
    uint32_t t = mem + 32 * NHOOKS, d = rt_thunk("test.dll", "detour");
    for (uint32_t i = 0; i < copied; i++) wr8(t + i, rd8(f + i));
    wr8(t + copied, 0xe9), wr32(t + copied + 1, f + copied - (t + copied + 5));
    TARGETS[NHOOKS] = f, TRAMPOLINES[NHOOKS++] = t;
    wr8(f, 0xe9), wr32(f + 1, d - (f + 5));
    uint32_t args[] = {0xffffffffu, f, 5};
    call_guest(&C, rt_thunk("kernel32.dll", "FlushInstructionCache"), 3, args);
}

int main(int argc, char **argv) {
    if (argc < 5) return 2;
    BASE = (uint32_t)strtoul(argv[3], NULL, 16);
    uint32_t entry = (uint32_t)strtoul(argv[4], NULL, 16);
    rt_init();
    rt_map_pe(argv[1], 0x400000);
    if (rt_map_pe(argv[2], BASE) != entry) { fprintf(stderr, "unexpected entry point\n"); return 2; }
    rt_register_module("nsew_native.dll", BASE);
    rt_process_init(0x400000);
    rt_thread_init(&C);
    rt_bind_imports(BASE);
    uint32_t args[] = {BASE, 1, 0};  // DLL_PROCESS_ATTACH, a dynamic load
    uint32_t sp = C.esp;
    if (!call_guest(&C, entry, 3, args)) { fprintf(stderr, "DllMain failed\n"); return 1; }

    if (argc > 5) {  // <function>:<bytes to copy> ...
        rt_snapshot_code();
        rt_register_import("test.dll", "detour", detour);
        uint32_t mem = heap_alloc(32 * argc);
        for (int i = 5; i < argc; i++) {
            char *p;
            uint32_t f = (uint32_t)strtoul(argv[i], &p, 16);
            hook(f, (uint32_t)strtoul(p + 1, NULL, 10), mem);
        }
    }
    uint32_t opt = call("rectangle_optimiser_new", 0, 0, 0), rect = sp - 0x1000;
    for (int t = 0; t < 2000; t++) {
        call("rectangle_optimiser_reset", 1, opt, 0);
        for (uint32_t n = 1 + rnd(12); n; n--) {
            uint32_t l = rnd(60), top = rnd(60), w = 1 + rnd(20), h = 1 + rnd(20);
            C.esp = rect - 0x100;
            wr32(rect, l), wr32(rect + 4, top), wr32(rect + 8, l + w), wr32(rect + 12, top + h);
            call("rectangle_optimiser_submit", 2, opt, rect);
        }
        call("rectangle_optimiser_scan", 1, opt, 0);
        uint32_t n = call("rectangle_optimiser_size", 1, opt, 0);
        printf("%d:", t);
        for (uint32_t i = 0; i < n; i++) {
            uint32_t r = call("rectangle_optimiser_get", 2, opt, i);
            printf(" %d,%d,%d,%d", (int)rd32(r), (int)rd32(r + 4), (int)rd32(r + 8), (int)rd32(r + 12));
        }
        printf("\n");
    }
    call("rectangle_optimiser_delete", 1, opt, 0);
    if (NHOOKS) fprintf(stderr, "%u functions hooked, %llu calls through detours\n", NHOOKS, (unsigned long long)HITS);
    return NHOOKS && !HITS;
}
