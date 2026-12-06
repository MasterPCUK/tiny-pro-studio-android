#!/usr/bin/env python3
"""Pair with the Tiny using a BlueZ D-Bus agent that can confirm the passkey,
while forcing the controller to legacy NoInputNoOutput (No MITM)."""
import os
import asyncio
import subprocess
import sys
import time

from dbus_next.aio import MessageBus
from dbus_next.service import ServiceInterface, method
from dbus_next import Variant, BusType

ADDR = os.environ.get("TINY_ADDR") or sys.exit("Set TINY_ADDR to your Tiny's Bluetooth address (e.g. AA:BB:CC:DD:EE:FF)")
DEV_PATH = "/org/bluez/hci0/dev_" + ADDR.replace(":", "_")
BLUEZ = "org.bluez"
ADAPTER = "/org/bluez/hci0"

class Agent(ServiceInterface):
    def __init__(self):
        super().__init__("org.bluez.Agent1")
        self.confirmed = asyncio.Event()

    @method()
    def Release(self):
        print("AGENT Release", flush=True)

    @method()
    def RequestPinCode(self, device: "o") -> "s":
        print("AGENT RequestPinCode", device, "-> 000000", flush=True)
        return "000000"

    @method()
    def DisplayPinCode(self, device: "o", pincode: "s"):
        print("AGENT DisplayPinCode", device, pincode, flush=True)

    @method()
    def RequestPasskey(self, device: "o") -> "u":
        print("AGENT RequestPasskey", device, "-> 0", flush=True)
        return 0

    @method()
    def DisplayPasskey(self, device: "o", passkey: "u", entered: "q"):
        print("AGENT DisplayPasskey", device, passkey, entered, flush=True)

    @method()
    def RequestConfirmation(self, device: "o", passkey: "u"):
        print("AGENT RequestConfirmation", device, "passkey", passkey, "-> ACCEPT", flush=True)
        self.confirmed.set()
        return

    @method()
    def RequestAuthorization(self, device: "o"):
        print("AGENT RequestAuthorization", device, "-> ACCEPT", flush=True)
        return

    @method()
    def AuthorizeService(self, device: "o", uuid: "s"):
        print("AGENT AuthorizeService", device, uuid, "-> ACCEPT", flush=True)
        return

    @method()
    def Cancel(self):
        print("AGENT Cancel", flush=True)

async def get_objects(bus):
    intro = await bus.introspect(BLUEZ, "/")
    obj = bus.get_proxy_object(BLUEZ, "/", intro)
    om = obj.get_interface("org.freedesktop.DBus.ObjectManager")
    return await om.call_get_managed_objects()

async def main():
    bus = await MessageBus(bus_type=BusType.SYSTEM).connect()
    agent = Agent()
    bus.export("/test/agent", agent)

    intro = await bus.introspect(BLUEZ, "/org/bluez")
    obj = bus.get_proxy_object(BLUEZ, "/org/bluez", intro)
    mgr = obj.get_interface("org.bluez.AgentManager1")
    # NoInputNoOutput keeps the Pairing Request at No MITM, which the module
    # accepts. Our agent still implements RequestConfirmation, so if BlueZ
    # forwards the module's passkey request we can accept it.
    await mgr.call_register_agent("/test/agent", "NoInputNoOutput")
    await mgr.call_request_default_agent("/test/agent")
    print("agent registered as NoInputNoOutput (with confirmation callback)", flush=True)
    await asyncio.sleep(1)

    # Now force the controller back to legacy Just Works, while the capable
    # DisplayYesNo agent stays registered to handle RequestConfirmation.
    for cmd in (["btmgmt", "--index", "0", "io-cap", "3"],
                ["btmgmt", "--index", "0", "bondable", "on"],
                ["btmgmt", "--index", "0", "sc", "off"]):
        r = subprocess.run(cmd, capture_output=True, text=True)
        print(" ".join(cmd), "->", (r.stdout or r.stderr).strip(), flush=True)

    intro = await bus.introspect(BLUEZ, ADAPTER)
    adap_obj = bus.get_proxy_object(BLUEZ, ADAPTER, intro)
    adapter = adap_obj.get_interface("org.bluez.Adapter1")

    # Remove a stale device object.
    try:
        await adapter.call_remove_device(DEV_PATH)
        print("removed stale device", flush=True)
    except Exception as e:
        print("no stale device:", e, flush=True)

    try:
        await adapter.call_set_discovery_filter({
            "Transport": Variant("s", "le"),
            "DuplicateData": Variant("b", True),
        })
    except Exception as e:
        print("set_discovery_filter:", e, flush=True)
    try:
        await adapter.call_start_discovery()
        print("discovery started", flush=True)
    except Exception as e:
        print("start_discovery:", e, flush=True)

    device = None
    for i in range(240):
        try:
            objs = await get_objects(bus)
            if DEV_PATH in objs:
                props = objs[DEV_PATH]
                if "org.bluez.Device1" in props:
                    device = props
                    print("found device after", i * 0.5, "s:", props["org.bluez.Device1"].get("Address"), flush=True)
                    break
        except Exception as e:
            print("poll error:", e, flush=True)
        await asyncio.sleep(0.5)

    if device is None:
        print("device never appeared", flush=True)
        await adapter.call_stop_discovery()
        sys.exit(2)

    intro = await bus.introspect(BLUEZ, DEV_PATH)
    dev_obj = bus.get_proxy_object(BLUEZ, DEV_PATH, intro)
    dev = dev_obj.get_interface("org.bluez.Device1")

    try:
        await adapter.call_stop_discovery()
    except Exception:
        pass

    # The module rejects the Pairing Request unless button A is held.
    print("HOLD A NOW - pairing starts in 6 seconds", flush=True)
    subprocess.run(["notify-send", "-u", "critical", "-t", "20000",
                    "Tiny pairing", "HOLD A on the Tiny now until pairing completes"])
    await asyncio.sleep(6)

    print("calling Pair()", flush=True)
    try:
        await asyncio.wait_for(dev.call_pair(), timeout=60)
        print("Pair() returned", flush=True)
    except Exception as e:
        print("Pair() raised:", type(e).__name__, e, flush=True)

    await asyncio.sleep(2)
    try:
        paired = await dev.get_paired()
        bonded = await dev.get_bonded()
        print("Paired:", paired, "Bonded:", bonded, flush=True)
    except Exception as e:
        print("property read failed:", e, flush=True)

    try:
        await mgr.call_unregister_agent("/test/agent")
    except Exception:
        pass
    sys.exit(0)

if __name__ == "__main__":
    asyncio.run(main())
