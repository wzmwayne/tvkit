#!/bin/bash
# Upload one file to SourceForge via SFTP. Password is taken from SFTP_PASSWORD
# and never passed on the command line or written to disk.
set -euo pipefail
if [ "$#" -ne 2 ]; then
  echo "usage: $0 <local-file> <absolute-remote-path>" >&2
  exit 2
fi
LOCAL="$1"
REMOTE="$2"
SFTP_HOST="${SFTP_HOST:-frs.sourceforge.net}"
SFTP_USERNAME="${SFTP_USERNAME:-wzmwayne}"
: "${SFTP_PASSWORD:?SFTP_PASSWORD is required}"
[ -f "$LOCAL" ] || { echo "local file missing: $LOCAL" >&2; exit 2; }
REMOTE_DIR="$(dirname "$REMOTE")"
REMOTE_NAME="$(basename "$REMOTE")"

ASKPASS="$(mktemp "${TMPDIR:-/tmp}/tvkit-askpass.XXXXXX")"
BATCH="$(mktemp "${TMPDIR:-/tmp}/tvkit-sftp.XXXXXX")"
cleanup() { rm -f "$ASKPASS" "$BATCH"; }
trap cleanup EXIT

cat > "$ASKPASS" <<'EOF'
#!/bin/sh
printf '%s\n' "$SFTP_PASSWORD"
EOF
chmod 700 "$ASKPASS"

{
  printf '%s\n' "-mkdir \"$REMOTE_DIR\""
  printf '%s\n' "put \"$LOCAL\" \"$REMOTE\""
  printf '%s\n' "ls -l \"$REMOTE\""
  printf '%s\n' "bye"
} > "$BATCH"

export SSH_ASKPASS="$ASKPASS" SSH_ASKPASS_REQUIRE=force DISPLAY="${DISPLAY:-:0}"
set +e
OUT="$(setsid -w sftp -oStrictHostKeyChecking=accept-new "$SFTP_USERNAME@$SFTP_HOST" < "$BATCH" 2>&1)"
RC=$?
set -e
printf '%s\n' "$OUT"
if [ "$RC" -ne 0 ]; then
  echo "sftp failed (rc=$RC)" >&2
  exit 1
fi
if ! printf '%s\n' "$OUT" | grep -Fq "$REMOTE_NAME"; then
  echo "remote file not confirmed: $REMOTE" >&2
  exit 1
fi
echo "uploaded: $REMOTE"
