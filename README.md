# GR-Box

Vibe coded App for GRIII/X

Application Android (10 et plus) pour les Ricoh GR III et GR IIIx, et pour importer les photos d'un
Pentax KF (en Wi-Fi seulement, pas encore testé). Projet non officiel, sans lien avec Ricoh.

## Fonctions

**Photos** (testé sur un vrai GR, allumé ou éteint avec le Bluetooth sur « toujours » : environ 3,5 Mo/s)

1. Bluetooth : recherche du GR, appairage, activation de son Wi-Fi. S'il est éteint, son écran le reste :
   le GR n'est réveillé que s'il refuse.
2. Wi-Fi : connexion au réseau du GR, le téléphone gardant ses données mobiles.
3. Import des nouveaux JPEG, RAW (DNG, PEF) et MOV dans `Pictures/GR-Box` et `Movies/GR-Box`, y compris téléphone
   verrouillé, avec extinction du GR à la fin si on le demande. Après une coupure, l'import
   se reconnecte et reprend à la photo interrompue.

Un seul bouton peut enchaîner le tout : connexion, import des nouvelles photos (ou des JPEG seulement),
extinction du GR. Une photo déjà importée puis supprimée du téléphone n'est
pas reprise ; elle reste importable en la sélectionnant.

**Recipes**

- Bibliothèque : création, favorites, recherche, partage par message, export et import en fichier.
- Saisie guidée, réglage par réglage, dans Custom1 ou Custom2. Le GR III ne permet pas d'écrire une recipe
  depuis le téléphone.

Désinstaller l'application efface les recipes : exporte la bibliothèque avant.

Si le téléphone est déjà sur un autre Wi-Fi, la connexion au GR peut être refusée : déconnecte-le de ce réseau
et réessaie.

Une connexion manuelle (nom et mot de passe du Wi-Fi) permet de se passer du Bluetooth.

Une photo est considérée comme importée si un fichier de même dossier et de même nom existe déjà dans
GR-Box. Si la numérotation du GR repart de zéro, sélectionne les photos à la main pour les importer.

## Compiler

Il faut un JDK 17 ou plus et le SDK Android 36.

```sh
./gradlew :core:test :app:testDebugUnitTest :app:assembleDebug
```

- `core` : protocole et client HTTP, en Kotlin pur, testés sans Android.
- `app` : Bluetooth, Wi-Fi, galerie, recipes et interface.

## Sources du protocole

- [ricoh-gr-bluetooth-api](https://github.com/dm-zharov/ricoh-gr-bluetooth-api)
- [ricoh-wireless-protocol](https://github.com/CursedHardware/ricoh-wireless-protocol)
- [GRsync](https://github.com/clyang/GRsync)
- [gr-sync](https://github.com/kaseyklimes/gr-sync) : réveil d'un appareil éteint
