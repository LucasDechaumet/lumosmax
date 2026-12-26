#!/bin/zsh
# Télécharge MPVKit 1.1.1 et FFmpeg n9.1, puis assemble le moteur vidéo dans Frameworks/. À lancer une fois.
set -e
M=${0:A:h}; T=$(mktemp -d)
git clone -q --depth 1 -b 1.1.1 https://github.com/mpvkit/MPVKit.git $T/MPVKit
git clone -q --depth 1 -b n9.1 https://github.com/FFmpeg/FFmpeg.git $T/FFmpeg
swift package --package-path $T/MPVKit resolve
$M/preparer.sh $T/MPVKit/.build/artifacts/mpvkit $T/FFmpeg $M/Frameworks
