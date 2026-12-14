#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
cd "$SCRIPT_DIR"

APP_NAME="MaraFlow"
APP_VERSION="${APP_VERSION:-$(tr -d '[:space:]' < "$SCRIPT_DIR/VERSION")}"
BUNDLE_ID="cz.maramat.maraflow"
MAIN_CLASS="cz.maramat.Main"
JAR_NAME="Maraflow-1.0-SNAPSHOT.jar"
ICON_PATH="$SCRIPT_DIR/src/main/resources/icons/MaraFlow.icns"
DIST_DIR="$SCRIPT_DIR/dist/mac"
INPUT_DIR="$SCRIPT_DIR/target/jpackage-input"

MVN_BIN="$(command -v mvn || true)"
if [ -z "$MVN_BIN" ]; then
    for candidate in \
        "/Applications/IntelliJ IDEA.app/Contents/plugins/maven-plugin/lib/maven3/bin/mvn" \
        "/Applications/IntelliJ IDEA CE.app/Contents/plugins/maven-plugin/lib/maven3/bin/mvn" \
        "$HOME/Applications/IntelliJ IDEA.app/Contents/plugins/maven-plugin/lib/maven3/bin/mvn"; do
        if [ -x "$candidate" ]; then
            MVN_BIN="$candidate"
            break
        fi
    done
fi
if [ -z "$MVN_BIN" ]; then
    echo "Error: Maven (mvn) not found on PATH or in IntelliJ IDEA." >&2
    exit 1
fi

echo "==> 1/3: Building shaded JAR with Maven..."
"$MVN_BIN" clean package -DskipTests

rm -rf "$INPUT_DIR"
mkdir -p "$INPUT_DIR"
cp "$SCRIPT_DIR/target/$JAR_NAME" "$INPUT_DIR/"

echo "==> 2/3: Packaging $APP_NAME.app with jpackage..."
rm -rf "$DIST_DIR/$APP_NAME.app"
mkdir -p "$DIST_DIR"

jpackage \
  --type app-image \
  --name "$APP_NAME" \
  --app-version "$APP_VERSION" \
  --vendor "Maramat" \
  --mac-package-name "$APP_NAME" \
  --mac-package-identifier "$BUNDLE_ID" \
  --input "$INPUT_DIR" \
  --main-jar "$JAR_NAME" \
  --main-class "$MAIN_CLASS" \
  --icon "$ICON_PATH" \
  --dest "$DIST_DIR"

DFU_SRC_DIR="$SCRIPT_DIR/packaging/dfu-util"
if [[ -f "$DFU_SRC_DIR/macos/dfu-util" ]]; then
    DFU_DST_DIR="$DIST_DIR/$APP_NAME.app/Contents/app/dfu-util"
    mkdir -p "$DFU_DST_DIR"
    cp "$DFU_SRC_DIR/macos/dfu-util" "$DFU_DST_DIR/dfu-util"
    chmod +x "$DFU_DST_DIR/dfu-util"
    cp "$DFU_SRC_DIR/SOURCES.md" "$DFU_DST_DIR/"
    cp -R "$DFU_SRC_DIR/licenses" "$DFU_DST_DIR/"
else
    echo "Warning: $DFU_SRC_DIR/macos/dfu-util not found; the DMG will rely on a user-installed dfu-util." >&2
fi

if command -v codesign >/dev/null 2>&1; then
    echo "==> 3/3: Ad-hoc signing $APP_NAME.app..."
    codesign --force --deep --sign - "$DIST_DIR/$APP_NAME.app"
fi

INSTALL=0
DMG=0
for arg in "$@"; do
    case "$arg" in
        --install) INSTALL=1 ;;
        --dmg) DMG=1 ;;
        *) echo "Usage: $0 [--install] [--dmg]" >&2; exit 2 ;;
    esac
done

if [[ "$DMG" == 1 ]]; then
    # release download for the update channel (macos-<arch>); opens as a drag-to-Applications window
    echo "==> Building $APP_NAME-$APP_VERSION.dmg..."
    rm -f "$DIST_DIR/$APP_NAME-$APP_VERSION.dmg"
    # packaging/macos holds the FBD window background and its icon layout (render-dmg-background.sh)
    jpackage --type dmg --app-image "$DIST_DIR/$APP_NAME.app" --name "$APP_NAME" --app-version "$APP_VERSION" \
      --vendor "Maramat" --mac-package-identifier "$BUNDLE_ID" --resource-dir "$SCRIPT_DIR/packaging/macos" --dest "$DIST_DIR"
    echo "DMG: $DIST_DIR/$APP_NAME-$APP_VERSION.dmg"
fi

if [[ "$INSTALL" == 1 ]]; then
    echo "==> Installing $APP_NAME.app to /Applications..."
    rm -rf "/Applications/$APP_NAME.app"
    cp -R "$DIST_DIR/$APP_NAME.app" "/Applications/$APP_NAME.app"
    echo "Installed: /Applications/$APP_NAME.app"
fi

echo "=========================================================="
echo "SUCCESS! macOS app bundle created:"
echo "  $DIST_DIR/$APP_NAME.app"
echo "Tip: Run '$0 --install' to copy to /Applications so you can pin it to the Dock."
echo "=========================================================="
