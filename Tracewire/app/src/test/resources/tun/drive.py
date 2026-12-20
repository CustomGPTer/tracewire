#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-only
# Tracewire – Copyright (C) 2026 Jonathan Jackson – torusapps.com
# Forks must keep the torusapps.com credit. See NOTICE.
"""Runs real client traffic through the TUN device (and so through the engine) against local
servers, checks every byte, and prints one JSON result line. Used only by TunEngineTest."""
import hashlib, json, socket, ssl, struct, sys, threading, time

V6 = len(sys.argv) > 1 and sys.argv[1] == "1"
res = {}

def pattern(n, seed=7):
    out = bytearray(n)
    x = seed
    for i in range(0, n, 4096):
        x = (x * 1103515245 + 12345) & 0x7FFFFFFF
        chunk = hashlib.sha256(str(x).encode()).digest() * 128
        out[i:i + 4096] = chunk[: min(4096, n - i)]
    return bytes(out)

BIG = pattern(20 * 1024 * 1024)
SMALL = pattern(200 * 1024, 3)

def serve(port, handler):
    s = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
    s.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
    s.bind(("127.0.0.1", port)); s.listen(128)
    def loop():
        while True:
            c, _ = s.accept()
            threading.Thread(target=handler, args=(c,), daemon=True).start()
    threading.Thread(target=loop, daemon=True).start()

def read_request(c):
    data = b""
    while b"\r\n\r\n" not in data:
        d = c.recv(4096)
        if not d: break
        data += d
    return data

def http_handler(c):
    req = read_request(c)
    body = SMALL if b"/small" in req else BIG
    c.sendall(b"HTTP/1.1 200 OK\r\nContent-Length: %d\r\nConnection: close\r\n\r\n" % len(body) + body)
    c.close()

def sha_handler(c):
    h = hashlib.sha256(); n = 0
    while True:
        d = c.recv(65536)
        if not d: break
        h.update(d); n += len(d)
    c.sendall(("%d %s" % (n, h.hexdigest())).encode()); c.close()

def hello_sink(c):
    try: c.recv(16384)
    finally: c.close()

def echo_handler(c):
    while True:
        d = c.recv(4096)
        if not d: break
        c.sendall(d)
    c.close()

serve(18080, http_handler); serve(18081, sha_handler); serve(18082, hello_sink); serve(18083, echo_handler)

def dns_server():
    s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    s.bind(("127.0.0.1", 53))
    while True:
        q, a = s.recvfrom(2048)
        qid = q[:2]; qend = 12
        while q[qend] != 0: qend += 1 + q[qend]
        question = q[12:qend + 5]
        ans = b"\xc0\x0c" + struct.pack(">HHIH", 1, 1, 60, 4) + socket.inet_aton("10.66.0.77")
        s.sendto(qid + b"\x81\x80" + struct.pack(">HHHH", 1, 1, 0, 0) + question + ans, a)
threading.Thread(target=dns_server, daemon=True).start()

def udp_echo():
    s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    s.bind(("127.0.0.1", 18090))
    while True:
        d, a = s.recvfrom(65535); s.sendto(d, a)
threading.Thread(target=udp_echo, daemon=True).start()
time.sleep(0.3)

def http_get(host, path, hosthdr=None):
    fam = socket.AF_INET6 if ":" in host else socket.AF_INET
    c = socket.socket(fam, socket.SOCK_STREAM); c.settimeout(30)
    c.connect((host, 18080))
    c.sendall(("GET %s HTTP/1.1\r\nHost: %s\r\n\r\n" % (path, hosthdr or host)).encode())
    data = b""
    while True:
        d = c.recv(262144)
        if not d: break
        data += d
    c.close()
    return data.split(b"\r\n\r\n", 1)[1]

def check(name, fn):
    t = time.time()
    try:
        ok = fn()
        res[name] = {"ok": bool(ok), "s": round(time.time() - t, 2)}
    except Exception as e:
        res[name] = {"ok": False, "err": repr(e)}

def download():
    body = http_get("10.66.0.9", "/big", "download.example.com")
    res["mbps"] = round(len(body) * 8 / 1e6 / max(time.time() - t0[0], 0.001), 1)
    return body == BIG
t0 = [time.time()]
check("download_20mb", download)

def upload():
    c = socket.create_connection(("10.66.0.9", 18081), timeout=30)
    c.sendall(BIG[:10 * 1024 * 1024]); c.shutdown(socket.SHUT_WR)
    r = b""
    while True:
        d = c.recv(4096)
        if not d: break
        r += d
    return r.decode() == "%d %s" % (10 * 1024 * 1024, hashlib.sha256(BIG[:10 * 1024 * 1024]).hexdigest())
check("upload_10mb", upload)

def parallel():
    out = [None] * 40
    def one(i):
        try: out[i] = http_get("10.66.0.9", "/small") == SMALL
        except Exception: out[i] = False
    ts = [threading.Thread(target=one, args=(i,)) for i in range(40)]
    [t.start() for t in ts]; [t.join() for t in ts]
    return all(out)
check("parallel_40", parallel)

def tls_sni():
    c = socket.create_connection(("10.66.0.9", 18082), timeout=10)
    ctx = ssl.create_default_context(); ctx.check_hostname = False; ctx.verify_mode = ssl.CERT_NONE
    try: ctx.wrap_socket(c, server_hostname="secure.example.org")
    except Exception: pass
    return True
check("tls_sni", tls_sni)

def dns_then_connect():
    s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM); s.settimeout(5)
    q = b"\x12\x34\x01\x00\x00\x01\x00\x00\x00\x00\x00\x00" + b"\x07tracker\x07example\x03com\x00" + b"\x00\x01\x00\x01"
    s.sendto(q, ("10.66.0.53", 53))
    r, _ = s.recvfrom(2048)
    ip = socket.inet_ntoa(r[-4:])
    c = socket.create_connection((ip, 18083), timeout=10)
    c.sendall(b"\x00\x01hello-binary"); got = c.recv(100); c.close()
    return ip == "10.66.0.77" and got == b"\x00\x01hello-binary"
check("dns_then_connect", dns_then_connect)

def udp_many():
    s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM); s.settimeout(3)
    n = 0
    for i in range(100):
        s.sendto(b"ping-%d" % i + b"x" * 1000, ("10.66.0.9", 18090))
        d, _ = s.recvfrom(2048)
        n += d.startswith(b"ping-%d" % i)
    return n == 100
check("udp_100", udp_many)

def refused():
    try:
        socket.create_connection(("10.66.0.9", 18099), timeout=10)
        return False
    except ConnectionRefusedError:
        return True
check("refused", refused)

if V6:
    check("ipv6_download", lambda: http_get("fd66::9", "/small", "v6.example.com") == SMALL)

print("RESULT " + json.dumps(res), flush=True)
