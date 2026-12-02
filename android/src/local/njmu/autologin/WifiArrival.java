package local.njmu.autologin;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

/** Ask the system to wake the app when physical Wi-Fi or its sign-in page becomes available. */
final class WifiArrival {
    static final String ACTION = "local.njmu.autologin.WIFI_AVAILABLE";
    static final String PORTAL_ACTION = "local.njmu.autologin.WIFI_CAPTIVE";
    private static ConnectivityManager.NetworkCallback observer;
    private static Network lastArrival;
    private static boolean wifiArmed, portalArmed;

    private static NetworkRequest wifiRequest(boolean captive) {
        NetworkRequest.Builder request = new NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN);
        if (captive) request.addCapability(NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL);
        return request.build();
    }

    private static PendingIntent intent(Context c, String action, int flags) {
        // ConnectivityManager fills EXTRA_NETWORK into this explicit, private broadcast.
        if (Build.VERSION.SDK_INT >= 31) flags |= PendingIntent.FLAG_MUTABLE;
        return PendingIntent.getBroadcast(c, 0, new Intent(c, BootReceiver.class).setAction(action), flags);
    }

    static synchronized void watch(Context context) {
        if (observer != null) return;
        final Context c = context.getApplicationContext();
        ConnectivityManager cm = c.getSystemService(ConnectivityManager.class);
        ConnectivityManager.NetworkCallback callback = new ConnectivityManager.NetworkCallback() {
            private Network validated;
            @Override public void onAvailable(Network n) { arrived(c, n, false); }
            @Override public void onLost(Network n) {
                if (n.equals(validated)) validated = null;
                waitForWifi(c);
                AuthScheduler.trigger(c);
            }
            @Override public void onCapabilitiesChanged(Network n, NetworkCapabilities caps) {
                if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) {
                    if (n.equals(validated)) validated = null;
                } else if (!n.equals(validated)) {
                    validated = n;
                    waitForPortal(c);
                }
            }
        };
        try {
            cm.registerNetworkCallback(wifiRequest(false), callback, new Handler(Looper.getMainLooper()));
            observer = callback;
        } catch (RuntimeException unavailable) {
            android.util.Log.w("CampusAutoJoin", "Wi-Fi observer unavailable");
        }
    }

    // The system can deliver this one-shot callback even after the process is reclaimed.
    // Arm it on loss or an offline check, never in response to its own delivery.
    static synchronized void waitForWifi(Context c) {
        arm(c, false);
    }

    // A cached process can miss the loss of its current, validated network. Keep a
    // system wakeup for the next actual sign-in page even while already online.
    static synchronized void waitForPortal(Context c) {
        arm(c, true);
    }

    private static void arm(Context c, boolean captive) {
        if (!AuthScheduler.isEnabled(c) || (captive ? portalArmed : wifiArmed)) return;
        try {
            c.getSystemService(ConnectivityManager.class).registerNetworkCallback(
                    wifiRequest(captive), intent(c, captive ? PORTAL_ACTION : ACTION, PendingIntent.FLAG_UPDATE_CURRENT));
            if (captive) portalArmed = true; else wifiArmed = true;
        } catch (RuntimeException unavailable) {
            android.util.Log.w("CampusAutoJoin", "Wi-Fi arrival wakeup unavailable");
        }
    }

    static synchronized void arrived(Context c, Network network, boolean captive) {
        if (captive) portalArmed = false; else wifiArmed = false;
        if (network == null || (!captive && network.equals(lastArrival))
                || !AuthScheduler.isEnabled(c)) return;
        lastArrival = network;
        android.util.Log.i("CampusAutoJoin", captive ? "Captive Wi-Fi; requesting background check"
                                                   : "Wi-Fi available; requesting background check");
        AuthScheduler.trigger(c);
    }

    static synchronized void stop(Context c) {
        ConnectivityManager cm = c.getSystemService(ConnectivityManager.class);
        if (observer != null) {
            try { cm.unregisterNetworkCallback(observer); } catch (RuntimeException ignored) {}
            observer = null;
        }
        lastArrival = null;
        wifiArmed = false;
        portalArmed = false;
        cancel(c, cm, ACTION);
        cancel(c, cm, PORTAL_ACTION);
    }

    private static void cancel(Context c, ConnectivityManager cm, String action) {
        PendingIntent pending = intent(c, action, PendingIntent.FLAG_NO_CREATE);
        if (pending != null) {
            try { cm.unregisterNetworkCallback(pending); } catch (RuntimeException ignored) {}
            pending.cancel();
        }
    }
}
