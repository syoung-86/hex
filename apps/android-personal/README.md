# Hex for Android (personal M2)

The personal, single-device Pixel 9a build in
[`../../docs/plans/android.md`](../../docs/plans/android.md). M0 proved capture and
the foreground service, M1 added the on-device engine, and M2 adds the
accessibility bubble that inserts into the focused field.

Current state, evidence, and next steps: [`HANDOFF.md`](HANDOFF.md).

What works:

- microphone permission and notification permission
- one `AudioRecord` at 16 kHz mono, written as a WAV
- a rolling level meter, 60 s cap, 0.3 s minimum
- playback, share, and a bounded in-memory debug log
- a `microphone` foreground service ("Hex is ready") that survives
  backgrounding and screen lock
- on-device transcription with Parakeet TDT-CTC 110M int8, with load, run, and
  real-time timings shown under each recording
- an accessibility bubble over any focused text field: hold to talk, release to
  insert, tap for hands-free, tap after insertion to undo
- a separate command mode: one utterance, a local grammar, and an action
  (timer, alarm, app, dialer, directions, search, system)

The bubble is verified in Hex's own test field, including undo. It is still to
be tried in another app, a password field, and while switching apps; those are
the remaining M2 checklist items.

## Build

Requires Android Studio (or JDK 17+ with Android SDK 35) and `adb`.

```sh
cd apps/android-personal
./gradlew :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Or the whole thing, including permission grants:

```sh
./scripts/setup.sh
```

`./scripts/setup.sh --release` builds the release variant; it is signed only
when `apps/android-personal/keystore.properties` exists (copy
[`keystore.properties.example`](keystore.properties.example) and create the
keystore). `./scripts/doctor.sh` prints the device, the foreground activity, the
service, the permissions, and the log.

## Remote builds (main PC)

The Pi is the git server and the agent; it cannot build the APK, because
Google's `aapt2` has no arm64 build and Debian ships no `android-35` platform.
Build on an x86_64 Linux (or macOS) machine instead.

**One-time on the PC:**

```sh
# JDK 17+ and the Android command-line tools are prerequisites.
sdkmanager "platforms;android-35" "build-tools;35.0.0" "platform-tools"
export ANDROID_HOME="$HOME/Android/Sdk"   # add to your shell profile

git clone ssh://sea@100.117.96.76/srv/git/hex.git ~/hex   # or the LAN IP
cd ~/hex && ./apps/android-personal/scripts/build.sh
```

`build.sh` fetches `origin`, builds in a detached worktree (your checkout is
never touched), and writes `app-debug.apk`, `build.log`, `status.json`, `reports/`,
and `test-results/` under `~/hex-builds/<sha12>/`. It refuses to start, naming
the exact `sdkmanager` line, if a platform or build-tools version is missing.

**From the Pi, on demand:**

```sh
ssh -o BatchMode=yes -o ConnectTimeout=5 <pc> true   # one-time check

HEX_BUILD_HOST=<pc-user>@<pc> \
HEX_CLONE_URL=ssh://sea@100.117.96.76/srv/git/hex.git \
  ./apps/android-personal/scripts/build-remote.sh
```

It pushes the current branch to the Pi, runs `build.sh` on the PC over SSH, and
pulls the artifacts back to the Pi's `~/hex-builds/<sha12>/`. `--ref` picks a
branch; the PC's clone must have the Pi as `origin` (a first run clones it with
`HEX_CLONE_URL`).

If the Pi cannot SSH to the PC, run the same script on the PC — it is identical
work, just started locally:

```sh
cd ~/hex && ./apps/android-personal/scripts/build.sh
```


The app id is `anomaly.hex.android`. It has the `INTERNET` permission for
**Ask OpenCode** only (off by default); dictation and commands never open a
socket. The debug
APK is about 54 MB: sherpa-onnx's arm64 natives are 31 MB of that. The model
is not in the APK.

## M1: the speech model

The model lives in the app's private storage, so it survives app updates and
needs no permission. Download the release once and push it with `adb`:

```sh
curl -LO https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/sherpa-onnx-nemo-parakeet_tdt_ctc_110m-en-36000-int8.tar.bz2
tar xjf sherpa-onnx-nemo-parakeet_tdt_ctc_110m-en-36000-int8.tar.bz2
MODEL=sherpa-onnx-nemo-parakeet_tdt_ctc_110m-en-36000-int8

adb shell run-as anomaly.hex.android mkdir -p files/models/parakeet-ctc-110m
adb shell "run-as anomaly.hex.android sh -c 'cat > files/models/parakeet-ctc-110m/model.int8.onnx'" < "$MODEL/model.int8.onnx"
adb shell "run-as anomaly.hex.android sh -c 'cat > files/models/parakeet-ctc-110m/tokens.txt'" < "$MODEL/tokens.txt"
adb shell run-as anomaly.hex.android chmod 600 files/models/parakeet-ctc-110m/*
```

Verify on the computer first:

| File | Bytes | SHA-256 |
| --- | --- | --- |
| `model.int8.onnx` | 131,652,171 | `9177a9146cf32ee0cc8152276ef95116f312018d316be37ccf57f7efea81fc1a` |
| `tokens.txt` | 9,953 | `450e56bd2f036fe5b6aa821865838cc5aa9d8b0106134ce9a9ba0664abe6cd10` |

The model is NVIDIA's `parakeet-tdt_ctc-110m`, CC-BY-4.0, exported and int8
quantized by the sherpa-onnx project. Attribution matters if this ever leaves
the phone. The Engine card's **Refresh** button re-checks the files; **Unload**
frees the ~131 MB of weights.

## M2: the bubble

The bubble is an accessibility overlay (`TYPE_ACCESSIBILITY_OVERLAY`), so it
never takes focus from the app behind it and needs no "display over other
apps" grant. Enable the service once:

1. **Settings → Apps → Hex → ⋮ → Allow restricted settings** (Android 15+
   hides accessibility from sideloaded apps until this is on).
2. **Settings → Accessibility → Hex dictation → On**.

The Hex **Bubble** card shows the live state and opens Accessibility settings.
`adb` cannot turn the service on for a sideloaded build; the two taps above are
manual by design.

Then focus the card's **Test insertion** field. The bubble appears above the
keyboard:

- press and hold to record, release to transcribe and insert
- tap to start hands-free and tap again to stop
- drag to move it (the position is remembered)
- tap the "undo" state within 8 seconds to restore the field

Insertion uses `ACTION_SET_TEXT` with the field's selection, adding a leading
space when the cursor is mid-sentence. Some composers expose their placeholder
as the field's text ("Message" in WhatsApp); common ones are treated as empty,
and the `Insert` log shows the raw length and `placeholder=` so an unknown one
is easy to add. Fields whose text cannot be read, and fields that reject
`ACTION_SET_TEXT`, fall back to the clipboard; the bubble shows a check or says
it copied. Password, OTP, and card fields never show the bubble.

If it misbehaves, `adb logcat -s HexM0` names the path (`inserted`, `pasted`,
`copied`, or the error).

## M3: commands

Commands are explicit, not inferred: the bubble writes, **Hex Commands** acts.
A sentence that sounds like a command never becomes one by accident.

Open it from the Commands card's **Speak a command**, the **Hex Commands** entry
in the app drawer, or Quick Tap (Settings → System → Gestures → Quick Tap →
Open app → Hex Commands). It records one utterance, stops after about 0.9 s of
silence (12 s cap), and performs an action. It never inserts text.

- timers: "set a timer for five minutes", "timer 90 seconds"
- alarms: "set an alarm for 7:30 am", "wake me up at 7 pm"
- apps: "open WhatsApp", "launch Chrome"
- calls: "call 555 1234" — this opens the dialer; it never dials by itself
- directions: "navigate to the nearest coffee"
- search: "search for weather tomorrow"
- system: "go home", "back", "take a screenshot", "pause music",
  "volume up", "volume down"

The grammar is local and deterministic (no network, no model), and a command
that does not match says so instead of guessing. The card's **Test a command**
field runs the exact same parser and executor without the microphone, which is
how the intents are verified from a desk.

`Back`, `Home`, and `take a screenshot` use the accessibility service; the
other actions use ordinary Android intents. The Clock app handles timers and
alarms, and any launcher app can be opened by name.

## Home timers

Hex can ring timers that live on the Pi (the `mcp-home` service). In the
**Home timers** card: paste the base URL (for example
`https://cam.tailcddbb0.ts.net:8443`), an optional bearer token, and **Turn on**.

How it works:

- `HomeSyncService` polls `GET /api/timers?state=active` every 30 s and arms an
  exact alarm for each timer; a timer that leaves the list is disarmed.
- `TimerRingService` plays the alarm ringtone on a loop with a high-importance
  notification and a Dismiss action; the receiver acks the Pi (`fired`).
- `BootReceiver` re-arms after a reboot or an app update.
- Both services are `specialUse` foreground services with low-importance
  notifications, so the sync is visible and can be stopped from its notification.

Android 12+ needs **Alarms & reminders** allowed for exact timing; the card has
an **Allow** row for it. Without it Hex falls back to inexact alarms, which can
ring late. Notifications must be allowed (they already are for the bubble).

This is the one part of Hex that keeps working with the app closed, and it is
why Hex is the native hand for the Pi rather than a separate app.

## Ask OpenCode

This is the one part of Hex that uses the network, and it is opt-in. Dictation,
commands, and insertion never open a socket: with the radio off, the bubble and
Hex Commands work exactly as before.

The phone sends the **finished transcript** — never audio — to an address you
configure, and does what the answer asks. There are three ways in:

- the **ask** chip the bubble shows beside it (only while OpenCode is on and a
  text field is focused),
- the **Hex Ask** entry in the app drawer (Quick Tap → Open app → Hex Ask),
- the **Test an ask** field in the Ask OpenCode card.

OpenCode is set up in Hex's **Ask OpenCode** card: an address, an optional
bearer token, and **Save**/**Turn on**. It is off until you turn it on.

### The contract

`POST` the configured address with `Content-Type: application/json` and, when a
token is set, `Authorization: Bearer <token>`:

```json
{
  "version": 1,
  "text": "remind me in ten minutes to stretch",
  "device": "Pixel 9a",
  "app": "com.whatsapp",
  "timezone": "Europe/London",
  "capabilities": ["timer", "alarm", "open_app", "dial", "navigate",
                   "search", "home", "back", "screenshot", "play_pause",
                   "volume_up", "volume_down"]
}
```

Answer with a 200 and:

```json
{
  "text": "Set a ten-minute timer.",
  "insert": false,
  "actions": [{"type": "timer", "seconds": 600}]
}
```

- `text` is the answer. It is shown (Hex Ask) or copied to the clipboard.
- `insert: true` puts `text` at the cursor instead, when a field is focused.
- `actions` runs through the same runner as local commands. Unknown types and
  unusable arguments are dropped, so a reply can only do what the phone could
  already do by voice.
- Answer within 90 seconds; the request times out after that.

Actions: `{"type":"timer","seconds":600}`, `{"type":"alarm","hour":7,"minute":30}`,
`{"type":"open_app","name":"Chrome"}`, `{"type":"dial","number":"5551234"}`,
`{"type":"navigate","place":"home"}`, `{"type":"search","query":"weather"}`, and
`{"type":"home"}`, `back`, `screenshot`, `play_pause`, `volume_up`,
`volume_down`.

A one-line test with `adb`'s server, or `curl` from the Pi:

```sh
curl -s http://127.0.0.1:8787/ask \
  -H 'Content-Type: application/json' \
  -d '{"version":1,"text":"set a timer for ten minutes","device":"Pixel 9a",
       "app":null,"timezone":"Europe/London","capabilities":["timer"]}'
```

The endpoint is trusted: it can ask the phone to run any action above. Keep it
on Tailscale (or an `https://` address) and set a token. The token lives in the
app's private preferences.


## Device checklist

M0:

1. The dot row rests flat in silence and moves with speech without pinning to
   full scale.
2. A 5 s recording plays back, shares to Files/Gmail, and is 160,044 bytes
   (`44 + 5 * 32,000`).
3. Start the service, start a recording, press Home, lock the phone for 10 s,
   unlock: the WAV is saved, the notification is still there, and the log has
   `saved`.
4. Tapping Stop 0.2 s after starting shows the short-capture error, and
   `files/recordings` has no new file.
5. A 90 s recording stops itself at 60 s and the file is about 1.92 MB.
6. With the service stopped, recording still works while the app is visible
   (the activity is foreground), and the log says the service was not started.
7. Record with a Bluetooth headset connected and note which microphone the
   system picks.

M1:

1. The Engine card says `ready` and `Installed · 131 MB`.
2. Transcribe a clip with speech: text appears under it with run, audio, and
   load times.
3. Tap **Unload**, then transcribe again; note the cold load time separately.
4. Transcribe the model's `test_wavs/0.wav` (push it into
   `files/recordings/`) and read the result.
5. `adb shell dumpsys meminfo anomaly.hex.android | grep -E 'TOTAL|Native'`
   after a transcription, then after Unload.
6. Ten dictations in a row: no thermal throttle, no OOM, no growing latency.

### M2 (after enabling the service)

1. The Bubble card says `on`, and the service appears in Accessibility.
2. The test field shows the bubble above the keyboard; holding it records and
   releasing inserts at the cursor.
3. A real app (Messages, Gmail, Chrome) gets the text at the cursor, with a
   leading space when mid-sentence.
4. A password field hides the bubble; a field that rejects `ACTION_SET_TEXT`
   still gets the transcript on the clipboard.
5. Undo restores the field exactly, including its previous selection.
6. Switching apps mid-dictation copies instead of inserting into the wrong
   field.

### M3 (commands)

1. Quick Tap opens **Hex Commands**, the command screen listens, and "set a
   timer for ten seconds" starts a timer in the Clock app.
2. "open Chrome" launches Chrome; "call 555 1234" opens the dialer prefilled.
3. "take a screenshot" saves one (accessibility on), and "go home" returns
   home.
4. A plain sentence ("I love you") shows **No command** and inserts nothing.
5. The card's **Test a command** field produces the same result as speaking.

Pull a debuggable build's files:

```sh
adb shell run-as anomaly.hex.android ls files/recordings
adb exec-out run-as anomaly.hex.android cat files/recordings/<name>.wav > /tmp/hex.wav
```

A release build is not debuggable; use Share, or `adb shell run-as` only on
debug.

## Notes

- The service is started by the visible activity because Android 12+ blocks
  microphone foreground-service starts from the background. The bubble's tap
  starts it, and the same service is reused for every trigger.
- The bubble is `TYPE_ACCESSIBILITY_OVERLAY`, not `SYSTEM_ALERT_WINDOW`; there
  is still no overlay permission.
- VAD and live/streaming text are not implemented; the bubble transcribes the
  finished WAV and deletes it after a successful insertion or copy. Nothing is
  downloaded by the app.

- Ask OpenCode is the only network path and it is opt-in: the transcript of an
  ask is sent to the configured address, and nothing else is. The model is
  still imported, never downloaded.
