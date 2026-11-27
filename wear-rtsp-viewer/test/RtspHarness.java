import java.io.FileOutputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;

/**
 * Runs the app's RtspClient on the JVM: java RtspHarness URL OUT_PREFIX MILLIS
 * Writes OUT_PREFIX.video (Annex-B) and OUT_PREFIX.audio (AAC as ADTS, or raw G.711) and prints counts.
 */
public class RtspHarness {
    public static void main(String[] a) throws Exception {
        final FileOutputStream video = new FileOutputStream(a[1] + ".video");
        final FileOutputStream audio = new FileOutputStream(a[1] + ".audio");
        final int[] counts = new int[3]; // video frames, key frames, audio frames
        final Object[] audioInfo = new Object[1];
        Class<?> client = Class.forName("com.omerbitas.rtspwatch.RtspClient");
        Class<?> listenerType = Class.forName("com.omerbitas.rtspwatch.RtspClient$Listener");
        Class<?> infoType = Class.forName("com.omerbitas.rtspwatch.RtspClient$AudioInfo");
        Object listener = Proxy.newProxyInstance(listenerType.getClassLoader(), new Class<?>[]{listenerType},
                (proxy, m, args) -> {
                    switch (m.getName()) {
                        case "onTrack":
                            System.out.println("track " + args[0]);
                            for (byte[] set : (byte[][]) args[1]) {
                                video.write(new byte[]{0, 0, 0, 1});
                                video.write(set);
                            }
                            break;
                        case "onFrame":
                            counts[0]++;
                            if ((Boolean) args[3]) counts[1]++;
                            video.write((byte[]) args[0], 0, (Integer) args[1]);
                            break;
                        case "onAudioTrack":
                            audioInfo[0] = args[0];
                            System.out.println("audio " + field(infoType, args[0], "codec") + " "
                                    + field(infoType, args[0], "sampleRate"));
                            break;
                        case "onAudioFrame":
                            counts[2]++;
                            byte[] config = (byte[]) field(infoType, audioInfo[0], "aacConfig");
                            int length = (Integer) args[2];
                            if (config != null) audio.write(adts(config, length));
                            audio.write((byte[]) args[0], (Integer) args[1], length);
                            break;
                        case "onError":
                            System.out.println("ERROR " + args[0]);
                            break;
                        default:
                            break;
                    }
                    return null;
                });
        Constructor<?> ctor = client.getDeclaredConstructor(String.class, listenerType);
        ctor.setAccessible(true);
        Runnable rtsp = (Runnable) ctor.newInstance(a[0], listener);
        Thread thread = new Thread(rtsp);
        thread.start();
        Thread.sleep(Long.parseLong(a[2]));
        Method stop = client.getDeclaredMethod("stop");
        stop.setAccessible(true);
        stop.invoke(rtsp);
        thread.join(3000);
        video.close();
        audio.close();
        System.out.println("DONE video=" + counts[0] + " key=" + counts[1] + " audio=" + counts[2]);
    }

    static Object field(Class<?> type, Object o, String name) throws Exception {
        Field f = type.getDeclaredField(name);
        f.setAccessible(true);
        return f.get(o);
    }

    /** ADTS header so ffmpeg can decode the raw AAC frames. */
    static byte[] adts(byte[] asc, int length) {
        int profile = ((asc[0] & 0xFF) >> 3) - 1;
        int rate = ((asc[0] & 7) << 1) | ((asc[1] & 0xFF) >> 7);
        int channels = (asc[1] >> 3) & 15;
        int size = length + 7;
        return new byte[]{(byte) 0xFF, (byte) 0xF1, (byte) ((profile << 6) | (rate << 2) | (channels >> 2)),
                (byte) (((channels & 3) << 6) | (size >> 11)), (byte) ((size >> 3) & 0xFF),
                (byte) (((size & 7) << 5) | 0x1F), (byte) 0xFC};
    }
}
