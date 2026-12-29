// tvsu: non-setuid client for tvrootd (managed root)
// Usage: tvsu [-c] <command...>
#include <errno.h>
#include <fcntl.h>
#include <stdarg.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/socket.h>
#include <sys/types.h>
#include <sys/un.h>
#include <unistd.h>

#define SOCKET_NAME "tvrootd"
static const char B64[] = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";

static void b64enc(const unsigned char *in, int len, char *out) {
    int i = 0, o = 0;
    while (i + 3 <= len) {
        unsigned int w = ((unsigned int)in[i] << 16) | ((unsigned int)in[i+1] << 8) | in[i+2];
        out[o++] = B64[(w >> 18) & 63];
        out[o++] = B64[(w >> 12) & 63];
        out[o++] = B64[(w >> 6) & 63];
        out[o++] = B64[w & 63];
        i += 3;
    }
    if (i + 1 == len) {
        unsigned int w = (unsigned int)in[i] << 16;
        out[o++] = B64[(w >> 18) & 63];
        out[o++] = B64[(w >> 12) & 63];
        out[o++] = '=';
        out[o++] = '=';
    } else if (i + 2 == len) {
        unsigned int w = ((unsigned int)in[i] << 16) | ((unsigned int)in[i+1] << 8);
        out[o++] = B64[(w >> 18) & 63];
        out[o++] = B64[(w >> 12) & 63];
        out[o++] = B64[(w >> 6) & 63];
        out[o++] = '=';
    }
    out[o] = 0;
}
static int b64v(char c) {
    if (c >= 'A' && c <= 'Z') return c - 'A';
    if (c >= 'a' && c <= 'z') return c - 'a' + 26;
    if (c >= '0' && c <= '9') return c - '0' + 52;
    if (c == '+') return 62;
    if (c == '/') return 63;
    return -1;
}
static int b64dec(const char *in, unsigned char *out) {
    int o = 0;
    unsigned int w = 0;
    int bits = 0;
    for (const char *p = in; *p; p++) {
        if (*p == '=') break;
        int v = b64v(*p);
        if (v < 0) continue;
        w = (w << 6) | (unsigned int)v;
        bits += 6;
        if (bits >= 8) {
            bits -= 8;
            out[o++] = (unsigned char)((w >> bits) & 0xFF);
        }
    }
    out[o] = 0;
    return o;
}

int main(int argc, char **argv) {
    if (argc < 2) {
        fprintf(stderr, "usage: tvsu [-c] <command...>\n");
        return 2;
    }
    // build shell command string
    char cmd[4096];
    cmd[0] = 0;
    int start = 1;
    if (!strcmp(argv[1], "-c")) {
        if (argc < 3) { fprintf(stderr, "usage: tvsu -c <command>\n"); return 2; }
        snprintf(cmd, sizeof cmd, "%s", argv[2]);
    } else {
        if (argv[1][0] >= '0' && argv[1][0] <= '9') start = 2; // su 0 cmd...
        for (int i = start; i < argc; i++) {
            if (i > start) strncat(cmd, " ", sizeof cmd - strlen(cmd) - 1);
            strncat(cmd, argv[i], sizeof cmd - strlen(cmd) - 1);
        }
    }
    if (!cmd[0]) { fprintf(stderr, "empty command\n"); return 2; }

    char fields[3][2048];
    b64enc((const unsigned char *)"/", 1, fields[0]);
    b64enc((const unsigned char *)"/system/bin/sh", 16, fields[1]);
    b64enc((const unsigned char *)"-c", 2, fields[2]);
    char bcmd[6000];
    b64enc((const unsigned char *)cmd, (int)strlen(cmd), bcmd);

    int s = socket(AF_UNIX, SOCK_STREAM, 0);
    if (s < 0) { perror("socket"); return 1; }
    struct sockaddr_un sa;
    memset(&sa, 0, sizeof sa);
    sa.sun_family = AF_UNIX;
    sa.sun_path[0] = '\0';
    snprintf(sa.sun_path + 1, sizeof(sa.sun_path) - 1, "%s", SOCKET_NAME);
    socklen_t len = (socklen_t)(offsetof(struct sockaddr_un, sun_path) + 1 + strlen(SOCKET_NAME));
    if (connect(s, (struct sockaddr *)&sa, len) < 0) { perror("connect tvrootd"); close(s); return 1; }

    char line[16384];
    int ln = snprintf(line, sizeof line, "EXEC %s %s %s %s %s\n", fields[0], fields[1], fields[2], fields[2], bcmd);
    // Above format has an extra field; build properly:
    ln = snprintf(line, sizeof line, "EXEC %s %s %s %s\n", fields[0], fields[1], fields[2], bcmd);
    if (write(s, line, (size_t)ln) < 0) { perror("write"); close(s); return 1; }

    // read response line (base64 response may be large)
    size_t cap = 2 * 1024 * 1024;
    char *resp = malloc(cap);
    if (!resp) { close(s); return 1; }
    size_t rn = 0;
    while (rn + 1 < cap) {
        ssize_t r = read(s, resp + rn, 1);
        if (r <= 0) break;
        if (resp[rn] == '\n') break;
        rn++;
    }
    resp[rn] = 0;
    close(s);
    if (rn == 0) { fprintf(stderr, "no response\n"); free(resp); return 1; }
    if (!strncmp(resp, "OK ", 3)) {
        unsigned char *payload = malloc(cap);
        if (!payload) { free(resp); return 1; }
        b64dec(resp + 3, payload);
        // payload: "RC=<n>\n<output>"
        int rc = 1;
        char *nl = strchr((char *)payload, '\n');
        if (nl) {
            if (!strncmp((char *)payload, "RC=", 3)) rc = atoi((char *)payload + 3);
            fwrite(nl + 1, 1, strlen(nl + 1), stdout);
            fflush(stdout);
        }
        free(payload);
        free(resp);
        return rc;
    }
    fprintf(stderr, "denied: %s\n", resp);
    free(resp);
    return 1;
}
