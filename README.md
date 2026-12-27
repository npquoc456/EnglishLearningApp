# EnglishLearningApp · FLASHCARD VN

**Mở `frontend/` bằng Android Studio để chạy app chính FLASHCARD VN.** App dùng Kotlin, giao diện hiện có và đăng nhập JWT của Spring Boot tại `laptrinhungdungdidong/`.

## Tính năng trong app chính

| Vị trí | Tính năng |
| --- | --- |
| Trang chủ → Luyện tập | Trắc nghiệm có thời gian, điền từ, nghe chọn từ, viết từ, luyện nói; tìm kiếm không dấu và lọc Nghe/Nói/Đọc/Viết |
| Trang chủ → Tạo bài tập bằng AI | Chọn chủ đề, loại bài, Dễ/Trung bình/Khó và 3–10 câu; làm bài, xem đáp án/giải thích tiếng Việt và mở lại 20 bộ gần nhất |
| Trang chủ → Luyện viết câu AI | Chấm AI trực tuyến, kiểm tra cơ bản trên thiết bị, đánh dấu lỗi gạch đỏ, câu sửa màu xanh, giải thích tiếng Việt, nghe câu đã sửa và xem lịch sử |
| Trang chủ → Thống kê & ôn từ yếu | Thống kê các phiên ôn gần nhất, từ hay sai, thời gian trả lời và ôn lại từ yếu |
| Tạo bộ thẻ | Camera/Gemini của nhánh `nhat`, phát âm, bổ sung nghĩa và ví dụ bằng AI |
| Ôn thẻ | SRS, giọng US/UK, ghi âm, nghe lại và theo dõi kết quả |
| Hồ sơ | Chuỗi học tập và nhắc học hằng ngày |

Trắc nghiệm, nghe và viết từ sử dụng bộ thẻ đã chọn khi có đủ dữ liệu; màn hình ghi rõ khi dùng ngân hàng câu hỏi mẫu. Luyện nói đánh giá mức khớp từ do Android nhận diện, không chấm âm vị hay giọng địa phương. Chế độ dùng thử có mẫu minh họa AI được ghi nhãn; chấm bài AI thật và lịch sử trên máy chủ cần đăng nhập.

Phiên ôn thẻ dài được lưu trên máy và đồng bộ thành từng nhóm tối đa 100 lượt đánh giá; phần còn lại được lưu khi kết thúc hoặc mở lại màn hình học.

Trong màn hình Luyện viết câu AI, nút **Kiểm tra cơ bản (không dùng AI)** chạy ngoại tuyến với một số quy tắc ngữ pháp và chính tả. Kết quả có thể bỏ sót lỗi; điểm chỉ là ước lượng theo quy tắc. Lịch sử kiểm tra cơ bản được lưu trên thiết bị, riêng từng tài khoản và tách khỏi lịch sử chấm AI trên máy chủ.

Để đọc thẻ khi mất mạng, bật **Hồ sơ → Tải về học ngoại tuyến** lúc có mạng. Sau khi tải xong, mở **Bộ Thẻ** rồi chọn bộ đã tải, hoặc chọn **Đọc thẻ đã tải** trên Trang chủ khi ứng dụng chuyển sang chế độ ngoại tuyến. Bộ thẻ ngoại tuyến cho đọc và luyện tập với dữ liệu đã tải; đánh giá SRS và sửa/xóa bộ thẻ cần kết nối máy chủ.

## Build app chính

Cần JDK 21 và Android SDK Platform 36. Android Studio có thể thiết lập SDK; cấu hình riêng của máy đặt trong `frontend/local.properties` (không commit).

```bash
cd frontend
bash ./gradlew :app:assembleDebug :app:testDebugUnitTest :app:assembleDebugAndroidTest
```

APK: `frontend/app/build/outputs/apk/debug/app-debug.apk`. Lệnh trên chạy unit test và build APK kiểm thử; chạy `:app:connectedDebugAndroidTest` khi có emulator/thiết bị để chạy kiểm thử Android.

`publicApiBaseUrl` trong `frontend/local.properties` chọn URL HTTPS của Spring API, có dấu `/` cuối. Cấu hình Gemini/custom AI camera cũ vẫn dùng `geminiApiKey`, `customAiBaseUrl`, `customAiModel`. Khóa chấm bài viết/bổ sung từ mới chỉ nằm trên máy chủ.

## Spring backend và AI

Backend chính nằm trong `laptrinhungdungdidong/`, dùng Java 17, MySQL và JWT hiện có. Các endpoint học tập mới nằm dưới `/api/learning/` và dùng cùng phiên đăng nhập với bộ thẻ. Cần cập nhật backend tương ứng để app gọi được các endpoint mới; build Android không tự triển khai máy chủ.

### Tạo bài tập theo độ khó

Mở **Trang chủ → Tạo bài tập bằng AI**, chọn một trong năm dạng: trắc nghiệm, điền từ, nghe chọn đáp án, viết từ/cụm từ hoặc luyện nói. Dễ tham chiếu A1–A2, Trung bình B1–B2, Khó C1–C2; AI điều chỉnh từ vựng, ngữ pháp và phương án gây nhiễu theo mức đã chọn. Chủ đề có thể để trống để luyện tổng hợp. Mỗi bộ có 3–10 câu, đáp án và giải thích tiếng Việt. Bài trắc nghiệm AI có 45/60/90 giây mỗi câu tương ứng ba mức.

Sau khi tạo xong, bấm **Bắt đầu làm bài**. Đáp án và giải thích xuất hiện sau khi trả lời; màn kết quả cho phép làm lại cùng bộ mà không gọi tạo AI lần nữa. Danh sách **Bài tập AI đã tạo** lưu 20 bộ gần nhất trên máy chủ theo tài khoản. Chỉ hoàn thành bài mới ghi kết quả học; việc bấm tạo không tự tăng chuỗi học tập. Bài nói vẫn dùng độ khớp từ nhận diện; bài viết trong bộ này chấm đáp án từ/cụm từ, còn viết đoạn văn dùng màn Luyện viết câu AI riêng.

API cùng phiên JWT:

```http
POST /api/learning/exercises/generate
Content-Type: application/json

{"mode":"quiz","difficulty":"medium","topic":"Du lịch","questionCount":5}
```

`mode` nhận `quiz`, `fill_blank`, `listening`, `writing`, `speaking`; `difficulty` nhận `easy`, `medium`, `hard`. `GET /api/learning/exercises/history` trả `{ "items": [...] }`. Máy chủ kiểm tra số câu, đáp án, lựa chọn và cấu trúc phản hồi trước khi lưu vào bảng `learning_records` hiện có; không cần migration bổ sung nếu migration học tập trước đó đã chạy. Khóa AI dùng cấu hình máy chủ ở dưới. Chế độ Demo, mất kết nối hoặc thiếu cấu hình AI sẽ báo rõ; app không tự thay bằng câu hỏi mẫu rồi gắn nhãn AI.

Thiết lập trên máy chủ:

| Biến môi trường | Ý nghĩa |
| --- | --- |
| `LLM_BASE_URL` | API tương thích OpenAI; mặc định `https://9router.onprem.site/v1` |
| `LLM_MODEL` | Model chấm bài; mặc định theo nguồn `cx/gpt-5.6-sol` |
| `LLM_API_KEY` | Khóa API phía máy chủ, không đưa vào APK/repo |

Giữ cấu hình database/JWT trong `laptrinhungdungdidong/src/main/resources/application.properties` và biến môi trường triển khai của Spring. Trước khi khởi động bản backend mới với database hiện có, áp dụng thủ công [V20261227__learning_features.sql](laptrinhungdungdidong/src/main/resources/db/migration/V20261227__learning_features.sql) vào đúng database MySQL. Migration bổ sung dữ liệu học tập và các trường từ vựng; dự án dùng `ddl-auto=validate`, chưa cấu hình Flyway tự chạy migration. Việc nhập code không thay đổi database/máy chủ đang triển khai.

Build và chạy kiểm thử Spring từ thư mục `laptrinhungdungdidong/`:

```bash
bash ./gradlew test
```

## Nguồn và phần Java tham chiếu

Đã lấy code từ [m1nhfeb21/english-learning-app, nhánh `kien`](https://github.com/m1nhfeb21/english-learning-app/tree/kien) tại [`b5f5542eaa8427d2e3e7fc611d6982732de84cb7`](https://github.com/m1nhfeb21/english-learning-app/commit/b5f5542eaa8427d2e3e7fc611d6982732de84cb7). Các nhánh nguồn `camera`, `feature-tracnghiem`, `feature-tracngiem`, `flashcard`, `profile-minh` đều là tổ tiên của `kien`. Nhánh `nhat` của repo đích đã nằm trong `main` qua PR #1.

Lịch sử repo nguồn được giữ đến commit [`e7e90ee09456a1629011dc872d16b9dfe4eb3a92`](https://github.com/m1nhfeb21/english-learning-app/commit/e7e90ee09456a1629011dc872d16b9dfe4eb3a92) của nhánh `main`, phát triển tiếp từ `kien`. App Kotlin chính tích hợp các hành vi mới của `main`, gồm kiểm tra bài viết cơ bản trên thiết bị; bản Java tham chiếu giữ nguyên mã từ `kien` để đối chiếu.

| Thành phần | Vai trò |
| --- | --- |
| `frontend/` + `laptrinhungdungdidong/` | App chính FLASHCARD VN và Spring API; các tính năng học tập được chuyển vào luồng này |
| `java-app/app/` | Bản Java gốc đầy đủ từ `kien`, giữ để đối chiếu |
| `java-app/backend/` + `java-app/infra/` | Backend Lambda/Terraform gốc của app Java; giữ cạnh nhau để đóng gói handler bằng đường dẫn tương đối |

Đăng nhập Cognito/Google, quên mật khẩu AWS và hạ tầng AWS của nguồn được giữ trong bản tham chiếu Java. Chúng dùng tài khoản, token và API khác với Spring của app chính. Terraform vẫn tham chiếu state bucket và Cognito hiện có của nguồn; lần tích hợp code không chạy triển khai AWS.

Kiểm tra bản Java riêng (SDK 35, JDK 17 trở lên):

```bash
cd java-app
bash ./gradlew :app:assembleDebug :app:testDebugUnitTest :app:assembleDebugAndroidTest
python3 -m unittest backend.test_handler -v
terraform fmt -check -recursive infra
```
