# englishword

IELTS/PTE 고급 어휘 1000개를 DAY별 카드로 외우고 퀴즈로 확인하는 앱. 웹(React), iOS(SwiftUI), Android(Jetpack Compose)가 같은 API를 씁니다.

## 스크린샷

### Web

| 단어 카드 | 퀴즈 |
|---|---|
| ![웹 단어 카드](docs/screenshots/web-word.png) | ![웹 퀴즈](docs/screenshots/web-quiz.png) |

<img src="docs/screenshots/web-login.png" alt="웹 로그인" width="480">

### iOS

| 로그인 | 단어 카드 | 퀴즈 |
|---|---|---|
| <img src="docs/screenshots/ios-login.png" width="240"> | <img src="docs/screenshots/ios-word.png" width="240"> | <img src="docs/screenshots/ios-quiz.png" width="240"> |

### Android

| 로그인 | 단어 카드 | 퀴즈 |
|---|---|---|
| <img src="docs/screenshots/android-login.png" width="240"> | <img src="docs/screenshots/android-word.png" width="240"> | <img src="docs/screenshots/android-quiz.png" width="240"> |

## Android 실행

Supabase 값은 루트 `.env`에서 빌드할 때 읽습니다. `docker compose up` 으로 서버를 띄운 뒤 에뮬레이터에서:

```sh
cd android && ./gradlew installDebug
```

에뮬레이터는 `http://10.0.2.2:8080`(Mac의 localhost)으로 API를 부릅니다. 실기기면 `MainActivity.kt`의 `API`를 Mac IP로 바꾸세요. Android Studio로 `android/` 폴더를 열어도 됩니다.
