package local.njmu.autologin;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.wifi.WifiManager;
import android.net.wifi.WifiNetworkSuggestion;
import android.os.Build;
import android.os.SystemClock;
import java.util.Collections;
import java.util.List;
import java.util.function.IntConsumer;

final class CampusWifi {
    private static final String SSID = "NJMU_WLAN";
    private static final String RESULT = "campusWifiSuggestionResult";
    private static final long RECHECK_MS = 5 * 60_000L;
    private static long nextCheck;
    private static boolean lastEnabled;

    // The suggestion belongs to the system between app runs. Reconcile the actual
    // list after upgrades, Wi-Fi resets and mode changes. Never select an AP by force.
    static synchronized void sync(Context context, boolean force) {
        if (Build.VERSION.SDK_INT < 29) return;
        SharedPreferences prefs = context.getSharedPreferences("auth", 0);
        boolean enabled = prefs.getBoolean("enabled", false);
        long now = SystemClock.elapsedRealtime();
        if (!force && lastEnabled == enabled && now < nextCheck) return;
        nextCheck = now + RECHECK_MS;
        lastEnabled = enabled;
        int result;
        try {
            WifiManager wifi = context.getApplicationContext().getSystemService(WifiManager.class);
            result = wifi == null ? WifiManager.STATUS_NETWORK_SUGGESTIONS_ERROR_INTERNAL
                                  : reconcile(wifi, enabled);
        } catch (SecurityException denied) {
            result = WifiManager.STATUS_NETWORK_SUGGESTIONS_ERROR_APP_DISALLOWED;
        } catch (RuntimeException unavailable) {
            result = WifiManager.STATUS_NETWORK_SUGGESTIONS_ERROR_INTERNAL;
        }
        if (prefs.getInt(RESULT, -1) != result || !prefs.contains("campusWifiWanted")
                || prefs.getBoolean("campusWifiWanted", false) != enabled) {
            prefs.edit().putInt(RESULT, result).putBoolean("campusWifiWanted", enabled).apply();
            android.util.Log.i("CampusAutoJoin", (enabled ? "Register" : "Withdraw") + " result=" + result);
        }
    }

    private static int reconcile(WifiManager wifi, boolean enabled) {
        WifiNetworkSuggestion campus = new WifiNetworkSuggestion.Builder().setSsid(SSID).build();
        List<WifiNetworkSuggestion> target = Collections.singletonList(campus);
        if (Build.VERSION.SDK_INT >= 30 && wifi.getNetworkSuggestions().contains(campus) == enabled) {
            return WifiManager.STATUS_NETWORK_SUGGESTIONS_SUCCESS;
        }
        if (enabled) {
            int result = wifi.addNetworkSuggestions(target);
            return result == WifiManager.STATUS_NETWORK_SUGGESTIONS_ERROR_ADD_DUPLICATE
                    ? WifiManager.STATUS_NETWORK_SUGGESTIONS_SUCCESS : result;
        }
        int result = Build.VERSION.SDK_INT >= 33
                ? wifi.removeNetworkSuggestions(target, WifiManager.ACTION_REMOVE_SUGGESTION_LINGER)
                : wifi.removeNetworkSuggestions(target);
        return result == WifiManager.STATUS_NETWORK_SUGGESTIONS_ERROR_REMOVE_INVALID
                ? WifiManager.STATUS_NETWORK_SUGGESTIONS_SUCCESS : result;
    }

    // Android 12+ reports user consent separately from accepting the add operation.
    static Runnable observeApproval(Context context, IntConsumer update) {
        if (Build.VERSION.SDK_INT < 31) return null;
        WifiManager wifi = context.getApplicationContext().getSystemService(WifiManager.class);
        if (wifi == null) return null;
        WifiManager.SuggestionUserApprovalStatusListener listener = update::accept;
        try {
            wifi.addSuggestionUserApprovalStatusListener(context.getMainExecutor(), listener);
            return () -> {
                try { wifi.removeSuggestionUserApprovalStatusListener(listener); }
                catch (RuntimeException unavailable) { /* The Wi-Fi service can restart. */ }
            };
        } catch (RuntimeException unavailable) {
            return null;
        }
    }

    static String description(Context context, int approval) {
        SharedPreferences prefs = context.getSharedPreferences("auth", 0);
        boolean enabled = prefs.getBoolean("enabled", false);
        int result = prefs.getInt(RESULT, -1);
        if (!enabled) {
            if (prefs.contains("campusWifiWanted") && !prefs.getBoolean("campusWifiWanted", false)
                    && result != WifiManager.STATUS_NETWORK_SUGGESTIONS_SUCCESS)
                return "移除连接建议失败，点此重试";
            return "已暂停";
        }
        if (Build.VERSION.SDK_INT < 29) return "请在 Wi-Fi 设置中为校园网开启自动重连";
        if (approval == WifiManager.STATUS_SUGGESTION_APPROVAL_REJECTED_BY_USER
                || result == WifiManager.STATUS_NETWORK_SUGGESTIONS_ERROR_APP_DISALLOWED)
            return "请在系统设置的「特殊访问权限 → Wi-Fi 控制」中允许本应用";
        if (result != WifiManager.STATUS_NETWORK_SUGGESTIONS_SUCCESS)
            return result < 0 ? "等待登记" : "未能登记（" + result + "），点此重试";
        if (approval == WifiManager.STATUS_SUGGESTION_APPROVAL_PENDING)
            return "等待批准，请在系统弹窗或 WLAN 通知中点「允许」";
        WifiManager wifi = context.getApplicationContext().getSystemService(WifiManager.class);
        if (wifi != null && !wifi.isWifiEnabled()) return "Wi-Fi 已关闭，打开后可自动连接";
        if (approval == WifiManager.STATUS_SUGGESTION_APPROVAL_APPROVED_BY_USER
                || approval == WifiManager.STATUS_SUGGESTION_APPROVAL_APPROVED_BY_CARRIER_PRIVILEGE)
            return "系统已允许自动连接校园 Wi-Fi";
        return "已登记校园 Wi-Fi，请留意系统的允许提示";
    }
}
