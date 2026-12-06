#!/bin/bash
rm -f /tmp/dbus_pair.btmon
btmon -w /tmp/dbus_pair.btmon >/dev/null 2>&1 &
BTMON=$!
PY="${PYTHON:-python3}"
"$PY" "$(dirname "$0")/tiny_dbus_pair.py"
RC=$?
sleep 1
kill "$BTMON" 2>/dev/null
sleep 1
echo "=== SMP / MGMT ==="
btmon -r /tmp/dbus_pair.btmon 2>/dev/null | sed 's/\x1b\[[0-9;]*m//g' \
  | grep -A20 -iE "SMP:|User Confirmation|Confirm hint|Passkey" \
  | grep -iE "SMP:|Pairing (Request|Response|Failed|Confirm|Random)|Security Request|Reason:|IO cap|Authentication requirement|key distribution|Max enc|User Confirmation|Confirm hint|Value:|Passkey" \
  | head -120
echo "=== agent / auth ==="
btmon -r /tmp/dbus_pair.btmon 2>/dev/null | sed 's/\x1b\[[0-9;]*m//g' \
  | grep -iE "agent|confirm_passkey|new_auth|Authentication Failed|Operation not permit" | head -30
echo "=== disconnect ==="
btmon -r /tmp/dbus_pair.btmon 2>/dev/null | sed 's/\x1b\[[0-9;]*m//g' \
  | grep -iE "Disconnect Complete|Reason:" | head -15
exit $RC
