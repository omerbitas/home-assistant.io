import java.io.FileOutputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;

/**
 * Runs the app's HaLiveStream (Home Assistant login + HLS) on the JVM:
 *   java HaLiveHarness BASE_URL TOKEN CAMERA MILLIS OUT_PREFIX
 * Writes OUT_PREFIX.video / OUT_PREFIX.audio and prints frame rate and pacing.
 */
public class HaLiveHarness {
    public static void main(String[] a) throws Exception {
        final FileOutputStream video = new FileOutputStream(a[4] + ".video");
        final FileOutputStream audio = new FileOutputStream(a[4] + ".audio");
        final List<Long> times = new ArrayList<>();
        final int[] counts = new int[2]; // key frames, audio frames
        final byte[][] asc = new byte[1][];
        Class<?> stream = Class.forName("com.omerbitas.rtspwatch.HaLiveStream");
        Class<?> listenerType = Class.forName("com.omerbitas.rtspwatch.HaLiveStream$Listener");
        Class<?> infoType = Class.forName("com.omerbitas.rtspwatch.RtspClient$AudioInfo");
        Object listener = Proxy.newProxyInstance(listenerType.getClassLoader(), new Class<?>[]{listenerType},
                (proxy, m, args) -> {
                    switch (m.getName()) {
                        case "onVideoTrack":
                            System.out.println("video " + args[0]);
                            for (byte[] set : (byte[][]) args[1]) {
                                video.write(new byte[]{0, 0, 0, 1});
                                video.write(set);
                            }
                            break;
                        case "onVideoSample":
                            times.add(System.currentTimeMillis());
                            if ((Boolean) args[2]) counts[0]++;
                            video.write((byte[]) args[0]);
                            break;
                        case "onAudioTrack":
                            asc[0] = (byte[]) RtspHarness.field(infoType, args[0], "aacConfig");
                            System.out.println("audio " + RtspHarness.field(infoType, args[0], "sampleRate") + " Hz");
                            break;
                        case "onAudioSample":
                            counts[1]++;
                            byte[] d = (byte[]) args[0];
                            audio.write(RtspHarness.adts(asc[0], d.length));
                            audio.write(d);
                            break;
                        case "onError":
                            System.out.println("ERROR " + args[0]);
                            break;
                        default:
                            break;
                    }
                    return null;
                });
        Constructor<?> ctor = stream.getDeclaredConstructor(String.class, String.class, String.class, listenerType);
        ctor.setAccessible(true);
        Runnable live = (Runnable) ctor.newInstance(a[0], a[1], a[2], listener);
        Thread thread = new Thread(live);
        thread.start();
        thread.join(Long.parseLong(a[3]));
        Method stop = stream.getDeclaredMethod("stop");
        stop.setAccessible(true);
        stop.invoke(live);
        thread.join(2000);
        video.close();
        audio.close();
        long maxGap = 0;
        for (int i = 1; i < times.size(); i++) maxGap = Math.max(maxGap, times.get(i) - times.get(i - 1));
        long span = times.size() > 1 ? times.get(times.size() - 1) - times.get(0) : 1;
        System.out.printf("DONE video=%d key=%d audio=%d fps=%.1f maxgap=%d%n",
                times.size(), counts[0], counts[1], times.size() * 1000.0 / span, maxGap);
    }
}
