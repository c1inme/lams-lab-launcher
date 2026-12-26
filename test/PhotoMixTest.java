import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import com.lamslab.launcher.PhotoMix;

public class PhotoMixTest {
    static int fail = 0;

    static void ok(String name, boolean c) {
        System.out.println((c ? "PASS " : "FAIL ") + name);
        if (!c) fail++;
    }

    public static void main(String[] args) {
        List<String> real = Arrays.asList("r1", "r2", "r3", "r4", "r5", "r6", "r7");
        List<String> art = Arrays.asList("c1", "c2", "c3");

        // 1. Cứ 2 ảnh thật chèn 1 hình minh hoạ, giữ nguyên thứ tự và số lượng ảnh thật
        List<String> mixed = PhotoMix.mix(real, art, 125L);
        ok("độ dài đúng (7 thật + 3 minh hoạ = 10)", mixed.size() == 10);

        List<String> extractedReal = new ArrayList<String>();
        List<String> extractedArt = new ArrayList<String>();
        boolean cadenceOk = true;
        boolean noAdjArt = true;
        int realRun = 0;
        for (int i = 0; i < mixed.size(); i++) {
            String it = mixed.get(i);
            boolean isC = it.startsWith("c");
            if (isC) {
                extractedArt.add(it);
                if (realRun != 2) cadenceOk = false;
                realRun = 0;
                if (i > 0 && mixed.get(i - 1).startsWith("c")) noAdjArt = false;
            } else {
                extractedReal.add(it);
                realRun++;
            }
        }
        // Kiểm quay vòng đầu-cuối: không 2 hình minh hoạ liền nhau
        if (mixed.get(0).startsWith("c") && mixed.get(mixed.size() - 1).startsWith("c")) noAdjArt = false;
        ok("cứ 2 ảnh thật chèn 1 hình minh hoạ", cadenceOk);
        ok("giữ nguyên thứ tự và số lượng ảnh thật", extractedReal.equals(real));
        ok("không 2 hình minh hoạ liền nhau (kể cả quay vòng)", noAdjArt);

        // 2. Dùng hết bộ hình minh hoạ trước khi lặp lại
        List<String> manyReal = new ArrayList<String>();
        for (int i = 0; i < 20; i++) manyReal.add("r" + i);
        List<String> art4 = Arrays.asList("c1", "c2", "c3", "c4");
        List<String> mixed20 = PhotoMix.mix(manyReal, art4, 200L);
        List<String> seenArt = new ArrayList<String>();
        for (String it : mixed20) if (it.startsWith("c")) seenArt.add(it);
        ok("20 ảnh thật → chèn 10 hình minh hoạ", seenArt.size() == 10);
        Set<String> first4 = new HashSet<String>(seenArt.subList(0, 4));
        Set<String> next4 = new HashSet<String>(seenArt.subList(4, 8));
        ok("dùng hết cả 4 hình minh hoạ ở vòng 1 trước khi lặp", first4.size() == 4);
        ok("dùng hết cả 4 hình minh hoạ ở vòng 2 trước khi lặp", next4.size() == 4);

        // 3. Tất định theo seed, khác seed cho thứ tự khác
        List<String> sameSeed = PhotoMix.mix(manyReal, art4, 200L);
        ok("cùng seed trả kết quả giống hệt", mixed20.equals(sameSeed));
        boolean diffFound = false;
        for (long s = 1; s <= 20; s++) {
            if (!PhotoMix.mix(manyReal, art4, s).equals(mixed20)) {
                diffFound = true;
                break;
            }
        }
        ok("khác seed tạo thứ tự hình minh hoạ khác", diffFound);

        // 4. Biên: ảnh thật rỗng → trả hình minh hoạ; hình minh hoạ rỗng → trả nguyên; cả hai rỗng → rỗng
        List<String> onlyArt = PhotoMix.mix(new ArrayList<String>(), art4, 42L);
        ok("ảnh thật rỗng → trả đủ hình minh hoạ", onlyArt.size() == 4 && new HashSet<String>(onlyArt).size() == 4);

        List<String> onlyReal = PhotoMix.mix(real, new ArrayList<String>(), 42L);
        ok("hình minh hoạ rỗng → trả nguyên ảnh thật", onlyReal.equals(real));

        List<String> bothEmpty = PhotoMix.mix(null, null, 42L);
        ok("cả hai null/rỗng → danh sách rỗng", bothEmpty.isEmpty());

        List<String> singleReal = PhotoMix.mix(Arrays.asList("r1"), art4, 42L);
        ok("1 ảnh thật → giữ nguyên không lỗi", singleReal.size() == 1 && "r1".equals(singleReal.get(0)));

        // 5. Trường hợp chẵn ảnh thật (cuối là minh hoạ, đầu là ảnh thật → quay vòng không dính 2 minh hoạ)
        List<String> evenReal = Arrays.asList("r1", "r2", "r3", "r4");
        List<String> mixedEven = PhotoMix.mix(evenReal, art, 99L);
        ok("4 ảnh thật → 6 mục, đầu là thật cuối là minh hoạ",
                mixedEven.size() == 6 && !mixedEven.get(0).startsWith("c") && mixedEven.get(5).startsWith("c"));

        System.out.println("PhotoMixTest done, fail=" + fail);
        if (fail > 0) System.exit(1);
    }
}
