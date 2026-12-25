# Real Strike Shield 0.2.0 • experimental Android test

Upload this whole app folder at the root of the existing Real-Strike-AR repository. Keep the working online workflow, root Gradle settings and tests folder. This is a source update, not an APK. Existing workflow may still label the output as v0.1.0. Check the new commit and launcher name Real Strike Shield. Package com.realstrike.ar.shield installs separately from com.realstrike.ar. Install the same new APK on all test phones.

## Two-phone check
1. Use a private, clear, stationary play area. Only consenting players should be in view. Use a trusted Wi-Fi network without guest isolation. Keep the host app open. Shield uses TCP 43822.
2. One person wears bright solid red and chooses Red. The other wears solid green and chooses Green. Select actual clothing colors, not favorite colors. Avoid patterned shirts, neutral colors, strong backlight, color filters and dark rooms. A duplicate lobby color is rejected.
3. Create a room, then join using the displayed address and six digits. Start and allow camera access. Hold the phone so that the other phone can see your shirt and face. Keep the phone clear of the shirt area being sampled.
4. Verify the label before tapping. If the label is incorrect, stop and change the color or lighting. The center crosshair must be inside one stable ring. SCAN changes to TAG. If it stays on SCAN, check the bottom hint. In solo mode the target is a moving orb.
5. A confirmed hit should change the other player's HP to 75. Check the short shield, red edges and vibration. Switch roles. Hit four times on one player for the scoreboard. The host can reset. Test Reload after one shot.
6. Negative tests: turn away from the camera, move the ring away from the center, and show the same detected color on two participants. Check that the game refuses uncertain tags. Test with a third unique color and verify only the intended player's HP changes.

## Limits
Eight selectable color slots. Detection uses on-device face boxes to locate the shirt sample region, not facial identity. No camera frames are stored by the game or sent to other players. IDs are inferred from color, so a bystander, similar clothing, missed detections or lighting changes can still cause false tags. Not suitable for crowded places. A front-facing view of the other player is needed. Detection speed and battery use depend on the device. Host validates HP, timing and ammo but trusts clients for visual matches. LAN traffic is not encrypted. Play only with trusted people.
