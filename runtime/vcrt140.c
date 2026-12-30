// The Visual C++ 2015+ runtime (VCRUNTIME140, MSVCP140, ucrtbase) as mod DLLs use it. The game itself uses MSVCR120
// (msvcr120.c), which also serves the plain C functions here (rt.c find_host_fn). C++ exceptions are not supported:
// a throw stops the game with a message.
#include <pthread.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#include "heap.h"
#include "host.h"
#include "proc.h"

static __attribute__((noreturn)) void fatal(const char *what, uint32_t from) {
    fprintf(stderr, "mod DLL: %s (from %#x)\n", what, from);
    exit(7);
}
#define CALLER rd32(argp - 4)

// DLL startup and exit (the CRT part of a DLL's DllMain).
HOST_CDECL(ucrtbase, _configure_narrow_argv) { ret_i32(c, 0); }
HOST_CDECL(ucrtbase, _initialize_narrow_environment) { ret_i32(c, 0); }
HOST_CDECL(ucrtbase, _seh_filter_dll) { ret_i32(c, 0); }  // EXCEPTION_CONTINUE_SEARCH
HOST_CDECL(ucrtbase, _callnewh) { ret_i32(c, 0); }        // no new handler: operator new throws bad_alloc
HOST_CDECL(ucrtbase, _invalid_parameter_noinfo_noreturn) { fatal("invalid parameter", CALLER); }
HOST_CDECL(ucrtbase, terminate) { fatal("terminate", CALLER); }

// _onexit_table_t {_PVFV *first, *last, *end}: functions a DLL runs when it is unloaded. The table is in the DLL.
static pthread_mutex_t ONEXIT_LOCK = PTHREAD_MUTEX_INITIALIZER;
HOST_CDECL(ucrtbase, _initialize_onexit_table) {
    uint32_t t = ARG(0);
    if (rd32(t) == rd32(t + 8)) wr32(t, 0), wr32(t + 4, 0), wr32(t + 8, 0);
    ret_i32(c, 0);
}
HOST_CDECL(ucrtbase, _register_onexit_function) {
    uint32_t t = ARG(0), f = ARG(1), r = 0;
    pthread_mutex_lock(&ONEXIT_LOCK);
    uint32_t first = rd32(t), last = rd32(t + 4), end = rd32(t + 8);
    if (last == end) {
        uint32_t used = last - first, size = used ? 2 * used : 128, nb = heap_realloc(first, size);
        if (nb) first = nb, last = nb + used, end = nb + size;
        else r = 0xffffffffu;
    }
    if (!r) {
        wr32(last, f);
        wr32(t, first), wr32(t + 4, last + 4), wr32(t + 8, end);
    }
    pthread_mutex_unlock(&ONEXIT_LOCK);
    ret_i32(c, r);
}
HOST_CDECL(ucrtbase, _execute_onexit_table) {
    uint32_t t = ARG(0), first = rd32(t), last = rd32(t + 4);
    wr32(t, 0), wr32(t + 4, 0), wr32(t + 8, 0);
    while (last > first) call_guest(c, rd32(last -= 4), 0, NULL);
    if (first) heap_free(first);
    ret_i32(c, 0);
}
// Exit handlers of the process: mod DLLs are never unloaded, and the game's exit doesn't wait for them.
HOST_CDECL(ucrtbase, _crt_atexit) { ret_i32(c, 0); }
HOST_CDECL(ucrtbase, _crt_at_quick_exit) { ret_i32(c, 0); }

// std::exception's message: __std_exception_data {const char *what; bool do_free}.
HOST_CDECL(vcruntime140, __std_exception_copy) {
    uint32_t from = ARG(0), to = ARG(1), s = rd32(from);
    if (rd8(from + 4) && s) {
        uint32_t n = (uint32_t)strlen((const char *)P(s)) + 1, d = heap_alloc(n);
        if (d) memcpy(P(d), P(s), n), wr32(to, d), wr8(to + 4, 1);
    } else {
        wr32(to, s), wr8(to + 4, 0);
    }
}
HOST_CDECL(vcruntime140, __std_exception_destroy) {
    uint32_t d = ARG(0);
    if (rd8(d + 4)) heap_free(rd32(d));
    wr32(d, 0), wr8(d + 4, 0);
}
HOST_CDECL(vcruntime140, __std_type_info_destroy_list) {}
HOST_STDCALL(vcruntime140, _CxxThrowException, 8) { fatal("C++ exception thrown: not supported", CALLER); }
HOST(msvcp140, xbad_alloc, "?_Xbad_alloc@std@@YAXXZ", 0) { fatal("std::bad_alloc", CALLER); }
HOST(msvcp140, xlength_error, "?_Xlength_error@std@@YAXPBD@Z", 0) { fatal(ARG_STR(0), CALLER); }

// KERNEL32 as this CRT's startup code uses it.
HOST_STDCALL(kernel32, InitializeSListHead, 4) { wr64(ARG(0), 0); }
HOST_STDCALL(kernel32, SetUnhandledExceptionFilter, 4) { ret_i32(c, 0); }
HOST_STDCALL(kernel32, UnhandledExceptionFilter, 4) { fatal("unhandled exception", CALLER); }
HOST_STDCALL(kernel32, TerminateProcess, 8) { fatal("TerminateProcess", CALLER); }
