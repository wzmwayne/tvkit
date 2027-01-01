// tvkeyd: system-level key proxy for TVKit
// Reads physical input devices (EVIOCGRAB), translates keys per keymap, and
// emits translated events through a single uinput virtual keyboard ("tvkey").
#define _GNU_SOURCE
#include <errno.h>
#include <fcntl.h>
#include <linux/input.h>
#include <linux/uinput.h>
#include <poll.h>
#include <signal.h>
#include <stdarg.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/epoll.h>
#include <sys/inotify.h>
#include <sys/ioctl.h>
#include <sys/socket.h>
#include <sys/stat.h>
#include <sys/types.h>
#include <sys/un.h>
#include <time.h>
#include <unistd.h>

#define CONFIG_PATH    "/data/system/tvkit/keymap.json"
#define FALLBACK_CONFIG "/data/local/tmp/tvkit/keymap.json"
#define DEFAULT_CONFIG "/system/etc/tvkit/keymap.default.json"
#define LOG_PATH       "/data/local/tmp/tvkeyd.log"
#define SOCKET_NAME    "tvkeyd"
#define VIRTUAL_NAME   "tvkey"
#define MAX_DEV 32
#define MAX_MAP 512
#define MAX_CLI 8
#define MAX_EVENTS 64

typedef struct {
    char device[128];
    int  linux_key;
    char type[16];
    char name[64];
} MapEntry;

typedef struct {
    int passthrough;
    char virtual_name[64];
    MapEntry maps[MAX_MAP];
    int nmaps;
} Config;

typedef struct {
    int fd;
    char name[128];
    uint16_t vendor, product, bustype;
} Device;

static Config g_cfg;
static Device g_devs[MAX_DEV];
static int g_ndevs;
static int g_uinput = -1;
static int g_epoll = -1;
static int g_listen = -1;
static int g_inotify = -1;
static int g_sigpipe[2] = {-1, -1};
static int g_clients[MAX_CLI];
static int g_nclients;
static time_t g_cap_last;

static FILE *g_log;
static void logf(const char *fmt, ...) {
    if (!g_log) return;
    time_t t = time(NULL);
    struct tm tm;
    localtime_r(&t, &tm);
    char ts[32];
    strftime(ts, sizeof ts, "%m-%d %H:%M:%S", &tm);
    va_list ap;
    fprintf(g_log, "%s ", ts);
    va_start(ap, fmt);
    vfprintf(g_log, fmt, ap);
    va_end(ap);
    fputc('\n', g_log);
    fflush(g_log);
}

// ---------- base64 ----------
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

// ---------- tiny json helpers ----------
static const char *skip_ws(const char *p) {
    while (*p == ' ' || *p == '\t' || *p == '\n' || *p == '\r') p++;
    return p;
}
// find the value start after "key": within [start,end)
static const char *json_value(const char *start, const char *end, const char *key) {
    char pat[96];
    snprintf(pat, sizeof pat, "\"%s\"", key);
    size_t plen = strlen(pat);
    const char *p = start;
    while (p && p + plen <= end) {
        const char *q = memmem(p, (size_t)(end - p), pat, plen);
        if (!q) return NULL;
        const char *r = q + plen;
        while (r < end && (*r == ' ' || *r == '\t' || *r == '\n' || *r == '\r')) r++;
        if (r < end && *r == ':') {
            r++;
            while (r < end && (*r == ' ' || *r == '\t' || *r == '\n' || *r == '\r')) r++;
            return r;
        }
        p = q + plen;
    }
    return NULL;
}
// span of object/array starting at p: returns pointer just after matching close
static const char *json_span(const char *p) {
    if (!p) return NULL;
    char open = *p;
    char close = open == '{' ? '}' : (open == '[' ? ']' : 0);
    if (!close) return NULL;
    int depth = 0;
    int in_str = 0;
    const char *q = p;
    while (*q) {
        char c = *q;
        if (in_str) {
            if (c == '\\') { q += 2; continue; }
            if (c == '"') in_str = 0;
        } else {
            if (c == '"') in_str = 1;
            else if (c == open) depth++;
            else if (c == close) { depth--; if (depth == 0) return q + 1; }
        }
        q++;
    }
    return NULL;
}
static int json_str(const char *start, const char *end, const char *key, char *out, size_t n) {
    const char *v = json_value(start, end, key);
    if (!v || v >= end || *v != '"') return 0;
    v++;
    size_t i = 0;
    while (v < end && *v != '"' && i + 1 < n) {
        if (*v == '\\' && v + 1 < end) { v++; }
        out[i++] = *v++;
    }
    out[i] = 0;
    return 1;
}
static int json_int(const char *start, const char *end, const char *key, int def) {
    const char *v = json_value(start, end, key);
    if (!v || v >= end) return def;
    return (int)strtol(v, NULL, 0);
}
static int json_bool(const char *start, const char *end, const char *key, int def) {
    const char *v = json_value(start, end, key);
    if (!v || v >= end) return def;
    if (*v == 't') return 1;
    if (*v == 'f') return 0;
    return def;
}

// ---------- key name table ----------
typedef struct { const char *name; int code; } KeyName;
static const KeyName KEY_TABLE[] = {
    {"DPAD_UP",103},{"DPAD_DOWN",108},{"DPAD_LEFT",105},{"DPAD_RIGHT",106},{"DPAD_CENTER",232},
    {"BACK",158},{"HOME",172},{"SETTINGS",176},{"VOLUME_UP",115},{"VOLUME_DOWN",114},{"VOLUME_MUTE",113},
    {"POWER",116},{"MENU",127},{"ENTER",28},{"ESCAPE",1},{"DEL",111},
    {"0",11},{"1",2},{"2",3},{"3",4},{"4",5},{"5",6},{"6",7},{"7",8},{"8",9},{"9",10},
    {"F1",59},{"F2",60},{"F3",61},{"F4",62},{"F5",63},{"F6",64},{"F7",65},{"F8",66},
    {"F9",67},{"F10",68},{"F11",87},{"F12",88},
    {"PAGE_UP",104},{"PAGE_DOWN",109},{"CHANNEL_UP",402},{"CHANNEL_DOWN",403},{"POUND",523},
    {"PROG_1",176},{"PROG_2",177},
    {NULL,0}
};
static int key_linux(const char *name) {
    for (int i = 0; KEY_TABLE[i].name; i++) if (!strcmp(KEY_TABLE[i].name, name)) return KEY_TABLE[i].code;
    return -1;
}

// ---------- config ----------
static int load_config_from(const char *path, Config *out) {
    FILE *f = fopen(path, "r");
    if (!f) return 0;
    fseek(f, 0, SEEK_END);
    long sz = ftell(f);
    fseek(f, 0, SEEK_SET);
    if (sz <= 0 || sz > 1024 * 1024) { fclose(f); return 0; }
    char *buf = malloc((size_t)sz + 1);
    if (!buf) { fclose(f); return 0; }
    if (fread(buf, 1, (size_t)sz, f) != (size_t)sz) { free(buf); fclose(f); return 0; }
    buf[sz] = 0;
    fclose(f);
    const char *end = buf + sz;
    Config c;
    memset(&c, 0, sizeof c);
    c.passthrough = 1;
    snprintf(c.virtual_name, sizeof c.virtual_name, "%s", VIRTUAL_NAME);
    c.passthrough = json_bool(buf, end, "passthrough", 1);
    char vn[64];
    if (json_str(buf, end, "virtual", vn, sizeof vn)) snprintf(c.virtual_name, sizeof c.virtual_name, "%s", vn);
    const char *maps_v = json_value(buf, end, "maps");
    if (maps_v && *maps_v == '[') {
        const char *arr_end = json_span(maps_v);
        if (arr_end) {
            const char *p = maps_v + 1;
            while (p < arr_end && c.nmaps < MAX_MAP) {
                p = skip_ws(p);
                if (p >= arr_end || *p == ']') break;
                if (*p == ',') { p++; continue; }
                if (*p != '{') { p++; continue; }
                const char *oe = json_span(p);
                if (!oe) break;
                MapEntry *m = &c.maps[c.nmaps];
                if (json_str(p, oe, "device", m->device, sizeof m->device) &&
                    json_str(p, oe, "type", m->type, sizeof m->type) &&
                    json_str(p, oe, "name", m->name, sizeof m->name)) {
                    m->linux_key = json_int(p, oe, "linux_key", -1);
                    if (m->linux_key >= 0) c.nmaps++;
                }
                p = oe;
            }
        }
    }
    free(buf);
    *out = c;
    return 1;
}
static void reload_config(void) {
    Config c;
    int loaded = 0;
    struct stat sp, sf;
    int hp = stat(CONFIG_PATH, &sp) == 0;
    int hf = stat(FALLBACK_CONFIG, &sf) == 0;
    if (hp && hf) {
        if (sf.st_mtime > sp.st_mtime) loaded = load_config_from(FALLBACK_CONFIG, &c);
        else loaded = load_config_from(CONFIG_PATH, &c);
        if (!loaded) loaded = load_config_from(hp ? CONFIG_PATH : FALLBACK_CONFIG, &c);
    } else if (hp) {
        loaded = load_config_from(FALLBACK_CONFIG, &c);
        if (!loaded) loaded = load_config_from(CONFIG_PATH, &c);
    } else if (hf) {
        loaded = load_config_from(CONFIG_PATH, &c);
        if (!loaded) loaded = load_config_from(FALLBACK_CONFIG, &c);
    }
    if (!loaded) loaded = load_config_from(DEFAULT_CONFIG, &c);
    if (loaded) {
        g_cfg = c;
        logf("config loaded: maps=%d passthrough=%d virtual=%s", g_cfg.nmaps, g_cfg.passthrough, g_cfg.virtual_name);
    } else {
        logf("config load failed, keep old (maps=%d)", g_cfg.nmaps);
    }
}

// ---------- uinput ----------
static int create_uinput(const char *name) {
    int fd = open("/dev/uinput", O_WRONLY | O_NONBLOCK);
    if (fd < 0) fd = open("/dev/input/uinput", O_WRONLY | O_NONBLOCK);
    if (fd < 0) { logf("open uinput failed: %s", strerror(errno)); return -1; }
    struct uinput_user_dev uidev;
    memset(&uidev, 0, sizeof uidev);
    snprintf(uidev.name, UINPUT_MAX_NAME_SIZE, "%s", name);
    uidev.id.bustype = BUS_USB;
    uidev.id.vendor = 0x1209;
    uidev.id.product = 0x0002;
    uidev.id.version = 1;
    if (ioctl(fd, UI_SET_EVBIT, EV_KEY) < 0) logf("UI_SET_EVBIT failed");
    ioctl(fd, UI_SET_EVBIT, EV_SYN);
    ioctl(fd, UI_SET_EVBIT, EV_REL);
    ioctl(fd, UI_SET_RELBIT, REL_X);
    ioctl(fd, UI_SET_RELBIT, REL_Y);
    ioctl(fd, UI_SET_RELBIT, REL_WHEEL);
    ioctl(fd, UI_SET_RELBIT, REL_HWHEEL);
    for (int i = 0; i <= KEY_MAX; i++) ioctl(fd, UI_SET_KEYBIT, i);
    if (write(fd, &uidev, sizeof uidev) < 0) logf("uinput write failed: %s", strerror(errno));
    if (ioctl(fd, UI_DEV_CREATE) < 0) { logf("UI_DEV_CREATE failed: %s", strerror(errno)); close(fd); return -1; }
    return fd;
}
static void emit_key(int code, int val) {
    if (g_uinput < 0) return;
    struct input_event ev;
    memset(&ev, 0, sizeof ev);
    ev.type = EV_KEY; ev.code = (uint16_t)code; ev.value = val;
    if (write(g_uinput, &ev, sizeof ev) < 0) {}
    memset(&ev, 0, sizeof ev);
    ev.type = EV_SYN; ev.code = SYN_REPORT; ev.value = 0;
    if (write(g_uinput, &ev, sizeof ev) < 0) {}
}

static void emit_rel(int code, int val) {
    if (g_uinput < 0) return;
    struct input_event ev;
    memset(&ev, 0, sizeof ev);
    ev.type = EV_REL; ev.code = (uint16_t)code; ev.value = val;
    if (write(g_uinput, &ev, sizeof ev) < 0) {}
    memset(&ev, 0, sizeof ev);
    ev.type = EV_SYN; ev.code = SYN_REPORT; ev.value = 0;
    if (write(g_uinput, &ev, sizeof ev) < 0) {}
}

// ---------- actions ----------
static void run_am(const char *component) {
    pid_t pid = fork();
    if (pid == 0) {
        int devnull = open("/dev/null", O_RDWR);
        if (devnull >= 0) { dup2(devnull, 0); dup2(devnull, 1); dup2(devnull, 2); }
        execl("/system/bin/am", "am", "start", "--user", "0", "-n", component, (char *)NULL);
        _exit(127);
    }
}
static void do_action(const char *name) {
    logf("action: %s", name);
    if (!strcmp(name, "home")) run_am("com.tvkit.box/.HomeActivity");
    else if (!strcmp(name, "open_settings") || !strcmp(name, "settings")) run_am("com.tvkit.box/.SettingsActivity");
    else if (!strcmp(name, "open_toolbox") || !strcmp(name, "toolbox")) run_am("com.tvkit.box/.ToolboxActivity");
    else if (!strncmp(name, "launch:", 7)) run_am(name + 7);
}

// ---------- capture stream ----------
static int any_capture(void) {
    for (int i = 0; i < g_nclients; i++) if (g_clients[i] >= 0) return 1;
    return 0;
}
static void close_all_clients(void) {
    for (int i = 0; i < g_nclients; i++) {
        if (g_clients[i] >= 0) {
            epoll_ctl(g_epoll, EPOLL_CTL_DEL, g_clients[i], NULL);
            close(g_clients[i]);
            g_clients[i] = -1;
        }
    }
    g_nclients = 0;
    logf("capture end");
}
static void send_capture(const Device *d, int code, int value) {
    if (g_nclients <= 0) return;
    g_cap_last = time(NULL);
    char b64[512];
    b64enc((const unsigned char *)d->name, (int)strlen(d->name), b64);
    char line[768];
    snprintf(line, sizeof line, "CAP %s %d %d\n", b64, code, value);
    for (int i = 0; i < g_nclients; i++) {
        if (g_clients[i] >= 0) {
            ssize_t r = write(g_clients[i], line, strlen(line));
            (void)r;
        }
    }
}

// ---------- devices ----------
static int is_key_only_device(int fd) {
    unsigned long evbits[1] = {0};
    unsigned long keybits[(KEY_MAX / (8 * sizeof(long))) + 1];
    unsigned long absbits[1] = {0};
    unsigned long relbits[1] = {0};
    memset(keybits, 0, sizeof keybits);
    if (ioctl(fd, EVIOCGBIT(0, sizeof evbits), evbits) < 0) return 0;
    if (!(evbits[0] & (1UL << EV_KEY))) return 0;
    if (evbits[0] & (1UL << EV_ABS))
        return 0;
    if (ioctl(fd, EVIOCGBIT(EV_KEY, sizeof keybits), keybits) < 0) return 0;
    return 1;
}

static void close_devices(void) {
    for (int i = 0; i < g_ndevs; i++) {
        if (g_devs[i].fd >= 0) {
            if (g_epoll >= 0) epoll_ctl(g_epoll, EPOLL_CTL_DEL, g_devs[i].fd, NULL);
            ioctl(g_devs[i].fd, EVIOCGRAB, 0);
            close(g_devs[i].fd);
        }
    }
    g_ndevs = 0;
}

static void rescan_devices(void) {
    close_devices();
    for (int i = 0; i < 32 && g_ndevs < MAX_DEV; i++) {
        char path[64];
        snprintf(path, sizeof path, "/dev/input/event%d", i);
        int fd = open(path, O_RDONLY | O_NONBLOCK);
        if (fd < 0) continue;
        char name[128] = {0};
        if (ioctl(fd, EVIOCGNAME(sizeof name - 1), name) < 0) { close(fd); continue; }
        if (!strcmp(name, g_cfg.virtual_name) || !strcmp(name, VIRTUAL_NAME)) { close(fd); continue; }
        if (!is_key_only_device(fd)) { close(fd); continue; }
        struct input_id id;
        memset(&id, 0, sizeof id);
        ioctl(fd, EVIOCGID, &id);
        Device *d = &g_devs[g_ndevs];
        memset(d, 0, sizeof *d);
        d->fd = fd;
        snprintf(d->name, sizeof d->name, "%s", name);
        d->vendor = id.vendor; d->product = id.product; d->bustype = id.bustype;
        if (ioctl(fd, EVIOCGRAB, 1) == 0) {
            logf("grabbed %s", d->name);
        } else {
            logf("grab failed %s: %s", d->name, strerror(errno));
            close(fd);
            continue;
        }
        struct epoll_event ev;
        memset(&ev, 0, sizeof ev);
        ev.events = EPOLLIN;
        ev.data.fd = fd;
        epoll_ctl(g_epoll, EPOLL_CTL_ADD, fd, &ev);
        g_ndevs++;
    }
    logf("devices: %d", g_ndevs);
}

static Device *dev_by_fd(int fd) {
    for (int i = 0; i < g_ndevs; i++) if (g_devs[i].fd == fd) return &g_devs[i];
    return NULL;
}

// find map for device+linux key: exact device name first, then "*"
static MapEntry *find_map(const char *devname, int code) {
    for (int pass = 0; pass < 2; pass++) {
        for (int i = 0; i < g_cfg.nmaps; i++) {
            MapEntry *m = &g_cfg.maps[i];
            if (m->linux_key != code) continue;
            if (pass == 0 && !strcmp(m->device, devname)) return m;
            if (pass == 1 && !strcmp(m->device, "*")) return m;
        }
    }
    return NULL;
}

static void handle_device_event(Device *d, const struct input_event *ev) {
    if (ev->type == EV_REL) { emit_rel((int)ev->code, ev->value); return; }
    if (ev->type != EV_KEY) return;
    if (any_capture()) {
        if (ev->code == KEY_MENU) {
            emit_key((int)ev->code, ev->value);
            return;
        }
        send_capture(d, (int)ev->code, ev->value);
        return;
    }
    MapEntry *m = find_map(d->name, (int)ev->code);
    if (!m) {
        if (g_cfg.passthrough) emit_key((int)ev->code, ev->value);
        return;
    }
    if (!strcmp(m->type, "key")) {
        int target = key_linux(m->name);
        if (target >= 0) emit_key(target, ev->value);
        else if (g_cfg.passthrough) emit_key((int)ev->code, ev->value);
    } else if (!strcmp(m->type, "action")) {
        if (ev->value == 1) do_action(m->name);
    }
}

// ---------- socket ----------
static int make_listen(void) {
    int s = socket(AF_UNIX, SOCK_STREAM, 0);
    if (s < 0) return -1;
    struct sockaddr_un sa;
    memset(&sa, 0, sizeof sa);
    sa.sun_family = AF_UNIX;
    sa.sun_path[0] = '\0';
    snprintf(sa.sun_path + 1, sizeof(sa.sun_path) - 1, "%s", SOCKET_NAME);
    socklen_t len = (socklen_t)(offsetof(struct sockaddr_un, sun_path) + 1 + strlen(SOCKET_NAME));
    if (bind(s, (struct sockaddr *)&sa, len) < 0) { logf("bind failed: %s", strerror(errno)); close(s); return -1; }
    if (listen(s, 4) < 0) { logf("listen failed"); close(s); return -1; }
    return s;
}

static void handle_client(int cfd) {
    char buf[256];
    ssize_t n = read(cfd, buf, sizeof buf - 1);
    if (n <= 0) return;
    buf[n] = 0;
    char *nl = strchr(buf, '\n');
    if (nl) *nl = 0;
    if (!strcmp(buf, "STATUS")) {
        char out[128];
        int m = snprintf(out, sizeof out, "OK status maps=%d devs=%d\n", g_cfg.nmaps, g_ndevs);
        ssize_t r = write(cfd, out, (size_t)m); (void)r;
    } else if (!strcmp(buf, "RELOAD")) {
        reload_config();
        ssize_t r = write(cfd, "OK reloaded\n", 12); (void)r;
    } else if (!strcmp(buf, "CAPTURE")) {
        if (g_nclients < MAX_CLI) {
            g_clients[g_nclients++] = cfd;
            struct epoll_event cev;
            memset(&cev, 0, sizeof cev);
            cev.events = EPOLLIN | EPOLLRDHUP;
            cev.data.fd = cfd;
            epoll_ctl(g_epoll, EPOLL_CTL_ADD, cfd, &cev);
            g_cap_last = time(NULL);
            logf("capture start (clients=%d)", g_nclients);
            ssize_t r = write(cfd, "OK capture\n", 11); (void)r;
            return; // keep open
        }
        ssize_t r = write(cfd, "ERR busy\n", 9); (void)r;
    } else {
        ssize_t r = write(cfd, "ERR unknown\n", 12); (void)r;
    }
    close(cfd);
}

static void on_sig(int sig) {
    char c = (char)sig;
    ssize_t r = write(g_sigpipe[1], &c, 1);
    (void)r;
}

int main(int argc, char **argv) {
    (void)argc; (void)argv;
    g_log = fopen(LOG_PATH, "a");
    logf("=== tvkeyd start ===");
    signal(SIGPIPE, SIG_IGN);
    signal(SIGCHLD, SIG_IGN);
    struct sigaction sa;
    memset(&sa, 0, sizeof sa);
    sa.sa_handler = on_sig;
    sigaction(SIGTERM, &sa, NULL);
    sigaction(SIGINT, &sa, NULL);
    sigaction(SIGHUP, &sa, NULL);
    if (pipe(g_sigpipe) < 0) { logf("pipe failed"); return 1; }
    fcntl(g_sigpipe[0], F_SETFL, O_NONBLOCK);
    fcntl(g_sigpipe[1], F_SETFL, O_NONBLOCK);

    memset(&g_cfg, 0, sizeof g_cfg);
    g_cfg.passthrough = 1;
    snprintf(g_cfg.virtual_name, sizeof g_cfg.virtual_name, "%s", VIRTUAL_NAME);
    reload_config();

    g_epoll = epoll_create1(0);
    if (g_epoll < 0) { logf("epoll_create failed"); return 1; }

    g_uinput = create_uinput(g_cfg.virtual_name);
    if (g_uinput < 0) { logf("uinput unavailable - degraded (no output device)"); }

    g_inotify = inotify_init1(IN_NONBLOCK);
    if (g_inotify >= 0) {
        inotify_add_watch(g_inotify, "/dev/input", IN_CREATE | IN_DELETE | IN_ATTRIB | IN_MOVED_TO | IN_MOVED_FROM);
        struct epoll_event ev;
        memset(&ev, 0, sizeof ev);
        ev.events = EPOLLIN; ev.data.fd = g_inotify;
        epoll_ctl(g_epoll, EPOLL_CTL_ADD, g_inotify, &ev);
    }

    g_listen = make_listen();
    if (g_listen >= 0) {
        fcntl(g_listen, F_SETFL, O_NONBLOCK);
        struct epoll_event ev;
        memset(&ev, 0, sizeof ev);
        ev.events = EPOLLIN; ev.data.fd = g_listen;
        epoll_ctl(g_epoll, EPOLL_CTL_ADD, g_listen, &ev);
    }
    {
        struct epoll_event ev;
        memset(&ev, 0, sizeof ev);
        ev.events = EPOLLIN; ev.data.fd = g_sigpipe[0];
        epoll_ctl(g_epoll, EPOLL_CTL_ADD, g_sigpipe[0], &ev);
    }
    rescan_devices();

    struct epoll_event events[MAX_EVENTS];
    int run = 1;
    while (run) {
        int n = epoll_wait(g_epoll, events, MAX_EVENTS, 1000);
        if (n < 0) {
            if (errno == EINTR) continue;
            logf("epoll_wait: %s", strerror(errno));
            break;
        }
        if (n == 0) {
            if (any_capture() && time(NULL) - g_cap_last > 120) {
                logf("capture timeout, restoring input");
                close_all_clients();
            }
            continue;
        }
        for (int i = 0; i < n; i++) {
            int fd = events[i].data.fd;
            uint32_t evs = events[i].events;
            if (fd == g_sigpipe[0]) {
                char c;
                while (read(g_sigpipe[0], &c, 1) == 1) {
                    if (c == SIGHUP) reload_config();
                    else if (c == SIGTERM || c == SIGINT) run = 0;
                }
            } else if (fd == g_inotify) {
                char buf[1024];
                while (read(g_inotify, buf, sizeof buf) > 0) {}
                logf("input hotplug");
                rescan_devices();
            } else if (fd == g_listen) {
                int cfd = accept4(g_listen, NULL, NULL, SOCK_CLOEXEC);
                if (cfd >= 0) handle_client(cfd);
            } else if (g_inotify >= 0 && fd == g_inotify) {
                // unreachable
            } else if ((evs & (EPOLLHUP | EPOLLERR)) && dev_by_fd(fd) == NULL) {
                // client hangup
                for (int j = 0; j < g_nclients; j++) {
                    if (g_clients[j] == fd) { close(fd); g_clients[j] = -1; }
                }
                for (int j = 0; j < g_nclients; j++) if (g_clients[j] < 0) { g_clients[j] = g_clients[--g_nclients]; break; }
                if (!any_capture()) logf("capture end");
            } else {
                Device *d = dev_by_fd(fd);
                if (d) {
                    struct input_event iev[32];
                    ssize_t r = read(fd, iev, sizeof iev);
                    if (r <= 0) { if (r == 0 || errno != EAGAIN) { logf("device removed: %s", d->name); rescan_devices(); } }
                    else {
                        int cnt = (int)(r / (ssize_t)sizeof(struct input_event));
                        for (int k = 0; k < cnt; k++) handle_device_event(d, &iev[k]);
                    }
                } else {
                    // maybe capture client closed
                    int found = 0;
                    for (int j = 0; j < g_nclients; j++) if (g_clients[j] == fd) { found = 1; break; }
                    if (found) {
                        char tmp[64];
                        ssize_t rr = read(fd, tmp, sizeof tmp);
                        if (rr <= 0) {
                            close(fd);
                            for (int j = 0; j < g_nclients; j++) if (g_clients[j] == fd) { g_clients[j] = g_clients[--g_nclients]; break; }
                            if (!any_capture()) logf("capture end");
                        }
                    }
                }
            }
        }
    }
    logf("=== tvkeyd exit ===");
    close_devices();
    if (g_uinput >= 0) {
        ioctl(g_uinput, UI_DEV_DESTROY);
        close(g_uinput);
    }
    return 0;
}
