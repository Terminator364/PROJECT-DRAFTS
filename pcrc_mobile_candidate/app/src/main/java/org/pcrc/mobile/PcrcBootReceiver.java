package org.pcrc.mobile;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

/** Restarts the signed agent after a reboot only when a valid pairing exists. */
public final class PcrcBootReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context context, Intent intent) {
        if (!Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())) return;
        PcrcConfig config = new PcrcConfig(context);
        if (!config.isPaired()) return;
        Intent service = new Intent(context, PcrcAgentService.class);
        service.setAction(PcrcAgentService.ACTION_START);
        if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(service);
        else context.startService(service);
    }
}
