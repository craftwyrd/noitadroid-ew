"""Connects a proxy in WSL2 to the room of a noita_proxy on Windows that listens on Windows' own 127.0.0.1, so no
firewall rule is needed: takes UDP here and passes it through a Windows Python. One client.
  relay_udp.py <port> <windows python.exe>"""
import socket
import struct
import subprocess
import sys
import threading

REMOTE = """
import socket,sys,threading,os,struct,msvcrt
msvcrt.setmode(0,os.O_BINARY); msvcrt.setmode(1,os.O_BINARY)
s=socket.socket(socket.AF_INET,socket.SOCK_DGRAM); s.connect(("127.0.0.1",int(sys.argv[1])))
i,o=os.fdopen(0,"rb"),os.fdopen(1,"wb")
def down():
    while True:
        try: d=s.recv(65535)
        except OSError: continue
        o.write(struct.pack("<H",len(d))+d); o.flush()
threading.Thread(target=down,daemon=True).start()
while h:=i.read(2):
    try: s.send(i.read(struct.unpack("<H",h)[0]))
    except OSError: pass
os._exit(0)
"""

port, python = sys.argv[1:]
here = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
here.bind(("127.0.0.1", int(port)))
p = subprocess.Popen([python, "-c", REMOTE, port], stdin=subprocess.PIPE, stdout=subprocess.PIPE)
client = None


def down():
    while h := p.stdout.read(2):
        d = p.stdout.read(struct.unpack("<H", h)[0])
        if client:
            here.sendto(d, client)


threading.Thread(target=down, daemon=True).start()
while True:
    data, client = here.recvfrom(65535)
    p.stdin.write(struct.pack("<H", len(data)) + data)
    p.stdin.flush()
