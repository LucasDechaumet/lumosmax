#!/bin/zsh
# Compile l'app pour le simulateur et n'affiche que l'essentiel.
cd "$(dirname "$0")"
xcodebuild -project LumosMax.xcodeproj -scheme LumosMax -destination "platform=iOS Simulator,name=${1:-iPhone 17}" -derivedDataPath build/dd -clonedSourcePackagesDirPath build/packages build > build/log.txt 2>&1
grep -E "error:|LumosMax/.*warning: |BUILD" build/log.txt | sed "s|$PWD/LumosMax/||" | sort -u | head -${2:-40}
