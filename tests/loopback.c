// Linux acceptance runs only. Block non-loopback IP connections in the test processes.
#define _GNU_SOURCE
#include <dlfcn.h>
#include <errno.h>
#include <netinet/in.h>
#include <sys/socket.h>
int connect(int fd,const struct sockaddr *sa,socklen_t len) {
    if (sa && sa->sa_family==AF_INET &&
        ntohl(((struct sockaddr_in*)sa)->sin_addr.s_addr)>>24!=127) {
        errno=EACCES;return -1;
    }
    if (sa && sa->sa_family==AF_INET6) {
        const struct in6_addr *v=&((struct sockaddr_in6*)sa)->sin6_addr;
        if (!IN6_IS_ADDR_LOOPBACK(v) && !(IN6_IS_ADDR_V4MAPPED(v)&&v->s6_addr[12]==127)) {
            errno=EACCES;return -1;
        }
    }
    int (*real_connect)(int,const struct sockaddr *,socklen_t)=dlsym(RTLD_NEXT,"connect");
    return real_connect(fd,sa,len);
}
