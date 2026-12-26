package com.lamslab.launcher;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 2.2.5 (T06 lượt 2 & lượt 3): Theo dõi đồ ở ghế sau (cặp sách) + hành khách ghế trước
 * + học vị trí 2 trường (bán kính 120 m, ≥2 lần) + nhận biết chuyến đưa sáng / đón chiều / đi thẳng làm.
 * Java thuần, không phụ thuộc Android. KHÔNG dùng dây an toàn ghế sau.
 */
public final class SchoolRun {
    public static final String EVENT_FORGOT_BAG = "forgotBag";
    public static final String EVENT_REAR_ITEMS_OFF = "rearItemsOff";
    public static final String EVENT_STOP1_DROP = "stop1Drop";
    public static final String EVENT_STOP_FINAL = "stopFinal";
    public static final String EVENT_PAUSE_MEDIA = "pauseMedia";
    /** Lượt 3: đón chiều tại trường (chào đúng bé / cả 2 bé). */
    public static final String EVENT_PICKUP_BIG = "pickupBig";
    public static final String EVENT_PICKUP_SMALL = "pickupSmall";
    public static final String EVENT_PICKUP_BOTH = "pickupBoth";
    /** Lượt 3: sáng chạy thẳng tới chỗ làm (không cửa sau/phụ, không dừng trường) ⇒ ghi nhận học 1 người. */
    public static final String EVENT_MORNING_ALONE = "morningAlone";

    public static final int SCHOOL_NONE = 0;
    public static final int SCHOOL_BIG = 1;    // Trường bé lớn (dừng 1)
    public static final int SCHOOL_SMALL = 2;  // Trường bé nhỏ (dừng cuối)

    public static final int DEFAULT_AM_START = 6 * 60;       // 06:00
    public static final int DEFAULT_AM_END = 8 * 60 + 30;    // 08:30
    public static final int DEFAULT_PM_START = 15 * 60;      // 15:00
    public static final int DEFAULT_PM_END = 17 * 60;        // 17:00

    /** Bán kính nhận diện cổng trường (m) để tách rõ hai trường gần nhau. */
    public static final double SCHOOL_RADIUS_M = 120.0;
    public static final int SCHOOL_CONFIRM_HITS = 2;
    public static final double STOP_SPEED_KMH = 1.0;
    public static final double ROLL_SPEED_KMH = 3.0;
    public static final double DRIVE_START_KMH = 5.0;
    public static final long FINAL_STOP_PARK_MS = 120_000L;  // > 2 phút

    /**
     * Lưu và tự học vị trí GPS của 2 trường ("Trường bé lớn", "Trường bé nhỏ").
     * Gộp các lần trong bán kính 120 m; cần ≥ 2 lần mới chắc (hoặc đặt tay trong Cài đặt).
     */
    public static final class SchoolPlaces {
        public static final class Slot {
            public double lat = Double.NaN;
            public double lng = Double.NaN;
            public int hits = 0;
            public boolean manual = false;

            public boolean hasCoords() {
                return validLatLng(lat, lng);
            }

            public boolean isConfirmed() {
                return hasCoords() && (manual || hits >= SCHOOL_CONFIRM_HITS);
            }

            public void clear() {
                lat = Double.NaN;
                lng = Double.NaN;
                hits = 0;
                manual = false;
            }
        }

        private final Slot big = new Slot();
        private final Slot small = new Slot();

        public Slot slot(int which) {
            return which == SCHOOL_BIG ? big : which == SCHOOL_SMALL ? small : null;
        }

        public boolean isConfirmed(int which) {
            Slot s = slot(which);
            return s != null && s.isConfirmed();
        }

        public boolean hasAnyConfirmed() {
            return big.isConfirmed() || small.isConfirmed();
        }

        /** Ghi nhận 1 lần dừng thả bé sáng: gộp trong 120 m, ≥ 2 lần ⇒ chắc. Trả true nếu trạng thái thay đổi. */
        public boolean recordDrop(int which, double lat, double lng) {
            Slot s = slot(which);
            if (s == null || !validLatLng(lat, lng)) return false;
            if (s.manual) return false;
            if (!s.hasCoords()) {
                s.lat = lat;
                s.lng = lng;
                s.hits = 1;
                return true;
            }
            double d = haversineMeters(s.lat, s.lng, lat, lng);
            if (d <= SCHOOL_RADIUS_M) {
                int n = s.hits + 1;
                s.lat = (s.lat * s.hits + lat) / n;
                s.lng = (s.lng * s.hits + lng) / n;
                s.hits = n;
                return true;
            }
            if (!s.isConfirmed()) {
                // Chưa chắc mà lệch > 120 m ⇒ đổi sang ứng viên mới nhất
                s.lat = lat;
                s.lng = lng;
                s.hits = 1;
                return true;
            }
            return false;
        }

        /** 2.3.4: ghi nhận 1 lần ĐÓN bé chiều tại trường – cùng ngưỡng gộp/xác nhận như recordDrop. */
        public boolean recordPickup(int which, double lat, double lng) {
            return recordDrop(which, lat, lng);
        }

        /** Đặt tay vị trí trường trong Cài đặt (coi như đã chắc ngay). */
        public boolean setManual(int which, double lat, double lng) {
            Slot s = slot(which);
            if (s == null || !validLatLng(lat, lng)) return false;
            s.lat = lat;
            s.lng = lng;
            s.hits = Math.max(s.hits, SCHOOL_CONFIRM_HITS);
            s.manual = true;
            return true;
        }

        /** Xoá vị trí trường trong Cài đặt. */
        public void clear(int which) {
            Slot s = slot(which);
            if (s != null) s.clear();
        }

        /** Kiểm tra (lat, lng) có nằm trong 120 m của trường đã học chắc không (ưu tiên trường gần hơn). */
        public int nearSchool(double lat, double lng) {
            if (!validLatLng(lat, lng)) return SCHOOL_NONE;
            double dBig = big.isConfirmed() ? haversineMeters(big.lat, big.lng, lat, lng) : Double.POSITIVE_INFINITY;
            double dSmall = small.isConfirmed() ? haversineMeters(small.lat, small.lng, lat, lng) : Double.POSITIVE_INFINITY;
            boolean inBig = dBig <= SCHOOL_RADIUS_M;
            boolean inSmall = dSmall <= SCHOOL_RADIUS_M;
            if (inBig && inSmall) return dBig <= dSmall ? SCHOOL_BIG : SCHOOL_SMALL;
            if (inBig) return SCHOOL_BIG;
            if (inSmall) return SCHOOL_SMALL;
            return SCHOOL_NONE;
        }

        public String statusVi(int which) {
            Slot s = slot(which);
            if (s == null || !s.hasCoords()) return "Chưa học";
            String coord = String.format(Locale.US, "%.5f, %.5f", s.lat, s.lng);
            if (s.manual) return "Đã lưu tay · " + coord;
            if (s.isConfirmed()) return "Đã học (" + s.hits + " lần) · " + coord;
            return "Đang học (" + s.hits + "/" + SCHOOL_CONFIRM_HITS + " lần) · " + coord;
        }

        public String serialize() {
            return slotToStr(big) + ";" + slotToStr(small);
        }

        public static SchoolPlaces deserialize(String raw) {
            SchoolPlaces sp = new SchoolPlaces();
            if (raw == null || raw.trim().length() == 0) return sp;
            String[] parts = raw.split(";");
            if (parts.length >= 1) parseSlot(parts[0], sp.big);
            if (parts.length >= 2) parseSlot(parts[1], sp.small);
            return sp;
        }

        private static String slotToStr(Slot s) {
            if (!s.hasCoords()) return "";
            return String.format(Locale.US, "%.6f,%.6f,%d,%d", s.lat, s.lng, s.hits, s.manual ? 1 : 0);
        }

        private static void parseSlot(String s, Slot out) {
            if (s == null || s.trim().length() == 0) return;
            String[] p = s.split(",");
            if (p.length < 3) return;
            try {
                double la = Double.parseDouble(p[0]);
                double ln = Double.parseDouble(p[1]);
                int h = Integer.parseInt(p[2]);
                boolean man = p.length >= 4 && "1".equals(p[3].trim());
                if (validLatLng(la, ln)) {
                    out.lat = la; out.lng = ln; out.hits = Math.max(0, h); out.manual = man;
                }
            } catch (Exception ignored) { }
        }
    }

    public static boolean validLatLng(double lat, double lng) {
        return !Double.isNaN(lat) && !Double.isNaN(lng)
                && !Double.isInfinite(lat) && !Double.isInfinite(lng)
                && Math.abs(lat) <= 90.0 && Math.abs(lng) <= 180.0
                && (Math.abs(lat) > 0.001 || Math.abs(lng) > 0.001);
    }

    public static double haversineMeters(double lat1, double lon1, double lat2, double lon2) {
        double r = 6371000.0;
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dLat / 2.0) * Math.sin(dLat / 2.0)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLon / 2.0) * Math.sin(dLon / 2.0);
        return 2.0 * r * Math.atan2(Math.sqrt(a), Math.sqrt(Math.max(0.0, 1.0 - a)));
    }

    private int amStartMin = DEFAULT_AM_START;
    private int amEndMin = DEFAULT_AM_END;
    private int pmStartMin = DEFAULT_PM_START;
    private int pmEndMin = DEFAULT_PM_END;
    private SchoolPlaces places = new SchoolPlaces();

    private boolean initialized;
    private boolean seenData;
    private boolean prevRL, prevRR, prevFR, prevIgnOn;
    private boolean rlOpened, rrOpened, frOpened;

    private int rearItems;
    private int rearItemsLeft;
    private int rearItemsRight;
    private boolean passSensorNow;
    private boolean frontPassByDoor;
    private boolean frontPassenger;

    private boolean inTrip;
    private boolean schoolMorning;
    private boolean schoolAfternoon;
    private boolean morningAloneCandidate;
    private boolean morningAloneFired;
    private boolean stoppedAtAnySchoolThisTrip;
    private boolean partyHasKidsHint;

    // Trạng thái tại 1 điểm dừng giữa chuyến
    private boolean stopFrOpened;
    private boolean stopRearOpened;
    private boolean stopForgotBagFired;
    private boolean stopPauseMediaFired;
    private boolean stop1Fired;
    private boolean stopFinalFired;
    private long finalStopEmptySince;
    private double stop1Lat = Double.NaN, stop1Lng = Double.NaN;
    private double stopFinalLat = Double.NaN, stopFinalLng = Double.NaN;

    // Lượt 3: đón chiều tại trường
    private boolean pickedBig;
    private boolean pickedSmall;
    private boolean pickupGreetedBig;
    private boolean pickupGreetedSmall;
    private boolean pickupGreetedBoth;
    private boolean placesDirty;

    private boolean ignOffWarnFired;
    private boolean waitingPostOffRear;

    public SchoolPlaces places() { return places; }

    public void setPlaces(SchoolPlaces p) {
        this.places = p == null ? new SchoolPlaces() : p;
    }

    public boolean consumePlacesDirty() {
        boolean d = placesDirty;
        placesDirty = false;
        return d;
    }

    public void setWindows(int amStart, int amEnd, int pmStart, int pmEnd) {
        this.amStartMin = amStart;
        this.amEndMin = amEnd;
        this.pmStartMin = pmStart;
        this.pmEndMin = pmEnd;
    }

    public boolean isMorningWindow(boolean weekday, int minuteOfDay) {
        return weekday && minuteOfDay >= amStartMin && minuteOfDay <= amEndMin;
    }

    public boolean isAfternoonWindow(boolean weekday, int minuteOfDay) {
        return weekday && minuteOfDay >= pmStartMin && minuteOfDay <= pmEndMin;
    }

    public boolean isSchoolWindow(boolean weekday, int minuteOfDay) {
        return isMorningWindow(weekday, minuteOfDay) || isAfternoonWindow(weekday, minuteOfDay);
    }

    public void setPartyHasKids(boolean hasKids) {
        this.partyHasKidsHint = hasKids;
    }

    public void reset() {
        initialized = false;
        seenData = false;
        prevRL = prevRR = prevFR = prevIgnOn = false;
        rlOpened = rrOpened = frOpened = false;
        rearItems = 0;
        rearItemsLeft = 0;
        rearItemsRight = 0;
        passSensorNow = false;
        frontPassByDoor = false;
        frontPassenger = false;
        inTrip = false;
        schoolMorning = false;
        schoolAfternoon = false;
        morningAloneCandidate = false;
        morningAloneFired = false;
        stoppedAtAnySchoolThisTrip = false;
        partyHasKidsHint = false;
        stopFrOpened = false;
        stopRearOpened = false;
        stopForgotBagFired = false;
        stopPauseMediaFired = false;
        stop1Fired = false;
        stopFinalFired = false;
        finalStopEmptySince = 0L;
        stop1Lat = stop1Lng = Double.NaN;
        stopFinalLat = stopFinalLng = Double.NaN;
        pickedBig = pickedSmall = false;
        pickupGreetedBig = pickupGreetedSmall = pickupGreetedBoth = false;
        ignOffWarnFired = false;
        waitingPostOffRear = false;
    }

    /** Overload giữ tương thích ngược (không có GPS). */
    public List<String> update(boolean doorRL, boolean doorRR, boolean doorFR, boolean passOccupied,
                               double speedKmh, boolean ignOn, long nowMs, boolean weekday, int minuteOfDay) {
        return update(doorRL, doorRR, doorFR, passOccupied, speedKmh, ignOn, nowMs, weekday, minuteOfDay, Double.NaN, Double.NaN);
    }

    /**
     * Cập nhật 1 mẫu thân xe + tốc độ + khoá điện + thời gian + vị trí GPS.
     * @return danh sách sự kiện phát sinh trong tick này (rỗng nếu không có).
     */
    public List<String> update(boolean doorRL, boolean doorRR, boolean doorFR, boolean passOccupied,
                               double speedKmh, boolean ignOn, long nowMs, boolean weekday, int minuteOfDay,
                               double lat, double lng) {
        List<String> events = new ArrayList<String>(3);
        seenData = true;
        passSensorNow = passOccupied;

        if (!initialized) {
            initialized = true;
            prevRL = doorRL;
            prevRR = doorRR;
            prevFR = doorFR;
            prevIgnOn = ignOn;
            if (doorRL) rlOpened = true;
            if (doorRR) rrOpened = true;
            if (doorFR) frOpened = true;
            if (passOccupied) frontPassenger = true;
            return events;
        }

        boolean rlJustOpened = doorRL && !prevRL;
        boolean rrJustOpened = doorRR && !prevRR;
        boolean frJustOpened = doorFR && !prevFR;
        if (rlJustOpened) rlOpened = true;
        if (rrJustOpened) rrOpened = true;
        if (frJustOpened) frOpened = true;

        boolean rlClosed = prevRL && !doorRL && rlOpened;
        boolean rrClosed = prevRR && !doorRR && rrOpened;
        boolean frClosed = prevFR && !doorFR && frOpened;
        if (rlClosed) rlOpened = false;
        if (rrClosed) rrOpened = false;
        if (frClosed) frOpened = false;

        boolean speedValid = !Double.isNaN(speedKmh) && !Double.isInfinite(speedKmh) && speedKmh >= 0.0;
        boolean stopped = speedValid && speedKmh <= STOP_SPEED_KMH;
        boolean rolling = speedValid && speedKmh > ROLL_SPEED_KMH;
        boolean moving = speedValid && speedKmh >= DRIVE_START_KMH;

        int nearSchoolNow = places.nearSchool(lat, lng);
        boolean inPmWin = isAfternoonWindow(weekday, minuteOfDay);

        if (passOccupied) frontPassenger = true;

        if (!ignOn) {
            // Tắt khoá
            if (prevIgnOn && rearItems > 0 && !ignOffWarnFired) {
                ignOffWarnFired = true;
                waitingPostOffRear = true;
                events.add(EVENT_REAR_ITEMS_OFF);
            }
            // Sáng đi thẳng tới chỗ làm (không dừng trường, không cửa sau/phụ) ⇒ báo học 1 người
            if (prevIgnOn && inTrip && morningAloneCandidate && !stoppedAtAnySchoolThisTrip && !morningAloneFired) {
                morningAloneFired = true;
                events.add(EVENT_MORNING_ALONE);
            }
            // Mở cửa sau sau khi tắt khoá ⇒ đã kiểm tra / lấy hết đồ
            if ((rlJustOpened || rrJustOpened || rlClosed || rrClosed) && (waitingPostOffRear || (inTrip && rearItems > 0))) {
                clearRearItems();
                rlOpened = false;
                rrOpened = false;
                waitingPostOffRear = false;
                ignOffWarnFired = false;
                inTrip = false;
            } else if (!inTrip && !waitingPostOffRear) {
                if (rlClosed) addRearItem(true);
                if (rrClosed) addRearItem(false);
                if (frClosed) { frontPassByDoor = true; frontPassenger = true; }
            }
        } else {
            if (!prevIgnOn) {
                waitingPostOffRear = false;
                ignOffWarnFired = false;
                if (inTrip && rearItems == 0) {
                    resetTripFlags();
                }
            }

            if (!inTrip) {
                if (stopped) {
                    if (rlClosed) addRearItem(true);
                    if (rrClosed) addRearItem(false);
                    if (frClosed) { frontPassByDoor = true; frontPassenger = true; }
                    // Nếu đang đỗ ngay tại trường trong khung giờ chiều ⇒ đón bé ngay khi mở→đóng cửa
                    if (inPmWin && nearSchoolNow != SCHOOL_NONE && (rlClosed || rrClosed || frClosed)) {
                        handleAfternoonSchoolPickup(nearSchoolNow, rlClosed, rrClosed, frClosed, passOccupied, events);
                    }
                }
                if (moving) {
                    inTrip = true;
                    boolean hasFront = passOccupied || frontPassByDoor || frontPassenger;
                    frontPassenger = hasFront;
                    boolean hasInitItems = rearItems > 0;
                    boolean inAmWin = isMorningWindow(weekday, minuteOfDay);
                    schoolMorning = inAmWin && ((hasInitItems && hasFront) || (partyHasKidsHint && hasFront));
                    if (!schoolAfternoon) {
                        schoolAfternoon = inPmWin && ((hasInitItems && hasFront) || (partyHasKidsHint && hasFront));
                    }
                    // Sáng trong khung giờ nhưng không có cửa sau, không có cửa phụ/ghế phụ ⇒ đi thẳng chỗ làm (mẹ đưa bé)
                    morningAloneCandidate = inAmWin && !hasInitItems && !hasFront && !partyHasKidsHint;
                    morningAloneFired = false;
                    stoppedAtAnySchoolThisTrip = false;
                    stopFrOpened = false;
                    stopRearOpened = false;
                    stopForgotBagFired = false;
                    stopPauseMediaFired = false;
                    stop1Fired = false;
                    stopFinalFired = false;
                    finalStopEmptySince = 0L;
                    stop1Lat = stop1Lng = Double.NaN;
                    stopFinalLat = stopFinalLng = Double.NaN;
                }
            } else {
                // Đang trong chuyến
                if (stopped) {
                    if (nearSchoolNow != SCHOOL_NONE) stoppedAtAnySchoolThisTrip = true;

                    // Lượt 3 – ĐÓN CHIỀU theo vị trí trường (15:00–17:00, trong 120 m của trường đã học)
                    boolean isPmPickupStop = inPmWin && nearSchoolNow != SCHOOL_NONE;
                    if (isPmPickupStop) {
                        // Tại trường buổi chiều: cửa sau mở→đóng = bỏ cặp vào xe (rearItems++), KHÔNG trừ!
                        if (rlClosed) addRearItem(true);
                        if (rrClosed) addRearItem(false);
                        if (frClosed || passOccupied) frontPassenger = true;
                        if (rlClosed || rrClosed || frClosed) {
                            handleAfternoonSchoolPickup(nearSchoolNow, rlClosed, rrClosed, frClosed, passOccupied, events);
                        }
                    } else {
                        // Điểm dừng bình thường / thả bé sáng / về tới nhà chiều:
                        if (rlClosed) {
                            removeRearItem(true);
                            stopRearOpened = true;
                        }
                        if (rrClosed) {
                            removeRearItem(false);
                            stopRearOpened = true;
                        }
                        if (frJustOpened) {
                            stopFrOpened = true;
                            stopForgotBagFired = false;
                            finalStopEmptySince = 0L;
                            if (schoolMorning && validLatLng(lat, lng)) {
                                if (!stop1Fired) { stop1Lat = lat; stop1Lng = lng; }
                                else { stopFinalLat = lat; stopFinalLng = lng; }
                            }
                            if (isSchoolTrip() && !stopPauseMediaFired) {
                                stopPauseMediaFired = true;
                                events.add(EVENT_PAUSE_MEDIA);
                            }
                        }
                        // Điểm dừng cuối (chuyến đi học sáng):
                        // Nếu đã học vị trí trường 2 ⇒ yêu cầu đúng bán kính 120 m (khi có GPS); chưa học ⇒ dùng luật cửa/ghế phụ như lượt 2
                        boolean allowFinalByLoc = !places.isConfirmed(SCHOOL_SMALL) || !validLatLng(lat, lng) || nearSchoolNow == SCHOOL_SMALL;
                        if (schoolMorning && stopFrOpened && !doorFR && !passOccupied && !stopFinalFired && allowFinalByLoc) {
                            if (finalStopEmptySince == 0L) {
                                finalStopEmptySince = nowMs;
                            } else if (nowMs >= finalStopEmptySince
                                    && (nowMs - finalStopEmptySince) >= FINAL_STOP_PARK_MS) {
                                stopFinalFired = true;
                                frontPassenger = false;
                                double learnLat = validLatLng(stopFinalLat, stopFinalLng) ? stopFinalLat : lat;
                                double learnLng = validLatLng(stopFinalLat, stopFinalLng) ? stopFinalLng : lng;
                                if (places.recordDrop(SCHOOL_SMALL, learnLat, learnLng)) placesDirty = true;
                                events.add(EVENT_STOP_FINAL);
                            }
                        } else if (passOccupied || doorFR) {
                            finalStopEmptySince = 0L;
                        }
                    }
                }

                // Xe bắt đầu chạy sau điểm dừng (> 3 km/h) khi cửa phụ đã đóng
                if (rolling && stopFrOpened && !doorFR) {
                    finalStopEmptySince = 0L;
                    if (isSchoolTrip() && !stopRearOpened && rearItems > 0 && !stopForgotBagFired) {
                        stopForgotBagFired = true;
                        events.add(EVENT_FORGOT_BAG);
                    }
                    // Điểm dừng 1 (chuyến đi học sáng): nếu đã học vị trí trường 1 ⇒ ưu tiên khớp 120 m khi có GPS
                    boolean stillHasFront = passOccupied || (rearItems > 0 && stopRearOpened);
                    boolean allowStop1ByLoc = !places.isConfirmed(SCHOOL_BIG) || !validLatLng(stop1Lat, stop1Lng)
                            || places.nearSchool(stop1Lat, stop1Lng) == SCHOOL_BIG;
                    if (schoolMorning && !stop1Fired && stillHasFront && allowStop1ByLoc) {
                        stop1Fired = true;
                        if (places.recordDrop(SCHOOL_BIG, stop1Lat, stop1Lng)) placesDirty = true;
                        events.add(EVENT_STOP1_DROP);
                    }
                    if (moving) {
                        stopFrOpened = false;
                        stopRearOpened = false;
                        stopForgotBagFired = false;
                        stopPauseMediaFired = false;
                        if (!passOccupied && rearItems == 0) {
                            frontPassenger = false;
                        }
                    }
                } else if (moving) {
                    finalStopEmptySince = 0L;
                    stopRearOpened = false;
                    stopPauseMediaFired = false;
                }
            }
        }

        prevRL = doorRL;
        prevRR = doorRR;
        prevFR = doorFR;
        prevIgnOn = ignOn;
        return events;
    }

    // ===================== 2.3.4 (T02): nhật ký cửa + phân loại điểm dừng =====================
    public static final String STOP_KIND_DROP = "drop";
    public static final String STOP_KIND_PICKUP = "pickup";
    public static final String STOP_KIND_IGNORED = "ignored";
    public static final long STOP_MIN_MS = 20_000L;
    public static final long DOOR_COALESCE_MS = 1000L;
    public static final long TRIP_RESET_OFF_MS = 10L * 60_000L;

    /** Kết quả phân loại 1 điểm dừng (đứng yên ≥20 s) – tính khi xe chạy lại. */
    public static final class StopResult {
        public String kind = STOP_KIND_IGNORED;
        public int school = SCHOOL_NONE;
        public int kids = 0;
        public long durMs;
        public double lat = Double.NaN, lng = Double.NaN;
        public String toJson() {
            StringBuilder sb = new StringBuilder("{\"kind\":\"").append(kind).append("\",\"school\":").append(school)
                    .append(",\"kids\":").append(kids).append(",\"dur\":").append(durMs / 1000L);
            appendLatLng(sb, lat, lng);
            return sb.append('}').toString();
        }
    }

    static void appendLatLng(StringBuilder sb, double lat, double lng) {
        if (validLatLng(lat, lng)) sb.append(String.format(Locale.US, ",\"lat\":%.6f,\"lng\":%.6f", lat, lng));
    }

    // --- nhật ký cửa: mỗi lần FL/FR/RL/RR/cốp hoặc ghế phụ đổi; gộp thay đổi trong 1 s ---
    private boolean doorInit;
    private boolean dFL, dFR, dRL, dRR, dTR, dPass;
    private long doorLastEmit;

    /**
     * Trả về danh sách JSON event "door": {door:FL|FR|RL|RR|TR|PASS, open, passOcc, kmh, lat, lng}.
     * Thay đổi trong vòng 1 s kể từ lần phát trước được gộp, phát ở lần gọi sau khi hết 1 s.
     * Lần gọi đầu chỉ ghi nhớ trạng thái (không phát).
     */
    public List<String> doorLog(boolean fl, boolean fr, boolean rl, boolean rr, boolean trunk, boolean passOcc,
                                double kmh, long nowMs, double lat, double lng) {
        List<String> out = new ArrayList<String>(2);
        if (!doorInit) {
            doorInit = true;
            dFL = fl; dFR = fr; dRL = rl; dRR = rr; dTR = trunk; dPass = passOcc;
            doorLastEmit = nowMs - DOOR_COALESCE_MS;
            return out;
        }
        if (fl == dFL && fr == dFR && rl == dRL && rr == dRR && trunk == dTR && passOcc == dPass) return out;
        if (nowMs - doorLastEmit < DOOR_COALESCE_MS) return out;
        if (fl != dFL) out.add(doorJson("FL", fl, passOcc, kmh, lat, lng));
        if (fr != dFR) out.add(doorJson("FR", fr, passOcc, kmh, lat, lng));
        if (rl != dRL) out.add(doorJson("RL", rl, passOcc, kmh, lat, lng));
        if (rr != dRR) out.add(doorJson("RR", rr, passOcc, kmh, lat, lng));
        if (trunk != dTR) out.add(doorJson("TR", trunk, passOcc, kmh, lat, lng));
        if (passOcc != dPass) out.add(doorJson("PASS", passOcc, passOcc, kmh, lat, lng));
        dFL = fl; dFR = fr; dRL = rl; dRR = rr; dTR = trunk; dPass = passOcc;
        doorLastEmit = nowMs;
        return out;
    }

    private static String doorJson(String door, boolean open, boolean passOcc, double kmh, double lat, double lng) {
        StringBuilder sb = new StringBuilder();
        sb.append("{\"door\":\"").append(door).append("\",\"open\":").append(open)
                .append(",\"passOcc\":").append(passOcc);
        if (!Double.isNaN(kmh) && !Double.isInfinite(kmh)) sb.append(String.format(Locale.US, ",\"kmh\":%.0f", kmh));
        appendLatLng(sb, lat, lng);
        return sb.append('}').toString();
    }

    // --- phân loại điểm dừng ---
    private boolean spStopped;
    private long spStopSince;
    private boolean spFlOpen, spFrOpenSeen, spFrCycles0, spRearOpened, spPassStart, spPrevFr;
    private int spFrCycles;
    private double spLat = Double.NaN, spLng = Double.NaN;
    private int spDropIdx, spPickIdx;
    private int spWindow;           // 0 ngoài khung, 1 sáng, 2 chiều
    private long spOffSince;
    private boolean spPrevIgn = true;
    private int kidsDroppedTotal, kidsPickedTotal;
    private StopResult lastStop;

    public int kidsDropped() { return kidsDroppedTotal; }
    public int kidsPicked() { return kidsPickedTotal; }
    public StopResult lastStop() { return lastStop; }

    /**
     * Theo dõi điểm dừng giữa chuyến. Gọi mỗi tick cùng với update(). Trả StopResult khi xe chạy lại sau điểm dừng
     * ≥20 s (kind drop/pickup/ignored); null nếu chưa có gì mới.
     * Luật: SÁNG – FR mở→đóng + ghế phụ có người→trống, HOẶC cửa sau mở rồi FR mở ⇒ ĐƯA (trường theo vị trí ≤120 m,
     * không có thì theo thứ tự: lần 1 = BIG, lần 2 = SMALL, lần 3+ bỏ). CHIỀU – FR mở→đóng + ghế phụ trống→có người ⇒ ĐÓN.
     * Chỉ FL mở / không cửa nào / ngoài khung giờ ⇒ bỏ qua, không học.
     */
    public StopResult stopUpdate(boolean fl, boolean fr, boolean rl, boolean rr, boolean passOcc, double speedKmh,
                                 boolean ignOn, long nowMs, boolean weekday, int minuteOfDay, double lat, double lng) {
        int win = isMorningWindow(weekday, minuteOfDay) ? 1 : isAfternoonWindow(weekday, minuteOfDay) ? 2 : 0;
        if (win != spWindow) { spWindow = win; spDropIdx = 0; spPickIdx = 0; }
        if (!ignOn) {
            if (spPrevIgn) spOffSince = nowMs;
            spPrevIgn = false;
            spStopped = false;
            return null;
        }
        if (!spPrevIgn) {
            if (spOffSince > 0 && nowMs - spOffSince >= TRIP_RESET_OFF_MS) { spDropIdx = 0; spPickIdx = 0; }
            spPrevIgn = true;
        }
        boolean speedValid = !Double.isNaN(speedKmh) && !Double.isInfinite(speedKmh) && speedKmh >= 0.0;
        boolean still = speedValid && speedKmh <= STOP_SPEED_KMH;
        if (still && !spStopped) {
            spStopped = true;
            spStopSince = nowMs;
            spFlOpen = false; spFrOpenSeen = false; spRearOpened = false; spFrCycles = 0;
            spPassStart = passOcc; spPrevFr = fr;
            spLat = lat; spLng = lng;
        }
        if (spStopped) {
            if (fl) spFlOpen = true;
            if (fr && !spPrevFr) spFrOpenSeen = true;
            if (!fr && spPrevFr && spFrOpenSeen) spFrCycles++;
            if (rl || rr) spRearOpened = true;
            spPrevFr = fr;
            if (validLatLng(lat, lng)) { spLat = lat; spLng = lng; }
        }
        if (spStopped && speedValid && speedKmh > ROLL_SPEED_KMH && !fr) {
            spStopped = false;
            long dur = nowMs - spStopSince;
            if (dur < STOP_MIN_MS) return null;
            return classifyStop(passOcc, dur, win);
        }
        return null;
    }

    private StopResult classifyStop(boolean passEnd, long dur, int win) {
        StopResult r = new StopResult();
        r.durMs = dur; r.lat = spLat; r.lng = spLng;
        boolean frCycle = spFrCycles > 0;
        int kids = Math.max(1, spFrCycles);
        boolean drop = false, pickup = false;
        if (win == 1) {
            drop = (frCycle && spPassStart && !passEnd) || (spRearOpened && spFrOpenSeen);
        } else if (win == 2) {
            pickup = frCycle && !spPassStart && passEnd;
        }
        if (drop) {
            int near = places.nearSchool(spLat, spLng);
            int which = near != SCHOOL_NONE ? near : (spDropIdx == 0 ? SCHOOL_BIG : spDropIdx == 1 ? SCHOOL_SMALL : SCHOOL_NONE);
            spDropIdx++;
            if (which == SCHOOL_NONE) return markIgnored(r);
            r.kind = STOP_KIND_DROP; r.school = which; r.kids = kids;
            kidsDroppedTotal += kids;
            if (places.recordDrop(which, spLat, spLng)) placesDirty = true;
        } else if (pickup) {
            int near = places.nearSchool(spLat, spLng);
            int which = near;
            if (which == SCHOOL_NONE) {
                // Chưa học / không gần trường đã chắc: ưu tiên slot chưa chắc (bé nhỏ trước – thường đón chiều)
                if (!places.isConfirmed(SCHOOL_SMALL)) which = SCHOOL_SMALL;
                else if (!places.isConfirmed(SCHOOL_BIG)) which = SCHOOL_BIG;
            }
            spPickIdx++;
            if (which == SCHOOL_NONE) return markIgnored(r);
            r.kind = STOP_KIND_PICKUP; r.school = which; r.kids = kids;
            kidsPickedTotal += kids;
            if (places.recordPickup(which, spLat, spLng)) placesDirty = true;
        } else {
            return markIgnored(r);
        }
        lastStop = r;
        return r;
    }

    private StopResult markIgnored(StopResult r) {
        r.kind = STOP_KIND_IGNORED; r.school = SCHOOL_NONE; r.kids = 0;
        lastStop = r;
        return r;
    }

    private void handleAfternoonSchoolPickup(int whichSchool, boolean rlClosed, boolean rrClosed,
                                             boolean frClosed, boolean passOcc, List<String> events) {
        schoolAfternoon = true;
        if (frClosed || passOcc) frontPassenger = true;
        if (whichSchool == SCHOOL_BIG) pickedBig = true;
        else if (whichSchool == SCHOOL_SMALL) pickedSmall = true;

        if (pickedBig && pickedSmall) {
            if (!pickupGreetedBoth) {
                pickupGreetedBoth = true;
                events.add(EVENT_PICKUP_BOTH);
            }
        } else if (whichSchool == SCHOOL_BIG && !pickupGreetedBig) {
            pickupGreetedBig = true;
            events.add(EVENT_PICKUP_BIG);
        } else if (whichSchool == SCHOOL_SMALL && !pickupGreetedSmall) {
            pickupGreetedSmall = true;
            events.add(EVENT_PICKUP_SMALL);
        }
    }

    private void addRearItem(boolean left) {
        rearItems++;
        if (left) rearItemsLeft++;
        else rearItemsRight++;
    }

    private void removeRearItem(boolean left) {
        if (rearItems > 0) rearItems--;
        if (left && rearItemsLeft > 0) rearItemsLeft--;
        else if (!left && rearItemsRight > 0) rearItemsRight--;
        else if (rearItemsLeft > 0) rearItemsLeft--;
        else if (rearItemsRight > 0) rearItemsRight--;
    }

    private void clearRearItems() {
        rearItems = 0;
        rearItemsLeft = 0;
        rearItemsRight = 0;
    }

    private void resetTripFlags() {
        inTrip = false;
        schoolMorning = false;
        schoolAfternoon = false;
        morningAloneCandidate = false;
        morningAloneFired = false;
        stoppedAtAnySchoolThisTrip = false;
        stopFrOpened = false;
        stopRearOpened = false;
        stopForgotBagFired = false;
        stopPauseMediaFired = false;
        stop1Fired = false;
        stopFinalFired = false;
        finalStopEmptySince = 0L;
        stop1Lat = stop1Lng = Double.NaN;
        stopFinalLat = stopFinalLng = Double.NaN;
        pickedBig = pickedSmall = false;
        pickupGreetedBig = pickupGreetedSmall = pickupGreetedBoth = false;
        frontPassByDoor = false;
        frontPassenger = passSensorNow;
    }

    public boolean hasData() { return seenData; }
    public int rearItems() { return rearItems; }
    public int rearItemsLeft() { return rearItemsLeft; }
    public int rearItemsRight() { return rearItemsRight; }
    public boolean hasFrontPassenger() { return passSensorNow || frontPassenger; }
    public boolean isInTrip() { return inTrip; }
    public boolean isSchoolMorning() { return schoolMorning; }
    public boolean isSchoolAfternoon() { return schoolAfternoon; }
    public boolean isSchoolTrip() { return schoolMorning || schoolAfternoon; }
    public boolean isMorningAlone() { return morningAloneCandidate && !stoppedAtAnySchoolThisTrip; }
    public boolean stop1Fired() { return stop1Fired; }
    public boolean stopFinalFired() { return stopFinalFired; }
    public boolean pickedBig() { return pickedBig; }
    public boolean pickedSmall() { return pickedSmall; }

    /** Dòng Chi tiết OBD → Thân xe: "Ghế sau: có đồ (n) / trống". */
    public String rearItemsStatusVi() {
        return rearItems > 0 ? ("có đồ (" + rearItems + ")") : "trống";
    }

    /** Dòng Chi tiết OBD → Thân xe: "Ghế phụ: có người / trống". */
    public String frontPassStatusVi() {
        return hasFrontPassenger() ? "có người" : "trống";
    }
}
