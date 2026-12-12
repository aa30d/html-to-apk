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
# An annotation is intentionally bounded; full output remains in the job log.
text = text[-18000:]
text = text.replace("%", "%25").replace("\r", "%0D").replace("\n", "%0A")
print("::error title=Build or test command failed::" + text)
PY
fi
exit "$status"
