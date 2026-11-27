package android.net;

/** JVM stand-in for the parts of android.net.Uri that RtspClient uses (tests only). */
public class Uri {
    private final java.net.URI u;

    private Uri(java.net.URI u) {
        this.u = u;
    }

    public static Uri parse(String s) {
        return new Uri(java.net.URI.create(s));
    }

    public String getScheme() {
        return u.getScheme();
    }

    public String getHost() {
        return u.getHost();
    }

    public int getPort() {
        return u.getPort();
    }

    public String getPath() {
        return u.getPath();
    }

    public String getEncodedUserInfo() {
        return u.getRawUserInfo();
    }
}
