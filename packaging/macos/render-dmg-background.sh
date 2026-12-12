#!/usr/bin/env bash
# Draws the DMG window background: two FBD blocks in MaraFlow's own style (Maramat-blue headers), the app
# block's OUT wired to the Applications block's IN, a BTN telling the user to drag, and the Maramat logo.
# The logo is maramat-logo.svg next to this script.
# Writes <App>-background.svg (source) and <App>-background.tiff (1x + 2x for Retina) next to this script.
#   usage: packaging/macos/render-dmg-background.sh [AppName]      needs rsvg-convert (brew install librsvg)
# Icon positions in <App>-dmg-setup.scpt must match APP_X/APPS_X/ICON_Y below.
set -euo pipefail
APP="${1:-MaraFlow}"
HERE="$(cd "$(dirname "$0")" && pwd)"
W=640; H=400                                      # window content in points
G=16                                              # FBD grid, like the editor
BLUE="#0f60aa"; BODY="#c0c0c0"; BOOL_PIN="#d4efdf"; BOOL_WIRE="#1e8449"; LINE="#888888"
FONT="Segoe UI, Helvetica Neue, Helvetica, Arial, sans-serif"

# block geometry (both blocks: 2-cell pin columns, 150 pt courtyard, 2-row header, 11-row body)
BW=214; HDR=$((2*G)); BODY_H=$((11*G)); BY=96; L=48; R=378; PIN=$((2*G))
BODY_Y=$((BY+HDR)); PIN_Y=$BODY_Y; PIN_MID=$((PIN_Y+G/2))
APP_X=$((L+PIN+75)); APPS_X=$((R+PIN+75)); ICON_Y=$((BODY_Y+70))   # Finder icon centres

block() { # x, line1, line2, in-pin, out-pin
  local x=$1 l1=$2 l2=$3 pin_in=$4 pin_out=$5 cx=$(( $1 + BW/2 )) rc=$(( $1 + BW - PIN ))
  cat <<EOF
  <g>
    <rect x="$x" y="$BODY_Y" width="$BW" height="$BODY_H" fill="$BODY"/>
    <rect x="$x" y="$BY" width="$BW" height="$HDR" fill="$BLUE"/>
    <rect x="$((x+1))" y="$((PIN_Y+1))" width="$((PIN-1))" height="$((G-1))" fill="$BOOL_PIN"/>
    <rect x="$((rc+1))" y="$((PIN_Y+1))" width="$((PIN-1))" height="$((G-1))" fill="$BOOL_PIN"/>
    <line x1="$x" y1="$((PIN_Y+G))" x2="$((x+PIN))" y2="$((PIN_Y+G))" stroke="$LINE"/>
    <line x1="$rc" y1="$((PIN_Y+G))" x2="$((x+BW))" y2="$((PIN_Y+G))" stroke="$LINE"/>
    <text x="$((x+2))" y="$((PIN_Y+12))" font-size="12">$pin_in</text>
    <text x="$((x+BW-2))" y="$((PIN_Y+12))" font-size="12" text-anchor="end">$pin_out</text>
    <text x="$cx" y="$((BY+G-2))" font-size="13" font-weight="bold" fill="#fff" text-anchor="middle">$l1</text>
    <text x="$cx" y="$((BY+2*G-3))" font-size="13" font-weight="bold" fill="#fff" text-anchor="middle">$l2</text>
    <g stroke="#000" fill="none">
      <rect x="$x" y="$BY" width="$BW" height="$((HDR+BODY_H))"/>
      <line x1="$x" y1="$BODY_Y" x2="$((x+BW))" y2="$BODY_Y"/>
      <line x1="$((x+PIN))" y1="$BODY_Y" x2="$((x+PIN))" y2="$((BODY_Y+BODY_H))"/>
      <line x1="$rc" y1="$BODY_Y" x2="$rc" y2="$((BODY_Y+BODY_H))"/>
    </g>
  </g>
EOF
}

BTN_X=$((L+BW+12)); BTN_W=$((R-L-BW-24)); BTN_Y=$((ICON_Y-18)); BTN_H=36

cat > "$HERE/$APP-background.svg" <<EOF
<svg xmlns="http://www.w3.org/2000/svg" width="$W" height="$H" viewBox="0 0 $W $H" font-family="$FONT" shape-rendering="crispEdges">
  <rect width="$W" height="$H" fill="#ffffff"/>
  <!-- faint editor grid -->
  <defs><pattern id="grid" width="$G" height="$G" patternUnits="userSpaceOnUse"><rect x="0" y="0" width="1.2" height="1.2" fill="#dde3ea"/></pattern></defs>
  <rect y="88" width="$W" height="$((H-88))" fill="url(#grid)"/>
  <!-- Maramat logo: maramat-logo.svg (Maramat Loga_Banner long.svg), embedded as is -->
  <g transform="translate(180,16) scale(0.56)" fill="$BLUE" shape-rendering="geometricPrecision">
$(sed -n '/<\/defs>/,/<\/svg>/p' "$HERE/maramat-logo.svg" | sed '1d;$d' | sed 's/ class="cls-1"//')
  </g>
$(block $L "APP" "$APP" "EN" "OUT")
$(block $R "FOLDER" "Applications" "IN" "ENO")
  <!-- constant on the unconnected EN input, as the editor shows it -->
  <rect x="$((L-2*G))" y="$PIN_Y" width="$((2*G))" height="$G" fill="#fff" stroke="#000"/>
  <text x="$((L-G))" y="$((PIN_Y+12))" font-size="12" text-anchor="middle">(=1)</text>
  <!-- BOOL wire OUT -> IN -->
  <line x1="$((L+BW))" y1="$PIN_MID" x2="$R" y2="$PIN_MID" stroke="$BOOL_WIRE" stroke-width="2"/>
  <!-- BTN, bound to IN like a visual button in the editor -->
  <text x="$BTN_X" y="$((BTN_Y-3))" font-size="11" fill="#444">-&gt; IN</text>
  <rect x="$BTN_X" y="$BTN_Y" width="$BTN_W" height="$BTN_H" fill="#e2e6ea" stroke="#000"/>
  <path d="M$((BTN_X+1)),$((BTN_Y+BTN_H-1)) V$((BTN_Y+1)) H$((BTN_X+BTN_W-1))" stroke="#fff" fill="none"/>
  <text x="$((BTN_X+BTN_W/2))" y="$((BTN_Y+BTN_H/2+5))" font-size="14" font-weight="bold" text-anchor="middle">DRAG &#x2192;</text>
  <text x="$((W/2))" y="$((BY+HDR+BODY_H+34))" font-size="13" fill="#444" text-anchor="middle">Drag $APP onto Applications to install it.</text>
</svg>
EOF

tmp="$(mktemp -d)"
rsvg-convert -w "$W" -h "$H" "$HERE/$APP-background.svg" -o "$tmp/bg.png"
rsvg-convert -w "$((W*2))" -h "$((H*2))" "$HERE/$APP-background.svg" -o "$tmp/bg@2x.png"
tiffutil -cathidpicheck "$tmp/bg.png" "$tmp/bg@2x.png" -out "$HERE/$APP-background.tiff" 2>/dev/null
cp "$tmp/bg@2x.png" "$HERE/$APP-background-preview.png"
rm -rf "$tmp"
echo "wrote $HERE/$APP-background.tiff (icons: app at $APP_X,$ICON_Y; Applications at $APPS_X,$ICON_Y; window ${W}x${H})"
