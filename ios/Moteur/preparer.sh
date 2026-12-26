#!/bin/zsh
# Construit le moteur vidéo local : MPVKit 1.1.1, avec tout le chiffrement confié à iOS.
# Usage : preparer.sh <artefacts mpvkit> <sources FFmpeg n9.1> <dossier de sortie, inexistant>
set -e
A=${1:A}; FF=${2:A}; X=${3:A}; M=${0:A:h}; T=$(mktemp -d)
[[ -e $X ]] && { print "Le dossier $X existe déjà"; exit 1 }
mkdir -p $X $T/inc/libavutil
print '#define AV_HAVE_BIGENDIAN 0\n#define AV_HAVE_FAST_UNALIGNED 1' > $T/inc/libavutil/avconfig.h
for l in Libmpv Libavcodec Libavdevice Libavfilter Libavformat Libavutil Libswresample Libswscale Libass Libfreetype Libfribidi Libharfbuzz MoltenVK Libshaderc_combined lcms2 Libplacebo Libdovi Libunibreak Libdav1d Libuavs3d Libuchardet Libbluray; do
  python3 - $A/$l/$l.xcframework $X/$l.xcframework <<'P'
import plistlib,subprocess,sys,os
a,d=sys.argv[1:]; os.mkdir(d); i=plistlib.load(open(a+'/Info.plist','rb'))
i['AvailableLibraries']=[s for s in i['AvailableLibraries'] if s['SupportedPlatform']=='ios' and s.get('SupportedPlatformVariant') in (None,'simulator')]
for s in i['AvailableLibraries']: subprocess.check_call(['cp','-Rc',f"{a}/{s['LibraryIdentifier']}",d])
plistlib.dump(i,open(d+'/Info.plist','wb'))
P
done
swap() { # bibliothèque, tranche, arch, cible, sdk, objets retirés, sources ajoutées
  local f=$X/$1.xcframework/$2/$1.framework/$1 d=$T/$1-$2-$3 o c objs; mkdir -p $d; lipo $f -thin $3 -output $d/l.a; objs=()
  for o in ${=6}; do while ar t $d/l.a | grep -qx $o; do ar d $d/l.a $o; done; done
  for c in ${=7}; do
    xcrun --sdk $5 clang -c -O2 -target $4 -fobjc-arc -Wno-pointer-sign -Wno-unused-command-line-argument -I$T/inc -I$FF $M/src/$c -o $d/${c:r}.o
    objs+=($d/${c:r}.o); done
  ar r $d/l.a $objs 2>/dev/null; ranlib $d/l.a 2>/dev/null
}
for l in Libavformat Libavutil; do
  if [[ $l == Libavformat ]]; then out="tls_gnutls.o rtmpcrypt.o rtmpdh.o asfcrypt.o"; add="lm_tls.m lm_absents.c"
  else out="aes.o aes_init.o blowfish.o camellia.o cast5.o des.o rc4.o tea.o twofish.o xtea.o"; add="lm_aes.c"; fi
  s=ios-arm64; swap $l $s arm64 arm64-apple-ios15.0 iphoneos "$out" "$add"
  lipo -create $T/$l-$s-arm64/l.a -output $X/$l.xcframework/$s/$l.framework/$l
  s=ios-arm64_x86_64-simulator
  swap $l $s arm64 arm64-apple-ios15.0-simulator iphonesimulator "$out" "$add"
  swap $l $s x86_64 x86_64-apple-ios15.0-simulator iphonesimulator "$out" "$add"
  lipo -create $T/$l-$s-arm64/l.a $T/$l-$s-x86_64/l.a -output $X/$l.xcframework/$s/$l.framework/$l
done
du -sh $X
