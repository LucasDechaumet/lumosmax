// AES de FFmpeg, confié à CommonCrypto (iOS). Sert aux flux HLS chiffrés.
#include <CommonCrypto/CommonCryptor.h>
#include <string.h>
#include "libavutil/aes.h"
#include "libavutil/error.h"
#include "libavutil/mem.h"

struct AVAES { uint8_t key[32]; size_t length; };
const int av_aes_size = sizeof(struct AVAES);

struct AVAES *av_aes_alloc(void) { return av_mallocz(sizeof(struct AVAES)); }

int av_aes_init(struct AVAES *a, const uint8_t *key, int bits, int decrypt) {
    if (bits != 128 && bits != 192 && bits != 256) return AVERROR(EINVAL);
    a->length = bits / 8;
    memcpy(a->key, key, a->length);
    return 0;
}

void av_aes_crypt(struct AVAES *a, uint8_t *dst, const uint8_t *src, int count, uint8_t *iv, int decrypt) {
    size_t size = (size_t)count * 16, done = 0;
    uint8_t next[16];
    if (count <= 0) return;
    if (iv && decrypt) memcpy(next, src + size - 16, 16);   // avant l'écriture : src et dst peuvent être le même tampon
    CCCrypt(decrypt ? kCCDecrypt : kCCEncrypt, kCCAlgorithmAES, iv ? 0 : kCCOptionECBMode, a->key, a->length, iv, src, size, dst, size, &done);
    if (iv) memcpy(iv, decrypt ? next : dst + size - 16, 16);
}
