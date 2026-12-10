---
name: run-desktop
description: Launch and drive the Orature or BTT Recorder desktop app on Linux without a screen (Xvfb), take screenshots, click and type with xdotool, and read the app's logs. Use in cloud sessions, or on any headless Linux box, to check a change in the running desktop app rather than only in tests.
---

# Run the desktop apps headless

`.claude/cloud/setup.sh` prepares the machine: JDK 21 and 11, an Android SDK (AGP will not
configure the project without one, even for desktop tasks), Xvfb on display `:99`, xdotool,
ImageMagick, and a PulseAudio null sink so the apps see an audio device. In a cloud session it runs
from the SessionStart hook. Anywhere else, run it once yourself:

```bash
bash .claude/cloud/setup.sh && source ~/.cloud-desktop-env
```

Check it worked: `echo $DISPLAY` prints `:99`, `xdpyinfo -display :99 >/dev/null && echo ok`, and
`java -version` says 21.

## Launch

Start the app in the background and keep the process id, so you stop only what you started:

```bash
./gradlew :app-orature:run > /tmp/orature-run.log 2>&1 &   # or :app-recorder:run
echo $! > /tmp/app.pid
```

The first run compiles everything (several minutes). Wait for the window rather than sleeping a
fixed time:

```bash
for i in $(seq 1 120); do xdotool search --name 'Orature' >/dev/null 2>&1 && break; sleep 5; done
xdotool search --name 'Orature' getwindowname
```

The recorder's window title is `BTT Recorder`. If no window appears, read `/tmp/orature-run.log`.

## See and drive it

- Screenshot: `import -display :99 -window root /tmp/shot.png`, then Read `/tmp/shot.png`.
  The screen is 1600x1000, so screenshot pixels are screen pixels.
- Click: `xdotool mousemove 800 500 click 1`. Take a fresh screenshot before each click; Compose
  does not expose an accessibility tree to xdotool, so coordinates are the only handle.
- Type: `xdotool type --delay 50 'text'`. Keys: `xdotool key Return`, `xdotool key ctrl+a`.
- Scroll: `xdotool click 4` (up) / `xdotool click 5` (down) with the mouse over the list.
- Maximise first if the layout matters: `xdotool search --name 'Orature' windowsize 1600 1000`.

## Logs and data

- App log: `~/.config/Orature2/logs/orature.log` (recorder: `~/.config/BTT Recorder/logs/btt-recorder.log`).
  `ORATURE_LOG_LEVEL=debug` / `BTT_LOG_LEVEL=debug` before launching turns on debug output.
- Projects and app data: `~/Orature2/` and `~/.config/Orature2/`. Delete both for a first-run state.
- A crash shows the crash screen; the report is written under the app-data folder. `find ~/.config/Orature2 -newer /tmp/app.pid -type f` lists what the run touched.

## Stop

```bash
kill $(cat /tmp/app.pid); pkill -f 'org.bibletranslationtools.orature.MainKt' || true
```

`pkill -f` here matches only the app's own main class, which this session started.

## Limits

- No real sound card: playback goes to the PulseAudio null sink, so it runs but nothing is heard,
  and recording captures silence. Audio-level behaviour still needs a real machine.
- Rendering is software (Skiko falls back from OpenGL), so it is slower than on a desktop and
  animations may look choppy in screenshots. That is not an app bug.
- Fonts are whatever the setup installed (DejaVu, Noto); text may look different from Windows/macOS.
- Linux only. It says nothing about Windows- or macOS-specific behaviour (file paths, installers).
