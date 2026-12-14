package dev.muse.mcp;

import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** In-process status the UI polls; the service is the only writer. */
public final class State {
    private static final int MAX_LINES = 400;
    private static final ArrayDeque<String> LOG = new ArrayDeque<String>();
    private static final SimpleDateFormat STAMP =
            new SimpleDateFormat("HH:mm:ss", Locale.US);

    private static volatile boolean serverRunning;
    private static volatile int port;
    private static volatile String tunnelState = "off";
    private static volatile String tunnelUrl = "";

    private State() {}

    public static void log(String line) {
        String stamped = STAMP.format(new Date()) + "  " + line;
        synchronized (LOG) {
            LOG.addLast(stamped);
            while (LOG.size() > MAX_LINES) {
                LOG.removeFirst();
            }
        }
        android.util.Log.i("MuseMcp", line);
    }

    public static List<String> logLines() {
        synchronized (LOG) {
            return new ArrayList<String>(LOG);
        }
    }

    public static void clearLog() {
        synchronized (LOG) {
            LOG.clear();
        }
    }

    public static boolean isServerRunning() {
        return serverRunning;
    }

    public static void setServerRunning(boolean running, int onPort) {
        serverRunning = running;
        port = onPort;
    }

    public static int port() {
        return port;
    }

    public static String tunnelState() {
        return tunnelState;
    }

    public static String tunnelUrl() {
        return tunnelUrl;
    }

    public static void setTunnel(String state, String url) {
        tunnelState = state;
        tunnelUrl = url == null ? "" : url;
    }
}
