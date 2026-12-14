package dev.muse.mcp;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Brings the server back after a reboot when it is configured. */
public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || !Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())) {
            return;
        }
        if (!Config.isConfigured(context) || !Config.autostart(context)) {
            return;
        }
        Intent start = new Intent(context, McpService.class)
                .setAction(McpService.ACTION_START);
        context.startForegroundService(start);
    }
}
