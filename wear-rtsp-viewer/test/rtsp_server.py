"""Test camera: GStreamer RTSP server.  python3 rtsp_server.py PORT [digest|basic]
Mounts /h264, /h265 (video only), /av_gen (H.264 + AAC, RFC 3640), /av_latm (H.264 + AAC LATM),
/av_pcmu (H.264 + G.711). With an auth mode, the login is admin / "p@ss word"."""
import sys
import gi
gi.require_version("Gst", "1.0")
gi.require_version("GstRtspServer", "1.0")
gi.require_version("GstRtsp", "1.0")
from gi.repository import Gst, GstRtspServer, GstRtsp, GLib

Gst.init(None)
port = sys.argv[1]
auth_mode = sys.argv[2] if len(sys.argv) > 2 else None
server = GstRtspServer.RTSPServer()
server.set_service(port)
mounts = server.get_mount_points()

V = ("videotestsrc is-live=true ! video/x-raw,width=640,height=360,framerate=15/1 ! timeoverlay ! "
     "x264enc tune=zerolatency key-int-max=15 speed-preset=ultrafast ! rtph264pay name=pay0 pt=96 config-interval=-1")
A = "audiotestsrc is-live=true wave=sine freq=440 ! audioconvert ! audioresample ! audio/x-raw,rate=16000,channels=1"
MEDIA = {
    "/h264": V,
    "/h265": V.replace("x264enc tune=zerolatency key-int-max=15 speed-preset=ultrafast ! rtph264pay",
                       "x265enc tune=zerolatency key-int-max=15 speed-preset=ultrafast ! rtph265pay"),
    "/av_gen": V + " " + A + " ! voaacenc ! rtpmp4gpay name=pay1 pt=97",
    "/av_latm": V + " " + A + " ! voaacenc ! rtpmp4apay name=pay1 pt=97",
    "/av_pcmu": V + " " + A.replace("16000", "8000") + " ! mulawenc ! rtppcmupay name=pay1",
}
for path, launch in MEDIA.items():
    factory = GstRtspServer.RTSPMediaFactory()
    factory.set_launch("( " + launch + " )")
    factory.set_shared(True)
    if auth_mode:
        perm = GstRtspServer.RTSPPermissions()
        perm.add_permission_for_role("user", "media.factory.access", True)
        perm.add_permission_for_role("user", "media.factory.construct", True)
        factory.set_permissions(perm)
    mounts.add_factory(path, factory)

if auth_mode:
    auth = GstRtspServer.RTSPAuth()
    token = GstRtspServer.RTSPToken.new()
    token.set_string("media.factory.role", "user")
    if auth_mode == "digest":
        auth.set_supported_methods(GstRtsp.RTSPAuthMethod.DIGEST)
        auth.add_digest("admin", "p@ss word", token)
    else:
        auth.set_supported_methods(GstRtsp.RTSPAuthMethod.BASIC)
        auth.add_basic(GstRtspServer.RTSPAuth.make_basic("admin", "p@ss word"), token)
    server.set_auth(auth)

server.attach(None)
print("ready", port, flush=True)
GLib.MainLoop().run()
