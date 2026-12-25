# REAL STRIKE AR — Android prototype 0.1

A native Android Java app for **consensual, marker-based virtual laser tag**. It targets QR game tags rather than recognizing faces or bodies. It is an original game, not a reproduction of any commercial game.

## Build and download on Android — no laptop installations

1. Create a private GitHub repository (e.g. `real-strike-ar`) with a main branch.
2. Put all project files, including the hidden `.github/workflows/android.yml`, into the root of that repository. A GitHub connection can be used to transfer the files without installing anything on your laptop.
3. Open **Actions > Android APK > Run workflow**, choose main, and run. The workflow also runs on a push to main/master.
4. If the Test and build step completes, open that successful run's **Artifacts** section and download **RealStrikeAR-Android-test** on the Android device. GitHub packages artifacts as a ZIP; extract the included `RealStrikeAR-v0.1.0-debug.apk` on the phone.
5. Install the APK. If prompted, enable permission to install unknown apps **only for the trusted browser/file manager used for this build**, and turn it back off afterward.
6. Open Real Strike AR in landscape and grant camera permission.

The workflow pins Gradle 8.9, Android Gradle Plugin 8.7.3, JDK 17 and Android SDK 35. It runs unit tests, assembles a debug-signed APK, checks its signature, and uploads it as an artifact. A debug APK is suitable for private testing, not a Google Play production release. A signed release/AAB and Play Console account can be arranged after testing. No Unity or Android Studio is required on your laptop.

**Status:** the Java room server, client and rules passed a JVM loopback smoke test covering joining, synchronized hits, elimination, resetting, and 12 players. Full Android compilation and device camera testing remain pending until the cloud workflow runs; the source archive is not an APK.

## First test: one phone

* Print page 1 of `docs/RealStrikeAR_Player_Tags.pdf` at 100%, or display the PRACTICE tag on another stationary screen.
* Select **Solo practice**, allow the rear camera, and center the PRACTICE QR at the crosshair until PRACTICE LOCK appears.
* Tap TAG four times (with a short gap). The practice target should reach zero health.
* Start a new practice session and tap **Test damage** four times. The red edge effect should grow stronger, then the app should stop showing the camera and display elimination and a retry button.

## Second test: two or more phones

* Install the same test APK on 2 Android phones (Android 6+ is the source-level minimum; recent devices recommended).
* Place both on the same **trusted Wi-Fi network**, with no guest-network/AP isolation. One phone can try hotspot hosting if the network permits client-to-client traffic; compatibility varies by phone.
* Phone A chooses Create Wi-Fi room. Phone B chooses Join room and enters the host IP address and six-digit code. Keep the host app open.
* Assign the printed tags according to the lobby: Player 01 to the first player, Player 02 to the second, and so on, up to Player 12.
* Host taps Start match. Each participant should stand still in a clear space, holding their assigned visible QR game tag.
* Center a valid opposing QR tag in the crosshair. Tap TAG to send a virtual hit to that player. Four successful hits remove 100 HP; energy charges can be reloaded. Off-target shots consume charges but do not register a hit.
* The last player with health remaining wins. Host chooses New round to return to the lobby. The host leaving closes the room.
* Repeat with additional players after the two-phone test passes.

## Current implementation and limits

- Native camera preview with CameraX; bundled ML Kit QR detection. Only registered game tags are valid. Camera frames are analyzed on-device and are not stored or sent to other devices.
- Private, same-Wi-Fi multiplayer using the host phone as a TCP server (port 43820); no Firebase, paid backend, or cloud gameplay server is necessary. Rooms use a six-digit PIN. Only basic LAN authentication is implemented; messages are not encrypted, and clients are trusted to report tag hits. Do not expose the port to the internet or play on public networks. Production-grade networking, authentication and anti-cheat are future work.
- Server-authoritative health, ammo, reload timing, elimination and point counts. The lobby supports up to 12 participants.
- Original mint/amber HUD, virtual tag audio feedback, vibration, red damage edges, and a separate blurred abstract elimination background with the camera off. The live camera view is intentionally not blurred: players need to see their surroundings.
- This prototype does not yet have 3D weapons, remote internet rooms, team modes, voice chat, dynamic marker security or Play Store publishing.
- All participants must consent. Use only printed QR tags in a safe, stationary play area. Do not run, play near traffic, stairs, or obstacles, or aim at nonparticipants. This is virtual laser tag, never use real weapons.
- Marker performance and camera access vary by device, lighting, tag size and print quality; physical testing is essential.

## Architecture

`MainActivity.java`: native menu, room lobby, camera HUD, on-device QR tag detection, practice and results.

`RoomConnection.java`: LAN host and guest sockets, room code, heartbeat, player snapshots.

`RoomRules.java`: game-state validation, cooldowns, health and scores.

`.github/workflows/android.yml`: automated cloud testing, APK build and artifact delivery.

`app/src/test/java/.../RoomRulesTest.java`: rules unit tests. `tests/LanSmoke.java`: standalone JVM room/network smoke test.

`docs/RealStrikeAR_Player_Tags.pdf`: print-ready markers. `docs/make_tags.py`: reproducible marker generator.

## Troubleshooting

- **Cannot join:** use the displayed host IPv4 address, same Wi-Fi, correct six-digit code. Disable client isolation on a trusted network or use another private network. A host must stay connected.
- **Camera blank:** grant camera permission, return to menu and reopen. Close other camera apps. Try Enable camera if it appears.
- **QR lock does not appear:** print the correct tag at 100%, use good light and position the QR directly at the crosshair. Practice uses only the PRACTICE tag; multiplayer uses a different active player's numbered tag.
- **APK will not install:** do not disable Play Protect. Check that the APK came from the successful private GitHub build and your Android version is supported. A debug signing-key mismatch on later builds may require uninstalling the prior test APK.
