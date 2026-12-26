package com.lamslab.launcher;

import java.util.Collections;
import java.util.Set;
import java.util.TreeSet;

/** Ảnh chụp (bất biến) dữ liệu OBD gửi lên UI. Java thuần. */
public final class ObdData {
    private final double[] v;
    public final Set<Integer> supported;
    public final boolean mil;
    /** -1 nếu chưa biết. */
    public final int dtcCount;
    /** Điện áp ATRV (V); NaN nếu chưa có. */
    public final double adapterVolt;
    public final double fuelLph;
    /** NaN khi tốc độ < 5 km/h. */
    public final double fuelL100;
    /** Nguồn tiêu hao: "5E" | "MAF" | "EST" (ước lượng) | null. */
    public final String fuelSrc;
    /** Bản sao riêng của snapshot này. */
    public final TripStats trip;
    /** Kết quả quét hộp điều khiển: header trả lời → PID hỗ trợ (null nếu không quét được). */
    public final java.util.Map<String, Set<Integer>> ecus;
    /** Header đang hỏi riêng hộp động cơ (vd 7E0); null = hỏi chung. */
    public final String engineHdr;
    /** Odo đọc từ cụm đồng hồ (km) trong lần gửi này; -1 = không có. */
    public final long odoKm;
    /** Trạng thái thân xe (null = không đọc được/không có). */
    public final BodyState body;
    /** Nhiệt độ trong xe (°C) từ hộp điều hoà; NaN = chưa có nguồn giải mã (2.1.62). */
    public double cabinC = Double.NaN;

    public ObdData(double[] values, Set<Integer> supported, boolean mil, int dtcCount,
                   double adapterVolt, double fuelLph, double fuelL100, TripStats trip) {
        this(values, supported, mil, dtcCount, adapterVolt, fuelLph, fuelL100, trip, null);
    }

    public ObdData(double[] values, Set<Integer> supported, boolean mil, int dtcCount,
                   double adapterVolt, double fuelLph, double fuelL100, TripStats trip, String fuelSrc) {
        this(values, supported, mil, dtcCount, adapterVolt, fuelLph, fuelL100, trip, fuelSrc, null, null);
    }

    public ObdData(double[] values, Set<Integer> supported, boolean mil, int dtcCount,
                   double adapterVolt, double fuelLph, double fuelL100, TripStats trip, String fuelSrc,
                   java.util.Map<String, Set<Integer>> ecus, String engineHdr) {
        this(values, supported, mil, dtcCount, adapterVolt, fuelLph, fuelL100, trip, fuelSrc, ecus, engineHdr, -1);
    }

    public ObdData(double[] values, Set<Integer> supported, boolean mil, int dtcCount,
                   double adapterVolt, double fuelLph, double fuelL100, TripStats trip, String fuelSrc,
                   java.util.Map<String, Set<Integer>> ecus, String engineHdr, long odoKm) {
        this(values, supported, mil, dtcCount, adapterVolt, fuelLph, fuelL100, trip, fuelSrc, ecus, engineHdr, odoKm, null);
    }

    public ObdData(double[] values, Set<Integer> supported, boolean mil, int dtcCount,
                   double adapterVolt, double fuelLph, double fuelL100, TripStats trip, String fuelSrc,
                   java.util.Map<String, Set<Integer>> ecus, String engineHdr, long odoKm, BodyState body) {
        this.body = body;
        this.odoKm = odoKm;
        this.fuelSrc = fuelSrc;
        java.util.Map<String, Set<Integer>> e = null;
        if (ecus != null) {
            e = new java.util.LinkedHashMap<String, Set<Integer>>();
            for (java.util.Map.Entry<String, Set<Integer>> x : ecus.entrySet()) e.put(x.getKey(), Collections.unmodifiableSet(new TreeSet<Integer>(x.getValue())));
            e = Collections.unmodifiableMap(e);
        }
        this.ecus = e;
        this.engineHdr = engineHdr;
        this.v = new double[256];
        for (int i = 0; i < 256; i++) this.v[i] = (values != null && i < values.length) ? values[i] : Double.NaN;
        this.supported = Collections.unmodifiableSet(supported == null ? new TreeSet<Integer>() : new TreeSet<Integer>(supported));
        this.mil = mil;
        this.dtcCount = dtcCount;
        this.adapterVolt = adapterVolt;
        this.fuelLph = fuelLph;
        this.fuelL100 = fuelL100;
        this.trip = trip == null ? new TripStats() : trip.copy();
    }

    /** NaN nếu không có. */
    public double get(int pid) { return (pid < 0 || pid > 255) ? Double.NaN : v[pid]; }

    /** 2.1.95: đặt giá trị 1 PID trong ảnh chụp này (vd mức xăng cụm đồng hồ 7C6 22B002 khi PID 0x2F thiếu/0). */
    public void set(int pid, double value) {
        if (pid >= 0 && pid <= 255) v[pid] = value;
    }

    public boolean has(int pid) { return !Double.isNaN(get(pid)); }
}
