# Moteur vidéo

mpv et FFmpeg, à partir de [MPVKit](https://github.com/mpvkit/MPVKit) 1.1.1 (LGPL). La différence : tout le chiffrement est confié à iOS.

- `src/lm_tls.m` remplace `tls_gnutls.c` de FFmpeg n9.1 : connexions HTTPS par Network.framework.
- `src/lm_aes.c` remplace l'AES de FFmpeg : flux HLS chiffrés par CommonCrypto.
- `src/lm_absents.c` : RTMPE, DTLS et anciens formats ASF protégés ne sont pas pris en charge.

GnuTLS, Nettle, GMP et OpenSSL ne sont plus dans l'app. Ces fichiers sont sous LGPL 2.1 ou ultérieure, comme FFmpeg.

`./construire.sh` télécharge les sources et crée `Frameworks/` (environ 170 Mo, hors dépôt).
