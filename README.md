# Tronic pocket printer

An Android app for the TRONIC Mini Pocket Printer from Lidl (IAN 558978_2601). The official app isn't on Google Play in every country, so I built my own.

It talks to the printer over Bluetooth and doesn't ask for internet access, so your photos and notes stay on your phone.

<img src="docs/note.png" width="270" alt="A cake sticker inside a speech bubble template, with the paper length shown below it">

## What it does

- **Photo:** take a picture or pick one, choose a style, and see it in black dots before you print. You can also share a picture to the app from your gallery.
- **Note:** put text, stickers and pictures on the paper, or draw with your finger. Notes save themselves.
- **Templates:** 31 to start from, including planners, cards, labels, sticky notes and games.
- **Stickers:** 229 of them, from OpenMoji.
- **Banner:** big text that runs along the roll, up to 80 cm. There's a full screen mode for editing it sideways.

The ✂ label shows how long the print will be. Drag it to change the length, or leave it on automatic. Print shows a preview first, so you don't waste paper.

## Install

You need Android 13 or newer.

1. Download `tronic-pocket-printer-vX.Y.apk` from the [latest release](../../releases/latest).
2. Open the APK. Android asks you to allow installs from your browser or file manager the first time.
3. If Play Protect offers to scan the app, let it. I've only installed the app over USB so far, so I don't know exactly what it shows for a downloaded copy. The app doesn't use accessibility or read your messages, so you shouldn't need to pause Play Protect.
4. Switch the printer on, open the app and allow **Nearby devices** when it asks. Leave Bluetooth on.

You don't need to pair the printer in Android's Bluetooth settings. If the app can't find it, check that no other phone is connected to it.

Updates install over the top of the old version and keep your notes. Uninstalling the app deletes them.

### Checking the APK (optional)

I build the releases on my own PC. You can check that your download matches:

- **Checksum:** compare the file's SHA-256 with the one in `SHA256SUMS.txt` on the release page.
- **Signing key:** `apksigner verify --print-certs` should show the SHA-256 certificate digest `1ca607fed27027221c1bcf55402c6d3d47e9c6132c83ca11f1ab6e6fc3cdf2ab`.

## What's been tested

I've used it with one printer and one Android 14 phone. Photos and notes print well. I haven't printed a banner yet, so try a short one first.

The app looks for a Bluetooth device called `Thermo Printer`. Other printers with that name might work, but I haven't tried any.

## Build it yourself

You need JDK 17 or newer and the Android SDK (platform 37.2).

```
./gradlew :app:testDebugUnitTest :app:assembleDebug
```

The APK ends up in `app/build/outputs/apk/debug/`. The printer's messages are in `Protocol.kt` and the Bluetooth side is in `Printer.kt`.

Settings has an "Issues and ideas" list for writing down problems while you use the app. With a debug build and the phone on USB, `python tools/issues.py` reads that list.

## Credits

- The printer protocol is ported from [thermal-printer-ble](https://github.com/mvidner/thermal-printer-ble) by Martin Vidner (MIT).
- The stickers are from [OpenMoji](https://openmoji.org) (CC BY-SA 4.0), cropped and resized.

Both notices are in [`licenses/`](licenses).

## Licence

The code is under the [MIT licence](LICENSE). The stickers keep their own licence, CC BY-SA 4.0.

This project has no connection to Lidl or the makers of the official app.
