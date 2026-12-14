#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
cd "$SCRIPT_DIR"

APP_NAME="MaraFlow"
APP_ID="maraflow"
APP_VERSION="${APP_VERSION:-$(tr -d '[:space:]' < "$SCRIPT_DIR/VERSION")}"
MAIN_CLASS="cz.maramat.Main"
JAR_NAME="Maraflow-1.0-SNAPSHOT.jar"
ICON_PATH="$SCRIPT_DIR/src/main/resources/icons/MaraFlow.png"
DIST_DIR="$SCRIPT_DIR/dist/linux"
INPUT_DIR="$SCRIPT_DIR/target/jpackage-input"
RUNTIME_DIR="$SCRIPT_DIR/target/jlink-runtime"
APPDIR="$SCRIPT_DIR/target/${APP_NAME}.AppDir"
MODULES="java.base,java.desktop,java.logging,java.net.http,jdk.crypto.ec"
DOCKER_IMAGE="eclipse-temurin:21-jdk"

USE_DOCKER=false
while [[ $# -gt 0 ]]; do
    case "$1" in
        --docker)
            USE_DOCKER=true
            shift
            ;;
        --version)
            APP_VERSION="$2"
            shift 2
            ;;
        *)
            echo "Unknown option: $1" >&2
            echo "Usage: $0 [--version <version>] [--docker]" >&2
            exit 1
            ;;
    esac
done

if [[ "$USE_DOCKER" == "true" ]]; then
    if ! command -v docker >/dev/null 2>&1; then
        echo "Error: docker not found on PATH." >&2
        exit 1
    fi
    echo "==> Running Linux AppImage build inside Docker ($DOCKER_IMAGE)..."
    exec docker run --rm --platform linux/amd64 \
        -v "$SCRIPT_DIR:/work" \
        -w /work \
        -e "APP_VERSION=$APP_VERSION" \
        "$DOCKER_IMAGE" \
        bash -lc "apt-get update -qq && apt-get install -y -qq maven curl file binutils >/dev/null && ./build-linux.sh --version '$APP_VERSION'"
fi

if [[ "$(uname -s)" != "Linux" ]]; then
    echo "Error: Linux AppImage must be built on Linux. Re-run with --docker on macOS." >&2
    exit 1
fi

ARCH="$(uname -m)"
if [[ "$ARCH" == "arm64" ]]; then ARCH="aarch64"; fi

MVN_BIN="$(command -v mvn || true)"
if [[ -z "$MVN_BIN" ]]; then
    echo "Error: Maven (mvn) not found on PATH." >&2
    exit 1
fi

echo "==> 1/5: Building shaded JAR with Maven..."
"$MVN_BIN" clean package -DskipTests

rm -rf "$INPUT_DIR"
mkdir -p "$INPUT_DIR"
cp "$SCRIPT_DIR/target/$JAR_NAME" "$INPUT_DIR/"

echo "==> 2/5: Creating minimal JRE with jlink ($MODULES)..."
rm -rf "$RUNTIME_DIR"
jlink \
  --add-modules "$MODULES" \
  --strip-debug \
  --no-man-pages \
  --no-header-files \
  --compress=zip-6 \
  --output "$RUNTIME_DIR"

rm -f "$RUNTIME_DIR/bin/keytool"

echo "==> 3/5: Packaging $APP_NAME app-image with jpackage..."
JPACKAGE_OUT="$SCRIPT_DIR/target/jpackage-linux"
rm -rf "$JPACKAGE_OUT"
mkdir -p "$JPACKAGE_OUT"

jpackage \
  --type app-image \
  --name "$APP_NAME" \
  --app-version "$APP_VERSION" \
  --vendor "Maramat" \
  --input "$INPUT_DIR" \
  --main-jar "$JAR_NAME" \
  --main-class "$MAIN_CLASS" \
  --runtime-image "$RUNTIME_DIR" \
  --icon "$ICON_PATH" \
  --dest "$JPACKAGE_OUT"

DFU_SRC_DIR="$SCRIPT_DIR/packaging/dfu-util"
if [[ "$ARCH" == "x86_64" ]]; then
    DFU_DST_DIR="$JPACKAGE_OUT/$APP_NAME/lib/app/dfu-util"
    mkdir -p "$DFU_DST_DIR"
    cp "$DFU_SRC_DIR/linux-x86_64/dfu-util" "$DFU_DST_DIR/dfu-util"
    chmod +x "$DFU_DST_DIR/dfu-util"
    cp "$DFU_SRC_DIR/SOURCES.md" "$DFU_DST_DIR/"
    cp -R "$DFU_SRC_DIR/licenses" "$DFU_DST_DIR/"
else
    echo "Warning: no bundled dfu-util for architecture $ARCH; the AppImage will rely on a user-installed dfu-util." >&2
fi

echo "==> 4/5: Assembling ${APP_NAME}.AppDir..."
rm -rf "$APPDIR"
mkdir -p "$APPDIR/usr"
cp -a "$JPACKAGE_OUT/$APP_NAME/." "$APPDIR/usr/"

cat > "$APPDIR/AppRun" <<EOF
#!/usr/bin/env sh
HERE="\$(dirname "\$(readlink -f "\$0")")"
exec "\$HERE/usr/bin/$APP_NAME" "\$@"
EOF
chmod +x "$APPDIR/AppRun"

cat > "$APPDIR/${APP_ID}.desktop" <<EOF
[Desktop Entry]
Type=Application
Name=$APP_NAME
Comment=MaraFlow PLC Programming IDE
Exec=$APP_NAME
Icon=$APP_ID
Categories=Development;Engineering;
Terminal=false
EOF

cp "$ICON_PATH" "$APPDIR/${APP_ID}.png"
cp "$ICON_PATH" "$APPDIR/.DirIcon"

echo "==> 5/5: Building AppImage with appimagetool..."
APPIMAGETOOL="$(command -v appimagetool || true)"
if [[ -z "$APPIMAGETOOL" ]]; then
    TOOLS_DIR="$SCRIPT_DIR/target/tools"
    mkdir -p "$TOOLS_DIR"
    APPIMAGETOOL="$TOOLS_DIR/appimagetool-${ARCH}.AppImage"
    if [[ ! -x "$APPIMAGETOOL" ]]; then
        TOOL_URL="https://github.com/AppImage/appimagetool/releases/download/continuous/appimagetool-${ARCH}.AppImage"
        echo "Downloading $TOOL_URL..."
        curl -fsSL -o "$APPIMAGETOOL" "$TOOL_URL"
        chmod +x "$APPIMAGETOOL"
    fi
fi

mkdir -p "$DIST_DIR"
OUT_APPIMAGE="$DIST_DIR/${APP_NAME}-${APP_VERSION}-${ARCH}.AppImage"
rm -f "$OUT_APPIMAGE"

ARCH="$ARCH" APPIMAGE_EXTRACT_AND_RUN=1 "$APPIMAGETOOL" "$APPDIR" "$OUT_APPIMAGE"
chmod +x "$OUT_APPIMAGE"

echo "=========================================================="
echo "SUCCESS! Linux AppImage created:"
echo "  $OUT_APPIMAGE"
ls -lh "$OUT_APPIMAGE"
echo "=========================================================="
