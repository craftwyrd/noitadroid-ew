#pragma once
#include "cpu.h"

// Runs FlsAlloc's callbacks for the ending guest thread's values.
void tls_thread_exit(CPU *c);

enum { H_UNSHARED = 0x7fffffe0 };  // a kernel object handle nothing else can signal: waits on it succeed at once
