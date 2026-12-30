package com.demo.singletest.util;

import android.app.usage.NetworkStats;
import android.app.usage.NetworkStatsManager;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.net.ConnectivityManager;
import android.text.format.Formatter;
import android.util.Log;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class StatsUtils {

    private static final String TAG = L.TAG;

    private static final Map<String, Integer> TAG_MAP = new HashMap<>();

    static {
        TAG_MAP.put("com.gxa.service.adigostore", 0x10010001);
        TAG_MAP.put("space.syncore.cockpit.aigccreator", 0x10010002);
        TAG_MAP.put("com.gxatek.cockpit.mediax.wyymusic", 0x10010003);
        TAG_MAP.put("com.gxatek.cockpit.mediax.ximalaya", 0x10010004);
        TAG_MAP.put("com.iflytek.autofly.mediaxkid", 0x10010005);
        TAG_MAP.put("cn.gaei.appstore", 0x10010006);
        TAG_MAP.put("space.syncore.cockpit.scstore", 0x10010007);
        TAG_MAP.put("com.gxatek.cockpit.gallery", 0x10010008);
        // TAG_MAP.put("com.qiyi.video.iv", 0x10010009);
        TAG_MAP.put("com.xconnect.cariot", 0x1001000A);
        TAG_MAP.put("com.gxatek.cockpit.explore.aion", 0x1001000B);
        TAG_MAP.put("com.gaci.ivi.ids", 0x10010010);
        TAG_MAP.put("com.gxatek.cockpit.screen.projection", 0x10010012);
        TAG_MAP.put("com.tencent.karaoketv", 0x10010013);
    }


    public static void printMobileTraffic(Context context) {
        new Thread(() -> StatsUtils.printMobileTraffic(
                context.getApplicationContext(), null)).start();
    }

    /**
     * 打印本月已配置标签的移动流量大于 0 的应用。
     *
     * @param subscriberId 移动网络订阅者 ID；Android 10 及以上通常可传 null。
     *                     Android 9 的可用性取决于设备和权限。
     *                     <p>
     *                     请在后台线程调用。
     */
    public static StringBuilder printMobileTraffic(Context context, String subscriberId) {
        L.dd();
        StringBuilder builder = new StringBuilder();
        Context appContext = context.getApplicationContext();
        NetworkStatsManager manager =
                appContext.getSystemService(NetworkStatsManager.class);
        if (manager == null) {
            Log.e(TAG, "NetworkStatsManager 不可用");
            return null;
        }

        Calendar calendar = Calendar.getInstance();
        calendar.set(Calendar.DAY_OF_MONTH, 1);
        calendar.set(Calendar.HOUR_OF_DAY, 0);
        calendar.set(Calendar.MINUTE, 0);
        calendar.set(Calendar.SECOND, 0);
        calendar.set(Calendar.MILLISECOND, 0);

        long startTime = calendar.getTimeInMillis();
        long endTime = System.currentTimeMillis();

        PackageManager pm = appContext.getPackageManager();
        List<ApplicationInfo> apps = new ArrayList<>(pm.getInstalledApplications(0));
        Map<String, TrafficBytes> trafficByPackage = new HashMap<>();
        Map<Long, TrafficBytes> trafficByUidAndTag = new HashMap<>();

        for (ApplicationInfo app : apps) {
            Integer configuredTag = TAG_MAP.get(app.packageName);
            int tag = configuredTag != null ? configuredTag : NetworkStats.Bucket.TAG_NONE;
            long key = ((long) app.uid << 32) | (tag & 0xffffffffL);
            if (!trafficByUidAndTag.containsKey(key)) {
                TrafficBytes bytes = queryMobileBytes(manager, subscriberId, startTime,
                        endTime, app.uid, app.packageName, tag);
                trafficByUidAndTag.put(key, bytes);
            }
            trafficByPackage.put(app.packageName, trafficByUidAndTag.get(key));
        }

        apps.sort((a, b) -> {
            TrafficBytes aBytes = trafficByPackage.get(a.packageName);
            TrafficBytes bBytes = trafficByPackage.get(b.packageName);
            return Long.compare(bBytes == null ? -1 : bBytes.total(),
                    aBytes == null ? -1 : aBytes.total());
        });

        for (ApplicationInfo app : apps) {
            TrafficBytes traffic = trafficByPackage.get(app.packageName);
            if (traffic == null || traffic.total() <= 0) {
                continue;
            }
            String msg = "应用名=" + app.loadLabel(pm)
                    + "，包名=" + app.packageName
                    + "，UID=" + app.uid
                    + (TAG_MAP.containsKey(app.packageName) ? "，按标签统计" : "，非标签应用")
                    + "，接收=" + Formatter.formatFileSize(appContext, traffic.rxBytes)
                    + "（" + traffic.rxBytes + " bytes）"
                    + "，发送=" + Formatter.formatFileSize(appContext, traffic.txBytes)
                    + "（" + traffic.txBytes + " bytes）"
                    + "，流量=" + Formatter.formatFileSize(appContext, traffic.total())
                    + "（" + traffic.total() + " bytes）";
            builder.append(msg).append("\n");
            if (app.uid == 1000) {
                Log.d(TAG, msg);
            } else {
                Log.i(TAG, msg);
            }
        }
        return builder;
    }

    private static TrafficBytes queryMobileBytes(
            NetworkStatsManager manager,
            String subscriberId,
            long startTime,
            long endTime,
            int uid,
            String packageName,
            int tag) {
        // 将查询上界延至最大值，避免进行中的桶因尚未结束而被明细接口丢弃。
        // 最终仍由 bucketBytesInRange 按本次请求的时间范围裁剪。
        try (NetworkStats stats = manager.queryDetailsForUidTag(
                ConnectivityManager.TYPE_MOBILE,
                subscriberId,
                startTime,
                Long.MAX_VALUE,
                uid,
                tag
        )) {
            TrafficBytes totalBytes = TrafficBytes.ZERO;
            NetworkStats.Bucket bucket = new NetworkStats.Bucket();
            long now = System.currentTimeMillis();
            while (stats.hasNextBucket()) {
                if (!stats.getNextBucket(bucket)) {
                    throw new IllegalStateException("无法读取流量明细");
                }
                totalBytes = totalBytes.add(bucketBytesInRange(
                        bucket.getRxBytes(), bucket.getTxBytes(),
                        bucket.getStartTimeStamp(), bucket.getEndTimeStamp(),
                        startTime, endTime, now));
            }
            return totalBytes;
        } catch (RuntimeException e) {
            Log.e(TAG, "查询标签流量失败，uid=" + uid + ", pkg=" + packageName, e);
            return null;
        }
    }

    static TrafficBytes bucketBytesInRange(long rxBytes, long txBytes, long bucketStart, long bucketEnd,
                                           long startTime, long endTime, long now) {
        long effectiveEnd = Math.min(bucketEnd, now);
        long overlapStart = Math.max(bucketStart, startTime);
        long overlapEnd = Math.min(effectiveEnd, endTime);
        if (overlapEnd <= overlapStart) {
            return TrafficBytes.ZERO;
        }
        long duration = effectiveEnd - bucketStart;
        long overlap = overlapEnd - overlapStart;
        if (duration == overlap) {
            return new TrafficBytes(rxBytes, txBytes);
        }
        BigInteger numerator = BigInteger.valueOf(overlap);
        BigInteger denominator = BigInteger.valueOf(duration);
        long rx = BigInteger.valueOf(rxBytes).multiply(numerator).divide(denominator).longValue();
        long tx = BigInteger.valueOf(txBytes).multiply(numerator).divide(denominator).longValue();
        return new TrafficBytes(rx, tx);
    }

    static final class TrafficBytes {
        static final TrafficBytes ZERO = new TrafficBytes(0, 0);

        final long rxBytes;
        final long txBytes;

        TrafficBytes(long rxBytes, long txBytes) {
            Math.addExact(rxBytes, txBytes);
            this.rxBytes = rxBytes;
            this.txBytes = txBytes;
        }

        TrafficBytes add(TrafficBytes other) {
            return new TrafficBytes(Math.addExact(rxBytes, other.rxBytes),
                    Math.addExact(txBytes, other.txBytes));
        }

        long total() {
            return Math.addExact(rxBytes, txBytes);
        }
    }
}