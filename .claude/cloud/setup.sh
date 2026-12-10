#!/usr/bin/env bash
# Prepares a Linux machine (a Claude Code cloud session, or any headless Ubuntu 24.04 box) to build
# and run the desktop apps, and to look at them. See .claude/skills/run-desktop/SKILL.md for using it.
#
# It does two things, each safe to repeat:
#   install  JDK 11 (the vendored libs/ use jvmToolchain(11)), an Android SDK (AGP will not configure
#            the project without one, even for desktop-only tasks), Xvfb, xdotool, ImageMagick,
#            fonts and PulseAudio. Needs root, or sudo.
#   start    Xvfb on :99, a PulseAudio null sink, and the environment variables that point at them.
#
# With no argument it does both. The repo's SessionStart hook runs it that way, in cloud sessions only.
# The same file also works as the cloud environment's setup script, where `install` alone gets cached
# in the environment snapshot and later sessions skip it.
#
# Network: besides the default allowlist, the environment must allow dl.google.com (Android SDK) and
# the build's own repositories: nexus-registry.walink.org, content.bibletranslationtools.org,
# langnames.bibleineverylanguage.org.

set -uo pipefail

ANDROID_SDK="${ANDROID_SDK:-/opt/android-sdk}"
ANDROID_API=37                                  # keep in step with android-compileSdk in gradle/libs.versions.toml
CMDLINE_TOOLS_ZIP="commandlinetools-linux-13114758_latest.zip"
DISPLAY_NUM=":99"
SCREEN="1600x1000x24"
ENV_SNIPPET="$HOME/.cloud-desktop-env"

log() { echo "[cloud-setup] $*" >&2; }

as_root() {
  if [ "$(id -u)" -eq 0 ]; then "$@"; elif command -v sudo >/dev/null; then sudo "$@"; else
    log "need root for: $*"; return 1; fi
}

install_packages() {
  local missing=()
  for pkg in openjdk-11-jdk-headless xvfb x11-utils xdotool imagemagick unzip \
             libgl1 libegl1 libxrender1 libxtst6 libxi6 fontconfig fonts-dejavu-core fonts-noto-core \
             pulseaudio libasound2-plugins alsa-utils; do
    dpkg -s "$pkg" >/dev/null 2>&1 || missing+=("$pkg")
  done
  [ ${#missing[@]} -eq 0 ] && { log "apt packages present"; return 0; }
  log "installing: ${missing[*]}"
  as_root apt-get update -qq &&
    as_root env DEBIAN_FRONTEND=noninteractive apt-get install -y -qq --no-install-recommends "${missing[@]}"
}

install_android_sdk() {
  if [ -d "$ANDROID_SDK/platforms/android-$ANDROID_API" ]; then log "Android SDK present"; return 0; fi
  local sdkmanager="$ANDROID_SDK/cmdline-tools/latest/bin/sdkmanager"
  if [ ! -x "$sdkmanager" ]; then
    log "downloading Android command-line tools"
    local tmp; tmp="$(mktemp -d)"
    curl -fsSL --retry 3 -o "$tmp/tools.zip" "https://dl.google.com/android/repository/$CMDLINE_TOOLS_ZIP" || {
      log "download failed: is dl.google.com in the environment's allowed domains?"; return 1; }
    as_root mkdir -p "$ANDROID_SDK/cmdline-tools"
    as_root unzip -q "$tmp/tools.zip" -d "$tmp" &&
      as_root rm -rf "$ANDROID_SDK/cmdline-tools/latest" &&
      as_root mv "$tmp/cmdline-tools" "$ANDROID_SDK/cmdline-tools/latest"
    rm -rf "$tmp"
  fi
  log "installing platforms;android-$ANDROID_API"
  # AGP fetches anything else it wants (build-tools) itself, once the licences are accepted.
  yes | as_root "$sdkmanager" --sdk_root="$ANDROID_SDK" --licenses >/dev/null 2>&1
  as_root "$sdkmanager" --sdk_root="$ANDROID_SDK" "platforms;android-$ANDROID_API" >/dev/null &&
    as_root chmod -R a+rwX "$ANDROID_SDK"
}

configure_audio() {
  # Route ALSA's default device to PulseAudio so Java Sound finds an output and an input line.
  [ -f /etc/asound.conf ] && grep -q pulse /etc/asound.conf && return 0
  printf 'pcm.!default { type pulse }\nctl.!default { type pulse }\n' | as_root tee /etc/asound.conf >/dev/null
}

do_install() {
  install_packages || { log "apt install failed"; return 1; }
  install_android_sdk || return 1
  configure_audio || true
}

do_start() {
  if ! xdpyinfo -display "$DISPLAY_NUM" >/dev/null 2>&1; then
    log "starting Xvfb on $DISPLAY_NUM"
    nohup Xvfb "$DISPLAY_NUM" -screen 0 "$SCREEN" -nolisten tcp >/tmp/xvfb.log 2>&1 &
    for _ in $(seq 1 20); do xdpyinfo -display "$DISPLAY_NUM" >/dev/null 2>&1 && break; sleep 0.5; done
  fi
  if ! pactl info >/dev/null 2>&1; then
    log "starting PulseAudio with a null sink"
    pulseaudio --start --exit-idle-time=-1 >/tmp/pulseaudio.log 2>&1 || true
    pactl load-module module-null-sink sink_name=null >/dev/null 2>&1 || true
  fi

  # The project's local.properties is gitignored; AGP reads sdk.dir from it before ANDROID_HOME.
  local root="${CLAUDE_PROJECT_DIR:-$(cd "$(dirname "$0")/../.." && pwd)}"
  [ -f "$root/local.properties" ] || echo "sdk.dir=$ANDROID_SDK" >"$root/local.properties"

  cat >"$ENV_SNIPPET" <<EOF
export DISPLAY=$DISPLAY_NUM
export ANDROID_HOME=$ANDROID_SDK
export ANDROID_SDK_ROOT=$ANDROID_SDK
export SKIKO_RENDER_API=SOFTWARE
EOF
  # CLAUDE_ENV_FILE is sourced before each of Claude's Bash commands for the rest of the session.
  [ -n "${CLAUDE_ENV_FILE:-}" ] && cat "$ENV_SNIPPET" >>"$CLAUDE_ENV_FILE"
  log "ready: DISPLAY=$DISPLAY_NUM, ANDROID_HOME=$ANDROID_SDK ($ENV_SNIPPET)"
}

case "${1:-all}" in
  install) do_install ;;
  start) do_start ;;
  all) do_install; do_start ;;
  hook)
    # SessionStart hook entry point: only in cloud sessions, and never block the session on failure.
    [ "${CLAUDE_CODE_REMOTE:-}" = "true" ] || exit 0
    do_install || log "install incomplete; see messages above"
    do_start || true
    exit 0 ;;
  *) echo "usage: $0 [install|start|all|hook]" >&2; exit 2 ;;
esac
