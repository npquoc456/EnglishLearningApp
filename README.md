# EnglishLearningApp

Repo chứa hai app Android độc lập:

| Thành phần | Đường dẫn | Backend tương ứng |
| --- | --- | --- |
| App Kotlin hiện có | `frontend/` | Spring Boot tại `laptrinhungdungdidong/` |
| App Java được nhập | `java-app/` | AWS Lambda tại `java-app/backend/`, Terraform tại `java-app/infra/` |

Code trong `java-app/` được nhập từ [m1nhfeb21/english-learning-app](https://github.com/m1nhfeb21/english-learning-app), commit [`3cd6931c8b04e358b46d63fb6741a280662c4289`](https://github.com/m1nhfeb21/english-learning-app/commit/3cd6931c8b04e358b46d63fb6741a280662c4289). Lần nhập này giữ cả hai app trong cùng repo; các tính năng của app Java chưa được ghép vào app Kotlin.

## Chạy và kiểm tra app Java

Mở thư mục `java-app/` bằng Android Studio. Cần JDK 17 trở lên và Android SDK Platform 35; cấu hình đường dẫn SDK bằng Android Studio hoặc biến môi trường `ANDROID_HOME`.

Từ thư mục gốc repo, chạy bằng Bash:

```bash
cd java-app
bash ./gradlew :app:assembleDebug :app:testDebugUnitTest :app:assembleDebugAndroidTest
```

Lệnh trên build APK, chạy unit test và build bộ kiểm thử Android. Để chạy kiểm thử trên thiết bị hoặc emulator đang kết nối:

```bash
bash ./gradlew :app:connectedDebugAndroidTest
```

APK debug nằm tại `java-app/app/build/outputs/apk/debug/app-debug.apk` (tính từ thư mục gốc repo).

## Backend AWS của app Java

`java-app/backend/handler.py` là handler Lambda; `java-app/infra/` chứa cấu hình API Gateway, Cognito, DynamoDB và S3. Giữ hai thư mục này cạnh nhau vì Terraform đóng gói handler bằng đường dẫn tương đối.

Cấu hình nhập từ nguồn vẫn tham chiếu endpoint AWS, Cognito và S3 Terraform state hiện có của dự án nguồn. Cần kiểm tra các giá trị trong `java-app/app/build.gradle.kts`, `java-app/infra/backend.tf` và `java-app/infra/variables.tf` trước khi dùng hạ tầng khác. Lần nhập code này không triển khai hay thay đổi tài nguyên AWS.
