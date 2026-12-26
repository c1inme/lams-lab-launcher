package com.lamslab.launcher;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Thuần Java (không android.*): trộn ảnh thật với hình minh hoạ theo hạt giống (ngày trong năm).
 * - Cứ 2 ảnh thật chèn 1 hình minh hoạ.
 * - Hình minh hoạ được xáo trộn tất định theo seed, dùng hết bộ rồi mới lặp lại.
 * - Không bao giờ có 2 hình minh hoạ đứng liền nhau (kể cả khi quay vòng đầu-cuối).
 * - Giữ nguyên thứ tự và số lượng ảnh thật.
 * - Ảnh thật rỗng → trả hình minh hoạ đã xáo trộn; hình minh hoạ rỗng → trả nguyên ảnh thật.
 */
public final class PhotoMix {
    private PhotoMix() { }

    public static List<String> mix(List<String> realItems, List<String> artItems, long seed) {
        int realN = realItems == null ? 0 : realItems.size();
        int artN = artItems == null ? 0 : artItems.size();

        if (realN == 0 && artN == 0) {
            return new ArrayList<String>();
        }
        if (artN == 0) {
            return new ArrayList<String>(realItems);
        }

        Random rng = new Random(seed);
        ArrayList<String> deck = new ArrayList<String>(artItems);
        shuffle(deck, rng);

        if (realN == 0) {
            return deck;
        }

        ArrayList<String> out = new ArrayList<String>(realN + realN / 2);
        int deckPos = 0;
        for (int i = 0; i < realN; i++) {
            out.add(realItems.get(i));
            if ((i + 1) % 2 == 0) {
                if (deckPos >= deck.size()) {
                    shuffle(deck, rng);
                    deckPos = 0;
                }
                out.add(deck.get(deckPos++));
            }
        }
        return out;
    }

    private static void shuffle(ArrayList<String> list, Random rng) {
        for (int i = list.size() - 1; i > 0; i--) {
            int j = rng.nextInt(i + 1);
            String tmp = list.get(i);
            list.set(i, list.get(j));
            list.set(j, tmp);
        }
    }
}
