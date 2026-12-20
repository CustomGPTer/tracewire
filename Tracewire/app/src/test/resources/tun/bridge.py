#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-only
# Tracewire – Copyright (C) 2026 Jonathan Jackson – torusapps.com
# Forks must keep the torusapps.com credit. See NOTICE.
"""Creates a Linux TUN device and relays its packets to the engine under test over a local
TCP socket (2-byte length prefix per packet). Needs root. Used only by TunEngineTest."""
import fcntl, os, socket, struct, sys, threading

NAME = sys.argv[1] if len(sys.argv) > 1 else "tw0"
PORT = int(sys.argv[2]) if len(sys.argv) > 2 else 47000
MTU = 1500

TUNSETIFF = 0x400454ca
IFF_TUN, IFF_NO_PI = 0x0001, 0x1000
SIOCSIFADDR, SIOCSIFNETMASK, SIOCSIFFLAGS, SIOCGIFFLAGS = 0x8916, 0x891C, 0x8914, 0x8913
SIOCSIFMTU, SIOCGIFINDEX = 0x8922, 0x8933

tun = os.open("/dev/net/tun", os.O_RDWR)
fcntl.ioctl(tun, TUNSETIFF, struct.pack("16sH", NAME.encode(), IFF_TUN | IFF_NO_PI))

s4 = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
def ifreq_addr(ip):
    return struct.pack("16sH2s4s8s", NAME.encode(), socket.AF_INET, b"\x00" * 2, socket.inet_aton(ip), b"\x00" * 8)
fcntl.ioctl(s4, SIOCSIFADDR, ifreq_addr("10.66.0.1"))
fcntl.ioctl(s4, SIOCSIFNETMASK, ifreq_addr("255.255.255.0"))
fcntl.ioctl(s4, SIOCSIFMTU, struct.pack("16si", NAME.encode(), MTU))
flags = struct.unpack("16sH", fcntl.ioctl(s4, SIOCGIFFLAGS, struct.pack("16sH", NAME.encode(), 0)))[1]
fcntl.ioctl(s4, SIOCSIFFLAGS, struct.pack("16sH", NAME.encode(), flags | 0x1 | 0x40))

v6 = False
try:
    idx = struct.unpack("16si", fcntl.ioctl(s4, SIOCGIFINDEX, struct.pack("16si", NAME.encode(), 0)))[1]
    s6 = socket.socket(socket.AF_INET6, socket.SOCK_DGRAM)
    fcntl.ioctl(s6, SIOCSIFADDR, struct.pack("16sIi", socket.inet_pton(socket.AF_INET6, "fd66::1"), 64, idx))
    v6 = True
except Exception as e:
    print("ipv6 unavailable:", e, flush=True)

srv = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
srv.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
srv.bind(("127.0.0.1", PORT))
srv.listen(1)
print("READY v6=%d" % (1 if v6 else 0), flush=True)
conn, _ = srv.accept()
conn.setsockopt(socket.IPPROTO_TCP, socket.TCP_NODELAY, 1)

def tun_to_engine():
    while True:
        pkt = os.read(tun, 65535)
        conn.sendall(struct.pack(">H", len(pkt)) + pkt)

def recv_exact(n):
    b = b""
    while len(b) < n:
        c = conn.recv(n - len(b))
        if not c:
            raise EOFError
        b += c
    return b

def engine_to_tun():
    while True:
        n = struct.unpack(">H", recv_exact(2))[0]
        os.write(tun, recv_exact(n))

threading.Thread(target=tun_to_engine, daemon=True).start()
try:
    engine_to_tun()
except EOFError:
    pass
