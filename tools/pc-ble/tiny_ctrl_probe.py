#!/usr/bin/env python3
"""Probe the Tiny module's control characteristic for a DFU/reboot command.
Assumes the PC is already bonded to the Tiny at $TINY_ADDR."""
import os
import sys
import asyncio, sys, time
from bleak import BleakClient, BleakScanner

ADDR = os.environ.get("TINY_ADDR") or sys.exit("Set TINY_ADDR to your Tiny's Bluetooth address (e.g. AA:BB:CC:DD:EE:FF)")
CTRL = "51510004-7969-6473-6f40-6b6f6c6c6957"
NOTIFY = "51510003-7969-6473-6f40-6b6f6c6c6957"

def cb(h, d):
    print("NOTIFY", h, d.hex(), repr(bytes(d)), flush=True)

async def wait_for_device(timeout=120):
    print("scanning for ChameleonTiny...", flush=True)
    end = time.time() + timeout
    while time.time() < end:
        devs = await BleakScanner.discover(timeout=4.0)
        for d in devs:
            if d.address.upper() == ADDR or (d.name and "Chameleon" in d.name):
                print("found", d.address, d.name, flush=True)
                return d
    return None

async def main():
    d = await wait_for_device()
    if not d:
        print("device not found", flush=True)
        return 2
    print("connecting...", flush=True)
    try:
        async with BleakClient(ADDR, timeout=20) as c:
            print("connected", c.is_connected, flush=True)
            await c.start_notify(CTRL, cb)
            try:
                await c.start_notify(NOTIFY, cb)
            except Exception as e:
                print("notify 0003:", e, flush=True)
            print("info:", flush=True)
            await c.write_gatt_char(CTRL, bytes.fromhex("A5690000"), response=False)
            await asyncio.sleep(1.5)
            for op in ["68", "6A", "6C", "6D", "6E", "6F", "67"]:
                print("=== send A5 %s 00 00 ===" % op, flush=True)
                try:
                    await c.write_gatt_char(CTRL, bytes.fromhex("A5" + op + "0000"), response=False)
                except Exception as e:
                    print("write failed:", e, flush=True)
                    break
                await asyncio.sleep(3)
                print("still connected:", c.is_connected, flush=True)
                if not c.is_connected:
                    print("module disconnected after", op, flush=True)
                    break
    except Exception as e:
        print("connect/run error:", type(e).__name__, e, flush=True)
        return 1
    print("probe done", flush=True)
    return 0

if __name__ == "__main__":
    sys.exit(asyncio.run(main()))
