// WS2_32 over the host's sockets, IPv4 and IPv6, blocking or not: what the game's Socket class (0x4326d0, used by
// streaming integrations) and Rust's std::net use. A SOCKET is the host descriptor. No name lookup.
// WSAGetLastError is the thread's last error, as on Windows.
#include <arpa/inet.h>
#include <errno.h>
#include <fcntl.h>
#include <netinet/in.h>
#include <netinet/tcp.h>
#include <poll.h>
#include <string.h>
#include <sys/ioctl.h>
#include <sys/socket.h>
#include <sys/time.h>
#include <unistd.h>

#include "host.h"
#include "proc.h"

enum { SOCKET_ERROR = 0xffffffffu, WSAEINVAL = 10022, WSAEWOULDBLOCK = 10035, WSAENOPROTOOPT = 10042, WSAEAFNOSUPPORT = 10047,
       WSAETIMEDOUT = 10060, WSAHOST_NOT_FOUND = 11001, WIN_AF_INET = 2, WIN_AF_INET6 = 23 };
#ifndef MSG_NOSIGNAL
#define MSG_NOSIGNAL 0
#endif

static uint32_t wsa_error(int e) {
    switch (e) {
    case 0: return 0;
    case EINTR: return 10004;
    case EBADF: case ENOTSOCK: return 10038;
    case EACCES: case EPERM: return 10013;
    case EFAULT: return 10014;
    case EINVAL: return WSAEINVAL;
    case EMFILE: case ENFILE: return 10024;
    case EAGAIN: case EINPROGRESS: return WSAEWOULDBLOCK;
    case EALREADY: return 10037;
    case EDESTADDRREQ: return 10039;
    case EMSGSIZE: return 10040;
    case ENOPROTOOPT: return WSAENOPROTOOPT;
    case EAFNOSUPPORT: return WSAEAFNOSUPPORT;
    case EADDRINUSE: return 10048;
    case EADDRNOTAVAIL: return 10049;
    case ENETDOWN: return 10050;
    case ENETUNREACH: return 10051;
    case ECONNABORTED: return 10053;
    case ECONNRESET: case EPIPE: return 10054;
    case ENOBUFS: case ENOMEM: return 10055;
    case EISCONN: return 10056;
    case ENOTCONN: return 10057;
    case ETIMEDOUT: return WSAETIMEDOUT;
    case ECONNREFUSED: return 10061;
    case EHOSTUNREACH: return 10065;
    default: return WSAEINVAL;
    }
}
static void fail(CPU *c, uint32_t err, uint32_t ret) {
    wr32(c->fs_base + TEB_LAST_ERROR, err);
    ret_i32(c, ret);
}
static void result(CPU *c, int64_t r) {
    if (r < 0) fail(c, wsa_error(errno), SOCKET_ERROR);
    else ret_i32(c, (uint32_t)r);
}

HOST_STDCALL(ws2_32, WSAStartup, 8) {  // (version, WSADATA *)
    memset(P(ARG(1)), 0, 400);
    wr16(ARG(1), (uint16_t)ARG(0));
    wr16(ARG(1) + 2, 0x0202);
    ret_i32(c, 0);
}
HOST_STDCALL(ws2_32, WSACleanup, 0) { ret_i32(c, 0); }
HOST_STDCALL(ws2_32, WSAGetLastError, 0) { ret_i32(c, rd32(c->fs_base + TEB_LAST_ERROR)); }
HOST_STDCALL(ws2_32, htons, 4) { ret_i32(c, (uint16_t)(ARG(0) << 8 | (ARG(0) >> 8 & 0xff))); }
HOST_STDCALL(ws2_32, gethostbyname, 4) { fail(c, WSAHOST_NOT_FOUND, 0); }

static void open_socket(CPU *c, uint32_t af, uint32_t type, uint32_t proto) {
    int host_af = af == WIN_AF_INET ? AF_INET : af == WIN_AF_INET6 ? AF_INET6 : -1;
    if (host_af < 0) return fail(c, WSAEAFNOSUPPORT, SOCKET_ERROR);
    result(c, socket(host_af, (int)type, (int)proto));  // SOCK_* and IPPROTO_* are the same
}
HOST_STDCALL(ws2_32, socket, 12) { open_socket(c, ARG(0), ARG(1), ARG(2)); }

// A duplicate goes through a WSAPROTOCOL_INFOW (628 bytes): here its first word is the new descriptor, and
// iAddressFamily (at 76) is the family, for a caller that passes it on.
enum { INFO_SIZE = 628, INFO_FAMILY = 76, INFO_TYPE = 88, INFO_PROTOCOL = 92 };
HOST_STDCALL(ws2_32, WSADuplicateSocketW, 12) {  // (socket, process id, info)
    struct sockaddr_storage a;
    socklen_t n = sizeof a, m = sizeof(int);
    int type = SOCK_STREAM, s = (int)ARG(0), d = dup(s);
    if (d < 0) return result(c, -1);
    if (getsockname(s, (struct sockaddr *)&a, &n)) a.ss_family = AF_INET;
    getsockopt(s, SOL_SOCKET, SO_TYPE, &type, &m);
    memset(P(ARG(2)), 0, INFO_SIZE);
    wr32(ARG(2), (uint32_t)d);
    wr32(ARG(2) + INFO_FAMILY, a.ss_family == AF_INET6 ? WIN_AF_INET6 : WIN_AF_INET);
    wr32(ARG(2) + INFO_TYPE, (uint32_t)type);
    wr32(ARG(2) + INFO_PROTOCOL, type == SOCK_STREAM ? IPPROTO_TCP : IPPROTO_UDP);
    ret_i32(c, 0);
}
HOST_STDCALL(ws2_32, WSASocketW, 24) {  // (family, type, protocol, info, group, flags)
    if (ARG(3)) return ret_i32(c, rd32(ARG(3)));
    open_socket(c, ARG(0), ARG(1), ARG(2));
}
HOST_STDCALL(ws2_32, closesocket, 4) { result(c, close((int)ARG(0))); }
HOST_STDCALL(ws2_32, shutdown, 8) { result(c, shutdown((int)ARG(0), (int)ARG(1))); }

HOST_STDCALL(ws2_32, connect, 12) {  // (socket, sockaddr *, size)
    uint32_t p = ARG(1), af = rd16(p);
    struct sockaddr_storage a = {0};
    socklen_t n;
    if (af == WIN_AF_INET && ARG(2) >= 16) {
        struct sockaddr_in *v4 = (struct sockaddr_in *)&a;
        v4->sin_family = AF_INET;
        memcpy(&v4->sin_port, P(p + 2), 2), memcpy(&v4->sin_addr, P(p + 4), 4);
        n = sizeof *v4;
    } else if (af == WIN_AF_INET6 && ARG(2) >= 28) {
        struct sockaddr_in6 *v6 = (struct sockaddr_in6 *)&a;
        v6->sin6_family = AF_INET6;
        memcpy(&v6->sin6_port, P(p + 2), 2), memcpy(&v6->sin6_flowinfo, P(p + 4), 4);
        memcpy(&v6->sin6_addr, P(p + 8), 16), memcpy(&v6->sin6_scope_id, P(p + 24), 4);
        n = sizeof *v6;
    } else return fail(c, WSAEAFNOSUPPORT, SOCKET_ERROR);
    result(c, connect((int)ARG(0), (struct sockaddr *)&a, n));
}

// Options, as (Windows level, option) -> host. Timeouts are milliseconds there, a timeval here.
enum { WIN_SOL_SOCKET = 0xffff, WIN_SO_SNDTIMEO = 0x1005, WIN_SO_RCVTIMEO = 0x1006, WIN_SO_ERROR = 0x1007 };
static int option(uint32_t level, uint32_t opt, int *hl, int *ho) {
    static const struct { uint32_t level, opt; int hl, ho; } T[] = {
        {WIN_SOL_SOCKET, 0x0004, SOL_SOCKET, SO_REUSEADDR}, {WIN_SOL_SOCKET, 0x0008, SOL_SOCKET, SO_KEEPALIVE},
        {WIN_SOL_SOCKET, 0x0020, SOL_SOCKET, SO_BROADCAST}, {WIN_SOL_SOCKET, 0x1001, SOL_SOCKET, SO_SNDBUF},
        {WIN_SOL_SOCKET, 0x1002, SOL_SOCKET, SO_RCVBUF},    {WIN_SOL_SOCKET, WIN_SO_SNDTIMEO, SOL_SOCKET, SO_SNDTIMEO},
        {WIN_SOL_SOCKET, WIN_SO_RCVTIMEO, SOL_SOCKET, SO_RCVTIMEO}, {WIN_SOL_SOCKET, WIN_SO_ERROR, SOL_SOCKET, SO_ERROR},
        {WIN_SOL_SOCKET, 0x1008, SOL_SOCKET, SO_TYPE},      {IPPROTO_TCP, 1, IPPROTO_TCP, TCP_NODELAY},
    };
    for (unsigned i = 0; i < sizeof T / sizeof *T; i++)
        if (T[i].level == level && T[i].opt == opt) return *hl = T[i].hl, *ho = T[i].ho, 1;
    return 0;
}
static int is_timeout(uint32_t level, uint32_t opt) {
    return level == WIN_SOL_SOCKET && (opt == WIN_SO_SNDTIMEO || opt == WIN_SO_RCVTIMEO);
}
HOST_STDCALL(ws2_32, setsockopt, 20) {  // (socket, level, option, value *, size): the value may be a BOOL of 1 byte
    int hl, ho, v = ARG(4) >= 4 ? (int)rd32(ARG(3)) : ARG(4) ? rd8(ARG(3)) : 0;
    if (!option(ARG(1), ARG(2), &hl, &ho)) return fail(c, WSAENOPROTOOPT, SOCKET_ERROR);
    if (is_timeout(ARG(1), ARG(2))) {
        struct timeval t = {.tv_sec = (uint32_t)v / 1000, .tv_usec = (uint32_t)v % 1000 * 1000};
        return result(c, setsockopt((int)ARG(0), hl, ho, &t, sizeof t));
    }
    result(c, setsockopt((int)ARG(0), hl, ho, &v, sizeof v));
}
HOST_STDCALL(ws2_32, getsockopt, 20) {  // (socket, level, option, value *, size *)
    int hl, ho, v = 0;
    uint32_t cap = rd32(ARG(4));
    if (!option(ARG(1), ARG(2), &hl, &ho)) return fail(c, WSAENOPROTOOPT, SOCKET_ERROR);
    if (is_timeout(ARG(1), ARG(2))) {
        struct timeval t = {0};
        socklen_t n = sizeof t;
        if (getsockopt((int)ARG(0), hl, ho, &t, &n)) return result(c, -1);
        v = (int)(t.tv_sec * 1000 + t.tv_usec / 1000);
    } else {
        socklen_t n = sizeof v;
        if (getsockopt((int)ARG(0), hl, ho, &v, &n)) return result(c, -1);
        if (ho == SO_ERROR && hl == SOL_SOCKET) v = (int)wsa_error(v);
    }
    if (cap > 4) cap = 4;
    memcpy(P(ARG(3)), &v, cap);
    wr32(ARG(4), cap);
    ret_i32(c, 0);
}
HOST_STDCALL(ws2_32, ioctlsocket, 12) {  // (socket, command, argument *)
    int s = (int)ARG(0), n = 0;
    switch (ARG(1)) {
    case 0x8004667e: {  // FIONBIO
        int f = fcntl(s, F_GETFL);
        return result(c, f < 0 ? -1 : fcntl(s, F_SETFL, rd32(ARG(2)) ? f | O_NONBLOCK : f & ~O_NONBLOCK));
    }
    case 0x4004667f:  // FIONREAD
        if (ioctl(s, FIONREAD, &n)) return result(c, -1);
        wr32(ARG(2), (uint32_t)n);
        return ret_i32(c, 0);
    default: return fail(c, WSAEINVAL, SOCKET_ERROR);
    }
}

// A blocking socket whose timeout ran out reports WSAETIMEDOUT, not WSAEWOULDBLOCK.
static void transferred(CPU *c, int s, ssize_t n) {
    if (n < 0 && (errno == EAGAIN || errno == EWOULDBLOCK) && !(fcntl(s, F_GETFL) & O_NONBLOCK)) return fail(c, WSAETIMEDOUT, SOCKET_ERROR);
    result(c, n);
}
enum { MSG_KNOWN = 1 | 2 | 4 };  // MSG_OOB, MSG_PEEK, MSG_DONTROUTE are the same
HOST_STDCALL(ws2_32, send, 16) {
    transferred(c, (int)ARG(0), send((int)ARG(0), P(ARG(1)), ARG(2), (int)(ARG(3) & MSG_KNOWN) | MSG_NOSIGNAL));
}
HOST_STDCALL(ws2_32, recv, 16) {
    transferred(c, (int)ARG(0), recv((int)ARG(0), P(ARG(1)), ARG(2), (int)(ARG(3) & MSG_KNOWN)));
}

// select(n, read, write, except, timeout): a Windows fd_set is {count, sockets[64]}. A failed connect shows in except.
HOST_STDCALL(ws2_32, select, 20) {
    enum { MAX = 64 };
    struct pollfd p[3 * MAX];
    static const short EV[3] = {POLLIN, POLLOUT, POLLPRI};
    uint32_t sets[3] = {ARG(1), ARG(2), ARG(3)}, count[3] = {0};
    int n = 0;
    for (int k = 0; k < 3; k++) {
        if (sets[k]) count[k] = rd32(sets[k]) < MAX ? rd32(sets[k]) : MAX;
        for (uint32_t i = 0; i < count[k]; i++) p[n++] = (struct pollfd){.fd = (int)rd32(sets[k] + 4 + 4 * i), .events = EV[k]};
    }
    int64_t ms = ARG(4) ? (int64_t)(int32_t)rd32(ARG(4)) * 1000 + ((int32_t)rd32(ARG(4) + 4) + 999) / 1000 : -1;
    int r = poll(p, (nfds_t)n, ms > 0x7fffffff ? 0x7fffffff : (int)ms);
    if (r < 0) return result(c, -1);
    int ready = 0;
    n = 0;
    for (int k = 0; k < 3; k++) {
        uint32_t out = 0;
        for (uint32_t i = 0; i < count[k]; i++, n++) {
            short e = p[n].revents;
            int hit = k == 0 ? e & (POLLIN | POLLHUP | POLLERR) : k == 1 ? e & POLLOUT && !(e & POLLERR) : e & (POLLPRI | POLLERR);
            if (hit) wr32(sets[k] + 4 + 4 * out++, (uint32_t)p[n].fd);
        }
        if (sets[k]) wr32(sets[k], out);
        ready += (int)out;
    }
    ret_i32(c, (uint32_t)ready);
}
