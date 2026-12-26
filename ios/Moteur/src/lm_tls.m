// Protocole « tls » de FFmpeg, au-dessus de Network.framework : le chiffrement est entièrement celui d'iOS.
// Remplace tls_gnutls.c. FFmpeg est sous LGPL 2.1 ou ultérieure ; ce fichier aussi.
#import <Foundation/Foundation.h>
#import <Network/Network.h>
#include "libavutil/avstring.h"
#include "libavutil/error.h"
#include "libavutil/log.h"
#include "libavutil/opt.h"
#include "libavutil/time.h"
#include "libavformat/url.h"
#include "libavformat/tls.h"

enum { LM_MAX_READ = 256 * 1024 };

static int lm_code(nw_error_t e) {
    int code = nw_error_get_error_code(e);
    return nw_error_get_error_domain(e) == nw_error_domain_posix && code > 0 ? AVERROR(code) : AVERROR(EIO);
}

@interface LMLink : NSObject {
@public
    nw_connection_t connection;
    dispatch_queue_t queue;
    NSCondition *lock;
    BOOL ready, closed, reading;
    int error;
    dispatch_data_t data;
    size_t offset;
}
- (void)fail:(int)code;
- (void)receive;
@end

@implementation LMLink
- (void)fail:(int)code { [lock lock]; if (!error) error = code; [lock broadcast]; [lock unlock]; }

// À appeler verrou tenu : une seule lecture à la fois, relancée quand le tampon est vide.
- (void)receive {
    if (reading || closed || error) return;
    reading = YES;
    nw_connection_receive(connection, 1, LM_MAX_READ, ^(dispatch_data_t content, nw_content_context_t context, bool complete, nw_error_t e) {
        [self->lock lock];
        self->reading = NO;
        if (content) { self->data = content; self->offset = 0; }
        if (complete && (!context || nw_content_context_get_is_final(context))) self->closed = YES;
        if (e && !self->error) self->error = lm_code(e);
        [self->lock broadcast];
        [self->lock unlock];
    });
}
@end

typedef struct LMContext {
    TLSShared shared;   // en premier : porte la classe et les options communes
    int64_t timeout;
    void *link;
} LMContext;

static LMLink *lm_link(URLContext *h) { return (__bridge LMLink *)((LMContext *)h->priv_data)->link; }

// Verrou tenu : attend 0,1 s au plus, puis dit s'il faut abandonner.
static int lm_wait(URLContext *h, LMLink *l, int64_t since, int64_t limit) {
    [l->lock waitUntilDate:[NSDate dateWithTimeIntervalSinceNow:0.1]];
    if (ff_check_interrupt(&h->interrupt_callback)) return AVERROR_EXIT;
    if (limit > 0 && av_gettime_relative() - since > limit) return AVERROR(ETIMEDOUT);
    return 0;
}

static int lm_close(URLContext *h) {
    LMContext *c = h->priv_data;
    if (c->link) {
        LMLink *l = (__bridge_transfer LMLink *)c->link;
        c->link = NULL;
        [l->lock lock]; l->closed = YES; [l->lock unlock];
        if (l->connection) nw_connection_cancel(l->connection);
    }
    return 0;
}

static int lm_open(URLContext *h, const char *uri, int flags, AVDictionary **options) {
    LMContext *c = h->priv_data;
    TLSShared *s = &c->shared;
    int port = -1, ret;
    if (s->listen || s->external_sock) return AVERROR(ENOSYS);
    if ((ret = ff_tls_parse_host(s, s->underlying_host, sizeof(s->underlying_host), &port, uri)) < 0) return ret;
    if (port <= 0 || port > 65535) return AVERROR(EINVAL);
    if (c->timeout > 0) h->rw_timeout = c->timeout;

    @autoreleasepool {
        LMLink *l = [LMLink new];
        l->lock = [NSCondition new];
        l->queue = dispatch_queue_create("lumosmax.tls", DISPATCH_QUEUE_SERIAL);
        char service[8];
        snprintf(service, sizeof(service), "%d", port);
        BOOL verify = s->verify != 0, named = !s->numerichost;
        NSString *name = @(s->host);
        dispatch_queue_t queue = l->queue;
        nw_parameters_t parameters = nw_parameters_create_secure_tcp(^(nw_protocol_options_t o) {
            sec_protocol_options_t sec = nw_tls_copy_sec_protocol_options(o);
            if (named) sec_protocol_options_set_tls_server_name(sec, name.UTF8String);
            // Beaucoup de serveurs IPTV sont anciens : TLS 1.0 reste accepté.
#pragma clang diagnostic push
#pragma clang diagnostic ignored "-Wdeprecated-declarations"
            sec_protocol_options_set_min_tls_protocol_version(sec, tls_protocol_version_TLSv10);
#pragma clang diagnostic pop
            if (!verify)
                sec_protocol_options_set_verify_block(sec, ^(sec_protocol_metadata_t m, sec_trust_t t, sec_protocol_verify_complete_t done) { done(true); }, queue);
        }, ^(nw_protocol_options_t o) { nw_tcp_options_set_no_delay(o, true); });
        l->connection = nw_connection_create(nw_endpoint_create_host(s->underlying_host, service), parameters);
        if (!l->connection) return AVERROR(EIO);
        c->link = (__bridge_retained void *)l;
        nw_connection_set_queue(l->connection, l->queue);
        __weak LMLink *weak = l;
        nw_connection_set_state_changed_handler(l->connection, ^(nw_connection_state_t state, nw_error_t e) {
            LMLink *k = weak;
            if (!k) return;
            if (state == nw_connection_state_ready) { [k->lock lock]; k->ready = YES; [k->lock broadcast]; [k->lock unlock]; }
            else if (state == nw_connection_state_failed || (state == nw_connection_state_waiting && e)) [k fail:e ? lm_code(e) : AVERROR(EIO)];
            else if (state == nw_connection_state_cancelled) [k fail:AVERROR_EXIT];
        });
        nw_connection_start(l->connection);

        int64_t start = av_gettime_relative();
        ret = 0;
        [l->lock lock];
        while (!l->ready && !l->error && !(ret = lm_wait(h, l, start, h->rw_timeout))) {}
        if (!ret && !l->ready) ret = l->error;
        [l->lock unlock];
    }
    if (ret < 0) {
        av_log(h, AV_LOG_ERROR, "TLS connection to %s failed: %s\n", s->underlying_host, av_err2str(ret));
        lm_close(h);
    }
    return ret < 0 ? ret : 0;
}

static int lm_read(URLContext *h, uint8_t *buf, int size) {
    LMLink *l = lm_link(h);
    int ret = 0;
    @autoreleasepool {
        [l->lock lock];
        if (!l->data) {
            [l receive];
            if (!l->data && !l->closed && !l->error && !(h->flags & AVIO_FLAG_NONBLOCK))
                [l->lock waitUntilDate:[NSDate dateWithTimeIntervalSinceNow:0.1]];
        }
        if (l->data) {
            size_t total = dispatch_data_get_size(l->data), from = l->offset, want = FFMIN((size_t)size, total - from);
            dispatch_data_apply(l->data, ^bool(dispatch_data_t region, size_t at, const void *bytes, size_t length) {
                size_t a = FFMAX(at, from), b = FFMIN(at + length, from + want);
                if (a < b) memcpy(buf + (a - from), (const uint8_t *)bytes + (a - at), b - a);
                return at + length < from + want;
            });
            l->offset += want;
            // La suite est demandée dès que ce morceau est consommé.
            if (l->offset == total) { l->data = nil; [l receive]; }
            ret = (int)want;
        } else ret = l->error ? l->error : l->closed ? AVERROR_EOF : AVERROR(EAGAIN);
        [l->lock unlock];
    }
    return ret;
}

static int lm_write(URLContext *h, const uint8_t *buf, int size) {
    LMLink *l = lm_link(h);
    int ret = 0;
    @autoreleasepool {
        __block BOOL sent = NO;
        nw_connection_send(l->connection, dispatch_data_create(buf, size, NULL, DISPATCH_DATA_DESTRUCTOR_DEFAULT),
                           NW_CONNECTION_DEFAULT_STREAM_CONTEXT, false, ^(nw_error_t e) {
            [l->lock lock];
            if (e && !l->error) l->error = lm_code(e);
            sent = YES;
            [l->lock broadcast];
            [l->lock unlock];
        });
        int64_t start = av_gettime_relative();
        [l->lock lock];
        while (!sent && !l->error && !(ret = lm_wait(h, l, start, h->rw_timeout))) {}
        if (!ret) ret = l->error;
        [l->lock unlock];
    }
    return ret < 0 ? ret : size;
}

static int lm_short_seek(URLContext *h) { return LM_MAX_READ; }

static const AVOption lm_options[] = {
    TLS_COMMON_OPTIONS(LMContext, shared),
    {"timeout", "Connection and read timeout, in microseconds", offsetof(LMContext, timeout), AV_OPT_TYPE_INT64, { .i64 = 0 }, 0, (double)INT64_MAX, .flags = TLS_OPTFL },
    { NULL }
};

static const AVClass lm_class = { .class_name = "tls", .item_name = av_default_item_name, .option = lm_options, .version = LIBAVUTIL_VERSION_INT };

const URLProtocol ff_tls_protocol = {
    .name = "tls", .url_open2 = lm_open, .url_read = lm_read, .url_write = lm_write, .url_close = lm_close,
    .url_get_short_seek = lm_short_seek, .priv_data_size = sizeof(LMContext), .flags = URL_PROTOCOL_FLAG_NETWORK, .priv_data_class = &lm_class,
};

void ff_gnutls_init(void) {}
void ff_gnutls_deinit(void) {}
