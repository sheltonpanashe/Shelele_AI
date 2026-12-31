#!/data/data/com.termux/files/usr/bin/bash
set -e

cd ~/SheltonOfficial/Shelele_AI

STAMP=$(date +%Y%m%d_%H%M%S)
BACKUP="backups/Shelele_V2_before_V3_$STAMP"

echo "=== SHELELE V3 UPDATE ==="
mkdir -p "$BACKUP"

echo "Backing up original files..."
cp app/src/main/java/com/shelele/ai/Background.kt "$BACKUP/"
cp app/src/main/java/com/shelele/ai/Control.kt "$BACKUP/"
cp .github/workflows/build.yml "$BACKUP/"

echo "Backup saved: $BACKUP"

python3 - <<'PY'
from pathlib import Path

background = Path("app/src/main/java/com/shelele/ai/Background.kt")
control = Path("app/src/main/java/com/shelele/ai/Control.kt")
workflow = Path(".github/workflows/build.yml")

# Enable screen-off listening by default.
p = background.read_text()
old = 'getBoolean("screenOff", false)'
if old not in p:
    raise SystemExit("Background.kt: expected screen-off preference was not found.")
p = p.replace(old, 'getBoolean("screenOff", true)', 1)
p = p.replace(
    '/** Offline wake word listener. Android only lets it start while the app is on screen. */',
    '/** Offline Vosk wake-word foreground service. Screen-off listening is user-configurable. */'
)
background.write_text(p)

p = control.read_text()
old = 'prefs.getBoolean("screenOff", false)'
if old not in p:
    raise SystemExit("Control.kt: expected screen-off setting was not found.")
p = p.replace(old, 'prefs.getBoolean("screenOff", true)', 1)
control.write_text(p)

# Rename the GitHub Actions APK artifact.
p = workflow.read_text()
old = 'name: Shelele-AI-V2'
if old not in p:
    raise SystemExit("Workflow: expected V2 artifact name was not found.")
p = p.replace(old, 'name: Shelele-AI-V3', 1)
workflow.write_text(p)

print("V3 changes applied.")
PY

echo
echo "=== CHECKING PATCH ==="
git diff --check

echo
echo "=== CHANGED FILES ==="
git status --short

echo
echo "=== BACKUP LOCATION ==="
echo "$BACKUP"

echo
echo "V3 update stage completed."
echo "Your existing update_shelele_v2_01.sh was not modified."
