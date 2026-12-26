# Lams Lab Launcher

Launcher Android cho màn hình / Android box trên ô tô. Mình vibe code cho xe nhà, public ra cho anh em vọc chơi, biến xế yêu thành đứa hiểu mình hơn :)

![Trang chủ](docs/images/home.png)

> Ảnh trên là bản public, mấy ảnh dưới chụp từ bản mình đang chạy. Bản public dùng logo LAM'S LAB thay ảnh cá nhân, và lấy biển báo từ OpenStreetMap nên sẽ không đủ bằng.

## Có gì trong này
- **Vợ Ngồi Cạnh**: hơn 150 kịch bản nhắc lái xe bằng giọng nói, chạy xong có chấm điểm. Chỉnh được nói ít hay nói nhiều
- **Chế độ lái chia 3**: bản đồ, thông số xe, video
- **OBD-II**: chỉ đọc, xem thông số động cơ, hộp số, xăng, ắc quy, cửa, đèn...
- **Cảnh báo tốc độ** theo OpenStreetMap
- **Camera hành trình 70mai**: xem trực tiếp, xem lại video qua Wi-Fi
- **Trợ lý AI**: dùng key Gemini của chính bạn
- **Lịch âm**: ngày âm hiện ngay trang chủ, có lịch tháng, nhắc trước mùng 1, rằm, Tết, Trung thu
- **Ngày lễ tự đổi giao diện** kèm lời chúc: Tết, Giỗ Tổ, Quốc khánh, Trung thu, Giáng sinh, 8/3, 20/10, 1/6...
- **Ngày riêng của nhà mình**: sinh nhật, kỷ niệm ngày cưới, tự thêm trong `assets/family_days.json`
- **Đài radio trực tuyến**: VOV và các kênh khác
- **Game cho bé** ngồi sau đỡ quậy
- **Chào theo người lái**: tự đặt tên từng người

![Chế độ lái](docs/images/drive.png)

## Vợ Ngồi Cạnh nói gì?

| Lúc | Vợ nói |
|---|---|
| Rẽ quên xi nhan | "Vừa rồi quên xi nhan khi rẽ đó bác tài, lần sau bật sớm giúp người sau nha." |
| Định vượt chỗ cấm | "Xin vượt xíu cũng đừng nha, đoạn này cấm vượt rồi bác tài." |
| Qua khu dân cư lúc khuya | "Khuya rồi, khu dân cư người ta đang ngủ, mình đi nhẹ nhàng thôi nha bác tài." |
| Chở bé, vừa phanh gấp | "Phanh nhẹ chút cho bé khỏi giật mình nha bác tài." |
| Hộp số nóng | "Bác tài ơi hộp số 105 độ rồi đó, chạy chậm chút cho nó nghỉ." |
| Kẹt xe | "Kẹt lâu quá rồi bác tài, mình hít thở sâu, từ từ rồi cũng tới nha." |
| Mưa mà quên đóng cửa sổ trời | "Mưa rồi bác tài ơi, đóng cửa sổ trời giúp mình nha." |
| Lái 2 tiếng | "Hai tiếng rồi bác tài, tìm chỗ dừng nghỉ chút nha." |
| Tới trường, quên cặp | "Khoan đã bác tài, cặp của bé vẫn còn ở ghế sau kìa!" |
| Về tới nhà | "Về tới nhà rồi bác tài. Gác lại mọi ưu tư ngoài kia, vào nghỉ ngơi với cả nhà thôi." |

"Bác tài" đổi thành tên bạn được. Muốn vợ nói kiểu khác thì sửa trong `assets/copilot.json` :)

![Cài đặt Vợ Ngồi Cạnh](docs/images/copilot.png)

## Cần chuẩn bị
- Android box (mình xài Carlinkit Tbox Ambient). Root mới đủ tính năng, nhưng có thể mất bảo hành
- Cục OBD Bluetooth loại tự ngủ tự thức

Có thêm thì tốt: dây chia OBD đủ 16 chân, cam hành trình 70mai.

![Thông số OBD](docs/images/obd.png)

## Build
Cần JDK và Android SDK, không cần Gradle.

```bash
export ANDROID_HOME=/duong-dan/android-sdk
./build.sh
adb install -r LamsLabLauncher.apk
```

Cài xong thì chọn Lams Lab Launcher làm màn hình chính, rồi cấp quyền thông báo và trợ năng.

## Key AI
Source không kèm key nào. Tạo key ở Google AI Studio rồi dán vào Cài đặt > Trợ lý AI.

## Muốn vọc thêm
Xem [docs/EXTENDING.md](docs/EXTENDING.md): thêm nguồn biển báo, hồ sơ xe khác, kịch bản nhắc, ngày lễ.

## Lưu ý
- Mới chạy thật trên Kia Seltos 2021, xe khác có thể phải chỉnh hồ sơ xe
- Dữ liệu tốc độ có thể thiếu hoặc cũ, luôn theo biển báo thực tế
- Đừng bấm chỉnh khi xe đang chạy

## Giấy phép
[Apache-2.0](LICENSE). Ghi công bên thứ ba ở [NOTICE](NOTICE).
