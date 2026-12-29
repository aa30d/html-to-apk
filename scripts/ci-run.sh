#!/usr/bin/env bash
# Preserve the command's exit status, and expose failure details in check annotations
# as well as full Actions logs (useful when a log-download URL is unavailable).
set -uo pipefail
log="$(mktemp)"
trap 'rm -f "$log"' EXIT
"$@" 2>&1 | tee "$log"
status=${PIPESTATUS[0]}
if [ "$status" -ne 0 ]; then
  python3 - "$log" <<'PY'
import pathlib, sys
text = pathlib.Path(sys.argv[1]).read_text(errors="replace")
# Keep the actual compiler/test failure, not 18 KB of Gradle lifecycle frames.
lines = text.splitlines()
indexes = [i for i, line in enumerate(lines) if any(mark in line for mark in
           (" FAILED", "e: ", "error: ", "Exception:", "Error:", "What went wrong:", "Caused by:"))]
selected = "\n\n".join("\n".join(lines[max(0, i-1):i+9]) for i in indexes[:6])
selected = selected or text[-3500:]
selected = selected[:3500].replace("%", "%25").replace("\r", "%0D").replace("\n", "%0A")
print("::error title=Build or test command failed::" + selected)
PY
fi
exit "$status"
