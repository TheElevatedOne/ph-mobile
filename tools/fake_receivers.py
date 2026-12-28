#!/usr/bin/env python3
"""A pretend Chromecast and a pretend DLNA TV on this computer, to try "Stream to a device" without owning either.

    python3 -I tools/fake_receivers.py

In the app in the emulator, open the list of devices, choose "Enter an address" and type
    10.0.2.2                        for the Chromecast
    http://10.0.2.2:8200/tv.xml     for the TV (with --only dlna, 10.0.2.2 is enough)

Every command is logged. The address of the video is really opened, the way such a device does it: its first pieces are
loaded, and after a jump one from there, so a wrong address, a missing header or a broken range shows. There is a clock
instead of a picture. What people do at a TV, or what happens to it, comes from a second terminal:
    curl http://127.0.0.1:8200/do/pause      pause, play, stop, end, error, home, other, drop, offline, online
    curl http://127.0.0.1:8200/state         what both are doing, as JSON

Only this computer (and its emulators) can connect. With --lan everybody in the network can, and real phones find both by
themselves; the Chromecast needs avahi-publish for that.
"""
import argparse, http.client, http.server, ipaddress, json, re, shutil, signal, socket, ssl
import struct, subprocess, sys, tempfile, threading, time, urllib.parse
from html import escape
from pathlib import Path
from xml.etree import ElementTree

EMULATOR = {"10.0.2.15", "10.0.2.16"}  # the emulator's own addresses, which nothing outside can reach
FIRST_BYTES = 256 * 1024
printing = threading.Lock()


def log(who, text):
    with printing:
        print(f"{time.strftime('%H:%M:%S')} {who:10} {text}", flush=True)


def short(url):
    """An address as it may stand in a log: without its signature."""
    u = urllib.parse.urlsplit(url)
    path = u.path if len(u.path) <= 56 else u.path[:20] + "…" + u.path[-35:]
    return f"{u.scheme}://{u.netloc}{path}{'?…' if u.query else ''}"


# ---- opening the address of the video ----

class Refused(Exception):
    """The device cannot play the video; the text says why."""


class AdbPipe:
    """A connection to an address inside the emulator, made by `nc` over there."""

    def __init__(self, adb, host, port):
        self.process = subprocess.Popen([*adb, "shell", "-T", "nc", host, str(port)], stdin=subprocess.PIPE, stdout=subprocess.PIPE)
        self.limit = threading.Timer(30, self.process.kill)
        self.limit.daemon = True
        self.limit.start()

    def sendall(self, data):
        self.process.stdin.write(data)
        self.process.stdin.flush()

    def makefile(self, *_args, **_kwargs):
        return self.process.stdout

    def close(self):
        """Does nothing: http.client closes its connection before the answer has been read."""

    def end(self):
        self.limit.cancel()
        self.process.kill()
        self.process.wait()
        for pipe in (self.process.stdin, self.process.stdout):
            try:
                pipe.close()
            except BrokenPipeError:
                pass


class Fetcher:
    """Opens addresses like one kind of device: with its headers."""

    def __init__(self, who, headers, adb):
        self.who, self.headers, self.adb = who, headers, adb

    def open(self, url, method="GET", start=None, count=FIRST_BYTES):
        """Returns the headers and the first bytes, or raises Refused."""
        headers = dict(self.headers, **({"Range": f"bytes={start}-"} if start is not None else {}))
        for _ in range(5):
            u = urllib.parse.urlsplit(url)
            kind = http.client.HTTPSConnection if u.scheme == "https" else http.client.HTTPConnection
            connection = kind(u.hostname, u.port, timeout=20)
            pipe = AdbPipe(self.adb, u.hostname, u.port or 80) if u.hostname in EMULATOR else None
            try:
                if pipe:
                    connection.sock = pipe
                connection.request(method, u.path + (f"?{u.query}" if u.query else ""), headers=headers)
                answer = connection.getresponse()
                body = answer.read(count) if method == "GET" else b""
                answer.close()
            except (OSError, http.client.HTTPException) as e:
                raise Refused(f"{method} {short(url)}: {e!r}") from e
            finally:
                connection.close()
                if pipe:
                    pipe.end()
            log(self.who, f"  {method} {short(url)}{f' from byte {start}' if start else ''} -> {answer.status} "
                          f"{answer.getheader('Content-Type', '?')} {answer.getheader('Content-Range') or answer.getheader('Content-Length', '')} ({len(body)} bytes read)")
            if answer.status in (301, 302, 303, 307, 308):
                url = urllib.parse.urljoin(url, answer.getheader("Location", ""))
                continue
            if answer.status not in (200, 206):
                raise Refused(f"the server answered {answer.status}")
            return answer.headers, body
        raise Refused("too many redirects")


def mp4_length(data):
    """Seconds, from the header of the file if it is at the beginning."""
    at = data.find(b"mvhd")
    if at < 0 or len(data) < at + 36:
        return None
    scale, length = struct.unpack(">IQ", data[at + 24:at + 36]) if data[at + 4] == 1 else struct.unpack(">II", data[at + 16:at + 24])
    return length / scale if scale else None


def open_mp4(fetch, url):
    """Returns the length in seconds (None if unknown) and in bytes."""
    headers, data = fetch.open(url, start=0)
    if data[4:8] != b"ftyp":
        raise Refused(f"this is no MP4 file, it begins with {data[:12]!r}")
    size = int((headers.get("Content-Range") or "/0").rsplit("/", 1)[1].replace("*", "0")) or int(headers.get("Content-Length") or 0)
    if size > FIRST_BYTES and headers.get("Content-Range") is None:
        log(fetch.who, "  ! the server ignores ranges: jumping would not work")
    return mp4_length(data), size


def open_hls(fetch, url, told):
    """Follows the playlists to the first piece, checks what a browser would check, and returns the length in seconds."""
    def allowed(address):
        headers, data = fetch.open(address, count=4 * 1024 * 1024)
        if headers.get("Access-Control-Allow-Origin") not in ("*", fetch.headers.get("Origin")):
            raise Refused(f"no permission for other sites (CORS) at {short(address)}")
        return data

    text = allowed(url).decode("utf-8", "replace")
    if not text.lstrip("\ufeff").startswith("#EXTM3U"):
        raise Refused("this is no HLS playlist")
    if "#EXTINF" not in text:
        lists = [line for line in text.splitlines() if line.strip() and not line.startswith("#")]
        if not lists:
            raise Refused("an empty playlist")
        url = urllib.parse.urljoin(url, lists[0].strip())
        text = allowed(url).decode("utf-8", "replace")
    pieces = [line.strip() for line in text.splitlines() if line.strip() and not line.startswith("#")]
    if not pieces:
        raise Refused("a playlist without pieces")
    head = re.search(r'#EXT-X-MAP:URI="([^"]+)"', text)
    if head:
        allowed(urllib.parse.urljoin(url, head[1]))
    first = allowed(urllib.parse.urljoin(url, pieces[0]))
    is_mp4 = first[4:8] in (b"ftyp", b"styp", b"moof", b"sidx")
    log(fetch.who, f"  {len(pieces)} pieces, {'MP4' if is_mp4 else 'MPEG-TS' if first[:1] == b'G' else 'of an unknown kind'}")
    if is_mp4 != (told == "fmp4"):
        raise Refused(f"the pieces are {'MP4' if is_mp4 else 'MPEG-TS'}, but the app said {told or 'nothing'}")
    return sum(float(x) for x in re.findall(r"#EXTINF:([\d.]+)", text))


# ---- the video ----

class Player:
    """What both devices have in common: a state (IDLE, BUFFERING, PLAYING, PAUSED) and a clock."""

    def __init__(self, options, who, headers):
        self.options, self.who = options, who
        self.fetch = Fetcher(who, headers, options.adb)
        self.lock = threading.RLock()
        self.offline = False
        self.clear()
        threading.Thread(target=self.watch_end, daemon=True).start()

    def clear(self):
        self.url, self.title, self.state, self.length, self.size = None, None, "IDLE", 0.0, 0
        self.base, self.since, self.rate = 0.0, 0.0, 1.0

    @property
    def position(self):
        moved = (time.monotonic() - self.since) * self.rate if self.state == "PLAYING" else 0
        return min(self.base + moved, self.length or float("inf"))

    def change(self, state=None, position=None):
        with self.lock:
            self.base, self.since = self.position if position is None else position, time.monotonic()
            self.state = state or self.state

    def refuse(self, url, kind):
        if self.options.refuse in (kind, "all"):
            raise Refused(f"--refuse {self.options.refuse}")
        time.sleep(self.options.slow)

    def load_there(self, position):
        """After a jump a player loads the video from the new place on."""
        if self.size and self.length:
            url, start = self.url, int(self.size * min(position / self.length, 0.999))

            def run():
                try:
                    self.fetch.open(url, start=start, count=64 * 1024)
                except Refused as e:
                    log(self.who, f"  ! {e}")
            threading.Thread(target=run, daemon=True).start()

    def watch_end(self):
        while True:
            time.sleep(0.2)
            with self.lock:
                if self.state == "PLAYING" and self.length and self.position >= self.length:
                    log(self.who, "the video is over")
                    self.finish("FINISHED")

    def describe(self):
        with self.lock:
            return {"state": self.state, "position": round(self.position, 1), "length": round(self.length, 1), "rate": self.rate,
                    "title": self.title, "address": self.url and short(self.url), "volume": self.volume, "muted": self.muted}

    def happen(self, what):
        """Something people do at the device, or that happens to it."""
        with self.lock:
            if what in ("offline", "online"):
                self.offline = what == "offline"
            if what in ("drop", "offline"):
                self.drop()
            elif what == "home":
                self.home()
            elif what == "other":
                self.other()
            elif self.url is not None:
                if what in ("pause", "play"):
                    self.change("PAUSED" if what == "pause" else "PLAYING")
                    self.report()
                elif what == "end":  # it plays the last seconds, so the end comes as it does for a real one
                    self.change("PLAYING", max(self.length - 3, 0.0))
                    self.report()
                elif what in ("stop", "error"):
                    self.finish("CANCELLED" if what == "stop" else "ERROR")


# ---- Chromecast ----

CONNECTION = "urn:x-cast:com.google.cast.tp.connection"
HEARTBEAT = "urn:x-cast:com.google.cast.tp.heartbeat"
RECEIVER = "urn:x-cast:com.google.cast.receiver"
MEDIA = "urn:x-cast:com.google.cast.media"


def varint(n):
    out = bytearray()
    while n > 0x7F:
        out.append(n & 0x7F | 0x80)
        n >>= 7
    return bytes(out) + bytes([n])


def encode(source, destination, namespace, payload):
    """A CastMessage of Chromium's cast_channel.proto behind its length."""
    texts = b"".join(varint(field << 3 | 2) + varint(len(data)) + data for field, data in
                     [(2, source.encode()), (3, destination.encode()), (4, namespace.encode())])
    data = payload.encode()
    body = b"\x08\x00" + texts + b"\x28\x00" + varint(6 << 3 | 2) + varint(len(data)) + data
    return struct.pack(">I", len(body)) + body


def decode(body):
    """Source, destination, namespace and text."""
    fields, at = {}, 0

    def number():
        nonlocal at
        value = shift = 0
        while True:
            byte = body[at]
            at += 1
            value |= (byte & 0x7F) << shift
            shift += 7
            if byte < 0x80:
                return value
    while at < len(body):
        tag = number()
        if tag & 7 == 0:
            number()
        elif tag & 7 == 2:
            size = number()
            fields[tag >> 3] = body[at:at + size]
            at += size
        else:
            raise ValueError("not a Cast message")
    return [fields.get(n, b"").decode("utf-8", "replace") for n in (2, 3, 4, 6)]


def make_certificate():
    """Like a real one it signed itself. It only lives in memory: the files are gone when this returns."""
    with tempfile.TemporaryDirectory() as folder:
        key, certificate = Path(folder, "key.pem"), Path(folder, "certificate.pem")
        subprocess.run(["openssl", "req", "-x509", "-newkey", "rsa:2048", "-nodes", "-days", "2", "-subj", "/CN=pretend-chromecast",
                        "-keyout", str(key), "-out", str(certificate)], check=True, capture_output=True)
        context = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
        context.load_cert_chain(certificate, key)
        return context


class Chromecast(Player):
    def __init__(self, options):
        self.volume, self.muted = 0.5, False
        super().__init__(options, "Chromecast", {
            "User-Agent": "Mozilla/5.0 (X11; Linux aarch64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/125.0.0.0 Safari/537.36 CrKey/1.56.500000",
            "Origin": "https://www.gstatic.com", "Accept": "*/*", "Accept-Encoding": "identity",
        })
        self.peers, self.session, self.media, self.count = [], None, 0, 0
        self.idle_reason, self.media_muted = None, False
        self.server = socket.create_server((options.bind, options.cast_port), reuse_port=False)
        self.tls = make_certificate()
        threading.Thread(target=self.accept, daemon=True).start()

    # connections

    def accept(self):
        while True:
            plain, address = self.server.accept()
            if self.offline:
                plain.close()
                continue
            threading.Thread(target=self.talk, args=(plain, address), daemon=True).start()

    def talk(self, plain, address):
        peer = None
        try:
            plain.settimeout(20)
            with self.tls.wrap_socket(plain, server_side=True) as peer:
                log(self.who, f"connected: {address[0]}")
                self.peers.append(peer)
                data = b""
                while True:
                    while len(data) < 4 or len(data) < 4 + struct.unpack(">I", data[:4])[0]:
                        more = peer.recv(65536)
                        if not more:
                            return
                        data += more
                    size = struct.unpack(">I", data[:4])[0]
                    source, destination, namespace, text = decode(data[4:4 + size])
                    data = data[4 + size:]
                    self.hear(peer, source, destination, namespace, json.loads(text or "{}"))
        except (OSError, ValueError, IndexError) as e:
            log(self.who, f"connection to {address[0]} broke: {e}")
        finally:
            if peer in self.peers:
                self.peers.remove(peer)
                log(self.who, f"disconnected: {address[0]}")
            plain.close()

    def send(self, peer, namespace, body, source="receiver-0", to="*"):
        try:
            peer.sendall(encode(source, to, namespace, json.dumps(body)))
        except (OSError, ValueError):
            pass  # its own thread notices

    def drop(self):
        for peer in list(self.peers):
            try:
                peer.shutdown(socket.SHUT_RDWR)
            except OSError:
                pass

    # messages

    def hear(self, peer, source, destination, namespace, body):
        kind, number = body.get("type"), body.get("requestId", 0)
        with self.lock:
            if namespace == HEARTBEAT:
                if kind == "PING":
                    self.send(peer, HEARTBEAT, {"type": "PONG"}, destination, source)
            elif namespace == CONNECTION:
                log(self.who, f"{kind} {destination}")
            elif namespace == RECEIVER:
                self.hear_receiver(peer, kind, number, body)
            elif namespace == MEDIA and self.session and destination == f"transport-{self.session}":
                self.hear_media(peer, kind, number, body)
            else:
                log(self.who, f"? {kind} to {destination} in {namespace}")

    def hear_receiver(self, peer, kind, number, body):
        if kind != "GET_STATUS":
            log(self.who, f"{kind} {json.dumps({k: v for k, v in body.items() if k not in ('type', 'requestId')})}")
        if kind == "LAUNCH":
            if self.options.ask:
                self.send(peer, RECEIVER, {"type": "LAUNCH_STATUS", "launchRequestId": number, "status": "USER_PENDING_AUTHORIZATION"})
                threading.Timer(self.options.ask, self.launch, args=(number,)).start()
            else:
                self.launch(number)
        elif kind == "STOP":
            if body.get("sessionId") == self.session:
                self.clear()
                self.session = None
            self.report_receiver(number)
        elif kind == "SET_VOLUME":
            self.volume = body.get("volume", {}).get("level", self.volume)
            self.muted = body.get("volume", {}).get("muted", self.muted)
            self.report_receiver(number)
        elif kind == "GET_STATUS":
            self.report_receiver(number, peer)

    def launch(self, number):
        with self.lock:
            if self.session is None:
                self.count += 1
                self.session = f"session-{self.count}"
            self.report_receiver(number)

    def report_receiver(self, number=0, only=None):
        status = {"isActiveInput": True, "isStandBy": False, "volume": {"controlType": "attenuation", "level": self.volume, "muted": self.muted, "stepInterval": 0.05}}
        if self.session:
            status["applications"] = [{"appId": "CC1AD845", "displayName": "Default Media Receiver", "isIdleScreen": False, "sessionId": self.session,
                                       "transportId": f"transport-{self.session}", "namespaces": [{"name": MEDIA}], "statusText": ""}]
        for peer in [only] if only else list(self.peers):
            self.send(peer, RECEIVER, {"type": "RECEIVER_STATUS", "requestId": number, "status": status})

    def hear_media(self, peer, kind, number, body):
        if kind != "GET_STATUS":
            log(self.who, f"{kind} {json.dumps({k: v for k, v in body.items() if k in ('currentTime', 'volume', 'playbackRate', 'autoplay')})}")
        if kind == "LOAD":
            return self.load(peer, number, body)
        if kind == "GET_STATUS":
            return self.report(number, peer)
        if self.url is None or body.get("mediaSessionId") != self.media:
            return self.send(peer, MEDIA, {"type": "INVALID_REQUEST", "requestId": number, "reason": "INVALID_MEDIA_SESSION_ID"}, f"transport-{self.session}")
        if kind in ("PLAY", "PAUSE"):
            self.change("PLAYING" if kind == "PLAY" else "PAUSED")
        elif kind == "SEEK":
            self.change(position=float(body.get("currentTime", 0)))
            self.load_there(self.position)
        elif kind == "SET_PLAYBACK_RATE":
            self.change()
            self.rate = float(body.get("playbackRate", 1))
        elif kind == "SET_VOLUME":
            self.media_muted = body.get("volume", {}).get("muted", self.media_muted)
        elif kind == "STOP":
            return self.finish("CANCELLED", number)
        self.report(number)

    def load(self, peer, number, body):
        media, transport = body.get("media", {}), f"transport-{self.session}"
        if self.url is not None:
            self.finish("INTERRUPTED")
        self.clear()
        self.count += 1
        self.media = self.count
        self.url, self.title = media.get("contentUrl") or media.get("contentId"), media.get("metadata", {}).get("title")
        self.rate, self.media_muted = float(body.get("playbackRate", 1)), False
        self.change("LOADING", float(body.get("currentTime", 0)))
        log(self.who, f"  \"{self.title}\", {media.get('contentType')}, pieces: {media.get('hlsVideoSegmentFormat')}, {short(self.url)}")
        self.report()
        mine = self.media

        def run():
            try:
                is_hls = "mpegurl" in media.get("contentType", "").lower()
                self.refuse(self.url, "hls" if is_hls else "mp4")
                length, size = (open_hls(self.fetch, self.url, media.get("hlsVideoSegmentFormat")), 0) if is_hls else open_mp4(self.fetch, self.url)
            except Refused as e:
                log(self.who, f"  ! refused: {e}")
                with self.lock:
                    if mine == self.media:
                        self.send(peer, MEDIA, {"type": "LOAD_FAILED", "requestId": number, "detailedErrorCode": 104}, transport)
                        self.finish("ERROR")
                return
            with self.lock:
                if mine != self.media or self.url is None:
                    return
                self.length, self.size = length or media.get("duration") or 600.0, size
                self.state = "BUFFERING"
                self.report(number)
                self.change("PLAYING" if body.get("autoplay", True) else "PAUSED")
                self.report()
                log(self.who, f"  {self.state} at {self.position:.0f} of {self.length:.0f} s")
        threading.Thread(target=run, daemon=True).start()

    def report(self, number=0, only=None):
        status = []
        if self.url is not None:
            loading = self.state == "LOADING"
            media = {"contentId": self.url, "streamType": "BUFFERED", **({"duration": self.length} if self.length else {})}
            status = [{"mediaSessionId": self.media, "playbackRate": self.rate, "playerState": "IDLE" if loading else self.state, "currentTime": self.position,
                       "supportedMediaCommands": 274447, "volume": {"level": 1, "muted": self.media_muted}, "repeatMode": "REPEAT_OFF",
                       **({"extendedStatus": {"playerState": "LOADING", "mediaSessionId": self.media}} if loading else {"media": media}),
                       **({"idleReason": self.idle_reason} if self.idle_reason else {})}]
        for peer in [only] if only else list(self.peers):
            self.send(peer, MEDIA, {"type": "MEDIA_STATUS", "requestId": number, "status": status}, f"transport-{self.session}")

    def finish(self, reason, number=0):
        self.change("IDLE", 0.0)
        self.idle_reason = reason
        self.report(number)
        self.idle_reason = None
        self.clear()

    def home(self):
        self.clear()
        self.session = None
        self.report_receiver()

    def other(self):
        """Another phone plays something in the same program."""
        if self.session:
            self.finish("INTERRUPTED")
            self.count += 1
            self.media, self.url, self.title, self.length = self.count, "http://127.0.0.1/other.mp4", "something else", 300.0
            self.change("PLAYING", 0.0)
            self.report()


# ---- DLNA ----

SERVICES = {  # action: (what it is given, what it gives back)
    "AVTransport": {
        "SetAVTransportURI": ("InstanceID CurrentURI CurrentURIMetaData", ""), "Play": ("InstanceID Speed", ""), "Pause": ("InstanceID", ""),
        "Stop": ("InstanceID", ""), "Seek": ("InstanceID Unit Target", ""),
        "GetTransportInfo": ("InstanceID", "CurrentTransportState CurrentTransportStatus CurrentSpeed"),
        "GetPositionInfo": ("InstanceID", "Track TrackDuration TrackMetaData TrackURI RelTime AbsTime RelCount AbsCount"),
    },
    "RenderingControl": {
        "GetVolume": ("InstanceID Channel", "CurrentVolume"), "SetVolume": ("InstanceID Channel DesiredVolume", ""),
        "GetMute": ("InstanceID Channel", "CurrentMute"), "SetMute": ("InstanceID Channel DesiredMute", ""),
    },
    "ConnectionManager": {"GetProtocolInfo": ("", "Source Sink")},
}
VARIABLES = {"CurrentVolume": "Volume", "DesiredVolume": "Volume", "CurrentMute": "Mute", "DesiredMute": "Mute"}
TYPES = {"Volume": "ui2", "Mute": "boolean", "InstanceID": "ui4"}
MAX_VOLUME = 40  # not 100, like many TVs


def describe_service(name):
    actions, variables = [], []
    for action, (given, returned) in SERVICES[name].items():
        arguments = ""
        for direction, words in (("in", given), ("out", returned)):
            for word in words.split():
                variable = VARIABLES.get(word, word)
                variables.append(variable)
                arguments += f"<argument><name>{word}</name><direction>{direction}</direction><relatedStateVariable>{variable}</relatedStateVariable></argument>"
        actions.append(f"<action><name>{action}</name><argumentList>{arguments}</argumentList></action>")
    limits = f"<allowedValueRange><minimum>0</minimum><maximum>{MAX_VOLUME}</maximum><step>1</step></allowedValueRange>"
    table = "".join(f'<stateVariable sendEvents="no"><name>{v}</name><dataType>{TYPES.get(v, "string")}</dataType>{limits if v == "Volume" else ""}</stateVariable>'
                    for v in dict.fromkeys(variables))
    return (f'<?xml version="1.0" encoding="utf-8"?>\n<scpd xmlns="urn:schemas-upnp-org:service-1-0"><specVersion><major>1</major><minor>0</minor></specVersion>'
            f'<actionList>{"".join(actions)}</actionList><serviceStateTable>{table}</serviceStateTable></scpd>')


def clock(seconds):
    s = int(seconds)
    return f"{s // 3600:02}:{s // 60 % 60:02}:{s % 60:02}"


class UpnpError(Exception):
    pass


class Tv(Player):
    def __init__(self, options):
        self.volume, self.muted = 12, False
        super().__init__(options, "DLNA TV", {"User-Agent": "DLNADOC/1.50 pretend TV", "transferMode.dlna.org": "Streaming",
                                              "getcontentFeatures.dlna.org": "1", "Accept-Encoding": "identity"})
        self.failed = False

    def description(self):
        services = "".join(
            f"<service><serviceType>urn:schemas-upnp-org:service:{n}:1</serviceType><serviceId>urn:upnp-org:serviceId:{n}</serviceId>"
            f"<SCPDURL>/service/{n}.xml</SCPDURL><controlURL>/control/{n}</controlURL><eventSubURL>/event/{n}</eventSubURL></service>" for n in SERVICES)
        return (f'<?xml version="1.0" encoding="utf-8"?>\n<root xmlns="urn:schemas-upnp-org:device-1-0"><specVersion><major>1</major><minor>0</minor></specVersion>'
                f'<device><deviceType>urn:schemas-upnp-org:device:MediaRenderer:1</deviceType><friendlyName>{escape(self.options.name)} TV</friendlyName>'
                f"<manufacturer>nobody</manufacturer><modelName>fake_receivers.py</modelName><UDN>uuid:00000000-0000-1000-8000-000000000001</UDN>"
                f"<serviceList>{services}</serviceList></device></root>")

    def command(self, action, given):
        if action == "SetAVTransportURI":
            time.sleep(self.options.ask)
        with self.lock:
            if action.startswith("Get"):
                return getattr(self, action)()
            log(self.who, f"{action} {' '.join(v for k, v in given.items() if k not in ('InstanceID', 'CurrentURI', 'CurrentURIMetaData', 'Channel', 'Unit'))}")
            if action in ("Play", "Pause", "Seek") and self.url is None:
                raise UpnpError(701, "Transition not available")
            return getattr(self, action)(**{k: v for k, v in given.items() if k not in ("InstanceID", "Channel")})

    def GetProtocolInfo(self):
        return {"Source": "", "Sink": "http-get:*:video/mp4:DLNA.ORG_PN=AVC_MP4_HP_HD_AAC,http-get:*:video/mp4:*,http-get:*:audio/mpeg:*"}

    def GetTransportInfo(self):
        states = {"IDLE": "STOPPED" if self.url else "NO_MEDIA_PRESENT", "BUFFERING": "TRANSITIONING", "PLAYING": "PLAYING", "PAUSED": "PAUSED_PLAYBACK"}
        return {"CurrentTransportState": states[self.state], "CurrentTransportStatus": "ERROR_OCCURRED" if self.failed else "OK", "CurrentSpeed": "1"}

    def GetPositionInfo(self):
        return {"Track": "1" if self.url else "0", "TrackDuration": clock(self.length), "TrackMetaData": "", "TrackURI": self.url or "",
                "RelTime": clock(self.position), "AbsTime": "NOT_IMPLEMENTED", "RelCount": "2147483647", "AbsCount": "2147483647"}

    def GetVolume(self):
        return {"CurrentVolume": str(self.volume)}

    def GetMute(self):
        return {"CurrentMute": str(int(self.muted))}

    def SetAVTransportURI(self, CurrentURI, CurrentURIMetaData=""):
        try:
            note = ElementTree.fromstring(CurrentURIMetaData)
            title, res = note.findtext(".//{http://purl.org/dc/elements/1.1/}title"), note.find(".//{urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/}res")
        except ElementTree.ParseError as e:
            log(self.who, f"  ! the note about the video cannot be read: {e}")
            raise UpnpError(402, "Invalid args") from e
        log(self.who, f"  \"{title}\", {dict(res.attrib) if res is not None else 'no res'}, {short(CurrentURI)}")
        if self.options.refuse in ("mp4", "all"):
            raise UpnpError(714, "Illegal MIME-type")
        self.clear()
        self.failed, self.url, self.title = False, CurrentURI, title

    def Play(self, Speed="1"):
        if self.state == "PAUSED" or self.length and self.state == "IDLE" and not self.failed:
            return self.change("PLAYING")
        if self.state != "IDLE":
            return None
        self.change("BUFFERING", 0.0)
        url = self.url

        def run():
            try:
                time.sleep(self.options.slow)
                self.fetch.open(url, method="HEAD")
                length, size = open_mp4(self.fetch, url)
            except Refused as e:
                log(self.who, f"  ! cannot play: {e}")
                with self.lock:
                    if self.url == url:
                        self.failed = True
                        self.change("IDLE", 0.0)
                return
            with self.lock:
                if self.url == url and self.state == "BUFFERING":
                    self.length, self.size = length or 600.0, size
                    self.change("PLAYING", 0.0)
                    log(self.who, f"  PLAYING, {self.length:.0f} s")
        threading.Thread(target=run, daemon=True).start()

    def Pause(self):
        if self.state != "PLAYING":
            raise UpnpError(701, "Transition not available")
        self.change("PAUSED")

    def Stop(self):
        self.change("IDLE", 0.0)

    def Seek(self, Unit, Target):
        if Unit != "REL_TIME" or not re.fullmatch(r"\d+:\d\d:\d\d(\.\d+)?", Target):
            raise UpnpError(710, "Seek mode not supported")
        if self.state not in ("PLAYING", "PAUSED"):
            raise UpnpError(701, "Transition not available")
        hours, minutes, seconds = Target.split(":")
        self.change(position=int(hours) * 3600 + int(minutes) * 60 + float(seconds))
        self.load_there(self.position)

    def SetVolume(self, DesiredVolume):
        if not 0 <= int(DesiredVolume) <= MAX_VOLUME:
            raise UpnpError(601, "Argument value out of range")
        self.volume = int(DesiredVolume)

    def SetMute(self, DesiredMute):
        self.muted = DesiredMute.lower() in ("1", "true", "yes")

    def finish(self, reason):
        self.failed = reason == "ERROR"
        self.change("IDLE", 0.0)

    def home(self):
        self.clear()

    def other(self):
        self.clear()
        self.url, self.title, self.length = "http://127.0.0.1/other.mp4", "something else", 300.0
        self.change("PLAYING", 0.0)

    def report(self):
        pass  # a TV waits until it is asked

    def drop(self):
        pass  # every command has a connection of its own


class Web(http.server.BaseHTTPRequestHandler):
    """The TV's web server, and the way to make something happen to the devices."""
    protocol_version = "HTTP/1.1"
    tv, devices = None, {}

    def answer(self, code, body, kind="text/xml; charset=utf-8"):
        data = body.encode()
        self.send_response(code)
        self.send_header("Content-Type", kind)
        self.send_header("Content-Length", str(len(data)))
        self.send_header("Connection", "close")
        self.end_headers()
        self.wfile.write(data)
        self.close_connection = True

    def do_GET(self):
        path = self.path.strip("/")
        if path == "state":
            return self.answer(200, json.dumps({n: d.describe() for n, d in self.devices.items()}, indent=2, ensure_ascii=False) + "\n", "application/json")
        if path.startswith("do/"):
            what = path[3:]
            if what not in "pause play stop end error home other drop offline online".split():
                return self.answer(404, "pause, play, stop, end, error, home, other, drop, offline or online\n", "text/plain")
            log("you", what)
            for device in self.devices.values():
                device.happen(what)
            return self.answer(200, "", "text/plain")
        if self.is_off():
            return None
        if self.tv and path in ("", "tv.xml"):
            log(self.tv.who, f"{self.client_address[0]} reads the description")
            return self.answer(200, self.tv.description())
        name = path.removeprefix("service/").removesuffix(".xml")
        if self.tv and name in SERVICES:
            return self.answer(200, describe_service(name))
        return self.answer(404, "")

    def do_POST(self):
        if self.is_off():
            return None
        service, action = self.path.removeprefix("/control/"), self.headers.get("SOAPAction", "").strip('"').rpartition("#")[2]
        body = self.rfile.read(min(int(self.headers.get("Content-Length", 0)), 1 << 20))
        space = f"urn:schemas-upnp-org:service:{service}:1"
        if not self.tv or action not in SERVICES.get(service, {}):
            return self.answer(500, self.fault(401, "Invalid Action"))
        try:
            call = ElementTree.fromstring(body).find(f".//{{{space}}}{action}")
            given = {a.tag: a.text or "" for a in call}
            values = self.tv.command(action, given) or {}
        except UpnpError as e:
            log(self.tv.who, f"  ! {action} refused: {e.args[0]} {e.args[1]}")
            return self.answer(500, self.fault(*e.args))
        except (ElementTree.ParseError, TypeError, ValueError) as e:
            log(self.tv.who, f"  ! {action} is broken: {e}")
            return self.answer(500, self.fault(402, "Invalid args"))
        inner = "".join(f"<{k}>{escape(v)}</{k}>" for k, v in values.items())
        return self.answer(200, f'<?xml version="1.0"?><s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/">'
                                f'<s:Body><u:{action}Response xmlns:u="{space}">{inner}</u:{action}Response></s:Body></s:Envelope>')

    def fault(self, code, words):
        return ('<?xml version="1.0"?><s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/"><s:Body><s:Fault><faultcode>s:Client</faultcode>'
                f'<faultstring>UPnPError</faultstring><detail><UPnPError xmlns="urn:schemas-upnp-org:control-1-0"><errorCode>{code}</errorCode>'
                f"<errorDescription>{words}</errorDescription></UPnPError></detail></s:Fault></s:Body></s:Envelope>")

    def is_off(self):
        if self.tv and self.tv.offline:
            self.close_connection = True
            self.connection.shutdown(socket.SHUT_RDWR)
            return True
        return False

    def log_message(self, *_args):
        pass


def answer_search(options):
    """Answers the DLNA search. The question says under which address the phone knows this computer."""
    s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    s.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
    try:
        s.bind((options.bind, 1900))
        if options.lan:
            s.setsockopt(socket.IPPROTO_IP, socket.IP_ADD_MEMBERSHIP, socket.inet_aton("239.255.255.250") + socket.inet_aton("0.0.0.0"))
    except OSError as e:
        return log("DLNA TV", f"does not answer searches, port 1900 is not free: {e}")

    def run():
        kind = "urn:schemas-upnp-org:device:MediaRenderer:1"
        while True:
            data, phone = s.recvfrom(4096)
            text = data.decode("utf-8", "replace")
            if not text.startswith("M-SEARCH") or not re.search(rf"(?im)^ST:\s*({re.escape(kind)}|ssdp:all)\s*$", text):
                continue
            asked = re.search(r"(?im)^HOST:\s*([\d.]+)", text)
            address = asked[1] if asked else "239.255.255.250"
            if ipaddress.ip_address(address).is_multicast:
                with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as way:  # which of our addresses is in the phone's network
                    way.connect(phone)
                    address = way.getsockname()[0]
            s.sendto((f"HTTP/1.1 200 OK\r\nCACHE-CONTROL: max-age=1800\r\nEXT:\r\nLOCATION: http://{address}:{options.port}/tv.xml\r\n"
                      f"SERVER: Linux UPnP/1.0 fake_receivers/1.0\r\nST: {kind}\r\nUSN: uuid:00000000-0000-1000-8000-000000000001::{kind}\r\n\r\n").encode(), phone)
    threading.Thread(target=run, daemon=True).start()
    return None


def main():
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("--only", choices=["cast", "dlna"], help="offer only one of the two")
    p.add_argument("--refuse", choices=["hls", "mp4", "all"], help="refuse such videos; without HLS the app has to send the video through the phone")
    p.add_argument("--ask", type=float, default=0, metavar="SECONDS", help='take so long until "somebody" has allowed the phone')
    p.add_argument("--slow", type=float, default=0, metavar="SECONDS", help="take so long to load a video")
    p.add_argument("--name", default="Pretend", help="name of both devices (default: %(default)s)")
    p.add_argument("--cast-port", type=int, default=8009, metavar="PORT", help="(default: %(default)s, the only one the app tries by itself)")
    p.add_argument("--port", type=int, default=8200, help="of the TV and of /do and /state (default: %(default)s)")
    p.add_argument("--lan", action="store_true", help="let the whole network connect and find them")
    p.add_argument("--serial", help="the emulator to go through for videos on its relay, as in `adb devices` (default: the only one)")
    options = p.parse_args()
    options.bind = "0.0.0.0" if options.lan else "127.0.0.1"
    options.adb = [shutil.which("adb") or "adb", *(["-s", options.serial] if options.serial else [])]

    publisher = None
    try:
        if options.only != "dlna":
            Web.devices["chromecast"] = Chromecast(options)
        if options.only != "cast":
            Web.devices["tv"] = Web.tv = Tv(options)
            answer_search(options)
        server = http.server.ThreadingHTTPServer((options.bind, options.port), Web)
    except (OSError, subprocess.CalledProcessError) as e:
        sys.exit(f"fake_receivers.py: cannot start: {e}")
    if options.lan and options.only != "dlna":
        try:
            publisher = subprocess.Popen(["avahi-publish", "-s", f"{options.name}-chromecast", "_googlecast._tcp", str(options.cast_port),
                                          "id=00000000000000000000000000000001", "md=fake_receivers.py", f"fn={options.name} Chromecast", "ca=4101", "ve=05"])
        except FileNotFoundError:
            log("Chromecast", "phones do not find it by themselves: avahi-publish is not installed")
    signal.signal(signal.SIGTERM, lambda *_: sys.exit(0))
    here = "this computer's address" if options.lan else "10.0.2.2"
    if options.only != "dlna":
        log("Chromecast", f"ready, port {options.cast_port}; in the app: {here}")
    if options.only != "cast":
        log("DLNA TV", f"ready; in the app: http://{here if not options.lan else '<address>'}:{options.port}/tv.xml")
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        pass
    finally:
        if publisher:
            publisher.terminate()


if __name__ == "__main__":
    main()
