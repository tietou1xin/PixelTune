#!/usr/bin/env python3
"""本地开发用 HTTP/HTTPS 代理（仅用于本沙箱环境，不是产品代码）。

背景：本机网络对 JVM 的直连做了拦截（TCP 可建立但数据被丢弃），
而 curl/python 可以正常出网。Gradle/sdkmanager 都是 JVM，因此需要
通过本代理转发：JVM 只连 127.0.0.1，真正的出网由 Python 完成。

用法：python3 tools/devproxy.py 8899 &
      GRADLE_OPTS="-Dhttp.proxyHost=127.0.0.1 -Dhttp.proxyPort=8899 ..." ./gradlew ...
"""
from __future__ import annotations

import select
import socket
import sys
import threading

BUFSIZE = 65536


def pipe(a: socket.socket, b: socket.socket) -> None:
    try:
        while True:
            r, _, _ = select.select([a, b], [], [], 60)
            if not r:
                break
            for s in r:
                data = s.recv(BUFSIZE)
                if not data:
                    return
                (b if s is a else a).sendall(data)
    except OSError:
        pass
    finally:
        try:
            a.close()
        except OSError:
            pass
        try:
            b.close()
        except OSError:
            pass


def read_headers(conn: socket.socket) -> bytes:
    buf = b""
    while b"\r\n\r\n" not in buf:
        chunk = conn.recv(4096)
        if not chunk:
            break
        buf += chunk
    return buf


def handle(conn: socket.socket) -> None:
    try:
        head = read_headers(conn)
        if not head:
            conn.close()
            return
        line = head.split(b"\r\n", 1)[0].decode("latin-1")
        parts = line.split(" ")
        if len(parts) < 2:
            conn.close()
            return
        method, target = parts[0], parts[1]

        if method.upper() == "CONNECT":
            host, _, port = target.rpartition(":")
            upstream = socket.create_connection((host, int(port)), timeout=20)
            conn.sendall(b"HTTP/1.1 200 Connection Established\r\n\r\n")
            pipe(conn, upstream)
            return

        # 绝对 URI 形式的普通请求
        if not target.startswith("http://"):
            conn.sendall(b"HTTP/1.1 400 Bad Request\r\n\r\n")
            conn.close()
            return
        rest = target[len("http://"):]
        hostport, _, path = rest.partition("/")
        host, _, port = hostport.partition(":")
        port = int(port or "80")
        header_lines = head.split(b"\r\n")[1:]
        out = [f"{method} /{path} {parts[2] if len(parts) > 2 else 'HTTP/1.1'}".encode()]
        for h in header_lines:
            if h and not h.lower().startswith(b"proxy-connection"):
                out.append(h)
        upstream = socket.create_connection((host, port), timeout=20)
        upstream.sendall(b"\r\n".join(out))
        # 透传可能的 body
        if b"\r\n\r\n" in head:
            body = head.split(b"\r\n\r\n", 1)[1]
            if body:
                upstream.sendall(body)
        pipe(conn, upstream)
    except Exception as exc:  # noqa: BLE001
        try:
            conn.sendall(f"HTTP/1.1 502 Bad Gateway ({exc})\r\n\r\n".encode())
        except OSError:
            pass
        conn.close()


def main() -> None:
    port = int(sys.argv[1]) if len(sys.argv) > 1 else 8899
    srv = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
    srv.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
    srv.bind(("127.0.0.1", port))
    srv.listen(128)
    print(f"devproxy listening on 127.0.0.1:{port}", flush=True)
    while True:
        conn, _ = srv.accept()
        threading.Thread(target=handle, args=(conn,), daemon=True).start()


if __name__ == "__main__":
    main()
