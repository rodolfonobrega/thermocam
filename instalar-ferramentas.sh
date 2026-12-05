#!/usr/bin/env bash
# Instala Android SDK e Gradle dentro de thermocam/tools (sem sudo, sem mexer no ~/.zshrc).
# Downloads oficiais (dl.google.com e services.gradle.org), com checksum conferido.
#
# Uso: ./instalar-ferramentas.sh          # SDK + Gradle (o bastante para o app de teste)
#      ./instalar-ferramentas.sh --ndk    # também NDK e alvo Android do Rust (driver nativo)
#
# O SDK pede que você leia e aceite as licenças do Google (responda "y").
set -euo pipefail

NDK=0
case "${1:-}" in
  "") ;;
  --ndk) NDK=1 ;;
  *) echo "Uso: $0 [--ndk]" >&2; exit 2 ;;
esac

RAIZ="$(cd "$(dirname "$(readlink -f "$0")")" && pwd)"
TOOLS="$RAIZ/tools"
SDK="$TOOLS/android-sdk"

# versões e checksums conferidos em 2026-12-05
CLT_ZIP=commandlinetools-linux-17093898_latest.zip
CLT_SHA1=004febf4fc1c08a429c3a8bb9811ce5b48c69652   # publicado em repository2-3.xml
GRADLE_VER=9.9.3
PACOTES=("platform-tools" "platforms;android-36" "build-tools;36.1.0")
NDK_PKG="ndk;30.0.16248370"

export JAVA_HOME="${JAVA_HOME_ANDROID:-$HOME/re-dev-rootfs/opt/jdk-25}"
[ -x "$JAVA_HOME/bin/javac" ] || { echo "erro: JDK não encontrado em $JAVA_HOME" >&2; exit 1; }
for c in curl unzip sha1sum sha256sum; do
  command -v "$c" >/dev/null || { echo "erro: falta o comando $c" >&2; exit 1; }
done

precisa=4000; [ "$NDK" = 1 ] && precisa=8000
livre=$(df --output=avail -BM "$RAIZ" | tail -1 | tr -dc 0-9)
[ "$livre" -ge "$precisa" ] || { echo "erro: só há ${livre} MB livres; preciso de ${precisa} MB" >&2; exit 1; }

mkdir -p "$TOOLS"
TMP="$(mktemp -d "$TOOLS/.tmp.XXXXXX")"
trap 'rm -rf -- "$TMP"' EXIT

baixa() { echo "baixando $1"; curl -fL --retry 3 --progress-bar -o "$2" "$1"; }

# ---------- Android command line tools ----------
SDKMANAGER="$SDK/cmdline-tools/latest/bin/sdkmanager"
if [ ! -x "$SDKMANAGER" ]; then
  baixa "https://dl.google.com/android/repository/$CLT_ZIP" "$TMP/clt.zip"
  echo "$CLT_SHA1  $TMP/clt.zip" | sha1sum -c -
  unzip -q "$TMP/clt.zip" -d "$TMP/clt"
  mkdir -p "$SDK/cmdline-tools"
  rm -rf -- "$SDK/cmdline-tools/latest"
  mv "$TMP/clt/cmdline-tools" "$SDK/cmdline-tools/latest"
fi

[ "$NDK" = 1 ] && PACOTES+=("$NDK_PKG")
echo; echo "Leia as licenças e responda y para aceitar."
"$SDKMANAGER" --sdk_root="$SDK" --licenses
"$SDKMANAGER" --sdk_root="$SDK" "${PACOTES[@]}"

# ---------- Gradle ----------
if [ ! -x "$TOOLS/gradle-$GRADLE_VER/bin/gradle" ]; then
  URL="https://services.gradle.org/distributions/gradle-$GRADLE_VER-bin.zip"
  baixa "$URL" "$TMP/gradle.zip"
  SOMA="$(curl -fsSL "$URL.sha256")"
  echo "$SOMA  $TMP/gradle.zip" | sha256sum -c -
  unzip -q "$TMP/gradle.zip" -d "$TOOLS"
fi

# ---------- Rust para Android (opcional) ----------
if [ "$NDK" = 1 ]; then
  if command -v rustup >/dev/null; then rustup target add aarch64-linux-android
  else echo "aviso: rustup não encontrado; alvo aarch64-linux-android não instalado"; fi
fi

# ---------- ambiente do projeto ----------
cat > "$TOOLS/env.sh" <<EOF
export JAVA_HOME="$JAVA_HOME"
export ANDROID_HOME="$SDK"
export GRADLE_USER_HOME="$TOOLS/gradle-home"
export PATH="$TOOLS/gradle-$GRADLE_VER/bin:$SDK/platform-tools:\$PATH"
EOF
[ "$NDK" = 1 ] && echo "export ANDROID_NDK_HOME=\"$SDK/ndk/${NDK_PKG#ndk;}\"" >> "$TOOLS/env.sh"

( . "$TOOLS/env.sh"; gradle --version | grep -E '^Gradle'; ls "$SDK/platforms" "$SDK/build-tools" )
du -sh "$TOOLS"
echo; echo "Pronto. Para usar: source \"$TOOLS/env.sh\""
