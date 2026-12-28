package com.saoma.probe;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.LauncherApps;
import android.content.pm.ShortcutInfo;
import android.net.Uri;
import android.os.Bundle;
import android.os.Process;
import android.os.UserHandle;
import android.util.Log;

import java.util.List;

/**
 * Verification probe for task 2.4: enumerate long-press shortcuts (full intents/extras)
 * and test real launch paths (LauncherApps.startShortcut / shortcut intent / VIEW uri).
 * Results are written to logcat with tag "SaomaProbe".
 */
public class ProbeActivity extends Activity {
    private static final String TAG = "SaomaProbe";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Intent in = getIntent();
        String cmd = in.getStringExtra("cmd");
        try {
            if ("list".equals(cmd)) {
                listShortcuts(in.getStringExtra("pkgs"));
            } else if ("start_shortcut".equals(cmd)) {
                startShortcut(in.getStringExtra("pkg"), in.getStringExtra("id"), false);
            } else if ("start_intent".equals(cmd)) {
                startShortcut(in.getStringExtra("pkg"), in.getStringExtra("id"), true);
            } else if ("uri".equals(cmd)) {
                String uri = in.getStringExtra("uri");
                Intent v = new Intent(Intent.ACTION_VIEW, Uri.parse(uri));
                v.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(v);
                Log.i(TAG, "OK|uri started " + uri);
            } else if ("explicit".equals(cmd)) {
                explicit(in.getStringExtra("action"), in.getStringExtra("comp"),
                        in.getStringExtra("extras"), in.getStringExtra("intextras"));
            } else if ("wechat_scan".equals(cmd)) {
                explicit("com.tencent.mm.ui.ShortCutDispatchAction", "com.tencent.mm/com.tencent.mm.ui.LauncherUI",
                        "LauncherUI.Shortcut.LaunchType=launch_type_scan_qrcode", null);
            } else if ("wechat_pay".equals(cmd)) {
                explicit("com.tencent.mm.ui.ShortCutDispatchAction", "com.tencent.mm/com.tencent.mm.ui.LauncherUI",
                        "LauncherUI.Shortcut.LaunchType=launch_type_offline_wallet", null);
            } else if ("up_scan".equals(cmd)) {
                explicit("android.intent.action.VIEW", "com.unionpay/com.unionpay.activity.UPActivity3DTouch",
                        "shortcur_extra={\"chName\":\"扫一扫\",\"dest\":\"/upwallet/scan\",\"icon\":0,\"select\":\"0\",\"type\":\"native\"}", null);
            } else if ("up_pay".equals(cmd)) {
                explicit("android.intent.action.VIEW", "com.unionpay/com.unionpay.activity.UPActivity3DTouch",
                        "shortcur_extra={\"chName\":\"收付款\",\"dest\":\"/up_payment/qrCode\",\"icon\":0,\"select\":\"0\",\"type\":\"native\"}", null);
            } else if ("up_ride".equals(cmd)) {
                explicit("android.intent.action.VIEW", "com.unionpay/com.unionpay.activity.UPActivity3DTouch",
                        "shortcur_extra={\"chName\":\"出行\",\"dest\":\"rnhtmlridingcode\",\"icon\":0,\"select\":\"0\",\"type\":\"rn\"}", null);
            } else {
                Log.i(TAG, "ERR|unknown cmd: " + cmd);
            }
        } catch (Throwable t) {
            Log.i(TAG, "EX|" + t.getClass().getName() + ": " + t.getMessage());
        }
        finish();
    }

    private void explicit(String action, String comp, String stringExtras, String intExtras) {
        Intent v = new Intent();
        if (action != null && !action.isEmpty()) v.setAction(action);
        if (comp != null && comp.contains("/")) {
            String[] parts = comp.split("/", 2);
            v.setComponent(ComponentName.createRelative(parts[0], parts[1]));
        }
        v.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        if (stringExtras != null) {
            for (String kv : stringExtras.split(";")) {
                int i = kv.indexOf('=');
                if (i > 0) v.putExtra(kv.substring(0, i), kv.substring(i + 1));
            }
        }
        if (intExtras != null) {
            for (String kv : intExtras.split(";")) {
                int i = kv.indexOf(':');
                if (i > 0) v.putExtra(kv.substring(0, i), Integer.parseInt(kv.substring(i + 1)));
            }
        }
        startActivity(v);
        Log.i(TAG, "OK|explicit started " + v.toString());
    }

    private ShortcutInfo find(String pkg, String id) {
        LauncherApps la = getSystemService(LauncherApps.class);
        LauncherApps.ShortcutQuery q = new LauncherApps.ShortcutQuery();
        q.setPackage(pkg);
        q.setQueryFlags(LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC
                | LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST
                | LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED);
        List<ShortcutInfo> list = la.getShortcuts(q, Process.myUserHandle());
        if (list != null) {
            for (ShortcutInfo s : list) {
                if (s.getId().equals(id)) return s;
            }
        }
        return null;
    }

    private void listShortcuts(String pkgs) {
        String[] arr = (pkgs == null || pkgs.isEmpty())
                ? new String[]{"com.tencent.mm", "com.eg.android.AlipayGphone", "com.unionpay"}
                : pkgs.split(",");
        LauncherApps la = getSystemService(LauncherApps.class);
        UserHandle user = Process.myUserHandle();
        for (String pkg : arr) {
            LauncherApps.ShortcutQuery q = new LauncherApps.ShortcutQuery();
            q.setPackage(pkg);
            q.setQueryFlags(LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC
                    | LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST
                    | LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED);
            List<ShortcutInfo> list = la.getShortcuts(q, user);
            Log.i(TAG, "LIST|" + pkg + "|count=" + (list == null ? -1 : list.size()));
            if (list == null) continue;
            for (ShortcutInfo s : list) {
                Intent si = s.getIntent();
                String uri = si == null ? "null" : si.toUri(Intent.URI_INTENT_SCHEME);
                Bundle ex = si == null ? null : si.getExtras();
                StringBuilder sb = new StringBuilder();
                if (ex != null) {
                    for (String k : ex.keySet()) {
                        Object v = ex.get(k);
                        sb.append(k).append('=').append(String.valueOf(v)).append(';');
                    }
                }
                Log.i(TAG, "SC|" + pkg + "|" + s.getId() + "|" + s.getShortLabel()
                        + "|pinned=" + s.isPinned() + "|dyn=" + s.isDynamic() + "|manifest=" + s.isDeclaredInManifest()
                        + "|" + uri + "|extras=" + sb);
            }
        }
        Log.i(TAG, "DONE|list");
    }

    private void startShortcut(String pkg, String id, boolean viaIntent) {
        ShortcutInfo s = find(pkg, id);
        if (s == null) {
            Log.i(TAG, "ERR|shortcut not found " + pkg + "/" + id);
            return;
        }
        if (viaIntent) {
            Intent si = new Intent(s.getIntent());
            si.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(si);
            Log.i(TAG, "OK|startActivity(shortcut intent) " + pkg + "/" + id);
        } else {
            LauncherApps la = getSystemService(LauncherApps.class);
            la.startShortcut(s, null, null);
            Log.i(TAG, "OK|LauncherApps.startShortcut " + pkg + "/" + id);
        }
    }
}
