"""Fake Home Assistant for the away-from-home tests.  python3 fake_ha.py SOURCE.mp4 PORT

Implements what the app uses, laid out like homeassistant/components/stream (hls.py, core.py) and
camera (__init__.py): WebSocket auth + camera/stream, an LL-HLS fMP4 stream (init.mp4, parts
segment/N.P.m4s, 2 parts per segment, one new part per second), and camera_proxy_stream ending
immediately, as it does for a Generic camera without a still image URL (the original away-mode bug).
Token: goodtoken. Camera: camera.192_168_1_175."""
import json
import struct
import sys
import time

from aiohttp import web

TOKEN, ENTITY, HLS = "goodtoken", "camera.192_168_1_175", "/api/hls/abc123"
data = open(sys.argv[1], "rb").read()
boxes, p = [], 0
while p < len(data):
    size, typ = struct.unpack(">I4s", data[p:p + 8])
    boxes.append((typ, data[p:p + size]))
    p += size
init = b"".join(b for t, b in boxes if t in (b"ftyp", b"moov"))
frags = [boxes[i][1] + boxes[i + 1][1] for i in range(len(boxes)) if boxes[i][0] == b"moof"]
PARTS_PER_SEG, T0 = 2, time.time()


def available():
    return min(len(frags), int(time.time() - T0) + 3)


async def websocket(request):
    ws = web.WebSocketResponse()
    await ws.prepare(request)
    await ws.send_json({"type": "auth_required", "ha_version": "2026.11.0"})
    msg = json.loads((await ws.receive()).data)
    if msg.get("access_token") != TOKEN:
        await ws.send_json({"type": "auth_invalid", "message": "Invalid access token or password"})
        await ws.close()
        return ws
    await ws.send_json({"type": "auth_ok", "ha_version": "2026.11.0"})
    async for m in ws:
        msg = json.loads(m.data)
        if msg.get("type") != "camera/stream":
            continue
        if msg.get("entity_id") != ENTITY:
            await ws.send_json({"id": msg["id"], "type": "result", "success": False,
                                "error": {"code": "home_assistant_error", "message": "Camera not found"}})
        else:
            await ws.send_json({"id": msg["id"], "type": "result", "success": True,
                                "result": {"url": HLS + "/master_playlist.m3u8"}})
    return ws


async def master(request):
    return web.Response(text='#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=900000,CODECS="avc1.640028,mp4a.40.2"\n'
                             'playlist.m3u8\n', content_type="application/vnd.apple.mpegurl")


async def playlist(request):
    n = available()
    last_seg = (n - 1) // PARTS_PER_SEG
    first_seg = max(0, last_seg - 3)
    lines = ["#EXTM3U", "#EXT-X-VERSION:6", "#EXT-X-INDEPENDENT-SEGMENTS", '#EXT-X-MAP:URI="init.mp4"',
             "#EXT-X-TARGETDURATION:2", f"#EXT-X-MEDIA-SEQUENCE:{first_seg}", "#EXT-X-DISCONTINUITY-SEQUENCE:0",
             "#EXT-X-PART-INF:PART-TARGET=1.000",
             "#EXT-X-SERVER-CONTROL:CAN-BLOCK-RELOAD=YES,PART-HOLD-BACK=2.000",
             "#EXT-X-START:TIME-OFFSET=-3.000,PRECISE=YES"]
    for seg in range(first_seg, last_seg + 1):
        start, end = seg * PARTS_PER_SEG, min((seg + 1) * PARTS_PER_SEG, n)
        lines.append("#EXT-X-PROGRAM-DATE-TIME:2026-11-01T00:00:00.000Z")
        if seg >= last_seg - 2:
            for k in range(start, end):
                lines.append(f'#EXT-X-PART:DURATION=1.000,URI="./segment/{seg}.{k - start}.m4s"'
                             + (",INDEPENDENT=YES" if k == start else ""))
        if end - start == PARTS_PER_SEG:
            lines.append(f"#EXTINF:2.000,\n./segment/{seg}.m4s")
    lines.append(f'#EXT-X-PRELOAD-HINT:TYPE=PART,URI="./segment/{n // PARTS_PER_SEG}.{n % PARTS_PER_SEG}.m4s"')
    return web.Response(text="\n".join(lines) + "\n", content_type="application/vnd.apple.mpegurl")


async def init_mp4(request):
    return web.Response(body=init, content_type="video/mp4")


async def part(request):
    i = int(request.match_info["seq"]) * PARTS_PER_SEG + int(request.match_info["part"])
    if i >= available():
        raise web.HTTPNotFound()
    return web.Response(body=frags[i], content_type="video/iso.segment")


async def segment(request):
    seg = int(request.match_info["seq"])
    return web.Response(body=b"".join(frags[seg * PARTS_PER_SEG:(seg + 1) * PARTS_PER_SEG]),
                        content_type="video/iso.segment")


async def mjpeg(request):
    response = web.StreamResponse()
    response.content_type = "multipart/x-mixed-replace;boundary=--frameboundary"
    await response.prepare(request)
    return response  # no image from a stream-only Generic camera: the stream ends at once


app = web.Application()
app.add_routes([
    web.get("/api/websocket", websocket),
    web.get(HLS + "/master_playlist.m3u8", master),
    web.get(HLS + "/playlist.m3u8", playlist),
    web.get(HLS + "/init.mp4", init_mp4),
    web.get(HLS + r"/segment/{seq:\d+}.{part:\d+}.m4s", part),
    web.get(HLS + r"/segment/{seq:\d+}.m4s", segment),
    web.get("/api/camera_proxy_stream/{entity}", mjpeg),
])
web.run_app(app, port=int(sys.argv[2]), print=lambda *a: print("ready", flush=True))
