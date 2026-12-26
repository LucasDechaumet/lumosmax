# Lumos Max

Lecteur IPTV (Xtream Codes et playlists M3U). Aucun contenu n'est fourni avec l'application.

- `android/` : version Android TV. Kotlin et Compose. À ouvrir dans Android Studio, ou `./gradlew assembleRelease` depuis le dossier.
- `ios/` : version iPhone. SwiftUI et mpv, iOS 17 minimum. Lancer d'abord `./Moteur/construire.sh` (une seule fois, télécharge le moteur vidéo). Ensuite, ouvrir `LumosMax.xcodeproj` dans Xcode, ou `./build.sh "iPhone 17 Pro"` pour le simulateur.
