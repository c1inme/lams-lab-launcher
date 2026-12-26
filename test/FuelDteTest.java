import com.lamslab.launcher.FuelDte;
import com.lamslab.launcher.ObdParse;

public class FuelDteTest {
    static int pass, fail;

    static void ok(String name, boolean cond) {
        if (cond) pass++;
        else {
            fail++;
            System.out.println("FAIL " + name);
        }
    }

    static void eq(String name, Object got, Object exp) {
        boolean same = (exp == null) ? (got == null) : exp.equals(got);
        if (same) pass++;
        else {
            fail++;
            System.out.println("FAIL " + name + ": got=" + got + " exp=" + exp);
        }
    }

    static void near(String name, double got, double exp, double eps) {
        if (!Double.isNaN(got) && Math.abs(got - exp) <= eps) pass++;
        else {
            fail++;
            System.out.println("FAIL " + name + ": got=" + got + " exp=" + exp);
        }
    }

    public static void main(String[] args) {
        // ========== 1. ObdParse.parseClusterFuelL & parseClusterFuel (kể cả chuỗi thật & đệm AA) ==========
        String realFF = "62B002E0000000FF9B0094B900000000000000"; // mẫu thật 17/12 18:06 tắt khoá (FF)
        String real52 = "62B002E000000052AE0094B100000000000000"; // mẫu thật 0x52 = 41.0 L @ odo 38065
        String cf82 = "00F 0:62B002E00000 1:0052AE0094B100 2:00000000000000"; // 0x52 = 82 -> 41.0 L -> 82%
        String cf18 = "00F 0:62B002E00000 1:0012AF0094AC00 2:00000000000000"; // 0x12 = 18 -> 9.0 L -> 18%
        String cf00 = "00F 0:62B002E00000 1:0000AE0094B100 2:00000000000000"; // 0x00 -> 0.0 L -> 0% (odo hợp lệ)
        String cf64 = "00F 0:62B002E00000 1:0064AE0094B100 2:00000000000000"; // 0x64 = 100 -> 50.0 L -> 100%
        String cf6E = "00F 0:62B002E00000 1:006EAE0094B100 2:00000000000000"; // 0x6E = 110 -> 55.0 L (biên trên hợp lệ)
        String cf6F = "00F 0:62B002E00000 1:006FAE0094B100 2:00000000000000"; // 0x6F = 111 -> 55.5 L (>55 L -> NaN)
        String cfAAShort = "62B002E0000000AA"; // khung ngắn byte[4]=0xAA (85 L, không có odo AAAAAA) -> NaN
        String cfFE = "00F 0:62B002E00000 1:00FEAE0094B100 2:00000000000000"; // 0xFE = 254 -> 127.0 L (>55 L -> NaN)
        String cfFF = "00F 0:62B002E00000 1:00FFAE0094B100 2:00000000000000"; // 0xFF = 255 -> NaN

        // Các chuỗi hỏng chứa đệm AA ở vị trí odo (0xAAAAAA = 11184810)
        String padAAZero = "00F 0:62B002E00000 1:0000AAAAAAAAAA 2:AAAAAAAAAAAAAA";
        String padAAFlat = "62B002E000000000AAAAAAAAAAAAAAAAAAAA";
        String padAANonZeroFuel = "62B002E000000052AEAAAAAA000000000000";
        String padAATruncZero = "62B002E000000000AAAA";

        ok("chuỗi thật FF tắt khoá -> parseClusterFuelL NaN", Double.isNaN(ObdParse.parseClusterFuelL(realFF)));
        ok("chuỗi thật FF tắt khoá -> parseClusterFuel NaN", Double.isNaN(ObdParse.parseClusterFuel(realFF)));
        near("chuỗi thật 0x52 -> 41.0 L", ObdParse.parseClusterFuelL(real52), 41.0, 1e-9);
        near("chuỗi thật 0x52 -> 82.0%", ObdParse.parseClusterFuel(real52), 82.0, 1e-9);
        near("parseClusterFuelL 0x52 đa khung -> 41.0 L", ObdParse.parseClusterFuelL(cf82), 41.0, 1e-9);
        near("parseClusterFuelL 0x12 -> 9.0 L", ObdParse.parseClusterFuelL(cf18), 9.0, 1e-9);
        near("parseClusterFuelL 0x00 odo thật -> 0.0 L", ObdParse.parseClusterFuelL(cf00), 0.0, 1e-9);
        near("parseClusterFuelL 0x64 -> 50.0 L", ObdParse.parseClusterFuelL(cf64), 50.0, 1e-9);
        near("parseClusterFuelL 0x6E -> 55.0 L", ObdParse.parseClusterFuelL(cf6E), 55.0, 1e-9);
        ok("parseClusterFuelL 0x6F (55.5 L > 55 L) -> NaN", Double.isNaN(ObdParse.parseClusterFuelL(cf6F)));
        ok("parseClusterFuelL khung ngắn 0xAA (85 L) -> NaN", Double.isNaN(ObdParse.parseClusterFuelL(cfAAShort)));
        ok("parseClusterFuelL 0xFE (127 L > 55 L) -> NaN", Double.isNaN(ObdParse.parseClusterFuelL(cfFE)));
        ok("parseClusterFuel 0xFE (>50L => >100%) -> NaN", Double.isNaN(ObdParse.parseClusterFuel(cfFE)));
        ok("parseClusterFuelL 0xFF -> NaN", Double.isNaN(ObdParse.parseClusterFuelL(cfFF)));
        ok("chuỗi đệm AA đa khung (fuel=0, odo=AAAAAA) -> NaN", Double.isNaN(ObdParse.parseClusterFuelL(padAAZero)));
        ok("chuỗi đệm AA phẳng (fuel=0, odo=AAAAAA) -> NaN", Double.isNaN(ObdParse.parseClusterFuelL(padAAFlat)));
        ok("chuỗi đệm AA với fuel!=0 (odo=AAAAAA) -> NaN", Double.isNaN(ObdParse.parseClusterFuelL(padAANonZeroFuel)));
        ok("chuỗi đệm AA cụt (fuel=0, byte odo AA) -> NaN", Double.isNaN(ObdParse.parseClusterFuelL(padAATruncZero)));
        ok("parseClusterFuel chuỗi đệm AA -> NaN", Double.isNaN(ObdParse.parseClusterFuel(padAAZero)));
        ok("parseClusterFuelL NO DATA / 7F / null -> NaN",
                Double.isNaN(ObdParse.parseClusterFuelL("NO DATA"))
                        && Double.isNaN(ObdParse.parseClusterFuelL("7F2231"))
                        && Double.isNaN(ObdParse.parseClusterFuelL(null)));

        // ========== 2. Khởi tạo (econ=14.0, reserveL=2.5), median 5, setReserveL/setEcon ==========
        {
            FuelDte fd = new FuelDte();
            ok("khởi tạo fuelL = NaN", Double.isNaN(fd.fuelL()));
            near("khởi tạo econ = 14.0", fd.econ(), 14.0, 1e-9);
            near("khởi tạo reserveL = 2.5", fd.reserveL(), 2.5, 1e-9);
            ok("khởi tạo dteKm = NaN", Double.isNaN(fd.dteKm()));

            fd.pushFuel(Double.NaN, 1000, 0);
            fd.pushFuel(-1.0, 2000, 0);
            fd.pushFuel(55.5, 2500, 0);
            fd.pushFuel(85.0, 3000, 0); // 0xAA lẻ -> bị loại
            ok("mẫu NaN/âm/>55 bị bỏ qua", Double.isNaN(fd.fuelL()));

            // 5 mẫu 20.0 L -> DTE = (20 - 2.5) * 14 = 245 km
            for (int i = 0; i < 5; i++) {
                fd.pushFuel(20.0, 10_000L + i * 1000L, 40);
            }
            near("5 mẫu 20.0 L -> fuelL = 20.0", fd.fuelL(), 20.0, 1e-9);
            near("DTE = (20 - 2.5) * 14 = 245 km", fd.dteKm(), 245.0, 1e-9);

            // 1 gai nhiễu khi chạy bị median 5 loại bỏ
            fd.pushFuel(35.0, 20_000L, 40);
            near("gai 35 L khi chạy bị median 5 chặn -> vẫn 20.0", fd.fuelL(), 20.0, 1e-9);

            // 3 mẫu 19.0 L -> median 5 chuyển sang 19.0
            fd.pushFuel(19.0, 21_000L, 40);
            fd.pushFuel(19.0, 22_000L, 40);
            fd.pushFuel(19.0, 23_000L, 40);
            near("sau 3 mẫu 19.0 L -> median 5 = 19.0", fd.fuelL(), 19.0, 1e-9);
            near("DTE = (19 - 2.5) * 14 = 231 km", fd.dteKm(), 231.0, 1e-9);

            fd.setReserveL(5.0);
            near("setReserveL(5) -> DTE = (19 - 5) * 14 = 196 km", fd.dteKm(), 196.0, 1e-9);
            fd.setReserveL(-1.0);
            near("setReserveL âm bị bỏ qua -> vẫn 5.0", fd.reserveL(), 5.0, 1e-9);
            fd.setEcon(15.0);
            near("setEcon(15) -> DTE = (19 - 5) * 15 = 210 km", fd.dteKm(), 210.0, 1e-9);
            fd.setEcon(0.0);
            fd.setEcon(Double.NaN);
            near("setEcon <=0/NaN bị bỏ qua -> vẫn 15.0", fd.econ(), 15.0, 1e-9);
        }

        // ========== 3. Đổ xăng khi đỗ (nhảy >=4 L khi kmh == 0, ổn định >=3 mẫu liên tiếp ±1 L và <=55 L) ==========
        {
            FuelDte fd = new FuelDte();
            for (int i = 0; i < 5; i++) fd.pushFuel(8.0, 1000L + i * 1000L, 0);
            near("trước đổ xăng: 8.0 L -> DTE = (8 - 2.5)*14 = 77 km", fd.dteKm(), 77.0, 1e-9);

            fd.pushFuel(11.5, 10_000L, 0); // +3.5 L < 4 L -> không reset
            near("nhảy +3.5 L (<4 L) không reset", fd.fuelL(), 8.0, 1e-9);

            fd.pushFuel(41.0, 11_000L, 25); // đang chạy -> không reset
            near("nhảy +33 L khi đang chạy không reset", fd.fuelL(), 8.0, 1e-9);

            // Chuỗi 0xAA lẻ (parseClusterFuelL -> NaN, và giá trị thô 85 L > 55 L) khi đỗ không kích hoạt đổ xăng
            fd.pushFuel(ObdParse.parseClusterFuelL(cfAAShort), 11_200L, 0);
            fd.pushFuel(85.0, 11_400L, 0);
            fd.pushFuel(85.0, 11_600L, 0);
            fd.pushFuel(85.0, 11_800L, 0);
            near("chuỗi 0xAA lẻ / 85 L (>55 L) khi đỗ không kích hoạt đổ xăng", fd.fuelL(), 8.0, 1e-9);

            // 1 mẫu và 2 mẫu nhảy lên 41 L khi đỗ -> CHƯA xác nhận đổ xăng
            fd.pushFuel(41.0, 12_000L, 0);
            near("mẫu 1 nhảy 41 L khi đỗ -> chưa đổi", fd.fuelL(), 8.0, 1e-9);
            fd.pushFuel(41.5, 13_000L, 0);
            near("mẫu 2 nhảy 41.5 L (±1 L) -> chưa đổi", fd.fuelL(), 8.0, 1e-9);
            // Bị nhiễu về 8.0 trước mẫu 3 -> huỷ chuỗi xác nhận
            fd.pushFuel(8.0, 14_000L, 0);
            near("rớt về 8.0 trước mẫu 3 -> vẫn 8.0", fd.fuelL(), 8.0, 1e-9);

            // 3 mẫu không ổn định (lệch > 1 L) -> chưa xác nhận
            fd.pushFuel(30.0, 15_000L, 0);
            fd.pushFuel(35.0, 16_000L, 0);
            fd.pushFuel(41.0, 17_000L, 0);
            near("3 mẫu lệch >1 L không xác nhận đổ xăng", fd.fuelL(), 8.0, 1e-9);

            // 3 mẫu liên tiếp ổn định trong ±1 L (41.0 đã là mẫu 1, thêm 41.5 và 41.0) -> xác nhận đổ xăng
            fd.pushFuel(41.5, 18_000L, 0);
            near("mẫu 2 ổn định (41.0, 41.5) -> chưa đổi", fd.fuelL(), 8.0, 1e-9);
            fd.pushFuel(41.0, 19_000L, 0);
            near("đổ xăng 8->41 L ổn định 3 mẫu liên tiếp -> nhận 41.0 L", fd.fuelL(), 41.0, 1e-9);
            near("DTE sau đổ xăng = (41 - 2.5) * 14 = 539 km", fd.dteKm(), 539.0, 1e-9);
        }

        // ========== 4. fuel_L <= reserveL ⇒ dteKm = NaN ("---") ==========
        {
            FuelDte fd = new FuelDte();
            fd.pushFuel(2.5, 1000L, 0);
            ok("fuelL == reserveL (2.5) -> dteKm = NaN", Double.isNaN(fd.dteKm()));

            FuelDte fdLow = new FuelDte();
            fdLow.pushFuel(2.0, 1000L, 0);
            ok("fuelL < reserveL (2.0) -> dteKm = NaN", Double.isNaN(fdLow.dteKm()));

            FuelDte fdAbove = new FuelDte();
            fdAbove.pushFuel(3.0, 1000L, 0);
            near("fuelL = 3.0 (>2.5) -> DTE = 7.0 km", fdAbove.dteKm(), 7.0, 1e-9);
        }

        // ========== 5. pushTrip(kmDelta, litersUsed): EMA cửa sổ dài α = seg_km / 500 ==========
        {
            FuelDte fd = new FuelDte();
            fd.pushFuel(22.5, 1000L, 40);

            fd.pushTrip(1.9, 0.5);
            near("seg_km < 2 km -> econ giữ 14.0", fd.econ(), 14.0, 1e-9);

            fd.pushTrip(5.0, 0.19);
            near("litersUsed < 0.2 L -> econ giữ 14.0", fd.econ(), 14.0, 1e-9);

            // Chặng 50 km, 5.0 L -> segEcon = 10.0 km/L; α = 50 / 500 = 0.1
            // econ = 0.1 * 10.0 + 0.9 * 14.0 = 13.6
            fd.pushTrip(50.0, 5.0);
            near("pushTrip(50 km, 5 L): α=0.1 -> econ = 13.6", fd.econ(), 13.6, 1e-9);
            near("DTE = (22.5 - 2.5) * 13.6 = 272 km", fd.dteKm(), 272.0, 1e-9);

            // Chặng >= 500 km -> α kẹp 1.0 -> econ = segEcon
            fd.pushTrip(600.0, 40.0); // 15.0 km/L
            near("pushTrip(600 km, 40 L): α kẹp 1.0 -> econ = 15.0", fd.econ(), 15.0, 1e-9);
        }

        // ========== 6. learnFromCluster(fuelL, clusterDteKm) – OLS bình phương tối thiểu ==========
        {
            // 6a. Chưa đủ 2 cặp hoặc chênh fuelL < 5 L -> chưa fit
            FuelDte fd = new FuelDte();
            ok("learn 1 cặp chưa fit", !fd.learnFromCluster(20.0, 245.0));
            eq("sampleCount = 1", fd.clusterSampleCount(), 1);
            ok("learn 2 cặp chênh 4 L (<5 L) chưa fit", !fd.learnFromCluster(24.0, 301.0));
            // 2.2.6: chưa fit OLS nhưng vẫn neo econ theo mốc mới nhất: 301 / (24 - 2.5) = 14.0
            near("chưa fit -> econ neo theo mốc mới nhất", fd.econ(), 301.0 / 21.5, 1e-9);
            near("chưa fit -> reserveL giữ 2.5", fd.reserveL(), 2.5, 1e-9);
            // Mốc taplo mẫu: 36 L ↔ 466 km → hiển thị lại đúng 466 km
            FuelDte fdSample = new FuelDte(7.35, 2.5);   // econ đã bị kéo về tiêu hao 13.6 L/100
            fdSample.learnFromCluster(36.0, 466.0);
            fdSample.pushFuel(36.0, 1000L, 0.0);
            near("mốc taplo 36 L -> dte 466 km", fdSample.dteKm(), 466.0, 0.5);

            // 6b. 3 mốc mẫu: (8 L, 78 km), (41 L, 525 km), (38 L, 512 km)
            FuelDte fdReal = new FuelDte();
            ok("mốc 1 (8 L, 78 km) chưa đủ cặp", !fdReal.learnFromCluster(8.0, 78.0));
            ok("mốc 2 (41 L, 525 km) chênh 33 L >= 5 L -> fit", fdReal.learnFromCluster(41.0, 525.0));
            ok("mốc 3 (38 L, 512 km) -> fit lại 3 điểm", fdReal.learnFromCluster(38.0, 512.0));
            // OLS cho (8,78), (41,525), (38,512): econ ≈ 13.919, reserve ≈ 2.298
            near("3 mốc mẫu: econ ≈ 13.92", fdReal.econ(), 13.9189, 0.02);
            near("3 mốc mẫu: reserveL ≈ 2.30", fdReal.reserveL(), 2.2977, 0.02);
            fdReal.pushFuel(8.0, 1000L, 0);
            near("dự báo tại 8 L gần 78 km (±15)", fdReal.dteKm(), 78.0, 15.0);
            fdReal.pushFuel(41.0, 2000L, 0);
            fdReal.pushFuel(41.0, 3000L, 0);
            fdReal.pushFuel(41.0, 4000L, 0);
            near("dự báo tại 41 L gần 525 km (±15)", fdReal.dteKm(), 525.0, 15.0);

            // 6c. Khớp chính xác đường thẳng dte = 15 * (fuel - 3)
            FuelDte fdExact = new FuelDte();
            fdExact.learnFromCluster(10.0, 105.0);
            ok("khớp chính xác 2 điểm chênh 20 L", fdExact.learnFromCluster(30.0, 405.0));
            near("exact econ = 15.0", fdExact.econ(), 15.0, 1e-9);
            near("exact reserveL = 3.0", fdExact.reserveL(), 3.0, 1e-9);

            // 6d. Kẹp biên econ ∈ [8, 20], reserveL ∈ [0, 8]
            FuelDte fdHi = new FuelDte();
            fdHi.learnFromCluster(10.0, 300.0); // dte = 25*(fuel + 2) => econ=25 -> kẹp 20, reserve=-2 -> kẹp 0
            ok("fit biên trên", fdHi.learnFromCluster(20.0, 550.0));
            near("kẹp econ tối đa 20.0", fdHi.econ(), 20.0, 1e-9);
            near("kẹp reserve tối thiểu 0.0", fdHi.reserveL(), 0.0, 1e-9);

            FuelDte fdLo = new FuelDte();
            fdLo.learnFromCluster(20.0, 50.0); // dte = 5*(fuel - 10) => econ=5 -> kẹp 8, reserve=10 -> kẹp 8
            ok("fit biên dưới", fdLo.learnFromCluster(30.0, 100.0));
            near("kẹp econ tối thiểu 8.0", fdLo.econ(), 8.0, 1e-9);
            near("kẹp reserve tối đa 8.0", fdLo.reserveL(), 8.0, 1e-9);

            // 6e. Lưu tối đa 10 cặp (đẩy 12 cặp thì loại 2 cặp cũ nhất)
            FuelDte fdCap = new FuelDte();
            fdCap.learnFromCluster(10.0, 500.0); // nhiễu cũ #1
            fdCap.learnFromCluster(30.0, 100.0); // nhiễu cũ #2
            // Đẩy 10 cặp sạch theo dte = 12 * (fuel - 4)
            for (int i = 0; i < 10; i++) {
                double f = 10.0 + i * 2.0; // 10..28 L (chênh 18 L)
                fdCap.learnFromCluster(f, 12.0 * (f - 4.0));
            }
            eq("giữ tối đa 10 cặp", fdCap.clusterSampleCount(), 10);
            near("sau khi đẩy 10 cặp mới -> loại 2 cặp cũ, econ = 12.0", fdCap.econ(), 12.0, 1e-9);
            near("sau khi đẩy 10 cặp mới -> reserveL = 4.0", fdCap.reserveL(), 4.0, 1e-9);

            // 6f. Bỏ qua dữ liệu không hợp lệ
            ok("learn NaN/âm bị bỏ qua", !fdCap.learnFromCluster(Double.NaN, 100.0)
                    && !fdCap.learnFromCluster(10.0, -5.0)
                    && !fdCap.learnFromCluster(0.0, 0.0));
        }

        // ========== 7. 2.3.2 (A1): burnL giảm DTE mượt khi nấc đứng yên; nấc đổi không nhảy lên; đổ xăng nhảy lên ==========
        {
            FuelDte fd = new FuelDte(14.0, 2.5);
            for (int i = 0; i < 5; i++) fd.pushFuel(36.0, 1000L + i * 1000L, 40.0);
            double dte0 = fd.dteKm();
            near("A1 ban đầu 36 L -> DTE 469 km", dte0, 469.0, 1e-6);
            near("A1 fuelEstL ban đầu = 36.0", fd.fuelEstL(), 36.0, 1e-6);

            // Chạy 5 km, đốt 0,7 L trong khi cảm biến vẫn đứng yên 36,0 L -> km giảm ~10 (~9,8 km)
            fd.addBurn(0.3);
            fd.addBurn(0.4);
            fd.pushFuel(36.0, 10_000L, 35.0);
            near("A1 đốt 0,7 L -> fuelEstL = 35,3", fd.fuelEstL(), 35.3, 1e-6);
            near("A1 đốt 0,7 L -> DTE giảm ~10 km (9,8 km)", dte0 - fd.dteKm(), 9.8, 0.3);

            // Nấc cảm biến hạ xuống 35,5 L (thấp hơn 36,0 nhưng vẫn cao hơn fuelEstL 35,3) -> burnL=0 nhưng KHÔNG nhảy lên 35,5
            fd.pushFuel(35.5, 20_000L, 40.0);
            fd.pushFuel(35.5, 21_000L, 40.0);
            fd.pushFuel(35.5, 22_000L, 40.0);
            near("A1 median xuống 35,5 L", fd.fuelL(), 35.5, 1e-6);
            near("A1 burnL reset về 0 khi median đổi", fd.burnL(), 0.0, 1e-6);
            near("A1 nấc mới 35,5 > 35,3 -> fuelEstL KHÔNG nhảy lên (giữ 35,3)", fd.fuelEstL(), 35.3, 1e-6);
            near("A1 DTE KHÔNG nhảy lên", fd.dteKm(), (35.3 - 2.5) * 14.0, 1e-6);

            // Đốt thêm 0,4 L từ nấc 35,5 -> 35,1 (< 35,3) -> tiếp tục giảm mượt
            fd.addBurn(0.4);
            near("A1 đốt thêm 0,4 L -> fuelEstL xuống 35,1", fd.fuelEstL(), 35.1, 1e-6);

            // Nấc cảm biến hạ mạnh hơn fuelEstL (34,5 L) -> theo xuống 34,5
            fd.pushFuel(34.5, 30_000L, 40.0);
            fd.pushFuel(34.5, 31_000L, 40.0);
            fd.pushFuel(34.5, 32_000L, 40.0);
            near("A1 nấc mới 34,5 < 35,1 -> hạ xuống 34,5", fd.fuelEstL(), 34.5, 1e-6);

            // Cảm biến nhích nhẹ lên 35,0 khi đang chạy (sóng xăng) -> KHÔNG nhảy lên
            fd.pushFuel(35.0, 40_000L, 40.0);
            fd.pushFuel(35.0, 41_000L, 40.0);
            fd.pushFuel(35.0, 42_000L, 40.0);
            near("A1 sóng xăng khi chạy -> KHÔNG nhảy lên", fd.fuelEstL(), 34.5, 1e-6);

            // Đổ xăng khi đỗ (0 km/h, +10 L ổn định 3 mẫu) -> nhảy lên 45,0 L & ghi lastRefuelTsMs
            ok("A1 chưa đổ xăng -> lastRefuelTsMs = -1", fd.lastRefuelTsMs() == -1L);
            fd.pushFuel(45.0, 50_000L, 0.0);
            fd.pushFuel(45.0, 51_000L, 0.0);
            fd.pushFuel(45.0, 52_000L, 0.0);
            near("A1 đổ xăng -> fuelEstL nhảy lên 45,0", fd.fuelEstL(), 45.0, 1e-6);
            near("A1 đổ xăng -> DTE nhảy lên 595 km", fd.dteKm(), (45.0 - 2.5) * 14.0, 1e-6);
            ok("A1 đổ xăng -> lastRefuelTsMs cập nhật", fd.lastRefuelTsMs() == 52_000L);

            // Đốt quá mức đáy bình -> kẹp về reserveL và dteKm = NaN
            fd.addBurn(100.0);
            near("A1 burn lớn -> fuelEstL kẹp đáy reserveL", fd.fuelEstL(), 2.5, 1e-6);
            ok("A1 burn tới đáy -> dteKm = NaN", Double.isNaN(fd.dteKm()));
        }

        System.out.println("FuelDteTest: " + pass + " passed, " + fail + " failed");
        if (fail > 0) System.exit(1);
    }
}
