# y2sync (WebDAV Media Downloader & Auto-Cleaner for Android)

Android 8.0+ (API 26~35) 환경에서 WebDAV 서버의 지정된 디렉토리 하위 미디어 파일(사진/동영상)을 주기적으로 동기화하고, 설정된 보관 주기 경과 시 자동으로 로컬에서 삭제 정리하는 백그라운드 다운로더 앱입니다.

## 1. 주요 기능
- **다중 다운로드 잡(Job) 관리**: 목적 및 서버 경로별 다운로드 정책 독립 설정
- **WebDAV 서버 프로필 분리**: 서버 기본 URL, 인증 정보 관리 (Jetpack Security EncryptedSharedPreferences 암호화 보관)
- **제약조건 기반 백그라운드 다운로드**:
  - Wi-Fi 전용 다운로드 지원
  - 일일 최대 다운로드 개수 제한
  - 일일 모바일 데이터 한도(MB) 초과 방지
  - 파일 수정시간 조건 (상관없음 / 이후 / 이전 / 범위, 기본 상관없음)
- **자동 파일 삭제 엔진 (Auto-Cleaner)**:
  - 파일별 보관 시간(N시간) 설정 (0 = 영구 보관)
  - WorkManager 기반 백그라운드 주기 실행으로 만료된 파일 자동 삭제
- **Scoped Storage(SAF) 준수**: 영구 디렉토리 권한(`takePersistableUriPermission`) 기반 파일 I/O 및 삭제

## 2. 기술 스택
- **언어/UI**: Kotlin 2.0, Jetpack Compose, Material 3
- **로컬 DB**: Room Database
- **비동기/스케줄러**: Coroutines, Flow, WorkManager (Foreground Service `dataSync`)
- **네트워크**: OkHttp 기반 경량 WebDAV 클라이언트 (PROPFIND XML 파싱 및 스트리밍 다운로드)
- **보안**: AndroidX Security Crypto (EncryptedSharedPreferences)
- **의존성 주입**: Hilt (Dagger-Hilt)

## 3. 빌드 및 실행
Android Studio에서 프로젝트 루트를 열고 Gradle 동기화 후 실행하거나 터미널에서 다음 명령어를 실행합니다:
```bash
./gradlew assembleDebug
```
