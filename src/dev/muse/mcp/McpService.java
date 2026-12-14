package dev.muse.mcp;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.os.IBinder;

/** Keeps the HTTP server and the tunnel alive in the background. */
public class McpService extends Service {
    public static final String ACTION_START = "dev.muse.mcp.action.START";
    public static final String ACTION_STOP = "dev.muse.mcp.action.STOP";
    public static final String EXTRA_CONFIG = "config_json";

    private static final String CHANNEL = "mcp";
    private static final int NOTIFICATION_ID = 1;

    private HttpServer http;
    private Tunnel tunnel;

    @Override
    public void onCreate() {
        super.onCreate();
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm != null && nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(new NotificationChannel(
                    CHANNEL, "MCP server", NotificationManager.IMPORTANCE_LOW));
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            shutdown();
            stopSelf();
            return START_NOT_STICKY;
        }

        if (intent != null && intent.hasExtra(EXTRA_CONFIG)) {
            String json = intent.getStringExtra(EXTRA_CONFIG);
            try {
                Config.applyJson(this, new org.json.JSONObject(json));
                State.log("config: imported " + json.length() + " bytes");
            } catch (Exception e) {
                State.log("config: import failed: " + e.getMessage());
            }
        }

        startForeground(NOTIFICATION_ID, buildNotification());
        if (!Config.isConfigured(this)) {
            State.log("server: no config yet (open the app and import the setup file)");
            return START_STICKY;
        }
        if (http == null) {
            startServer();
        }
        updateNotification();
        return START_STICKY;
    }

    private void startServer() {
        int port = Config.port(this);
        try {
            http = new HttpServer(this, port);
            http.start();
            State.setServerRunning(true, port);
            State.log("server: listening on 0.0.0.0:" + port);
            if (Config.tunnelEnabled(this)) {
                tunnel = new Tunnel(this);
                tunnel.start(port);
            } else {
                State.setTunnel("off", "");
                State.log("tunnel: disabled");
            }
        } catch (Exception e) {
            http = null;
            State.setServerRunning(false, port);
            State.log("server: failed to listen on " + port + ": " + e.getMessage());
        }
    }

    /** Restarts the tunnel with the current settings; used after a config change. */
    void notifyTunnel() {
        if (tunnel != null) {
            tunnel.stop();
            tunnel = null;
        }
        if (http != null && Config.tunnelEnabled(this)) {
            tunnel = new Tunnel(this);
            tunnel.start(Config.port(this));
        }
    }

    private void shutdown() {
        if (tunnel != null) {
            tunnel.stop();
            tunnel = null;
        }
        if (http != null) {
            http.stop();
            http = null;
        }
        State.setServerRunning(false, Config.port(this));
        State.log("server: stopped");
        stopForeground(true);
    }

    @Override
    public void onDestroy() {
        shutdown();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private Notification buildNotification() {
        Intent open = new Intent(this, MainActivity.class);
        PendingIntent pending = PendingIntent.getActivity(this, 0, open,
                PendingIntent.FLAG_UPDATE_CURRENT);
        return new Notification.Builder(this, CHANNEL)
                .setContentTitle("Muse MCP")
                .setContentText("MCP server on port " + Config.port(this))
                .setSmallIcon(android.R.drawable.stat_sys_upload_done)
                .setContentIntent(pending)
                .setOngoing(true)
                .build();
    }

    private void updateNotification() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm != null) {
            nm.notify(NOTIFICATION_ID, buildNotification());
        }
    }
}
