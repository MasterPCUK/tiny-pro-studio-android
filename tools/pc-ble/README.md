# PC-side BLE tools (Linux / BlueZ)

Set `TINY_ADDR` to your Tiny's Bluetooth address (find it with `bluetoothctl devices`).

| Script | Purpose |
|---|---|
| `tiny_dbus_pair.sh` / `.py` | Pair the PC: registers a NoInputNoOutput agent that still answers the module's passkey/confirmation (000000). Hold button A (left). Prints the btmon SMP trace. Needs root for btmon. |
| `tiny_ble_terminal.py` | Send ChameleonMini terminal commands over BLE (A5 frames, cmd 0x75) once bonded. |
| `tiny_ctrl_probe.py` | Probe the module control characteristic `51510004`. |

```sh
python3 -m venv .venv && .venv/bin/pip install -r requirements.txt
```
See ../../docs/BLE-PAIRING.md.
