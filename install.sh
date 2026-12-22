#!/data/data/com.termux/files/usr/bin/bash
#
# MultiVPN Termux build-environment installer.
#
# Installs the packages, Android command-line tools, SDK components and the
# Termux NDK needed to build the app locally with ./gradlew.
#
# Safe to re-run: already installed components are skipped, downloads go to a
# temporary directory, and nothing outside the Android SDK directory is
# deleted.

set -euo pipefail

: "${PREFIX:=/data/data/com.termux/files/usr}"
: "${PROFILE:=${HOME}/.bashrc}"

SDK="${HOME}/Android/Sdk"
CMDLINE_TOOLS_URL="https://dl.google.com/android/repository/commandlinetools-linux_latest.zip"
NDK_VERSION="r30"
NDK_ARCHIVE="android-ndk-${NDK_VERSION}-aarch64.tar.xz"
NDK_URL="https://github.com/lzhiyong/termux-ndk/releases/download/android-ndk/${NDK_ARCHIVE}"
NDK_HOME="${SDK}/ndk/android-ndk-${NDK_VERSION}"

export JAVA_HOME="${PREFIX}/lib/jvm/java-21-openjdk"
export ANDROID_HOME="${SDK}"
export ANDROID_SDK_ROOT="${SDK}"
export ANDROID_NDK_HOME="${NDK_HOME}"
export ANDROID_NDK_TOOLCHAINS="${NDK_HOME}/toolchains/llvm/prebuilt/linux-aarch64"
export PATH="${SDK}/cmdline-tools/latest/bin:${SDK}/platform-tools:${NDK_HOME}:${ANDROID_NDK_TOOLCHAINS}/bin:${PREFIX}/bin:${PATH}"

# Persist the environment for future shells (skipped when PROFILE=/dev/null,
# which is handy for CI/tests).
if [ "$PROFILE" != "/dev/null" ] && ! grep -q 'MultiVPN Android SDK' "$PROFILE" 2>/dev/null; then
  cat >> "$PROFILE" <<'EOF'

# >>> MultiVPN Android SDK >>>
export JAVA_HOME="$PREFIX/lib/jvm/java-21-openjdk"
export ANDROID_HOME="${HOME}/Android/Sdk"
export ANDROID_SDK_ROOT="${ANDROID_HOME}"
export ANDROID_NDK_HOME="${HOME}/Android/Sdk/ndk/android-ndk-r30"
export ANDROID_NDK_TOOLCHAINS="${ANDROID_NDK_HOME}/toolchains/llvm/prebuilt/linux-aarch64"
export PATH="${PATH}:${ANDROID_HOME}/cmdline-tools/latest/bin:${ANDROID_HOME}/platform-tools:${ANDROID_NDK_HOME}:${ANDROID_NDK_TOOLCHAINS}/bin"
# <<< MultiVPN Android SDK <<<
EOF
fi

WORK_DIR_PARENT="${TMPDIR:-${PREFIX}/tmp}"
mkdir -p "$WORK_DIR_PARENT"
WORK_DIR="$(mktemp -d "${WORK_DIR_PARENT}/multivpn-install.XXXXXX")"
cleanup() { rm -rf "$WORK_DIR"; }
trap cleanup EXIT

echo "==> Updating package index"
pkg update

echo "==> Installing build tools"
# 7zip is the current package; the old p7zip name is only a virtual alias.
pkg install -y \
  aapt aapt2 aidl android-tools apksigner d8 jq \
  openjdk-21 7zip tar xz-utils unzip wget termux-tools

# --- Android command-line tools -------------------------------------------
# Jan 2026: developer.android.com/studio now links the unversioned
# commandlinetools-linux_latest.zip; the old versioned filename that used to
# be scraped from the page no longer exists. Use the stable URL directly.
if [ ! -x "${SDK}/cmdline-tools/latest/bin/sdkmanager" ]; then
  echo "==> Downloading Android command-line tools"
  wget -O "${WORK_DIR}/cmdline-tools.zip" "$CMDLINE_TOOLS_URL"
  unzip -q "${WORK_DIR}/cmdline-tools.zip" -d "$WORK_DIR"
  if [ ! -d "${WORK_DIR}/cmdline-tools" ]; then
    echo "ERROR: unexpected layout in $(basename "$CMDLINE_TOOLS_URL")" >&2
    exit 1
  fi
  mkdir -p "${SDK}/cmdline-tools"
  rm -rf "${SDK}/cmdline-tools/latest"
  mv "${WORK_DIR}/cmdline-tools" "${SDK}/cmdline-tools/latest"
else
  echo "==> Command-line tools already installed, skipping download"
fi

# Termux's paths differ from standard Linux, so rewrite the shebangs.
for f in "${SDK}/cmdline-tools/latest/bin/"*; do
  if [ -f "$f" ]; then
    termux-fix-shebang "$f"
  fi
done

SDKMANAGER="${SDK}/cmdline-tools/latest/bin/sdkmanager"

echo "==> Accepting Android SDK licenses"
yes | "$SDKMANAGER" --sdk_root="$SDK" --licenses >/dev/null 2>&1 || true

# With no arguments install what the project needs; explicit arguments
# override that list (e.g. ./install.sh "platforms;android-34").
if [ "$#" -gt 0 ]; then
  SDK_PACKAGES=("$@")
else
  SDK_PACKAGES=("platform-tools" "platforms;android-34" "build-tools;34.0.0")
fi

echo "==> Installing SDK components: ${SDK_PACKAGES[*]}"
"$SDKMANAGER" --sdk_root="$SDK" "${SDK_PACKAGES[@]}"

# --- Termux NDK r30 --------------------------------------------------------
# The old android-ndk-r29-aarch64.7z asset is gone (404); upstream now ships
# a single r30 tar.xz.
if [ ! -d "${NDK_HOME}/toolchains" ]; then
  echo "==> Downloading Android NDK ${NDK_VERSION}"
  wget -O "${WORK_DIR}/${NDK_ARCHIVE}" "$NDK_URL"
  mkdir -p "${SDK}/ndk"
  tar -xJf "${WORK_DIR}/${NDK_ARCHIVE}" -C "${SDK}/ndk"
  if [ ! -d "${NDK_HOME}/toolchains" ]; then
    echo "ERROR: NDK archive did not contain android-ndk-${NDK_VERSION}/" >&2
    exit 1
  fi
else
  echo "==> Android NDK ${NDK_VERSION} already installed, skipping download"
fi

# --- Gradle / project configuration ----------------------------------------
mkdir -p "${HOME}/.gradle"
cat > "${HOME}/.gradle/gradle.properties" <<EOF
android.aapt2FromMavenOverride=${PREFIX}/bin/aapt2
EOF

# Let Gradle find the SDK when ANDROID_HOME is not exported. Only touch the
# project's local.properties (gitignored) if the script sits in the repo root.
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
if [ -f "${SCRIPT_DIR}/settings.gradle" ] && [ ! -f "${SCRIPT_DIR}/local.properties" ]; then
  printf 'sdk.dir=%s\n' "$SDK" > "${SCRIPT_DIR}/local.properties"
fi

echo
echo "Build environment ready:"
echo "  JAVA_HOME=$JAVA_HOME"
echo "  ANDROID_HOME=$ANDROID_HOME"
echo "  ANDROID_NDK_HOME=$ANDROID_NDK_HOME"
echo "Restart the shell or 'source ${PROFILE}' to pick up the environment."
echo "Then build with: ./gradlew assembleDebug"
