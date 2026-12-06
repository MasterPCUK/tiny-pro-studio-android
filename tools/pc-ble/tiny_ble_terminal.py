import os
import sys
import asyncio, sys, time
from dbus_next.aio import MessageBus
from dbus_next import Variant, BusType
BLUEZ="org.bluez"; ADAPTER="/org/bluez/hci0"
ADDR = os.environ.get("TINY_ADDR") or sys.exit("Set TINY_ADDR to your Tiny's Bluetooth address (e.g. AA:BB:CC:DD:EE:FF)")
WRITE="51510002-7969-6473-6f40-6b6f6c6c6957"
NOTIFY="51510003-7969-6473-6f40-6b6f6c6c6957"
CTRL="51510004-7969-6473-6f40-6b6f6c6c6957"

def frame(cmd,payload):
    chk=(-(0xA5+cmd+len(payload))-sum(payload))&0xFF
    return bytes([0xA5,cmd,len(payload),chk])+bytes(payload)

async def managed(bus):
    i=await bus.introspect(BLUEZ,"/"); o=bus.get_proxy_object(BLUEZ,"/",i)
    return await o.get_interface("org.freedesktop.DBus.ObjectManager").call_get_managed_objects()

async def main():
    bus=await MessageBus(bus_type=BusType.SYSTEM).connect()
    ai=await bus.introspect(BLUEZ,ADAPTER); ao=bus.get_proxy_object(BLUEZ,ADAPTER,ai)
    adapter=ao.get_interface("org.bluez.Adapter1")
    try:
        await adapter.call_set_discovery_filter({"Transport":Variant("s","le"),"DuplicateData":Variant("b",True)})
    except Exception as e: print("filter",e,flush=True)
    try: await adapter.call_start_discovery()
    except Exception as e: print("start disc",e,flush=True)
    print("scanning for Tiny (press A)...",flush=True)
    dev=None
    for i in range(240):
        o=await managed(bus)
        for p,ifs in o.items():
            if "org.bluez.Device1" in ifs and ifs["org.bluez.Device1"].get("Address",Variant("s","")).value.upper()==ADDR:
                dev=p; break
        if dev: print("found after",i*0.5,"s",flush=True); break
        await asyncio.sleep(0.5)
    if not dev:
        print("not found",flush=True); return 2
    try: await adapter.call_stop_discovery()
    except: pass
    di=await bus.introspect(BLUEZ,dev); do=bus.get_proxy_object(BLUEZ,dev,di); d=do.get_interface("org.bluez.Device1")
    for i in range(10):
        if await d.get_connected(): break
        try: await d.call_connect()
        except Exception as e: print("connect err",type(e).__name__,e,flush=True)
        await asyncio.sleep(1)
    print("connected",await d.get_connected(),flush=True)
    if not await d.get_connected(): return 3
    o=await managed(bus); ch={}
    for p,ifs in o.items():
        if "org.bluez.GattCharacteristic1" in ifs:
            u=ifs["org.bluez.GattCharacteristic1"].get("UUID",Variant("s","")).value
            if u in (WRITE,NOTIFY,CTRL): ch[u]=p
    print("chars",ch,flush=True)
    if len(ch)<3: return 4
    proxies={}
    for u,p in ch.items():
        ci=await bus.introspect(BLUEZ,p); co=bus.get_proxy_object(BLUEZ,p,ci)
        proxies[u]=(co.get_interface("org.bluez.GattCharacteristic1"),co.get_interface("org.freedesktop.DBus.Properties"))
    def cb(tag):
        def on(iface,changed,invalid):
            if iface=="org.bluez.GattCharacteristic1" and "Value" in changed:
                v=bytes(changed["Value"].value); print(tag,v.hex(),repr(v),flush=True)
        return on
    for u in (NOTIFY,CTRL):
        c,pr=proxies[u]; pr.on_properties_changed(cb("NOTIFY"+u[-4:]))
        try: await c.call_start_notify()
        except Exception as e: print("notify err",u,e,flush=True)
    c,_=proxies[CTRL]
    try: await c.call_write_value(bytes.fromhex("A5690000"),{"type":Variant("s","command")})
    except Exception as e: print("info write err",e,flush=True)
    await asyncio.sleep(1.5)
    c,_=proxies[WRITE]
    f=frame(0x75,b"VERSION?\r\n")
    print("send VERSION frame",f.hex(),flush=True)
    try: await c.call_write_value(f,{"type":Variant("s","command")})
    except Exception as e: print("uart write err",type(e).__name__,e,flush=True)
    await asyncio.sleep(5)
    print("connected end",await d.get_connected(),flush=True)
    return 0
sys.exit(asyncio.run(main()))
