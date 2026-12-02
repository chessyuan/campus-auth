package local.njmu.autologin;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.wifi.SupplicantState;
import android.net.wifi.WifiInfo;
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
    private static final String OFFLINE_SINCE = "campusWifiOfflineSince";
    private static final String LAST_RENEWAL = "campusWifiLastRenewal";
    private static final String LAST_SCAN = "campusWifiLastScan";
    private static final long SCAN_RETRY_MS = 30 * 60_000L;
    private static final long RECHECK_MS = 5 * 60_000L;
    private static long nextCheck;
    private static boolean lastEnabled;
    private static volatile int approvalForRecovery;
    private static Runnable stopApprovalObserver;
    private static volatile String recoveryStage = "idle";

    private static void recoveryStage(String value) {
        if (!value.equals(recoveryStage)) {
            recoveryStage = value;
            android.util.Log.i("CampusAutoJoin", value);
        }
    }

    // The suggestion belongs to the system between app runs. Reconcile the actual
    // list after upgrades, Wi-Fi resets and mode changes. Never select an AP by force.
    static synchronized void sync(Context context, boolean force) {
        if (Build.VERSION.SDK_INT < 29) return;
        SharedPreferences prefs = context.getSharedPreferences("auth", 0);
        boolean enabled = prefs.getBoolean("enabled", false);
        if (Build.VERSION.SDK_INT >= 31) {
            if (enabled && stopApprovalObserver == null) {
                Context app = context.getApplicationContext();
                stopApprovalObserver = observeApproval(app, status -> {
                    int previous = approvalForRecovery;
                    approvalForRecovery = status;
                    if (previous == status) return;
                    android.util.Log.i("CampusAutoJoin", "Suggestion approval=" + status);
                    long since = prefs.getLong(OFFLINE_SINCE, 0);
                    if (since != 0 && approved(status)
                            && WifiRecoveryWindow.remaining(System.currentTimeMillis(), since, prefs.getLong(LAST_RENEWAL, 0)) == 0)
                        AuthScheduler.trigger(app);
                });
            } else if (!enabled && stopApprovalObserver != null) {
                stopApprovalObserver.run();
                stopApprovalObserver = null;
                approvalForRecovery = WifiManager.STATUS_SUGGESTION_APPROVAL_UNKNOWN;
            }
        }
        if (!enabled) {
            clearOutage(prefs);
            if (prefs.contains(LAST_RENEWAL)) prefs.edit().remove(LAST_RENEWAL).apply();
        }
        long now = SystemClock.elapsedRealtime();
        if (!force && lastEnabled == enabled && now < nextCheck) return;
        nextCheck = now + RECHECK_MS;
        lastEnabled = enabled;
        int result;
        try {
            WifiManager wifi = context.getApplicationContext().getSystemService(WifiManager.class);
            result = wifi == null ? WifiManager.STATUS_NETWORK_SUGGESTIONS_ERROR_INTERNAL
                                  : reconcile(wifi, enabled, false);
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

    private static int reconcile(WifiManager wifi, boolean enabled, boolean renew) {
        WifiNetworkSuggestion campus = new WifiNetworkSuggestion.Builder().setSsid(SSID).build();
        List<WifiNetworkSuggestion> target = Collections.singletonList(campus);
        if (renew) {
            // Re-adding an existing suggestion leaves the vendor's disabled profile in place.
            // Removing only our suggestion lets Android build a fresh selection profile.
            int removed = wifi.removeNetworkSuggestions(target);
            if (removed != WifiManager.STATUS_NETWORK_SUGGESTIONS_SUCCESS
                    && removed != WifiManager.STATUS_NETWORK_SUGGESTIONS_ERROR_REMOVE_INVALID) return removed;
        } else if (Build.VERSION.SDK_INT >= 30 && wifi.getNetworkSuggestions().contains(campus) == enabled) {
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

    private static void clearOutage(SharedPreferences prefs) {
        if (prefs.contains(OFFLINE_SINCE)) {
            prefs.edit().remove(OFFLINE_SINCE).apply();
            recoveryStage("idle");
        }
    }

    private static boolean approved(int status) {
        return status == WifiManager.STATUS_SUGGESTION_APPROVAL_APPROVED_BY_USER
                || status == WifiManager.STATUS_SUGGESTION_APPROVAL_APPROVED_BY_CARRIER_PRIVILEGE;
    }

    static synchronized void connected(Context c) {
        clearOutage(c.getSharedPreferences("auth", 0));
    }

    static synchronized void disconnected(Context c) {
        if (Build.VERSION.SDK_INT < 29) return;
        sync(c, false);
        SharedPreferences prefs = c.getSharedPreferences("auth", 0);
        if (!prefs.getBoolean("enabled", false)) return;
        WifiManager wifi = c.getApplicationContext().getSystemService(WifiManager.class);
        if (wifi == null || !wifi.isWifiEnabled()) {
            clearOutage(prefs);
            return;
        }
        long now = System.currentTimeMillis();
        long since = prefs.getLong(OFFLINE_SINCE, 0);
        if (since <= 0 || since > now) {
            since = now;
            prefs.edit().putLong(OFFLINE_SINCE, since).apply();
            android.util.Log.i("CampusAutoJoin", "Wi-Fi disconnected; recovery window started");
        }
        long delay = WifiRecoveryWindow.remaining(now, since, prefs.getLong(LAST_RENEWAL, 0));
        if (delay > 0) {
            recoveryStage("Waiting for selection");
            AuthScheduler.scheduleWifiRecovery(c, delay);
            return;
        }
        if (prefs.getInt(RESULT, -1) != WifiManager.STATUS_NETWORK_SUGGESTIONS_SUCCESS) {
            recoveryStage("Waiting for registration");
            return;
        }
        if (Build.VERSION.SDK_INT >= 31 && !approved(approvalForRecovery)) {
            recoveryStage("Waiting for approval " + approvalForRecovery);
            return;
        }
        try {
            // A network may be associating or obtaining DHCP before ConnectivityManager sees it.
            WifiInfo info = wifi.getConnectionInfo();
            SupplicantState state = info == null ? null : info.getSupplicantState();
            if (state == SupplicantState.ASSOCIATING || state == SupplicantState.AUTHENTICATING
                    || state == SupplicantState.ASSOCIATED || state == SupplicantState.FOUR_WAY_HANDSHAKE
                    || state == SupplicantState.GROUP_HANDSHAKE || state == SupplicantState.COMPLETED) {
                recoveryStage("Waiting for association " + state);
                return;
            }
            if (delay < 0) {
                requestOfflineScan(c, wifi, prefs, now, since);
                return;
            }
            recoveryStage("Renewing offline suggestion; supplicant=" + state);
            prefs.edit().putLong(LAST_RENEWAL, now).apply();
            int result = reconcile(wifi, true, true);
            prefs.edit().putInt(RESULT, result).apply();
            if (result != WifiManager.STATUS_NETWORK_SUGGESTIONS_SUCCESS) nextCheck = 0;
            android.util.Log.i("CampusAutoJoin", "Offline renewal result=" + result);
            if (result == WifiManager.STATUS_NETWORK_SUGGESTIONS_SUCCESS)
                requestOfflineScan(c, wifi, prefs, now, since);
            AuthLog.log(c, result == WifiManager.STATUS_NETWORK_SUGGESTIONS_SUCCESS
                    ? AuthLog.TYPE_INFO : AuthLog.TYPE_ERROR,
                    result == WifiManager.STATUS_NETWORK_SUGGESTIONS_SUCCESS
                            ? "Wi-Fi 长时间未接入，已重新登记校园网连接建议" : "重新登记校园网连接建议失败（" + result + "）");
        } catch (RuntimeException unavailable) {
            nextCheck = 0; // A subsequent reconciliation restores a suggestion if removal succeeded.
            android.util.Log.w("CampusAutoJoin", "Offline renewal unavailable: " + unavailable.getClass().getSimpleName());
        }
    }

    static boolean scanAllowed(Context c) {
        return Build.VERSION.SDK_INT >= 29
                && c.checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION)
                    == android.content.pm.PackageManager.PERMISSION_GRANTED
                && c.checkSelfPermission(android.Manifest.permission.ACCESS_BACKGROUND_LOCATION)
                    == android.content.pm.PackageManager.PERMISSION_GRANTED;
    }

    private static void requestOfflineScan(Context c, WifiManager wifi, SharedPreferences prefs, long now, long since) {
        if (!scanAllowed(c)) return;
        long last = prefs.getLong(LAST_SCAN, 0);
        if (last >= since && last <= now && now - last < SCAN_RETRY_MS) return;
        prefs.edit().putLong(LAST_SCAN, now).apply();
        // Android requires location permission to initiate a scan. The app does not read its results.
        try {
            boolean accepted = wifi.startScan();
            android.util.Log.i("CampusAutoJoin", "Offline Wi-Fi scan accepted=" + accepted);
        } catch (SecurityException unavailable) {
            android.util.Log.i("CampusAutoJoin", "Offline Wi-Fi scan not permitted");
        }
    }

    // Limited to selection state. Do not include a network address, account or portal URL in dumpsys.
    static String diagnostics(Context c) {
        SharedPreferences prefs = c.getSharedPreferences("auth", 0);
        long now = System.currentTimeMillis();
        long since = prefs.getLong(OFFLINE_SINCE, 0);
        long last = prefs.getLong(LAST_RENEWAL, 0);
        return "registeredResult=" + prefs.getInt(RESULT, -1) + " approval=" + approvalForRecovery
                + " stage=" + recoveryStage + " offlineSeconds=" + (since == 0 ? -1 : (now - since) / 1000)
                + " lastRenewalSeconds=" + (last == 0 ? -1 : (now - last) / 1000)
                + " lastCheckSeconds=" + (now - prefs.getLong("lastCheckTimeMs", now)) / 1000;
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
        long since = prefs.getLong(OFFLINE_SINCE, 0);
        if (since > 0) {
            if (prefs.getLong(LAST_RENEWAL, 0) >= since) return "已尝试重新登记连接建议，等待系统选网";
            if (approval == WifiManager.STATUS_SUGGESTION_APPROVAL_APPROVED_BY_USER
                    || approval == WifiManager.STATUS_SUGGESTION_APPROVAL_APPROVED_BY_CARRIER_PRIVILEGE)
                return "连接建议已获准，正在等待系统接入校园网";
        }
        if (approval == WifiManager.STATUS_SUGGESTION_APPROVAL_APPROVED_BY_USER
                || approval == WifiManager.STATUS_SUGGESTION_APPROVAL_APPROVED_BY_CARRIER_PRIVILEGE)
            return "系统已允许自动连接校园 Wi-Fi";
        return "已登记校园 Wi-Fi，请留意系统的允许提示";
    }
}
