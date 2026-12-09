# 착착 (chakchak): 스크린샷 정리와 만료 알림
 
스크린샷을 올리면 **폴더로 정리**해 주고, 쿠폰처럼 기한이 있는 사진은 **만료일 전에 푸시 알림**으로 알려 주는 모바일 웹 앱(PWA)입니다.
Spring Boot 서버가 사진 속 글자를 읽고(Tesseract), AI(Gemini)가 폴더·태그·만료일을 **제안**하면 사용자가 확인해서 저장합니다.
직접 기획해 만들고, AWS EC2에 배포해 실제로 운영했습니다. 서비스 주소는 `chakchakstudio.com`입니다.
 
## 목차
 
1. [기술 스택](#1-기술-스택)
2. [주요 기능과 동작 흐름](#2-주요-기능과-동작-흐름)
3. [시스템 아키텍처](#3-시스템-아키텍처)
4. [백엔드 패키지 구조](#4-백엔드-패키지-구조)
5. [데이터베이스 설계](#5-데이터베이스-설계)
6. [API 명세](#6-api-명세)
7. [주요 설계 사항](#7-주요-설계-사항)
8. [실행 방법과 배포](#8-실행-방법과-배포)
9. [테스트](#9-테스트)
10. [한계와 개선 계획](#10-한계와-개선-계획)
11. [프로젝트를 통해 학습한 내용](#11-프로젝트를-통해-학습한-내용)
 
---
 
## 1. 기술 스택
 
![Java](https://img.shields.io/badge/Java_21-ED8B00?style=for-the-badge&logo=openjdk&logoColor=white)
![Spring Boot](https://img.shields.io/badge/Spring_Boot-6DB33F?style=for-the-badge&logo=springboot&logoColor=white)
![Spring Data JPA](https://img.shields.io/badge/Spring_Data_JPA-6DB33F?style=for-the-badge&logo=spring&logoColor=white)
![Thymeleaf](https://img.shields.io/badge/Thymeleaf-005F0F?style=for-the-badge&logo=thymeleaf&logoColor=white)
![MySQL](https://img.shields.io/badge/MySQL_8.4-4479A1?style=for-the-badge&logo=mysql&logoColor=white)
![Docker](https://img.shields.io/badge/Docker_Compose-2496ED?style=for-the-badge&logo=docker&logoColor=white)
![Caddy](https://img.shields.io/badge/Caddy-1F88C0?style=for-the-badge&logo=caddy&logoColor=white)
![AWS](https://img.shields.io/badge/AWS_EC2-232F3E?style=for-the-badge&logo=amazonaws&logoColor=white)
![Gemini](https://img.shields.io/badge/Gemini-8E75B2?style=for-the-badge&logo=googlegemini&logoColor=white)
![Gradle](https://img.shields.io/badge/Gradle-02303A?style=for-the-badge&logo=gradle&logoColor=white)
![JUnit5](https://img.shields.io/badge/JUnit5-25A162?style=for-the-badge&logo=junit5&logoColor=white)
 
| 구분 | 기술 | 용도 |
|---|---|---|
| 언어 | Java 21 | 서버 전체 |
| 프레임워크 | Spring Boot, Thymeleaf | 서버 렌더링 화면, 로그인·세션, 폼 처리 |
| 데이터 접근 | Spring Data JPA | 사용자·폴더·사진·알림 기록 영속화 |
| 데이터베이스 | MySQL 8.4 | Docker 컨테이너로 운영 |
| 글자 인식 | Tesseract OCR | 사진 속 글자 읽기 (AI 모드 분석 시에만 실행) |
| AI | Google Gemini (무료 한도) | 폴더·태그·만료일 제안 |
| 알림 | Web Push (VAPID), Service Worker | 만료일 알림, 앱이 꺼져 있어도 수신 |
| 프론트엔드 | HTML, CSS, JavaScript (PWA) | 홈 화면 추가, 모바일 우선 화면 |
| 웹 서버 | Caddy | HTTPS(인증서 자동 발급), 리버스 프록시 |
| 인프라 | AWS EC2 (서울), Docker Compose | `caddy` · `app` · `mysql` 컨테이너 3개 |
| 배포 | Bash 스크립트(`scripts/deploy.sh`) | 이미지 빌드, 전송, 교체를 한 번에 |
| 빌드·테스트 | Gradle, JUnit 5 | 자동 테스트 498개 |
 
---
 
## 2. 주요 기능과 동작 흐름
 
사용자가 실제로 쓰는 순서대로 설명합니다.
 
### 2-1. 랜딩, 가입, 로그인
 
- 로그아웃 상태로 브라우저에서 `/`에 접속하면 **서비스 소개(랜딩)** 가 나옵니다. 처음 보는 사람이 로그인 창만 보고 무슨 서비스인지 모르는 일을 막으려고 만들었습니다. 로그인한 사용자는 홈으로, 홈 화면에 추가한 앱으로 열면 랜딩 없이 바로 홈으로 들어갑니다.
- 사진을 서버에 저장하고 **서버가 알림을 보내야** 하므로, 누구의 사진·알림인지 구분하는 로그인이 필요합니다. (기기에만 저장하면 앱이 꺼져 있을 때 알림을 보낼 수 없고, 서버에서 하는 AI 정리·검색도 쓸 수 없습니다.)
- **가입 인원 상한**: 테스트 기간 동안 `app.signup.max-users`(기본 5명)로 제한합니다. 현재 `users` 행 수로 세므로 탈퇴하면 자리가 다시 생깁니다. 상한을 넘으면 "지금은 테스트 기간이라 가입 인원이 가득 찼어요."를 보여 줍니다. 같은 IP에서 가입 요청은 1시간에 10회로 제한합니다.
- 새 계정은 `쿠폰` 폴더의 알림이 기본으로 켜져 있습니다.
 
### 2-2. 올리고 정리하기 (두 가지 모드)
 
홈에서 스크린샷을 여러 장 선택하면 정리 방식을 고릅니다.
 
**AI 모드**: 제안은 AI가, 결정은 사용자가 합니다.
 
```
Browser            Server                                   외부
  │ 사진 업로드      │
  ├────────────────▶│ ① Tesseract로 사진 속 글자 읽기
  │                 │ ② 숫자 가리기 (카드·전화번호 등이 AI로 그대로 가지 않게)
  │                 │ ③ 사용량 한도 확인 ──────────────────────
  │                 │ ④ Gemini에 폴더·태그·만료일 제안 요청 ──▶ Gemini
  │◀────────────────┤ ⑤ 제안 목록 응답
  │ 스와이프로 확인   │
  ├────────────────▶│ ⑥ 사용자가 확인한 내용만 저장
```
 
**사용자 모드**: AI를 쓰지 않고 폴더·태그를 직접 고릅니다. 사진이 AI로 가지 않으며, 무료 AI 한도가 찼을 때도 쓸 수 있습니다.
 
- **사용 한도**: 1인 하루 20장(`app.ai.user-daily-limit`), 서비스 전체 분당 10회(`app.ai.per-minute-limit`), 하루 300회(`app.ai.daily-call-limit`). 카운터는 메모리에 있어서 서버가 재시작되면 초기화됩니다.
 
### 2-3. 보관함과 검색
 
- **보관함**은 폴더 카드 2열 격자입니다. 알림이 켜진 폴더에는 종 아이콘이 붙고, 폴더에 들지 않은 사진은 상단의 **나중에** 배너로 모입니다.
- 폴더 안에서는 **선택 모드**로 여러 장을 고를 수 있습니다.
  - **폴더에서 빼기**: 사진을 지우지 않고 `나중에`로 옮깁니다.
  - **삭제**: 사진을 지웁니다.
  - 만료일이 남은 사진이 선택돼 있으면 확인 창에서 알림이 사라진다는 점을 알려 줍니다(장수만 표시).
- 사진 상세 화면에도 같은 두 버튼이 있습니다.
- **검색**
  - 폴더 이름, 태그, 메모는 모든 사진에서 검색됩니다.
  - 사진 속 글자는 **AI 모드로 정리한 사진만** 검색됩니다. 화면에 이 안내를 둡니다.
  - 검색어는 서버에 기록하지 않습니다.
 
### 2-4. 알림
 
- 알림은 **폴더 단위**로 켭니다. 알림이 켜진 폴더에 만료일이 있는 사진이 들어가면 대상이 됩니다.
- 발송 시점은 두 가지입니다: 정리 직후의 즉시 발송, 그리고 매일 오전 9시 정기 발송.
- 문구는 `쿠폰 만료 N일 전이에요 (MM/dd)` 형태이고, 알림을 누르면 해당 사진이 열립니다.
- 즉시 발송이 실패하면 다시 시도합니다. 두 번 실패하면 포기합니다.
 
### 2-5. 홈 화면에 추가 (PWA)
 
- 아이폰·안드로이드에서 홈 화면에 추가하면 앱처럼 열리고, 웹 푸시를 받을 수 있습니다(아이폰은 홈 화면에 추가한 뒤에만 가능).
- 아이콘은 `밑줄` 모양의 "착"으로, apple-touch(180), PWA(192/512), maskable(512), favicon(32)을 만들었습니다.
 
---
 
## 3. 시스템 아키텍처
 
```mermaid
flowchart LR
    subgraph Client
        B[모바일 브라우저 / PWA<br/>HTML·CSS·JS·Service Worker]
    end
 
    subgraph AWS EC2 Seoul - Docker Compose
        CD[Caddy<br/>HTTPS · 리버스 프록시]
        subgraph Spring Boot
            W[Web<br/>Controller · Thymeleaf]
            AP[Application<br/>정리 · 검색 · 알림 · 가입 한도]
            AI[AI 연동<br/>Tesseract · 숫자 가리기 · 사용량 한도]
        end
        DB[(MySQL 8.4)]
    end
 
    G[Gemini API]
    PS[Web Push 서비스<br/>Apple · Google]
 
    B -->|HTTPS| CD --> W --> AP
    AP --> DB
    AP --> AI -->|제안 요청| G
    AP -->|VAPID| PS -->|푸시| B
```
 
배포는 **맥에서 Docker 이미지를 빌드해 서버로 보내** 교체하는 방식입니다(8장 참고).
 
---
 
## 4. 백엔드 패키지 구조

`com.chakchak` 아래를 **controller → service → repository**, 그리고 어디에도 의존하지 않는 **domain**으로 나눴습니다.
엔티티를 화면이나 요청 객체로 직접 쓰지 않고 `요청 DTO → service → 엔티티 → 응답 DTO`로 흐르게 해서, 값 조작·정보 노출·지연 로딩 오류를 막습니다(`spring.jpa.open-in-view=false`).

```
src/main/java/com/chakchak
├── ChakchakApplication.java
├── controller/     화면·요청 처리: 입력 검증, 서비스 호출, 응답만 한다 (업무 규칙 없음)
├── service/        트랜잭션, 소유자 확인, 처리 흐름
├── domain/         엔티티, enum, 상태 변경 규칙 (controller·service·DTO에 의존하지 않음)
├── repository/     Spring Data JPA 데이터 접근, 검색 조건
├── dto/            요청·응답 객체 (record)
├── analysis/       AI 분석: OCR, 숫자 가리기, AI 호출, 사용량 한도
├── push/           웹 푸시 발송
├── security/       로그인·자동 로그인·시도 횟수 제한
└── config/         Security, 비동기 실행, 정적 파일 캐시 설정
```

| 패키지 | 주요 클래스 | 역할 |
|---|---|---|
| `controller` | `HomeController`, `AuthController`, `SortController`, `AiController`, `ArchiveController`, `CategoryController`, `SearchController`, `InboxController`, `NotificationSettingsController`, `TabController`, `PushController`, `ScreenshotController`, `AccountController`, `GuideController`, `PolicyController` | 화면(Thymeleaf)과 일부 JSON 응답. 한 기능에 컨트롤러 하나 |
| `service` | `UploadService`, `SortService`, `ApplyService`, `AnalysisRequestService`, `AiReviewService`, `ArchiveService`, `FolderSelectionService`, `SearchService`, `InboxService`, `ExpiryService`, `ExpiryNotificationService`, `PushService`, `UserService`, `AccountDeletionService` | 사용자 모드 정리, AI 요청·검토, 보관함, 검색, 만료일 확인, 알림 발송, 가입·탈퇴. 정리 적용은 한 트랜잭션이며 파일은 커밋 뒤에 지움 |
| `service` (비동기) | `AnalysisWorker`, `AnalysisProcessService`, `AnalysisRecoveryScheduler`, `ExpiryNotificationTrigger` | 분석 요청을 **스레드 하나로 순서대로** 처리, 멈춘 분석을 주기적으로 실패 처리, 매일 09:00(Asia/Seoul)과 등록 직후 알림 발송을 시작 |
| `domain` | `User`, `Category`, `Screenshot`, `Draft`, `AnalysisResult`, `Tag`, `PushSubscription`, `NotificationLog`, `PersistentLogin`, `ScreenshotStatus`, `ExpiryStatus`, `DraftAction`, `TagNames` | 엔티티와 상태 전이 규칙. setter 대신 `retry()`, `confirmExpiry(date)` 같은 의미 있는 메서드를 쓰고, "정리 완료는 폴더 필수", "나중에는 미정리·폴더 없음" 같은 규칙을 여기서 지킴 |
| `repository` | `ScreenshotRepository`, `CategoryRepository`, `DraftRepository`, `AnalysisResultRepository`, `TagRepository`, `PushSubscriptionRepository`, `NotificationLogRepository`, `UserRepository`, `ScreenshotSearch` | 데이터 접근. `ScreenshotSearch`가 검색(LIKE) 조건을 만듦 |
| `analysis` | `OcrService`(`TesseractOcrService`), `SensitiveTextMasker`, `AiClassifier`(`FakeAiClassifier`, `GeminiAiClassifier`), `AiGateway`, `AiCallBudget`, `AiRateLimiter`, `UserAiQuota`, `AiResponseParser` | **인터페이스로 교체 가능**한 OCR·AI. 숫자 가리기 → 호출 → 응답 검증. 사용자별(하루 20장)·서비스 전체(분당·하루) 한도 |
| `push` | `PushSender`, `WebPushSender` | VAPID로 웹 푸시 전송. 결과는 `PushOutcome`(성공·구독 만료·실패) |
| `security` | `DeviceRememberMeServices`, `LoginAttemptLimiter`, `SignupLimiter`, `LoginLimitFilter`, `SignupLimitFilter`, `SignInProcessor`, `PushLogoutHandler`, `DeletedAccountFilter` | 자동 로그인(DB 토큰), 로그인·가입 시도 횟수 제한, 가입 직후 로그인, 로그아웃 시 현재 기기 푸시 구독 삭제, 탈퇴 계정의 세션 차단 |
| `config` | `SecurityConfig`, `AsyncConfig`, `StaticCacheConfig` | 보안 규칙, 분석·알림 전용 스레드, 정적 파일 캐시(파일이 바뀌면 주소도 바뀜) |

리소스는 `src/main/resources` 아래에 있습니다.

```
resources
├── application.properties         개발 설정 (.env를 읽음)
├── application-prod.properties    배포 설정
├── templates/                     Thymeleaf 화면 (+ fragments/ 공통 틀, 탭바)
└── static/
    ├── css/                       tokens(색·크기), base, components(버튼 역할), pages, motion, landing
    ├── js/                        스와이프·업로드·검색·알림 등 필요한 화면의 스크립트
    ├── manifest.json, sw.js       홈 화면 추가(PWA), 서비스 워커(푸시 수신)
    └── icons/
```

---

## 5. 데이터베이스 설계

MySQL 8.4, 테이블 11개. 기준은 `docs/erd.md`, 배포용 DDL 전체는 저장소의 [`schema.sql`](schema.sql)입니다. enum은 `VARCHAR`로 저장하고 값 확인은 애플리케이션이 합니다. 엔티티를 바꾸면 `deploy/compare-schema.sh`로 `schema.sql`과 대조합니다.

### ERD

```mermaid
erDiagram
    users ||--o{ category : "폴더"
    users ||--o{ screenshot : "사진"
    users ||--o{ tag : "태그"
    users ||--o{ link : ""
    users ||--o{ push_subscription : "기기"
    category |o--o{ screenshot : "정리 완료일 때만"
    category |o--o{ draft : ""
    category |o--o{ analysis_result : ""
    category |o--o{ link : ""
    screenshot ||--o| draft : "임시 저장"
    screenshot ||--o| analysis_result : "AI 제안"
    screenshot ||--o{ screenshot_tag : ""
    tag ||--o{ screenshot_tag : ""
    screenshot ||--o{ notification_log : "발송 기록"

    users {
        bigint id PK
        varchar email UK
        varchar password_hash "BCrypt"
        datetime storage_agreed_at
        datetime ai_agreed_at "NULL=미동의"
        int notify_days "1~30, 기본 3"
    }
    category {
        bigint id PK
        bigint user_id FK
        varchar name "사용자별 유일"
        bit alert_enabled
        bit favorite
    }
    screenshot {
        bigint id PK
        bigint user_id FK
        bigint category_id FK "정리 완료일 때만"
        varchar file_path UK "UUID 파일명"
        varchar file_hash "사용자별 중복 방지"
        varchar status
        bit later
        varchar expiry_status
        date expiry_date
        datetime used_at
        bigint version "낙관적 락"
    }
    draft {
        bigint screenshot_id PK
        varchar action
    }
    analysis_result {
        bigint screenshot_id PK
        varchar evidence "근거 문장"
        datetime applied_at "NULL=미적용"
    }
    notification_log {
        bigint id PK
        bigint screenshot_id FK
        date target_expiry_date "같은 만료일은 1회만"
        varchar status
        int attempt_count
    }
    push_subscription {
        bigint id PK
        bigint user_id FK
        varchar endpoint_hash UK
    }
```

`persistent_logins`(자동 로그인 토큰)는 FK 없이 `username = users.email`로 연결돼서 그림에서 뺐습니다. `link`는 테이블만 있고 이번 범위에서는 화면과 엔티티를 만들지 않았습니다.

### 테이블 요약

| 테이블 | 핵심 컬럼 | 제약·인덱스 | 설명 |
|---|---|---|---|
| `users` | `email`, `password_hash`, `storage_agreed_at`, `ai_agreed_at`, `notify_days`, `created_at` | UK `email` | 계정. 가입 인원 상한을 이 행 수로 셈 |
| `category` | `user_id`, `name`(30), `alert_enabled`, `favorite` | UK `(user_id, name)` | 폴더. 코드와 DB 이름은 `category`, 화면에서는 "폴더" |
| `screenshot` | `user_id`, `category_id`, `file_path`, `content_type`, `file_hash`, `status`, `later`, `title`, `extracted_text`, `memo`, `taken_on`, `uploaded_at`, `expiry_status`, `expiry_date`, `used_at`, `retry_count`, `analysis_request_id`, `analysis_requested_at`, `version` | UK `file_path`, UK `(user_id, file_hash)`, IDX `(user_id, status, later)`, `(user_id, category_id)`, `(expiry_status, expiry_date)` | 사진과 정리 상태. 파일은 `uploads/`(웹 공개 폴더 밖)에 UUID 이름으로 저장 |
| `draft` | `screenshot_id`(PK), `category_id`, `title`, `memo`, `tags`, `expiry_choice`, `expiry_date`, `action`, `updated_at` | FK `category` ON DELETE SET NULL | 사용자 모드의 임시 저장. 사진당 1개 |
| `analysis_result` | `screenshot_id`(PK), `category_id`, `title`, `tags`, `expiry_date`, `evidence`, `failure_reason`, `applied_at`, `created_at` | FK `category` ON DELETE SET NULL | AI 제안. '정리 적용' 전까지 사진에 반영하지 않음 |
| `tag` | `user_id`, `name`(15) | UK `(user_id, name)` | 사용자별 태그 |
| `screenshot_tag` | `screenshot_id`, `tag_id` | 복합 PK | 사진과 태그 연결 |
| `link` | `user_id`, `category_id`, `url`, `title`, `description` | FK `category` ON DELETE SET NULL | 링크 저장용(이번 범위에서는 미사용) |
| `push_subscription` | `user_id`, `endpoint`, `endpoint_hash`, `p256dh`, `auth` | UK `endpoint_hash` | 알림 받을 기기. 같은 기기를 다른 계정이 구독하면 새 계정으로 옮김 |
| `notification_log` | `screenshot_id`, `target_expiry_date`, `status`, `attempt_count`, `last_attempted_at`, `sent_at` | UK `(screenshot_id, target_expiry_date)` | 발송 기록. 같은 만료일을 두 번 보내지 않게 하고, 재시도는 같은 행의 `attempt_count`를 올림 |
| `persistent_logins` | `series`(PK), `username`, `token`, `last_used` | IDX `username` | Spring Security 자동 로그인 토큰 |

### 설계 포인트

| 설계 포인트 | 내용 |
|---|---|
| 상태 | `screenshot.status`는 `UNORGANIZED` → `ANALYZING` → `REVIEW_PENDING` → `ORGANIZED`(분석 실패는 `ANALYSIS_FAILED`). `later`(나중에)는 상태와 별도의 표시이며 미정리에만 붙음 |
| 불변 규칙 | `ORGANIZED`이면 `category`가 있고 `later=false`, `later=true`이면 `UNORGANIZED`이고 `category=NULL`. DB가 아니라 domain 코드가 지킴 |
| AI 제안 분리 | AI가 낸 폴더·태그·만료일은 `analysis_result`에만 두고, 사용자가 '정리 적용'을 눌러야 `screenshot`에 반영 (7장 ①) |
| 만료일 상태 | `UNCONFIRMED`(미확인) / `CONFIRMED`(확인) / `NONE`(없음). 알림은 확인한 날짜만 사용. "확인 필요", "다가오는 알림", "지난 항목"은 저장하지 않고 계산 |
| 중복 방지 | 업로드는 `(user_id, file_hash)`, 알림은 `(screenshot_id, target_expiry_date)` 유니크. `version` 컬럼으로 중복 적용·동시 수정 방지 |
| 폴더 삭제 | `screenshot`은 서비스가 먼저 '나중에' 상태로 옮김(DB FK는 RESTRICT로 누락 방지). `link`·`draft`·`analysis_result`는 `SET NULL` |
| 사진 삭제 | `draft`, `analysis_result`, `screenshot_tag`, `notification_log`를 함께 지우고 파일은 커밋 뒤에 삭제 |
| 탈퇴 | 사용자의 모든 행을 삭제하므로 가입 상한의 자리가 다시 생깁니다. 파일도 함께 삭제 |
| 알림 연결 | 알림 주소(`push_subscription`)는 계정이 아니라 **기기**에 대응합니다. 계정을 바꾸면 이전 계정과의 연결을 끊습니다(7장 ⑤). |
| 스키마 변경 | 개발은 `ddl-auto=update`, 테스트는 `create-drop`, 배포는 `validate`. 배포 DB는 `schema.sql`을 빈 DB에 한 번 적용하고 이후 변경은 ALTER SQL로 남김(Flyway 미사용) |

---

## 6. API 명세

화면은 Thymeleaf가 렌더링하므로 **화면 경로**와 **JSON·비동기 경로**를 나눠 적었습니다.

- 공통: 아래 "공개" 표시가 없는 경로는 모두 로그인이 필요하고, 모든 POST·PUT은 CSRF 토큰이 필요합니다(비동기 요청 포함).
- 모든 조회·수정·삭제는 서비스에서 **소유자 확인**을 합니다. 본인 것이 아니면 처리하지 않습니다.
- 화면 경로의 POST는 처리 뒤 `redirect:`로 돌아가는 폼 전송입니다.

### 6-1. JSON·비동기 경로

| 메서드 | 경로 | 설명 | 요청 | 응답 |
|---|---|---|---|---|
| POST | `/screenshots` | 스크린샷 업로드. 화면에서 5장씩 나눠 전송 | `multipart/form-data`: `files`(1~5장), `lastModified`(쉼표로 구분한 촬영 시각 참고값) | `200` `{ result, summary }`(성공·중복·실패 결과와 장수 요약), 1~5장이 아니면 `400` |
| GET | `/screenshots/{id}/image` | 본인 사진 원본 보기 | | 이미지 바이너리(`Content-Type`은 저장한 형식) |
| PUT | `/screenshots/{id}/draft` | 사용자 모드 임시 저장(입력이 바뀔 때마다) | JSON `{ categoryId, tags, memo, action, expiryChoice, expiryDate }` | `204`. 입력 오류 `400`, 이미 정리했거나 분석 중이면 `409` `{ message }` |
| GET | `/ai/status.json` | AI 분석 진행 상태(상태 화면이 주기적으로 읽음) | 쿼리 `item`(스크린샷 id, 여러 개) | `200` JSON(항목별 상태·진행) |
| POST | `/push/subscriptions` | 이 기기의 알림 주소 등록 | JSON `{ endpoint, p256dh, auth }` | `204`. 형식 오류 `400`, 푸시 설정 없음 `503`, 같은 기기 동시 요청 `409` `{ message }` |
| POST | `/push/device-check` | 이 기기의 알림 주소가 **다른 계정**에 연결돼 있으면 연결 삭제 | JSON `{ endpoint }` | `204`(결과는 알려 주지 않음) |
| POST | `/push/test` | 로그인한 본인 기기에만 테스트 알림 발송 | | `200` `{ sent, expired, failed }` |
| POST | `/search/results` | 검색어 입력 중 결과 부분만 다시 읽기. 검색어를 주소가 아닌 본문으로 보냄 | 폼 `q`, `folder`(선택) | 결과 목록 HTML 조각 |

오류 응답은 `{ "message": "…" }` 형태입니다.

### 6-2. 화면 경로

**시작·계정**

| 메서드 | 경로 | 설명 |
|---|---|---|
| GET | `/` | 로그아웃 상태: 랜딩(공개), 로그인 상태: 홈 |
| GET | `/login` | 로그인 화면 (공개) |
| POST | `/login` | 로그인. 필드 `email`, `password`, `remember-me`(자동 로그인, 30일). 같은 이메일+IP 5회 실패 시 5분 차단 |
| POST | `/logout` | 로그아웃. 모든 기기의 자동 로그인 토큰과 현재 기기의 푸시 구독 삭제 |
| GET / POST | `/signup` | 가입 화면 / 가입(공개). 가입하면 바로 로그인. 가입 인원 상한과 IP당 1시간 10회 제한 |
| GET | `/welcome` | 가입 직후 홈 화면 추가 안내(한 번) |
| GET | `/privacy`, `/terms` | 개인정보처리방침, 이용약관 (공개) |
| GET / POST | `/settings/withdraw` | 회원 탈퇴 확인 화면 / 비밀번호 확인 후 탈퇴 |

**홈·정리**

| 메서드 | 경로 | 설명 |
|---|---|---|
| GET | `/` | 홈(최근 폴더, 미정리 장수, 업로드·정리하기) |
| GET | `/sort` | 사용자 모드. `later=true`면 '나중에' 항목, `item`으로 시작 위치 지정 |
| GET | `/sort/result` | 사용자 모드 결과 확인 |
| POST | `/sort/apply` | 정리 적용(`item=스크린샷id_임시저장버전`). 한 트랜잭션, 중복 적용 방지 |
| GET | `/ai` | AI 모드: 정리할 사진 선택 |
| POST | `/ai/request` | 분석 요청. 동의 전이면 동의 화면으로, 한도를 넘으면 안내 |
| GET | `/ai/status` | 분석 진행 상태 화면 |
| GET | `/ai/review` | 분석 결과 최종 확인 |
| POST | `/ai/review/apply` | AI 모드 정리 적용 |

**보관함·폴더·검색**

| 메서드 | 경로 | 설명 |
|---|---|---|
| GET | `/archive` | 보관함(폴더 격자) |
| GET | `/archive/categories/{id}` | 폴더 안의 사진 |
| GET | `/archive/later` | '나중에' 사진 |
| POST | `/archive/categories/{id}/remove` | 선택한 사진을 폴더에서 빼기('나중에'로 이동). 만료일 경고 장수 `removeAck` 확인 |
| POST | `/archive/categories/{id}/delete-selected` | 선택한 사진 삭제 |
| POST | `/archive/later/delete-selected` | '나중에'에서 선택한 사진 삭제 |
| GET | `/archive/screenshots/{id}` | 사진 상세 |
| POST | `/archive/screenshots/{id}/expiry` | 상세에서 만료일 지정(`choice`, `date`) |
| POST | `/archive/screenshots/{id}/remove` | 상세에서 폴더에서 빼기 |
| GET / POST | `/archive/screenshots/{id}/delete` | 삭제 확인 화면 / 삭제 |
| GET | `/categories` | 폴더 편집 |
| POST | `/categories` | 폴더 추가 |
| POST | `/categories/{id}/rename` | 폴더 이름 변경 |
| GET / POST | `/categories/{id}/delete` | 폴더 삭제 확인 / 삭제 |
| GET | `/search` | 검색 화면 |
| POST | `/search` | 검색(JavaScript 없이 보낸 경우). 검색어는 본문으로만 받고 기록하지 않음 |

**알림·설정**

| 메서드 | 경로 | 설명 |
|---|---|---|
| GET | `/notifications` | 알림 탭(확인 필요, 다가오는 알림, 지난 항목). `all`로 펼칠 구역 지정 |
| GET / POST | `/notifications/{id}/expiry` | 만료일 지정 화면 / 지정(`choice`: 등록·나중에 확인·없음, `date`) |
| GET / POST | `/notifications/{id}/used` | 사용 완료 확인 / 사용 완료 처리 |
| GET | `/settings` | 설정 탭 |
| GET / POST | `/settings/notifications` | 알림 설정 화면 / (`/folders/{id}`로 폴더별 켜기·끄기, `/days`로 알림 일수) |
| GET / POST | `/settings/ai` | AI 분석 동의 변경·철회 |
| GET | `/settings/home-screen` | 홈 화면 추가 안내 |
| POST | `/guide/next`, `/guide/skip`, `/guide/finish`, `/guide/replay` | 첫 방문 탭 안내: 다음, 건너뛰기, 시작하기, 다시 보기 |
| GET | `/push` | 예전 알림 시험 주소. 알림 설정으로 이동 |

정적 파일(`/css/**`, `/js/**`, `/icons/**`, `/manifest.json`, `/sw.js`)과 `/error`도 로그인 없이 열립니다.

---
 
## 7. 주요 설계 사항
 
### ① AI는 제안만 하고, 결정은 사용자가 한다
AI가 폴더·태그·만료일을 제안하지만 저장은 항상 사용자가 확인한 뒤에 합니다. AI가 틀려도 잘못된 정보가 조용히 저장되지 않게 하려는 원칙입니다.
 
### ② 개인정보는 최소한으로 다룬다
- 사진 속 숫자는 가린 뒤에 AI로 보냅니다. (완벽하지는 않다는 한계를 10장에 적었습니다.)
- 검색어는 서버에 기록하지 않습니다.
- Tesseract는 AI 분석을 할 때만 실행하고, 사용자 모드의 사진은 AI로 보내지 않습니다.
- 탈퇴하면 사용자 정보가 삭제됩니다.
- 서버 운영 중 DB를 볼 때는 읽기 전용 세션으로 접속하고, 열람하면 안 되는 개인정보 컬럼을 `docs/ops.md`에 정해 뒀습니다.
 
### ③ 동시에 가입해도 인원 상한을 넘지 않는다
"자리가 있는지 확인 → 저장"을 여러 요청이 동시에 하면 모두 "자리 있음"으로 판단해 상한을 넘길 수 있습니다. 6명이 동시에 가입하는 테스트를 만들어 **남은 자리만큼만 가입되는지** 확인했습니다.
 
### ④ 알림이 실패해도 놓치지 않게 재시도한다
알림은 네트워크나 푸시 서버 사정으로 한 번 실패할 수 있습니다. 쿠폰 만료를 놓치지 않게 해 주는 것이 서비스의 핵심이라서 즉시 발송 경로에는 재시도를 넣었습니다. 매일 오전 9시 발송은 다음 날 다시 대상이 됩니다.
 
### ⑤ 계정을 바꿔도 이전 계정의 알림이 오지 않게 한다
알림 주소는 계정이 아니라 **기기**에 연결됩니다. A가 쓰던 폰에서 B로 로그인하면 서버에는 여전히 A의 기기로 남아 A의 알림이 B 화면에 올 수 있었습니다.
- 로그인한 홈 화면과 가입 직후 화면에서 이 기기의 알림 주소를 `POST /push/device-check`로 보냅니다.
- 서버는 그 주소가 **다른 계정**에 연결돼 있으면 연결을 삭제합니다.
- DB 구조는 바꾸지 않았고, 알림 발송·재시도 로직도 그대로입니다.
- 남는 한계: 로그인 화면만 켜 둔 동안은 이전 계정 알림이 계속 올 수 있고, 이미 보낸 알림은 되돌릴 수 없습니다. 이전 계정으로 돌아가면 `알림 허용`을 다시 눌러야 합니다.
 
### ⑥ 정적 파일은 오래 캐시하되, 바뀌면 새로 받게 한다
속도를 위해 CSS·JS·이미지를 브라우저에 오래 저장하게 했습니다. 파일 주소가 그대로면 고친 화면이 사용자에게 안 보이므로, 파일이 바뀌면 주소도 바뀌게 해서 새로 받도록 했습니다.
 
### ⑦ 서버에서 빌드하지 않고, 맥에서 만든 이미지를 보낸다
서버는 메모리 2GB(스왑 2GB)이고 MySQL과 앱만으로 이미 약 1.0~1.1GB를 씁니다. 여기서 Gradle·Docker 빌드까지 하면 서비스가 느려지거나 멈출 수 있어서, 맥에서 이미지를 만들어 보내는 방식을 택했습니다. 맥에서 확인한 것과 같은 이미지가 올라가는지 커밋 번호와 `sha256`으로 확인할 수 있는 장점도 있습니다.
 
### ⑧ 배포 절차 자동화와 되돌리기
`scripts/deploy.sh`가 다음을 순서대로 처리합니다.
 
1. 커밋·푸시된 깨끗한 `main`인지 확인 (아니면 중단)
2. 실행 여부 확인 (`계속할까요? (y/N)`)
3. 맥에서 Docker 이미지 빌드
4. SSH로 EC2 서버에 이미지 전송
5. 서버에서 `docker compose up -d app`으로 새 버전으로 교체
 
문제가 생기면 이전 이미지로 되돌립니다: `APP_TAG=이전태그 docker compose up -d app`.
단, 푸시하면 자동으로 배포되는 **CI/CD는 아닙니다**. 배포 시작은 사람이 직접 합니다(10장 참고).
 
---
 
## 8. 실행 방법과 배포
 
### 1) 로컬 실행
 
```bash
# MySQL (로컬 개발용 compose가 있다면 그것을 사용하세요)
./gradlew bootRun
```
 
> 필요한 환경 변수(DB 접속, Gemini 키, VAPID 키 등)는 비밀 값이라 저장소에 넣지 않습니다. 이름만 정리해 두세요.
 
### 2) 주요 설정
 
| 설정 | 기본값 | 설명 |
|---|---|---|
| `app.signup.max-users` (`APP_SIGNUP_MAX_USERS`) | 5 | 가입 인원 상한 |
| `app.ai.user-daily-limit` | 20 | 1인 하루 AI 분석 장수 |
| `app.ai.per-minute-limit` | 10 | 서비스 전체 분당 AI 호출 수 |
| `app.ai.daily-call-limit` | 300 | 서비스 전체 하루 AI 호출 수 |
 
`.env`를 바꾸면 `docker compose up -d app`으로 반영합니다(`restart`로는 반영되지 않습니다).
 
### 3) 배포
 
```bash
./scripts/deploy.sh      # 맥에서 실행 (서버에서 실행하지 않음)
```
 
운영 명령(로그 보기, 읽기 전용 DB 조회, 상태 확인)과 하면 안 되는 일은 [`docs/ops.md`](docs/ops.md), 배포 절차는 [`docs/deploy.md`](docs/deploy.md)에 정리했습니다.
 
---
 
## 9. 테스트
 
```bash
./gradlew test
```
 
- 자동 테스트 **498개** (실패 0, 건너뜀 1).
- 동시 가입 상한, 알림 재시도, 계정 전환 시 알림 연결 정리 같은 **동작을 눈으로 확인하기 어려운 부분**을 테스트로 고정했습니다.
- 자동 테스트 외에 **실제 아이폰**에서 랜딩, 가입·로그인, 홈 화면 앱, 보관함, 검색, 알림, 계정 전환 시나리오를 직접 확인했습니다.
 
---
 
## 10. 한계와 개선 계획
 
### 알고 있는 한계
 
| 한계 | 설명 |
|---|---|
| 알림 중복 | 드물게 같은 알림이 두 번 올 수 있습니다. |
| 재발송 없음 | 즉시 발송이 두 번 실패하면 다시 보내지 않습니다. |
| 숫자 가림 | 불완전해서 가려지지 않는 숫자가 있을 수 있습니다. |
| 무료 AI 한도 | 1인 하루 20장 등 한도가 있고, 사용량 카운터는 재시작하면 초기화됩니다. |
| 글자 검색 | 사용자 모드로 정리한 사진은 사진 속 글자로 검색할 수 없습니다. |
| 배포 | 완전한 CI/CD가 아니며, 컨테이너 교체 시 잠깐 끊길 수 있습니다. |
| 약관 | 개인정보처리방침과 이용약관은 정식 공개 전에 갖춰야 합니다. |
 
### 개선 계획
 
| 우선순위 | 항목 | 내용 |
|---|---|---|
| 높음 | **CI/CD** | GitHub Actions로 푸시 시 테스트와 배포를 자동 실행 |
| 높음 | **개인정보처리방침·이용약관** | 수집 항목, 보관 기간, 제3자 제공(Gemini)을 명시하고 정식 공개 전 적용 |
| 중간 | **알림 보완** | 중복 방지, 실패 시 재발송 정책 정리 |
| 중간 | **사용량 카운터 영속화** | 재시작해도 초기화되지 않도록 DB로 이동 |
| 중간 | **앱 자동 업로드** | 휴대폰의 새 스크린샷을 자동으로 올리기 (웹만으로는 어려워 네이티브 연동 필요) |
| 중간 | **AI 검색 확대** | 사용자 모드 사진까지 글자 검색 범위 확대 |
| 낮음 | **폴더 즐겨찾기·운영 화면** | 즐겨찾기한 폴더를 상단에 두기, 관리자 화면 |
| 낮음 | **유료 구독** | AI 한도 확대와 연계 |
 
---
 
## 11. 프로젝트를 통해 학습한 내용

- **범위를 정하고 줄이는 일:** 마감(12/6)이 정해져 있어서 "무엇을 만들지"만큼 "무엇을 뺄지"를 정해야 했습니다. 링크 기능과 비로그인 체험 등은 범위에서 빼고, 줄이는 순서를 미리 정해 두었습니다. 빼기로 한 기능은 화면에도 자리를 만들지 않아 발표 때 설명이 어긋나지 않게 했습니다.
- **서비스를 직접 운영하며 알게 된 것들:** 기능을 만드는 것보다 배포, 운영, 장애 대응이 더 많은 판단을 요구했습니다. 서버 메모리 한계 때문에 빌드 위치를 정했고, 접속·DB 조회 규칙은 `docs/ops.md`로 남겼습니다.
- **Docker 이미지 기반 배포:** 소스 코드가 아니라 실행 환경까지 포장한 이미지를 배포하면 로컬에서 확인한 것과 같은 결과가 서버에서 실행되고, 이전 이미지로 되돌릴 수 있습니다. 커밋 번호와 `sha256`으로 같은 이미지인지도 확인할 수 있습니다.
- **웹 푸시와 PWA:** 서비스 워커와 VAPID로 앱이 꺼져 있어도 알림을 보내는 구조를 이해했습니다. 알림 주소가 계정이 아니라 **기기**에 묶여서 계정을 바꾸면 이전 계정의 알림이 오는 문제를 겪었고, 기기 확인 요청(`/push/device-check`)으로 풀었습니다. 그래도 남는 한계는 숨기지 않고 `docs/known-issues.md`에 적었습니다.
- **동시성 문제와 검증:** 가입 인원 상한처럼 "확인 후 저장" 구조는 동시 요청에서 깨질 수 있습니다. 동시 가입 테스트로 동작을 고정했습니다.
- **외부 서비스는 실패한다고 가정하기:** 무료 AI(Gemini)는 한도가 있고 응답 형식을 어기거나 일시 오류를 낼 수 있습니다. 그래서 응답을 검증하고, 사용자·분당·하루 한도를 두고, 재분석은 1회로 제한했습니다. 푸시 발송도 같은 이유로 실패한 기기에만 다시 보냅니다.
- **개인정보를 최소한으로 다루는 설계:** 숫자 가리기, 검색어 미기록, 읽기 전용 운영 접속, 탈퇴 시 삭제처럼 서비스 전반에 걸친 원칙을 정했습니다. 완벽하지 않은 부분(숫자 가림 등)은 한계로 밝혔습니다.
- **AI와 함께 개발하는 방식:** 무엇을 만들지 기획하고 결정하는 일은 사람이, 구현은 Claude Code가 맡고, 자동 테스트와 실제 기기 확인으로 검증했습니다. 결정과 가정을 `CLAUDE.md`와 `docs/`에 기록해 두니 작업을 이어 갈 때 기준이 흔들리지 않았습니다. AI가 코드를 써도 요구사항을 정하고 결과를 확인하는 책임은 개발자에게 있다는 점을 느꼈습니다.
- **사용자 입장에서의 설계:** 사용 흐름(올리기, 정리, 검색, 알림)에 맞춰 화면과 문구, 버튼 위치를 반복해서 다듬었고, "카테고리"를 "폴더"로 바꾸는 것처럼 용어 하나도 사용자 기준으로 정했습니다.
