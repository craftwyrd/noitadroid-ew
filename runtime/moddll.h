// DLLs that come with mods, recompiled like the game (tools/pe.py MODULES, build_all.py).
#pragma once
#include "cpu.h"

// The recompiled mod DLLs of this build (generated into table.c). The file a mod brings must be the one that was
// recompiled: same PE timestamp, image size and entry point.
typedef struct { const char *file; uint32_t base, entry, size, stamp; } ModDll;
extern const ModDll MOD_DLLS[];
extern const int MOD_DLL_COUNT;

// Load the DLL at host path `path` (once: later calls return the same base) and run its DllMain. Returns its guest
// base, or 0 with a message in err.
uint32_t moddll_load(CPU *c, const char *path, char *err, size_t n);
