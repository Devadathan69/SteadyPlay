# Companion session and Range Lab link

## Installation and normal use

Install the same-signed Companion first, followed by Range Lab. The two launcher entries are **SteadyPlay Companion** and **Range Lab**. The separate rover demonstration remains in Companion under **Play rover demo**. Range Lab starts in Raw without a companion. The two apps do not share calibration profiles.

1. Open Companion, choose **Start session**, then select SteadyPlay Companion in Android’s display-over-other-apps screen if prompted. Allow the permission and return. Android may show the complete app list. Declining returns to a local play option. Only **Retry session** opens Settings again.
2. Choose **Open Range Lab**, or launch Range Lab from its own icon. An already granted overlay permission still requires **Start session** on a fresh process. A force-stop or process restart ends consent for that session.
3. The edge handle appears after the game acknowledges the first Raw request. Tap the chevron on the left above center. The selected button represents the request. **Applied** reports the last acknowledged game state. A pending request keeps the previous result visible. A missing profile or zero strength may produce a different applied mode.
4. Choose **Assist Off**, **Standard** or **Personalized**, adjust the slider and choose **Close Panel** before playing. The game checks calibration locally. A completed calibration should cause it to acknowledge the current request again.
5. **End Session** removes the overlay and disconnects the client. Returning to Companion also offers an end button. Switching apps hides the overlay and resets the connection. A new binding begins in Raw. If Android or the manufacturer blocks overlays, use the game's own settings and identify this as a local run.

## Bound transport

The game binds to the explicit component `dev.steadyplay.companion/.RangeService`. Android enforces the declared signature permission `dev.steadyplay.companion.permission.CONTROL_RANGE`. Both ends also verify the paired package, signing relationship and Binder sender UID. The client checks that the exported service requires this exact permission before binding.

A foreground lifecycle event plus actual game-window focus starts a binding. An in-memory Companion session and the user's overlay permission are independently required. Android activity lifecycle callbacks, window focus, unbind, binder death, **End Session** and expiry all trigger cleanup. Both endpoints send liveness messages while connected. Heartbeats are sent every 800 ms. The watchdog expires a stale client after 3 seconds and the game defaults to disconnected after 3.5 seconds without a reply. The server checks its own overlay permission on entry and during the session. There is no background service startup, app-usage inspection or automatic settings redirect.

The one overlay window occupies a 48 × 64 dp edge handle or an opaque panel of at most 366 × 269 dp. Changing state removes the previous window before mounting its replacement. Android uses `TYPE_APPLICATION_OVERLAY`, `FLAG_NOT_FOCUSABLE`, `FLAG_NOT_TOUCH_MODAL` and `FLAG_SPLIT_TOUCH`. The app never requests outside-touch callbacks. The game alone owns its movement, look, fire, settings, recorded drive and local calibration.

### Message contract

All packets are Android Messenger messages. No bundles, strings, profiles, touch coordinates or traces are transferred. A fresh reply endpoint identifies each binding.

| Direction | Kind | Meaning |
| --- | --- | --- |
| Game to Companion | 1 / HELLO | Foreground endpoint attached |
| Game to Companion | 2 / ACK | Requested revision, applied mode and strength with local calibration availability |
| Game to Companion | 3 / ALIVE | Foreground endpoint remains available |
| Game to Companion | 4 / HIDE | Focus lost, paused or detached |
| Companion to game | 11 / OFFER | Revision, requested mode and strength with panel visibility |
| Companion to game | 12 / END | Session unavailable or stopped, clear state and return to Raw |
| Companion to game | 13 / PONG | Liveness reply |

For OFFER and ACK, `arg1` is the request revision. The low two bits of `arg2` encode Raw (0), Standard (1) or Personalized (2). Bits 2–8 encode strength 0–100. Bit 9 is panel visibility on OFFER and local calibration validity on ACK. Messages for old requests and stale reply endpoints do not overwrite the current display.

### Unity integration

Construct `dev.steadyplay.range.CompanionLink(activity)` in the game. Use `resume()`, `pause()` and `dispose()` at the corresponding activity transitions. Poll on the Unity update loop. The return value is `[connected, localSequence, requestedMode, requestedStrength, panelOpen]`. Local sequence is independent of the service revision and changes on new settings, an initial connection and loss of a connection. Panel visibility alone does not advance that sequence. Check the panel bit independently.

Apply the requested settings in the game, then call `acknowledge(localSequence, appliedMode, appliedStrength, calibrated)` with the actual result. On a local calibration change acknowledge the same sequence again. A disconnected result is Raw, with zero strength, and the game clears filter state. Only the SDK-enabled game interprets these settings.

## Acceptance checks on a phone

These are checks to perform, not reported device results.

- Without permission, open Companion twice. Settings should open only after a deliberate Start or Retry tap. Local Range Lab play and the rover remain available.
- Start a session and open the game. Verify the handle appears only after the game is focused and has acknowledged. Open and close the panel repeatedly. A held movement must stop on the first panel-open frame.
- Request Personalized without calibration. Verify the requested row and actual fallback row disagree visibly. Complete a local calibration and repeat. Change strength rapidly and verify the final acknowledged value. Select Assist Off and verify Raw.
- Close the panel, then use both sides of the former panel footprint for active gameplay. Only the visible handle should intercept a new touch. Verify normal multi-touch. Use `adb shell dumpsys window windows` to inspect the visible window's frame and title if needed.
- Switch to Home and another app. Confirm the overlay disappears. Switch back and verify a fresh Raw start. End Session and verify no overlay returns until the next deliberate session.
- With Range Lab active, force-stop only the demo Companion. Verify the game returns to Raw immediately and continues working. Check that revoking overlay permission also hides the control. Do not change device restrictions to force the overlay to display.

## Windows phone checks and capture

From the isolated RangeLab directory run the following in PowerShell. If more than one transport is authorized, add `-Serial <device-id>` to each phone command. Use `adb devices -l` to identify the intended phone.

```powershell
.\Tools\Test-Phone.ps1 -VerifyOnly
.\Tools\Test-Phone.ps1 -Install
.\Tools\Record-Take.ps1 -Seconds 120
```

The first command checks both files against `Builds/SHA256SUMS.txt` offline. The second screens for common emulator properties, installs the pair in order with existing application data preserved and verifies the installed digests, versions and signature permission grant. Omit `-Install` for a read-only recheck. Approve any Android prompts manually. If updates are incompatible with an installed certificate, stop and check the signing pair before making changes to the device.

Before filming, calibrate in Range Lab, keep the process alive, finish any open session and arrange both icons on one home screen. Review notification privacy and test rotation. Confirm that this is a physical device by sight. The script waits for you to enter `READY` before starting a timed screen recording. Perform every action yourself. The default duration is 120 seconds and the supported script range is 30 to 180 seconds.

Check the timestamped folder under `Builds/phone` for `Device.json` and, after capture, `Range-Lab-Take.mp4` and `Take.json`. The phone retains an extra copy at the path shown by the recording script. Review the entire unedited clip. A file and matching digests alone cannot establish which controls or overlays were visible. If screen recording excludes the panel or cannot capture rotation, film the physical phone with a second camera. Respect Android and OEM restrictions.
