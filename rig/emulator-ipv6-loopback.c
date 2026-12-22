/* In a container whose only IPv6 address is ::1, getaddrinfo with AI_ADDRCONFIG refuses to resolve "::1", so the emulator's modem
 * cannot connect and the virtual phone has no SIM. Preloaded by emulator.sh: drop that one flag. */
#define _GNU_SOURCE
#include <dlfcn.h>
#include <netdb.h>
int getaddrinfo(const char *node, const char *service, const struct addrinfo *hints, struct addrinfo **res) {
    static int (*real)(const char *, const char *, const struct addrinfo *, struct addrinfo **);
    if (!real) real = dlsym(RTLD_NEXT, "getaddrinfo");
    struct addrinfo h;
    if (hints) { h = *hints; h.ai_flags &= ~AI_ADDRCONFIG; hints = &h; }
    return real(node, service, hints, res);
}
