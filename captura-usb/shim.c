/* Registrador de transferências de controle USB. Só repassa e anota; não altera nada.
 * Entra no lugar da libusb1.0.so do app antigo e depende da original, renomeada libusbreal.so. */
#include <android/log.h>
#include <dlfcn.h>
#include <stdatomic.h>
#include <stdint.h>
#include <stdio.h>

#define TAG "THGUSB"

typedef int (*control_fn)(void *, uint8_t, uint8_t, uint16_t, uint16_t,
                          unsigned char *, uint16_t, unsigned int);

static atomic_uint seq;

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
        __android_log_print(ANDROID_LOG_INFO, TAG, "#%u %s +%d %s", n, dir, off, line);
    }
}

__attribute__((visibility("default")))
int libusb_control_transfer(void *h, uint8_t type, uint8_t req, uint16_t value,
                            uint16_t index, unsigned char *data, uint16_t len,
                            unsigned int timeout) {
    static control_fn real;
    if (!real) {
        void *lib = dlopen("libusbreal.so", RTLD_NOW);
        if (lib) real = (control_fn)dlsym(lib, "libusb_control_transfer");
        if (!real) {
            __android_log_print(ANDROID_LOG_ERROR, TAG, "original nao encontrada: %s", dlerror());
            return -99; /* LIBUSB_ERROR_OTHER */
        }
    }
    unsigned n = atomic_fetch_add(&seq, 1);
    __android_log_print(ANDROID_LOG_INFO, TAG, "#%u REQ type=%02x req=%02x value=%04x index=%04x len=%u",
                        n, type, req, value, index, len);
    if (!(type & 0x80)) dump(n, "OUT", data, len);
    int r = real(h, type, req, value, index, data, len, timeout);
    __android_log_print(ANDROID_LOG_INFO, TAG, "#%u RET %d", n, r);
    if ((type & 0x80) && r > 0) dump(n, "IN", data, r);
    return r;
}
