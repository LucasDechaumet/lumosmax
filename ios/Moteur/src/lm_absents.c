// Fonctions de chiffrement de FFmpeg que Lumos Max n'utilise pas : elles répondent « non pris en charge ».
#include "libavutil/error.h"
#include "libavformat/url.h"
#include "libavformat/tls.h"

static int absent_open(URLContext *h, const char *uri, int flags) { return AVERROR(ENOSYS); }
const URLProtocol ff_dtls_protocol = { .name = "dtls", .url_open = absent_open, .flags = URL_PROTOCOL_FLAG_NETWORK };
const URLProtocol ff_ffrtmpcrypt_protocol = { .name = "ffrtmpcrypt", .url_open = absent_open, .flags = URL_PROTOCOL_FLAG_NETWORK };

int ff_tls_set_external_socket(URLContext *h, URLContext *sock) { return AVERROR(ENOSYS); }
int ff_dtls_export_materials(URLContext *h, char *m, size_t n) { return AVERROR(ENOSYS); }
int ff_ssl_read_key_cert(char *ku, char *cu, char *k, size_t kn, char *c, size_t cn, char **f) { return AVERROR(ENOSYS); }
int ff_ssl_gen_key_cert(char *k, size_t kn, char *c, size_t cn, char **f) { return AVERROR(ENOSYS); }

int ff_rtmpe_gen_pub_key(URLContext *h, uint8_t *buf) { return AVERROR(ENOSYS); }
int ff_rtmpe_compute_secret_key(URLContext *h, const uint8_t *s, const uint8_t *c, int type) { return AVERROR(ENOSYS); }
void ff_rtmpe_encrypt_sig(URLContext *h, uint8_t *sig, const uint8_t *digest, int type) {}
int ff_rtmpe_update_keystream(URLContext *h) { return AVERROR(ENOSYS); }
void ff_asfcrypt_dec(const uint8_t key[20], uint8_t *data, int len) {}
