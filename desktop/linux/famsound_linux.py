#!/usr/bin/env python3
"""
Fam Sound Tracker — Linux Companion (PipeWire / PulseAudio)
Captures system playback audio via PulseAudio/PipeWire monitor source (`parec` / `pw-record`),
controls Linux speaker volume/mute via `pactl`, and implements the encrypted FST1 protocol.
"""

import base64
import hmac
import hashlib
import json
import os
import secrets
import shutil
import socket
import struct
import subprocess
import threading
import time
import urllib.parse

import qrcode
from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import ec
from cryptography.hazmat.primitives.ciphers.aead import AESGCM
from cryptography.hazmat.primitives.kdf.hkdf import HKDF

DISCOVERY_PORT = 49150
CONTROL_PORT = 49151
AUDIO_PORT = 49152
SAMPLE_RATE = 48000
CHANNELS = 2
FRAME_BYTES = 480 * CHANNELS * 2  # 10ms = 1920 bytes


def monotonic_us() -> int:
    return time.monotonic_ns() // 1000


def get_primary_ip() -> str:
    try:
        with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as s:
            s.connect(("8.8.8.8", 65530))
            return s.getsockname()[0]
    except OSError:
        return "127.0.0.1"


class LinuxAudioEngine:
    def __init__(self, on_frame):
        self.on_frame = on_frame
        self.proc = None
        self.running = False
        self.source_mode = "system"
        self.lock = threading.Lock()

    def get_default_sink_monitor(self) -> str:
        try:
            sink = subprocess.check_output(["pactl", "get-default-sink"], text=True).strip()
            return f"{sink}.monitor"
        except Exception:
            return "@DEFAULT_MONITOR@"

    def get_default_source(self) -> str:
        try:
            return subprocess.check_output(["pactl", "get-default-source"], text=True).strip()
        except Exception:
            return "@DEFAULT_SOURCE@"

    def get_volume(self):
        try:
            out = subprocess.check_output(["pactl", "get-sink-volume", "@DEFAULT_SINK@"], text=True)
            pct = 85
            for token in out.split():
                if token.endswith("%"):
                    pct = int(token.rstrip("%"))
                    break
            mute_out = subprocess.check_output(["pactl", "get-sink-mute", "@DEFAULT_SINK@"], text=True)
            muted = "yes" in mute_out.lower()
            return min(1.0, max(0.0, pct / 100.0)), muted
        except Exception:
            return 0.85, False

    def set_volume(self, volume: float, muted: bool):
        pct = int(max(0, min(100, round(volume * 100))))
        try:
            subprocess.run(["pactl", "set-sink-volume", "@DEFAULT_SINK@", f"{pct}%"], check=False)
            subprocess.run(["pactl", "set-sink-mute", "@DEFAULT_SINK@", "1" if muted else "0"], check=False)
        except Exception as e:
            print(f"[LinuxAudio] Volume update error: {e}")

    def start(self, source_mode: str = "system"):
        with self.lock:
            self.stop_unlocked()
            self.source_mode = source_mode
            device = self.get_default_source() if source_mode == "mic" else self.get_default_sink_monitor()

            if shutil.which("parec"):
                cmd = [
                    "parec",
                    f"--device={device}",
                    "--rate=48000",
                    "--channels=2",
                    "--format=s16le",
                    "--latency-msec=10",
                ]
            elif shutil.which("pw-record"):
                cmd = [
                    "pw-record",
                    "--rate=48000",
                    "--channels=2",
                    "--format=s16",
                    "-",
                ]
            else:
                raise RuntimeError("Install pulseaudio-utils (parec) or pipewire (pw-record)")

            self.running = True
            self.proc = subprocess.Popen(cmd, stdout=subprocess.PIPE, stderr=subprocess.DEVNULL)
            threading.Thread(target=self._read_loop, daemon=True).start()

    def _read_loop(self):
        buf = bytearray()
        while self.running and self.proc and self.proc.stdout:
            chunk = self.proc.stdout.read(FRAME_BYTES)
            if not chunk:
                break
            buf.extend(chunk)
            while len(buf) >= FRAME_BYTES:
                frame = bytes(buf[:FRAME_BYTES])
                del buf[:FRAME_BYTES]
                self.on_frame(frame)

    def stop(self):
        with self.lock:
            self.stop_unlocked()

    def stop_unlocked(self):
        self.running = False
        if self.proc:
            try:
                self.proc.terminate()
                self.proc.wait(timeout=1)
            except Exception:
                pass
            self.proc = None


class Fst1LinuxServer:
    def __init__(self, pairing_code: str):
        self.pairing_code = pairing_code
        self.hostname = socket.gethostname()
        self.audio = LinuxAudioEngine(self._on_pcm_frame)
        self.session_key = None
        self.streaming = False
        self.encrypt_audio = True
        self.stream_mode = "udp"
        self.udp_target = None
        self.udp_sock = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
        self.tcp_audio_conn = None
        self.tcp_audio_lock = threading.Lock()
        self.seq = 0

    def start(self):
        threading.Thread(target=self._discovery_loop, daemon=True).start()
        threading.Thread(target=self._tcp_audio_accept_loop, daemon=True).start()
        self._control_accept_loop()

    def _discovery_loop(self):
        sock = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
        sock.setsockopt(socket.SOL_SOCKET, socket.SO_BROADCAST, 1)
        payload = json.dumps({
            "proto": "FST1",
            "name": self.hostname,
            "os": "Linux PipeWire/Pulse",
            "controlPort": CONTROL_PORT,
            "audioPort": AUDIO_PORT,
            "requiresCode": True,
        }).encode("utf-8")
        while True:
            try:
                sock.sendto(payload, ("255.255.255.255", DISCOVERY_PORT))
            except OSError:
                pass
            time.sleep(1.5)

    def _tcp_audio_accept_loop(self):
        srv = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
        srv.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
        srv.bind(("0.0.0.0", AUDIO_PORT))
        srv.listen(4)
        while True:
            conn, _ = srv.accept()
            conn.setsockopt(socket.IPPROTO_TCP, socket.TCP_NODELAY, 1)
            with self.tcp_audio_lock:
                if self.tcp_audio_conn:
                    try:
                        self.tcp_audio_conn.close()
                    except OSError:
                        pass
                self.tcp_audio_conn = conn

    def _control_accept_loop(self):
        srv = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
        srv.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
        srv.bind(("0.0.0.0", CONTROL_PORT))
        srv.listen(4)
        print(f"[FST1] Linux server listening on TCP {CONTROL_PORT} & UDP/TCP {AUDIO_PORT}")
        while True:
            conn, addr = srv.accept()
            threading.Thread(target=self._handle_client, args=(conn, addr[0]), daemon=True).start()

    def _handle_client(self, conn: socket.socket, remote_ip: str):
        conn.setsockopt(socket.IPPROTO_TCP, socket.TCP_NODELAY, 1)
        try:
            hello = json.loads(self._read_frame(conn).decode("utf-8"))
            client_pub_der = base64.b64decode(hello["ecPub"])
            client_nonce = base64.b64decode(hello["clientNonce"])
            proof = base64.b64decode(hello["proof"])

            expected = hmac.new(
                self.pairing_code.encode("utf-8"),
                client_nonce + client_pub_der,
                hashlib.sha256,
            ).digest()
            if not hmac.compare_digest(proof, expected):
                self._write_frame(conn, None, {"type": "error", "message": "Invalid pairing code"})
                return

            peer_pub = serialization.load_der_public_key(client_pub_der)
            server_priv = ec.generate_private_key(ec.SECP256R1())
            shared_secret = server_priv.exchange(ec.ECDH(), peer_pub)
            server_nonce = secrets.token_bytes(16)
            self.session_key = HKDF(
                algorithm=hashes.SHA256(),
                length=32,
                salt=client_nonce + server_nonce,
                info=b"FST1-AES256-GCM",
            ).derive(shared_secret)

            server_pub_der = server_priv.public_key().public_bytes(
                serialization.Encoding.DER,
                serialization.PublicFormat.SubjectPublicKeyInfo,
            )
            vol, muted = self.audio.get_volume()
            self._write_frame(conn, None, {
                "type": "hello_ack",
                "sessionId": secrets.token_hex(16),
                "desktopName": self.hostname,
                "os": "Linux PipeWire/Pulse",
                "ecPub": base64.b64encode(server_pub_der).decode("ascii"),
                "serverNonce": base64.b64encode(server_nonce).decode("ascii"),
                "audioPort": AUDIO_PORT,
                "sampleRate": SAMPLE_RATE,
                "channels": CHANNELS,
                "frameMs": 10,
                "laptopVolume": vol,
                "laptopMuted": muted,
            })
            print(f"[FST1] Paired with {hello.get('deviceName')} ({remote_ip})")

            while True:
                raw = self._read_frame(conn)
                msg = self._decode_json(self.session_key, raw)
                mtype = msg.get("type")
                if mtype == "sync_ping":
                    t2 = monotonic_us()
                    self._write_frame(conn, self.session_key, {
                        "type": "sync_pong",
                        "t1Us": msg["t1Us"],
                        "t2Us": t2,
                        "t3Us": monotonic_us(),
                    })
                elif mtype == "start_stream":
                    self.stream_mode = msg.get("mode", "udp")
                    self.encrypt_audio = msg.get("encryptAudio", True)
                    udp_port = int(msg.get("udpPort", AUDIO_PORT))
                    self.udp_target = (remote_ip, udp_port)
                    self.audio.start(msg.get("source", "system"))
                    self.streaming = True
                elif mtype == "stop_stream":
                    self.streaming = False
                    self.audio.stop()
                elif mtype == "set_laptop_volume":
                    self.audio.set_volume(float(msg.get("volume", 0.85)), bool(msg.get("muted", False)))
                elif mtype == "set_source":
                    self.audio.start(msg.get("source", "system"))
        except Exception as e:
            print(f"[FST1] Session closed: {e}")
        finally:
            self.streaming = False
            self.audio.stop()
            conn.close()

    def _on_pcm_frame(self, pcm: bytes):
        if not self.streaming:
            return
        self.seq = (self.seq + 1) & 0xFFFFFFFF
        ts_us = monotonic_us()
        key = self.session_key if self.encrypt_audio else None
        flags = 0x01 if key else 0x00
        aad = struct.pack(">4sBBQ", b"FST1", 1, flags, self.seq) + struct.pack(">q", ts_us)
        if key:
            iv = b"FST\x4C" + struct.pack(">Q", self.seq)
            payload = AESGCM(key).encrypt(iv, pcm, aad)
        else:
            payload = pcm
        packet = aad + struct.pack(">H", len(payload)) + payload

        try:
            if self.stream_mode == "tcp":
                with self.tcp_audio_lock:
                    if self.tcp_audio_conn:
                        self.tcp_audio_conn.sendall(struct.pack(">I", len(packet)) + packet)
            elif self.udp_target:
                self.udp_sock.sendto(packet, self.udp_target)
        except OSError:
            pass

    @staticmethod
    def _read_frame(conn: socket.socket) -> bytes:
        hdr = conn.recv(4)
        if len(hdr) < 4:
            raise EOFError("Disconnected")
        length = struct.unpack(">I", hdr)[0]
        data = bytearray()
        while len(data) < length:
            chunk = conn.recv(length - len(data))
            if not chunk:
                raise EOFError("Truncated frame")
            data.extend(chunk)
        return bytes(data)

    @staticmethod
    def _write_frame(conn: socket.socket, key: bytes | None, obj: dict):
        raw = json.dumps(obj).encode("utf-8")
        if key:
            iv = os.urandom(12)
            ct = AESGCM(key).encrypt(iv, raw, None)
            out = json.dumps({
                "enc": True,
                "iv": base64.b64encode(iv).decode("ascii"),
                "ct": base64.b64encode(ct).decode("ascii"),
            }).encode("utf-8")
        else:
            out = raw
        conn.sendall(struct.pack(">I", len(out)) + out)

    @staticmethod
    def _decode_json(key: bytes, raw: bytes) -> dict:
        outer = json.loads(raw.decode("utf-8"))
        if not outer.get("enc"):
            return outer
        iv = base64.b64decode(outer["iv"])
        ct = base64.b64decode(outer["ct"])
        pt = AESGCM(key).decrypt(iv, ct, None)
        return json.loads(pt.decode("utf-8"))


def main():
    code = str(secrets.randbelow(900000) + 100000)
    ip = get_primary_ip()
    name = urllib.parse.quote(socket.gethostname())
    qr_uri = f"famsound://pair?host={ip}&port={CONTROL_PORT}&code={code}&name={name}&os=Linux"

    print("==============================================")
    print("   FAM SOUND TRACKER — LINUX PIPEWIRE HOST    ")
    print("==============================================")
    print(f"Host IP      : {ip}")
    print(f"Control Port : {CONTROL_PORT}")
    print(f"Pairing Code : {code}")
    print(f"Pairing URI  : {qr_uri}\n")

    qr = qrcode.QRCode(border=1)
    qr.add_data(qr_uri)
    qr.print_ascii(invert=True)

    Fst1LinuxServer(code).start()


if __name__ == "__main__":
    main()
