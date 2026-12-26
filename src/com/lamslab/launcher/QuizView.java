package com.lamslab.launcher;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.view.MotionEvent;
import android.view.View;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/** Đố vui (bé lớn): 10 câu trắc nghiệm theo chủ đề, AI ra đề khi có API key; mất mạng thì dùng bộ câu có sẵn. */
public class QuizView extends View {
    interface Source { void load(String prompt, Callback cb); }
    interface Callback { void done(String json); }       // null = lỗi → dùng câu có sẵn

    static final String[] TOPICS = {"Tổng hợp", "Khoa học", "Động vật", "Địa lý Việt Nam", "Tiếng Anh", "Lịch sử Việt Nam"};

    /** Bộ câu có sẵn theo chủ đề (chỉ số = TOPICS; ô 0 "Tổng hợp" = câu chung + trộn mọi chủ đề). 2.1.12. */
    private static final String[][][] BANK = {
        {   // 0 – Tổng hợp (câu chung)
            {"Một năm thường có bao nhiêu ngày?", "365", "360", "366", "364", "Năm nhuận mới có 366 ngày."},
            {"12 × 12 bằng bao nhiêu?", "144", "124", "132", "156", "12 × 12 = 144."},
            {"Một tuần có mấy ngày?", "7", "5", "6", "10", "Từ thứ Hai đến Chủ nhật là 7 ngày."},
            {"Một giờ có bao nhiêu phút?", "60", "100", "30", "45", "1 giờ = 60 phút."},
            {"Cầu vồng có mấy màu?", "7", "5", "6", "9", "Đỏ, cam, vàng, lục, lam, chàm, tím."},
            {"Hình tam giác có mấy cạnh?", "3", "4", "5", "6", "Tam giác có 3 cạnh và 3 góc."},
        },
        {   // 1 – Khoa học
            {"Hành tinh nào gần Mặt Trời nhất?", "Sao Thuỷ", "Sao Kim", "Trái Đất", "Sao Hoả", "Sao Thuỷ chỉ cách Mặt Trời khoảng 58 triệu km."},
            {"Nước sôi ở bao nhiêu độ C (ở mực nước biển)?", "100", "90", "80", "120", "Ở áp suất bình thường nước sôi ở 100°C."},
            {"Cây xanh hấp thụ khí gì để quang hợp?", "Khí CO2", "Khí Oxy", "Khí Nitơ", "Khí Heli", "Cây lấy CO2 và nhả ra Oxy."},
            {"Kim loại nào ở thể lỏng ở nhiệt độ phòng?", "Thuỷ ngân", "Sắt", "Đồng", "Nhôm", "Thuỷ ngân (Hg) là kim loại lỏng."},
            {"Trái Đất quay quanh Mặt Trời một vòng mất bao lâu?", "Khoảng 1 năm", "1 ngày", "1 tháng", "10 năm", "Khoảng 365,25 ngày."},
            {"Hành tinh lớn nhất trong Hệ Mặt Trời?", "Sao Mộc", "Sao Thổ", "Trái Đất", "Sao Hải Vương", "Sao Mộc to gấp khoảng 11 lần Trái Đất về đường kính."},
            {"Nước đóng băng ở bao nhiêu độ C?", "0", "10", "-10", "4", "Nước đá hình thành ở 0°C."},
            {"Bộ phận nào bơm máu đi khắp cơ thể?", "Trái tim", "Lá phổi", "Lá gan", "Dạ dày", "Tim đập khoảng 60–100 lần mỗi phút."},
            {"Mặt Trăng là gì của Trái Đất?", "Vệ tinh tự nhiên", "Một hành tinh", "Một ngôi sao", "Một sao chổi", "Mặt Trăng quay quanh Trái Đất."},
            {"Khí nào chiếm nhiều nhất trong không khí?", "Khí Nitơ", "Khí Oxy", "Khí CO2", "Khí Hiđrô", "Nitơ chiếm khoảng 78% không khí."},
            {"Người trưởng thành có khoảng bao nhiêu chiếc xương?", "206", "106", "306", "150", "Em bé mới sinh có nhiều xương hơn, sau đó một số xương liền lại."},
            {"Nam châm hút được vật nào?", "Cây đinh sắt", "Cục tẩy", "Tờ giấy", "Cốc thuỷ tinh", "Nam châm hút sắt, thép."},
            {"Âm thanh KHÔNG truyền được qua đâu?", "Chân không", "Nước", "Không khí", "Gỗ", "Âm thanh cần chất để truyền, nên ngoài vũ trụ rất im lặng."},
            {"Ngôi sao gần Trái Đất nhất là?", "Mặt Trời", "Sao Bắc Cực", "Sao Thiên Lang", "Sao Chức Nữ", "Mặt Trời cũng là một ngôi sao."},
            {"Cầu vồng xuất hiện nhờ đâu?", "Nắng chiếu qua giọt mưa", "Gió thổi mây", "Sấm sét", "Ánh trăng", "Giọt nước tách ánh sáng trắng thành nhiều màu."},
            {"Con người thở ra khí gì nhiều hơn khi hít vào?", "Khí CO2", "Khí Oxy", "Khí Heli", "Khí Nitơ", "Cơ thể dùng Oxy và thải ra CO2."},
        },
        {   // 2 – Động vật
            {"Con vật nào là loài có vú lớn nhất?", "Cá voi xanh", "Voi châu Phi", "Hươu cao cổ", "Cá mập voi", "Cá voi xanh dài tới khoảng 30 mét."},
            {"Con gì có 8 chân?", "Con nhện", "Con kiến", "Con ong", "Con bướm", "Nhện có 8 chân, côn trùng chỉ có 6."},
            {"Chim cánh cụt sống chủ yếu ở đâu?", "Nam Cực", "Bắc Cực", "Sa mạc", "Rừng nhiệt đới", "Đa số chim cánh cụt sống ở Nam bán cầu."},
            {"Con vật nào ngủ đông?", "Gấu", "Gà", "Mèo", "Cá vàng", "Gấu ngủ đông qua mùa lạnh."},
            {"Con vật trên cạn chạy nhanh nhất?", "Báo săn", "Sư tử", "Ngựa", "Hươu", "Báo săn chạy được hơn 100 km/h."},
            {"Con vật nào cao nhất?", "Hươu cao cổ", "Con voi", "Lạc đà", "Đà điểu", "Hươu cao cổ cao tới khoảng 5–6 mét."},
            {"Con gì nuôi con trong túi trước bụng?", "Chuột túi", "Gấu trúc", "Con khỉ", "Con thỏ", "Chuột túi (kangaroo) sống ở Úc."},
            {"Cá thở bằng gì?", "Mang", "Phổi", "Da", "Mũi", "Mang lấy oxy hoà tan trong nước."},
            {"Con nào là loài lưỡng cư?", "Con ếch", "Con rắn", "Cá chép", "Thằn lằn", "Ếch sống được cả dưới nước và trên cạn."},
            {"Gấu trúc ăn chủ yếu thức ăn gì?", "Tre, trúc", "Cá", "Thịt", "Mật ong", "Mỗi ngày gấu trúc ăn rất nhiều tre."},
            {"Con nào đổi được màu da để nguỵ trang?", "Tắc kè hoa", "Con mèo", "Con chó", "Con ngựa", "Tắc kè hoa đổi màu theo môi trường và cảm xúc."},
            {"Con dơi thuộc nhóm nào?", "Thú có vú", "Loài chim", "Côn trùng", "Bò sát", "Dơi là thú duy nhất bay được thật sự."},
            {"Bạch tuộc có mấy xúc tu?", "8", "6", "10", "12", "Bạch tuộc có 8 xúc tu và 3 quả tim."},
            {"Con ong làm ra thứ gì?", "Mật ong", "Tơ tằm", "Sữa", "Muối", "Ong hút mật hoa rồi làm thành mật ong."},
            {"Con voi dùng bộ phận nào để hút nước?", "Cái vòi", "Cái tai", "Cái ngà", "Cái đuôi", "Vòi voi vừa là mũi vừa như bàn tay."},
            {"Con nhện giăng tơ để làm gì?", "Bắt mồi", "Uống nước", "Bơi lội", "Ngủ đông", "Côn trùng dính vào lưới tơ thành mồi cho nhện."},
        },
        {   // 3 – Địa lý Việt Nam
            {"Thủ đô của Việt Nam là?", "Hà Nội", "TP. Hồ Chí Minh", "Huế", "Đà Nẵng", "Hà Nội là thủ đô của nước Việt Nam thống nhất."},
            {"Sông nào dài nhất chảy qua Việt Nam?", "Sông Mê Kông", "Sông Hồng", "Sông Đà", "Sông Đồng Nai", "Mê Kông dài khoảng 4.900 km, đổ ra biển ở miền Tây."},
            {"Đỉnh núi cao nhất Việt Nam?", "Fansipan", "Bà Đen", "Ngọc Linh", "Bạch Mã", "Fansipan cao khoảng 3.143 m, ở Lào Cai."},
            {"Vịnh Hạ Long thuộc tỉnh nào?", "Quảng Ninh", "Hải Phòng", "Thanh Hoá", "Nghệ An", "Vịnh Hạ Long là di sản thiên nhiên thế giới ở Quảng Ninh."},
            {"Bản đồ Việt Nam có hình giống chữ gì?", "Chữ S", "Chữ C", "Chữ L", "Chữ U", "Dải đất cong mềm như chữ S."},
            {"Thành phố đông dân nhất Việt Nam?", "TP. Hồ Chí Minh", "Cần Thơ", "Đà Nẵng", "Huế", "TP. Hồ Chí Minh có hơn 9 triệu dân."},
            {"Đồng bằng lớn nhất Việt Nam?", "Đồng bằng sông Cửu Long", "Đồng bằng sông Hồng", "Đồng bằng Thanh Hoá", "Cao nguyên Lâm Viên", "Còn gọi là miền Tây Nam Bộ."},
            {"Việt Nam giáp với biển nào?", "Biển Đông", "Biển Đỏ", "Biển Đen", "Biển Bắc", "Bờ biển Việt Nam dài hơn 3.000 km."},
            {"Hồ Hoàn Kiếm ở thành phố nào?", "Hà Nội", "Huế", "Đà Lạt", "Hải Phòng", "Giữa hồ có Tháp Rùa."},
            {"Thành phố nào được gọi là \"thành phố ngàn hoa\"?", "Đà Lạt", "Huế", "Nha Trang", "Vũng Tàu", "Đà Lạt mát mẻ, trồng rất nhiều hoa."},
            {"Cố đô Huế nằm bên dòng sông nào?", "Sông Hương", "Sông Hàn", "Sông Hồng", "Sông Lam", "Sông Hương chảy qua giữa thành phố Huế."},
            {"Phong Nha – Kẻ Bàng nổi tiếng với gì?", "Hang động", "Sa mạc", "Núi lửa", "Băng tuyết", "Hang Sơn Đoòng là một trong những hang lớn nhất thế giới."},
            {"Mũi Cà Mau là điểm cực nào của đất liền?", "Cực Nam", "Cực Bắc", "Cực Đông", "Cực Tây", "Mũi Cà Mau ở tận cùng phía Nam."},
            {"Đảo lớn nhất Việt Nam?", "Phú Quốc", "Côn Đảo", "Cát Bà", "Lý Sơn", "Phú Quốc rộng gần 600 km²."},
            {"Cột cờ Lũng Cú đánh dấu điểm cực nào?", "Cực Bắc", "Cực Nam", "Cực Đông", "Cực Tây", "Lũng Cú ở Hà Giang (nay thuộc Tuyên Quang)."},
            {"Cầu Rồng phun lửa ở thành phố nào?", "Đà Nẵng", "Hà Nội", "Cần Thơ", "Huế", "Cầu Rồng bắc qua sông Hàn."},
        },
        {   // 4 – Tiếng Anh
            {"\"Apple\" nghĩa là gì?", "Quả táo", "Quả cam", "Quả chuối", "Quả nho", "Apple = quả táo."},
            {"\"Elephant\" là con gì?", "Con voi", "Con hổ", "Con khỉ", "Con ngựa", "Elephant = con voi."},
            {"\"Blue\" là màu gì?", "Màu xanh dương", "Màu đỏ", "Màu vàng", "Màu tím", "Blue = xanh dương."},
            {"\"Cat\" là con gì?", "Con mèo", "Con chó", "Con chuột", "Con gà", "Cat = con mèo."},
            {"\"Red\" là màu gì?", "Màu đỏ", "Màu xanh lá", "Màu đen", "Màu trắng", "Red = màu đỏ."},
            {"\"Book\" nghĩa là gì?", "Quyển sách", "Cây bút", "Cái bàn", "Cái cặp", "Book = quyển sách."},
            {"\"Water\" nghĩa là gì?", "Nước", "Lửa", "Đất", "Gió", "Water = nước."},
            {"\"Sun\" nghĩa là gì?", "Mặt Trời", "Mặt Trăng", "Ngôi sao", "Đám mây", "Sun = Mặt Trời, Moon = Mặt Trăng."},
            {"\"Thank you\" nghĩa là gì?", "Cảm ơn", "Xin chào", "Tạm biệt", "Xin lỗi", "Thank you = cảm ơn bạn."},
            {"\"Five\" là số mấy?", "5", "4", "6", "9", "One, two, three, four, five."},
            {"\"School\" nghĩa là gì?", "Trường học", "Bệnh viện", "Công viên", "Siêu thị", "School = trường học."},
            {"\"Mother\" nghĩa là gì?", "Mẹ", "Bố", "Chị", "Bà", "Mother = mẹ, Father = bố."},
            {"\"Banana\" là quả gì?", "Quả chuối", "Quả dứa", "Quả xoài", "Quả dưa hấu", "Banana = quả chuối."},
            {"\"Happy\" nghĩa là gì?", "Vui vẻ", "Buồn bã", "Tức giận", "Mệt mỏi", "Happy = vui vẻ."},
            {"\"Con cá\" trong tiếng Anh là gì?", "Fish", "Bird", "Frog", "Duck", "Fish = con cá."},
            {"\"Green\" là màu gì?", "Màu xanh lá", "Màu cam", "Màu hồng", "Màu nâu", "Green = xanh lá cây."},
        },
        {   // 5 – Lịch sử Việt Nam
            {"Ai đọc bản Tuyên ngôn Độc lập năm 1945?", "Chủ tịch Hồ Chí Minh", "Võ Nguyên Giáp", "Trần Hưng Đạo", "Lê Lợi", "Ngày 2/9/1945 tại Quảng trường Ba Đình."},
            {"Trần Hưng Đạo nổi tiếng vì chiến thắng quân nào?", "Nguyên Mông", "Nhà Minh", "Nhà Thanh", "Pháp", "Ông 3 lần đánh thắng quân Nguyên Mông."},
            {"Ngày Quốc khánh Việt Nam là ngày nào?", "2 tháng 9", "30 tháng 4", "1 tháng 5", "19 tháng 8", "Ngày 2/9/1945 nước Việt Nam Dân chủ Cộng hoà ra đời."},
            {"Hai Bà Trưng khởi nghĩa chống quân nào?", "Nhà Hán", "Nhà Minh", "Nhà Nguyên", "Thực dân Pháp", "Khởi nghĩa Hai Bà Trưng nổ ra năm 40."},
            {"Ngô Quyền đánh tan quân Nam Hán trên sông nào?", "Sông Bạch Đằng", "Sông Hồng", "Sông Như Nguyệt", "Sông Lô", "Trận Bạch Đằng năm 938, cắm cọc dưới lòng sông."},
            {"Ai lãnh đạo khởi nghĩa Lam Sơn?", "Lê Lợi", "Lý Thường Kiệt", "Quang Trung", "Ngô Quyền", "Lê Lợi đánh đuổi quân Minh, lập nhà Hậu Lê."},
            {"Vua Quang Trung đại phá quân nào năm 1789?", "Quân Thanh", "Quân Minh", "Quân Nguyên", "Quân Xiêm", "Chiến thắng Ngọc Hồi – Đống Đa dịp Tết Kỷ Dậu."},
            {"Chiến thắng Điện Biên Phủ vào năm nào?", "1954", "1945", "1975", "1968", "Ngày 7/5/1954, \"lừng lẫy năm châu, chấn động địa cầu\"."},
            {"Ai chỉ huy chiến dịch Điện Biên Phủ?", "Đại tướng Võ Nguyên Giáp", "Trần Hưng Đạo", "Lê Lợi", "Quang Trung", "Đại tướng Võ Nguyên Giáp là Tổng tư lệnh."},
            {"Ngày giải phóng miền Nam, thống nhất đất nước?", "30/4/1975", "2/9/1945", "7/5/1954", "19/8/1945", "Ngày 30 tháng 4 năm 1975."},
            {"Vua Lý Thái Tổ dời đô về Thăng Long năm nào?", "1010", "938", "1288", "1945", "Chiếu dời đô năm 1010, từ Hoa Lư ra Đại La."},
            {"Áng văn \"Bình Ngô đại cáo\" do ai viết?", "Nguyễn Trãi", "Nguyễn Du", "Lý Thường Kiệt", "Hồ Xuân Hương", "Viết năm 1428 sau khi đánh thắng quân Minh."},
            {"\"Hịch tướng sĩ\" do ai viết?", "Trần Hưng Đạo", "Nguyễn Trãi", "Lê Lợi", "Ngô Quyền", "Bài hịch khích lệ tướng sĩ đánh giặc Nguyên Mông."},
            {"Theo truyền thuyết, ai dựng nước Văn Lang?", "Các vua Hùng", "An Dương Vương", "Lý Bí", "Đinh Bộ Lĩnh", "Ngày Giỗ Tổ Hùng Vương là 10/3 âm lịch."},
            {"An Dương Vương xây thành nào?", "Thành Cổ Loa", "Thành Thăng Long", "Thành Hoa Lư", "Kinh thành Huế", "Thành Cổ Loa có hình xoắn ốc."},
            {"Đinh Bộ Lĩnh dẹp loạn mấy sứ quân?", "12", "10", "7", "15", "Ông lên ngôi năm 968, đặt quốc hiệu Đại Cồ Việt."},
            {"Nữ tướng cưỡi voi đánh giặc Ngô năm 248 là ai?", "Bà Triệu", "Bà Trưng", "Bùi Thị Xuân", "Ỷ Lan", "Bà Triệu tên thật là Triệu Thị Trinh."},
        },
    };

    private static final class Q { String q, why; String[] a = new String[4]; int c; }

    private final List<Q> qs = new ArrayList<Q>();
    private final TextPaint tp = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rf = new RectF();
    private final Random rnd = new Random();
    private final SharedPreferences prefs;
    private final Typeface bold, reg;
    private int idx, score, chosen = -1, topic;
    private boolean loading, offline, cached;
    private Source source;
    private KidVoice voice;
    private int bg = 0xFFEDF7FF, accent = 0xFF228BE6, text = 0xFF2B3A55, card = 0xFFFFFFFF;

    public QuizView(Context c, SharedPreferences prefs, Typeface bold, Typeface reg) {
        super(c);
        this.prefs = prefs;
        this.bold = bold;
        this.reg = reg;
        topic = prefs.getInt("quiz_topic", 0);
    }

    void setSource(Source s) { source = s; }
    void setVoice(KidVoice v) { voice = v; }
    void setColors(int bg, int accent, int text, int card) { this.bg = bg; this.accent = accent; this.text = text; this.card = card; }
    int topic() { return topic; }
    void setTopic(int t) { topic = t; prefs.edit().putInt("quiz_topic", t).apply(); }

    /** Đề cho AI: chủ đề bắt buộc + danh sách câu đã hỏi gần đây để khỏi lặp (2.1.12). */
    String prompt(String topicName) {
        StringBuilder avoid = new StringBuilder();
        List<String> recent = recentQuestions();
        for (int i = Math.max(0, recent.size() - 25); i < recent.size(); i++) avoid.append("\n- ").append(recent.get(i));
        return "Soạn 12 câu đố trắc nghiệm vui, chính xác, tiếng Việt, cho học sinh 10–12 tuổi ở Việt Nam. CHỦ ĐỀ BẮT BUỘC: " + topicName
                + (topic == 0 ? " (trộn nhiều lĩnh vực)." : ". MỌI câu đều phải thuộc đúng chủ đề này, không lấy câu của chủ đề khác.")
                + " Mỗi câu 4 đáp án ngắn (≤ 6 từ), đúng 1 đáp án. Kèm giải thích 1 câu ngắn. 12 câu khác nhau hoàn toàn, độ khó tăng dần."
                + (avoid.length() > 0 ? " KHÔNG được hỏi lại các câu sau (hoặc câu cùng ý):" + avoid : "")
                + "\nCHỈ trả về JSON thuần (không markdown): [{\"q\":\"câu hỏi\",\"a\":[\"đáp án đúng\",\"sai\",\"sai\",\"sai\"],\"why\":\"giải thích\"}]";
    }

    // ── nhớ câu đã hỏi (tối đa 150 câu, mọi chủ đề) để không lặp giữa các lượt
    private static String norm(String q) { return q == null ? "" : q.toLowerCase().replaceAll("[^\\p{L}\\p{N}]+", ""); }
    private List<String> recentQuestions() {
        List<String> l = new ArrayList<String>();
        for (String x : prefs.getString("quiz_seen", "").split("\n")) if (x.length() > 0) l.add(x);
        return l;
    }
    private boolean seen(String q) {
        String n = norm(q);
        for (String x : recentQuestions()) if (norm(x).equals(n)) return true;
        return false;
    }
    private void markSeen(String q) {
        if (q == null || seen(q)) return;
        List<String> l = recentQuestions();
        l.add(q.replace('\n', ' '));
        while (l.size() > 150) l.remove(0);
        StringBuilder b = new StringBuilder();
        for (String x : l) { if (b.length() > 0) b.append('\n'); b.append(x); }
        prefs.edit().putString("quiz_seen", b.toString()).apply();
    }

    // ── kho câu AI đã soạn, lưu theo chủ đề (2.1.12): mất mạng / mạng yếu thì phát câu đã lưu trước
    private static final int CACHE_MAX = 80;
    private String cacheKey(int t) { return "quiz_cache_" + t; }
    private JSONArray cache(int t) {
        try { return new JSONArray(prefs.getString(cacheKey(t), "[]")); } catch (Exception e) { return new JSONArray(); }
    }
    private void cacheAdd(int t, JSONArray arr) {
        try {
            JSONArray old = cache(t), out = new JSONArray();
            List<String> have = new ArrayList<String>();
            List<JSONObject> all = new ArrayList<JSONObject>();
            for (int i = 0; i < old.length(); i++) all.add(old.getJSONObject(i));
            for (int i = 0; i < arr.length(); i++) { Object o = arr.opt(i); if (o instanceof JSONObject) all.add((JSONObject) o); }
            for (JSONObject o : all) {
                JSONArray ans = o.optJSONArray("a");
                String n = norm(o.optString("q"));
                if (ans == null || ans.length() < 4 || n.length() == 0 || have.contains(n)) continue;
                have.add(n);
                out.put(o);
            }
            JSONArray trimmed = new JSONArray();
            for (int i = Math.max(0, out.length() - CACHE_MAX); i < out.length(); i++) trimmed.put(out.get(i));
            prefs.edit().putString(cacheKey(t), trimmed.toString()).apply();
        } catch (Exception ignored) { }
    }

    /** Thêm vào qs các câu (chưa hỏi, chưa có trong bộ) từ mảng JSON; trả về số câu đã thêm. */
    private int addFrom(JSONArray arr) {
        int n0 = qs.size();
        List<String> have = new ArrayList<String>();
        for (Q q : qs) have.add(norm(q.q));
        for (int i = 0; arr != null && i < arr.length() && qs.size() < 10; i++) {
            try {
                JSONObject o = arr.getJSONObject(i);
                JSONArray ans = o.getJSONArray("a");
                if (ans.length() < 4) continue;
                String q = o.getString("q");
                if (seen(q) || have.contains(norm(q))) continue;
                have.add(norm(q));
                List<String> opts = new ArrayList<String>();
                for (int k = 0; k < 4; k++) opts.add(ans.getString(k));
                qs.add(make(q, opts, o.optString("why", "")));
            } catch (Exception ignored) { }
        }
        return qs.size() - n0;
    }

    /** Câu đã lưu của chủ đề ("Tổng hợp" = trộn kho mọi chủ đề), xáo ngẫu nhiên. */
    private JSONArray cachedPool() {
        List<JSONObject> l = new ArrayList<JSONObject>();
        for (int t = 0; t < TOPICS.length; t++) {
            if (topic != 0 && t != topic) continue;
            JSONArray c = cache(t);
            for (int i = 0; i < c.length(); i++) { Object o = c.opt(i); if (o instanceof JSONObject) l.add((JSONObject) o); }
        }
        Collections.shuffle(l, rnd);
        JSONArray out = new JSONArray();
        for (JSONObject o : l) out.put(o);
        return out;
    }

    private static final long AI_WAIT_MS = 8000;
    private int gen;   // mỗi lượt start() một số mới → kết quả AI trễ của lượt cũ chỉ được lưu kho, không phát

    void start() {
        qs.clear(); idx = 0; score = 0; chosen = -1; offline = false; cached = false;
        final int myTopic = topic, myGen = ++gen;
        addFrom(cachedPool());
        if (qs.size() >= 10 || source == null) {                    // đủ câu đã lưu → chơi ngay, soạn bộ mới ở nền cho lần sau
            cached = !qs.isEmpty();
            if (qs.size() < 10) { fillFromBank(); offline = !cached; }
            loading = false;
            if (source != null) source.load(prompt(TOPICS[topic]), new Callback() {
                public void done(String json) { JSONArray arr = json == null ? null : salvage(json); if (arr != null) cacheAdd(myTopic, arr); }
            });
            invalidate(); say();
            return;
        }
        qs.clear();
        loading = true;
        invalidate();
        final boolean[] settled = {false};
        postDelayed(new Runnable() { public void run() {               // mạng yếu: quá 8 giây thì phát câu đã lưu / có sẵn
            if (settled[0] || myGen != gen || !isAttachedToWindow()) return;
            settled[0] = true;
            fallback();
        } }, AI_WAIT_MS);
        source.load(prompt(TOPICS[topic]), new Callback() {
            public void done(String json) {
                JSONArray arr = json == null ? null : salvage(json);
                if (arr != null) cacheAdd(myTopic, arr);                 // luôn lưu kho, kể cả khi về trễ
                if (settled[0] || myGen != gen || !isAttachedToWindow()) return;   // đã rời game / đổi chủ đề / đã phát dự phòng
                settled[0] = true;
                if (arr == null || addFrom(arr) == 0) { fallback(); return; }
                loading = false;
                if (qs.size() < 10) addFrom(cachedPool());
                if (qs.size() < 10) fillFromBank();
                invalidate(); say();
            }
        });
    }

    private void fallback() {
        qs.clear();
        addFrom(cachedPool());
        cached = !qs.isEmpty();
        if (qs.size() < 10) { fillFromBank(); offline = !cached; }
        loading = false;
        invalidate();
        say();
    }

    /** Lấy mảng JSON; nếu AI trả về bị cắt cụt giữa chừng thì vẫn giữ các câu {…} đã trọn vẹn. */
    static JSONArray salvage(String s) {
        int a = s.indexOf('[');
        if (a < 0) return null;
        int b = s.lastIndexOf(']');
        if (b > a) { try { return new JSONArray(s.substring(a, b + 1)); } catch (Exception ignored) { } }
        JSONArray out = new JSONArray();
        int depth = 0, start = -1;
        boolean str = false, esc = false;
        for (int i = a + 1; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (str) { if (esc) esc = false; else if (ch == '\\') esc = true; else if (ch == '"') str = false; continue; }
            if (ch == '"') str = true;
            else if (ch == '{') { if (depth++ == 0) start = i; }
            else if (ch == '}' && depth > 0 && --depth == 0 && start >= 0) {
                try { out.put(new JSONObject(s.substring(start, i + 1))); } catch (Exception ignored) { }
                start = -1;
            }
        }
        return out.length() > 0 ? out : null;
    }

    private Q make(String question, List<String> opts, String why) {
        Q q = new Q();
        q.q = question; q.why = why;
        String right = opts.get(0);
        List<String> sh = new ArrayList<String>(opts);
        Collections.shuffle(sh, rnd);
        for (int k = 0; k < 4; k++) { q.a[k] = sh.get(k); if (sh.get(k).equals(right)) q.c = k; }
        return q;
    }

    /** Câu có sẵn của chủ đề đang chọn ("Tổng hợp" = mọi chủ đề); câu chưa hỏi lên trước. */
    private void fillFromBank() {
        List<String[]> pool = new ArrayList<String[]>();
        if (topic == 0) { for (String[][] t : BANK) Collections.addAll(pool, t); }
        else Collections.addAll(pool, BANK[Math.min(topic, BANK.length - 1)]);
        Collections.shuffle(pool, rnd);
        List<String[]> fresh = new ArrayList<String[]>(), old = new ArrayList<String[]>();
        for (String[] r : pool) (seen(r[0]) ? old : fresh).add(r);
        if (fresh.size() + qs.size() < 10) {                  // hết câu mới → quên câu cũ của chủ đề này, chơi lại từ đầu
            List<String> keep = recentQuestions();
            for (String[] r : pool) keep.remove(r[0]);
            StringBuilder b = new StringBuilder();
            for (String x : keep) { if (b.length() > 0) b.append('\n'); b.append(x); }
            prefs.edit().putString("quiz_seen", b.toString()).apply();
        }
        fresh.addAll(old);
        List<String> have = new ArrayList<String>();
        for (Q q : qs) have.add(norm(q.q));
        for (String[] r : fresh) {
            if (qs.size() >= 10) break;
            if (have.contains(norm(r[0]))) continue;
            List<String> o = new ArrayList<String>();
            for (int k = 1; k <= 4; k++) o.add(r[k]);
            qs.add(make(r[0], o, r[5]));
        }
    }

    private void say() {
        if (idx >= qs.size()) return;
        markSeen(qs.get(idx).q);
        if (voice != null && isAttachedToWindow()) voice.say(qs.get(idx).q);
    }

    private float drawWrapped(Canvas c, String s, float x, float y, int w, float size, Typeface tf, int color, Layout.Alignment al) {
        tp.setTextSize(size); tp.setTypeface(tf); tp.setColor(color);
        StaticLayout sl = new StaticLayout(s, tp, Math.max(10, w), al, 1.1f, 0, false);
        c.save(); c.translate(x, y); sl.draw(c); c.restore();
        return sl.getHeight();
    }

    @Override
    protected void onDraw(Canvas c) {
        int w = getWidth(), h = getHeight();
        rf.set(0, 0, w, h);
        p.setColor(bg);
        c.drawRoundRect(rf, HomeActivity.CARD_R, HomeActivity.CARD_R, p);
        if (loading) { drawWrapped(c, "Đang soạn câu đố " + TOPICS[topic] + "…", 0, h / 2f - 24, w, 34, bold, text, Layout.Alignment.ALIGN_CENTER); return; }
        if (qs.isEmpty()) return;
        if (idx >= qs.size()) {
            int best = prefs.getInt("quiz_best", 0);
            if (score > best) { best = score; prefs.edit().putInt("quiz_best", score).apply(); }
            drawWrapped(c, (score >= 8 ? "Xuất sắc! 🏆" : score >= 5 ? "Giỏi lắm! 🎉" : "Cố lên nhé! 💪") + "\nĐúng " + score + "/" + qs.size() + " câu",
                    0, h * 0.28f, w, 48, bold, text, Layout.Alignment.ALIGN_CENTER);
            drawWrapped(c, "Chạm để chơi bộ mới · kỷ lục " + best + "/10", 0, h * 0.62f, w, 26, reg, 0xFF868E96, Layout.Alignment.ALIGN_CENTER);
            return;
        }
        Q q = qs.get(idx);
        drawWrapped(c, "Câu " + (idx + 1) + "/" + qs.size() + " · " + TOPICS[topic] + (offline ? " (bộ có sẵn)" : cached ? " (câu đã lưu)" : "") + " · Đúng " + score,
                28, 20, w - 56, 22, reg, 0xFF868E96, Layout.Alignment.ALIGN_NORMAL);
        float qh = drawWrapped(c, q.q, 28, 58, w - 56, 34, bold, text, Layout.Alignment.ALIGN_NORMAL);
        float top = Math.max(150, 70 + qh + 20), bottom = h - (chosen >= 0 ? 90 : 24);
        float bh = (bottom - top - 16) / 2f, bw = (w - 56 - 16) / 2f;
        for (int k = 0; k < 4; k++) {
            float x0 = 28 + (k % 2) * (bw + 16), y0 = top + (k / 2) * (bh + 16);
            int col = card;
            if (chosen >= 0) { if (k == q.c) col = 0xFF51CF66; else if (k == chosen) col = 0xFFFF8787; }
            p.setColor(col);
            rf.set(x0, y0, x0 + bw, y0 + bh);
            c.drawRoundRect(rf, 18, 18, p);
            String lab = "ABCD".charAt(k) + ". " + q.a[k];
            tp.setTextSize(28); tp.setTypeface(bold);
            StaticLayout sl = new StaticLayout(lab, tp, (int) bw - 32, Layout.Alignment.ALIGN_CENTER, 1.05f, 0, false);
            tp.setColor(chosen >= 0 && (k == q.c || k == chosen) ? 0xFFFFFFFF : text);
            c.save(); c.translate(x0 + 16, y0 + (bh - sl.getHeight()) / 2f); sl.draw(c); c.restore();
        }
        if (chosen >= 0) drawWrapped(c, (chosen == q.c ? "✅ " : "💡 ") + q.why + "  · chạm để qua câu", 28, h - 80, w - 56, 22, reg, text, Layout.Alignment.ALIGN_NORMAL);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (e.getActionMasked() != MotionEvent.ACTION_DOWN || loading || qs.isEmpty()) return true;
        if (idx >= qs.size()) { start(); return true; }
        if (chosen >= 0) { idx++; chosen = -1; invalidate(); say(); return true; }
        int w = getWidth(), h = getHeight();
        Q q = qs.get(idx);
        tp.setTextSize(34);
        float qh = new StaticLayout(q.q, tp, Math.max(10, w - 56), Layout.Alignment.ALIGN_NORMAL, 1.1f, 0, false).getHeight();
        float top = Math.max(150, 70 + qh + 20), bottom = h - 24;
        float bh = (bottom - top - 16) / 2f, bw = (w - 56 - 16) / 2f;
        float x = e.getX(), y = e.getY();
        for (int k = 0; k < 4; k++) {
            float x0 = 28 + (k % 2) * (bw + 16), y0 = top + (k / 2) * (bh + 16);
            if (x >= x0 && x <= x0 + bw && y >= y0 && y <= y0 + bh) {
                chosen = k;
                if (k == q.c) score++;
                if (voice != null && isAttachedToWindow()) voice.say(k == q.c ? "Đúng rồi!" : "Chưa đúng. Đáp án là " + q.a[q.c]);
                invalidate();
                break;
            }
        }
        return true;
    }
}
