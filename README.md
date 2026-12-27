# GR-Box

Vibe coded App for GRIII/X

Application Android (10 et plus) pour les Ricoh GR III et GR IIIx. Projet non officiel, sans lien avec Ricoh.

## État

Prototype du transfert de photos. Il fonctionne sur un vrai GR allumé ; le réveil d'un GR éteint et les
optimisations de débit de la version 0.2 restent à confirmer.

1. Bluetooth : recherche du GR, appairage, réveil s'il est éteint, activation de son Wi-Fi.
2. Wi-Fi : connexion au réseau du GR, le téléphone gardant ses données mobiles.
3. Import des nouveaux JPEG, DNG et MOV dans `Pictures/GR-Box` et `Movies/GR-Box`.

Une connexion manuelle (nom et mot de passe du Wi-Fi) permet de se passer du Bluetooth.

Une photo est considérée comme importée si un fichier de même dossier et de même nom existe déjà dans
GR-Box. Si la numérotation du GR repart de zéro, sélectionne les photos à la main pour les importer.

## Compiler

Il faut un JDK 17 ou plus et le SDK Android 36.

```sh
./gradlew :core:test :app:assembleDebug
```

- `core` : protocole et client HTTP, en Kotlin pur, testés sans Android.
- `app` : Bluetooth, Wi-Fi, galerie et interface.

## Sources du protocole

- [ricoh-gr-bluetooth-api](https://github.com/dm-zharov/ricoh-gr-bluetooth-api)
- [ricoh-wireless-protocol](https://github.com/CursedHardware/ricoh-wireless-protocol)
- [GRsync](https://github.com/clyang/GRsync)
- [gr-sync](https://github.com/kaseyklimes/gr-sync) : réveil d'un appareil éteint
