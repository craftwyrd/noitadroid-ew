"""Connects a game in WSL2 to a noita_proxy on Windows that listens on Windows' own 127.0.0.1: listens on the same port
here and, per connection, pipes it through a Windows Python (for tools/ewtest.sh).
  relay.py <port> <windows python.exe>"""
import socket
import subprocess
import sys
import threading

REMOTE = """
import socket,sys,threading,os
s=socket.create_connection(("127.0.0.1",int(sys.argv[1]))); s.setsockopt(6,1,1)
def up():
    while d:=os.read(0,65536): s.sendall(d)
    s.shutdown(1)
import msvcrt; msvcrt.setmode(0,os.O_BINARY); msvcrt.setmode(1,os.O_BINARY)
threading.Thread(target=up,daemon=True).start()
while d:=s.recv(65536):
    while d: d=d[os.write(1,d):]
"""


def serve(conn, port, python):
    conn.setsockopt(socket.IPPROTO_TCP, socket.TCP_NODELAY, 1)
    p = subprocess.Popen([python, "-c", REMOTE, port], stdin=subprocess.PIPE, stdout=subprocess.PIPE, bufsize=0)

    def down():
        while d := p.stdout.read(65536):
            conn.sendall(d)
        conn.close()
    threading.Thread(target=down, daemon=True).start()
    try:
        while d := conn.recv(65536):
            p.stdin.write(d)
    except OSError:
        pass
    p.kill()


port, python = sys.argv[1:]
srv = socket.create_server(("127.0.0.1", int(port)))
while True:
    threading.Thread(target=serve, args=(srv.accept()[0], port, python), daemon=True).start()
