/* Registrador USB, segunda versão: entra no lugar de CADA uma das duas libusb do app antigo.
 * Compilar com -DSHIM="nome" -DREAL="original-renomeada.so". Só repassa e anota. */
#define _GNU_SOURCE
#include <android/log.h>
#include <dlfcn.h>
#include <stdatomic.h>
#include <stdint.h>
#include <string.h>

#define EXPORT __attribute__((visibility("default")))
#define LOG(...) __android_log_print(ANDROID_LOG_INFO, "THGUSB", __VA_ARGS__)
#define FAIL (-99) /* LIBUSB_ERROR_OTHER */

static atomic_uint seq, bulk_seen, submit_seen;

__attribute__((constructor)) static void loaded(void) { LOG("%s CARREGADO", SHIM); }

static void *real(const char *name) {
    static void *lib;
    if (!lib) lib = dlopen(REAL, RTLD_NOW);
    void *f = lib ? dlsym(lib, name) : 0;
    if (!f) LOG("%s original nao encontrada: %s", SHIM, name);
    return f;
}

static const char *base(const void *addr) {
    Dl_info i;
    if (!dladdr(addr, &i) || !i.dli_fname) return "?";
    const char *s = strrchr(i.dli_fname, '/');
    return s ? s + 1 : i.dli_fname;
}
#define CALLER base(__builtin_return_address(0))

static void dump(unsigned n, const char *dir, const unsigned char *d, int len) {
    static const char hex[] = "0123456789abcdef";
    char line[1025];
    for (int off = 0; d && off < len; off += 512) {
        int c = len - off > 512 ? 512 : len - off;
        for (int i = 0; i < c; i++) {
            line[2 * i] = hex[d[off + i] >> 4];
            line[2 * i + 1] = hex[d[off + i] & 15];
        }
        line[2 * c] = 0;
        LOG("%s #%u %s +%d %s", SHIM, n, dir, off, line);
    }
}

typedef int (*control_fn)(void *, uint8_t, uint8_t, uint16_t, uint16_t, unsigned char *, uint16_t, unsigned);

EXPORT int libusb_control_transfer(void *h, uint8_t type, uint8_t req, uint16_t value, uint16_t index,
                                   unsigned char *data, uint16_t len, unsigned timeout) {
    static control_fn f;
    if (!f) f = (control_fn)real("libusb_control_transfer");
    if (!f) return FAIL;
    unsigned n = atomic_fetch_add(&seq, 1);
    LOG("%s #%u REQ de=%s h=%p type=%02x req=%02x value=%04x index=%04x len=%u",
        SHIM, n, CALLER, h, type, req, value, index, len);
    if (!(type & 0x80)) dump(n, "OUT", data, len);
    int r = f(h, type, req, value, index, data, len, timeout);
    LOG("%s #%u RET %d", SHIM, n, r);
    if ((type & 0x80) && r > 0) dump(n, "IN", data, r);
    return r;
}

#define HOOK(name, params, args, fmt, ...)                                   \
    EXPORT int name params {                                                 \
        static int (*f) params;                                              \
        if (!f) f = (int (*) params)real(#name);                             \
        if (!f) return FAIL;                                                 \
        int r = f args;                                                      \
        LOG("%s OP " #name " de=%s h=%p " fmt " -> %d", SHIM, CALLER, h, __VA_ARGS__, r); \
        return r;                                                            \
    }

HOOK(libusb_claim_interface, (void *h, int i), (h, i), "if=%d", i)
HOOK(libusb_release_interface, (void *h, int i), (h, i), "if=%d", i)
HOOK(libusb_detach_kernel_driver, (void *h, int i), (h, i), "if=%d", i)
HOOK(libusb_attach_kernel_driver, (void *h, int i), (h, i), "if=%d", i)
HOOK(libusb_set_interface_alt_setting, (void *h, int i, int a), (h, i, a), "if=%d alt=%d", i, a)
HOOK(libusb_set_configuration, (void *h, int c), (h, c), "config=%d", c)
HOOK(libusb_reset_device, (void *h), (h), "%s", "")
HOOK(libusb_clear_halt, (void *h, unsigned char ep), (h, ep), "ep=%02x", ep)
HOOK(libusb_get_string_descriptor_ascii, (void *h, uint8_t i, unsigned char *d, int l), (h, i, d, l), "indice=%u", i)

/* bulk e interrupt síncronos: só as primeiras ocorrências, para o vídeo não afogar o registro */
#define DATA_HOOK(name)                                                                       \
    EXPORT int name(void *h, unsigned char ep, unsigned char *d, int len, int *got, unsigned t) { \
        static int (*f)(void *, unsigned char, unsigned char *, int, int *, unsigned);        \
        if (!f) f = (int (*)(void *, unsigned char, unsigned char *, int, int *, unsigned))real(#name); \
        if (!f) return FAIL;                                                                  \
        unsigned n = atomic_fetch_add(&bulk_seen, 1);                                         \
        if (n < 60 && !(ep & 0x80)) dump(n, "DATAOUT", d, len > 64 ? 64 : len);               \
        int r = f(h, ep, d, len, got, t);                                                     \
        if (n < 60) LOG("%s OP " #name " #%u de=%s ep=%02x len=%d -> %d recebidos=%d",        \
                        SHIM, n, CALLER, ep, len, r, got ? *got : -1);                        \
        return r;                                                                             \
    }
DATA_HOOK(libusb_bulk_transfer)
DATA_HOOK(libusb_interrupt_transfer)

/* começo da struct libusb_transfer pública */
struct transfer_head {
    void *handle;
    uint8_t flags;
    unsigned char endpoint;
    unsigned char type;
    unsigned int timeout;
    int status, length, actual_length;
    void *callback, *user_data;
    unsigned char *buffer;
};

EXPORT int libusb_submit_transfer(struct transfer_head *x) {
    static int (*f)(struct transfer_head *);
    if (!f) f = (int (*)(struct transfer_head *))real("libusb_submit_transfer");
    if (!f) return FAIL;
    if (x && x->type != 2 /* bulk */) {
        unsigned n = atomic_fetch_add(&submit_seen, 1);
        if (n < 1500) {
            LOG("%s SUBMIT #%u de=%s tipo=%u ep=%02x len=%d", SHIM, n, CALLER, x->type, x->endpoint, x->length);
            if (x->type == 0 && x->buffer) {
                int c = x->buffer[0] & 0x80 ? 8 : x->length;
                dump(n, "SUBMITBUF", x->buffer, c > 520 ? 520 : c);
            }
        }
    }
    return f(x);
}
