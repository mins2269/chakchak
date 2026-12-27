# ERD (2026-12-01 승인)

## 1. 관계

```
users 1 ─┬─ N category
         ├─ N screenshot ─┬─ 0..1 draft
         │                ├─ 0..1 analysis_result
         │                ├─ N    screenshot_tag N ── 1 tag
         │                └─ N    notification_log
         ├─ N tag
         ├─ N link
         └─ N push_subscription

category 0..1 ── N screenshot / link / draft / analysis_result
persistent_logins : FK 없음 (username = users.email)
```

## 2. 컬럼
`PK id`는 `BIGINT` 자동 증가다. `?`는 NULL 허용, 시각은 `DATETIME(6)`, 날짜는 `DATE`, enum은 `VARCHAR(20)`이다.

### users
| 컬럼 | 타입 | 비고 |
|---|---|---|
| id | PK | |
| email | VARCHAR(254) | UNIQUE |
| google_sub | VARCHAR(255) ascii_bin | 구글 계정 고유 번호(sub). 필수, 유니크 |
| storage_agreed_at | 시각 | |
| ai_agreed_at | 시각? | NULL = 미동의 |
| notify_days | INT | 기본 3, 1~30 |
| created_at | 시각 | |

### category
| 컬럼 | 타입 | 비고 |
|---|---|---|
| id | PK | |
| user_id | FK | |
| name | VARCHAR(30) | |
| alert_enabled | BOOLEAN | 기본 false |
| favorite | BOOLEAN | 기본 false |
| created_at | 시각 | |

### screenshot
| 컬럼 | 타입 | 비고 |
|---|---|---|
| id | PK | |
| user_id | FK | |
| category_id | FK? | `ORGANIZED`일 때만 값 있음 |
| file_path | VARCHAR(255) | UUID 파일명, UNIQUE |
| content_type | VARCHAR(50) | 이미지 응답용 |
| file_hash | VARCHAR(64) | SHA-256 |
| status | enum | UNORGANIZED, ANALYZING, REVIEW_PENDING, ANALYSIS_FAILED, ORGANIZED |
| later | BOOLEAN | |
| title | VARCHAR(200)? | |
| extracted_text | TEXT? | 원문 |
| memo | VARCHAR(1000)? | |
| taken_on | 날짜 | |
| uploaded_at | 시각 | |
| expiry_status | enum | UNCONFIRMED, CONFIRMED, NONE |
| expiry_date | 날짜? | CONFIRMED일 때만 값 있음 |
| used_at | 시각? | 값이 있으면 사용 완료 |
| retry_count | INT | 0 또는 1 |
| analysis_request_id | VARCHAR(36)? | 늦은 응답 차단 |
| analysis_requested_at | 시각? | 멈춘 분석 판정 |
| version | BIGINT | 중복 적용·동시 수정 방지 |

### draft (임시 저장)
| 컬럼 | 타입 | 비고 |
|---|---|---|
| screenshot_id | PK, FK | 스크린샷당 1개 |
| category_id | FK? | |
| title | VARCHAR(200)? | |
| memo | VARCHAR(1000)? | |
| tags | VARCHAR(500)? | 쉼표 구분 |
| expiry_choice | enum? | REGISTER, CHECK_LATER, NONE |
| expiry_date | 날짜? | |
| action | enum | ORGANIZE, LATER, DELETE |
| updated_at | 시각 | |

### analysis_result
| 컬럼 | 타입 | 비고 |
|---|---|---|
| screenshot_id | PK, FK | 최신 결과 1개 |
| category_id | FK? | NULL = '해당 없음' |
| title | VARCHAR(200)? | |
| tags | VARCHAR(500)? | 쉼표 구분 |
| expiry_date | 날짜? | |
| evidence | VARCHAR(1000)? | 근거 문장 |
| failure_reason | enum? | 값이 있으면 실패 기록 |
| applied_at | 시각? | NULL = 미적용 |
| created_at | 시각 | |

### 나머지
| 테이블 | 컬럼 |
|---|---|
| tag | id, user_id, name VARCHAR(15) |
| screenshot_tag | screenshot_id, tag_id (복합 PK) |
| link | id, user_id, category_id?, url VARCHAR(2048), title VARCHAR(300)?, description VARCHAR(1000)?, created_at |
| push_subscription | id, user_id, endpoint VARCHAR(2048), endpoint_hash VARCHAR(64), p256dh VARCHAR(200), auth VARCHAR(100), created_at |
| notification_log | id, screenshot_id, target_expiry_date, status(PENDING, SENT, FAILED), attempt_count, last_attempted_at?, sent_at? |
| persistent_logins | series VARCHAR(64) PK, username VARCHAR(254), token VARCHAR(64), last_used TIMESTAMP |

## 3. 유니크 제약과 인덱스
| 유니크 | 목적 |
|---|---|
| users(email) | 중복 가입 방지 |
| users(google_sub) | 구글 계정 하나에 계정 하나 |
| category(user_id, name) | 사용자별 이름 중복 금지 |
| screenshot(file_path) | 파일 중복 참조 방지 |
| screenshot(user_id, file_hash) | 중복 업로드 방지 |
| tag(user_id, name) | 태그 중복 방지 |
| push_subscription(endpoint_hash) | 같은 기기 중복 등록 방지 |
| notification_log(screenshot_id, target_expiry_date) | 같은 만료일 중복 발송 방지. 재시도는 같은 행 갱신 |

- 인덱스: screenshot(user_id, status, later), screenshot(user_id, category_id), screenshot(expiry_status, expiry_date), persistent_logins(username)

## 4. 상태 규칙 (domain에서 지킨다)
| 조건 | 반드시 |
|---|---|
| `status=ORGANIZED` | `category`가 있고 `later=false` |
| `later=true` | `status=UNORGANIZED`이고 `category=NULL` |

- '나중에' 적용: `status=UNORGANIZED`, `later=true`, `category=NULL`. 알림에서 제외하고, 확인한 만료일은 보관한다.

## 5. 소유자 확인
- `category`를 연결하는 모든 요청(정리 적용, 임시 저장, 검토 수정, 링크 추가·수정 등)은 서비스에서 로그인 사용자의 폴더인지 확인한다.

## 6. 삭제 규칙
| 삭제 대상 | 처리 |
|---|---|
| 스크린샷 | draft, analysis_result, screenshot_tag, notification_log 함께 삭제. 파일은 커밋 후 삭제 |
| 폴더: screenshot | 서비스가 '나중에' 적용과 같게 변경. DB FK는 RESTRICT(처리 누락 방지) |
| 폴더: link, draft, analysis_result | category=NULL (`SET NULL`) |
| 태그 | screenshot_tag 연결 삭제 |
| 회원 탈퇴 | 사용자의 모든 행 삭제, `persistent_logins`는 서비스가 이메일로 삭제, 파일은 커밋 후 삭제 |
| 로그아웃: persistent_logins | 해당 이메일의 토큰 전부 삭제 |
| 로그아웃: push_subscription | 현재 기기의 구독만 삭제 (12/3 푸시 작업) |
| 정리 적용 | 해당 draft 삭제 |
| AI 동의 철회 | extracted_text 비움, 미적용 성공 결과 삭제, 적용 결과는 evidence만 비움, 실패 기록 유지 |
| 만료된 구독 | 해당 push_subscription 삭제 |

- 같은 기기(endpoint)를 다른 계정이 구독하면 기존 행을 새 계정으로 옮긴다.

## 7. 가정
1. 이메일은 앞뒤 공백을 제거하고 소문자로 저장한다.
2. 시각은 UTC로 저장하고 '오늘'은 Asia/Seoul 기준이다.
3. 폴더·태그 이름은 대소문자를 구분하지 않는다. '나중에', '분류 없음', '해당 없음'은 폴더 이름으로 쓸 수 없다.
4. 제목이 없으면 화면에 촬영일을 대신 보여준다.
5. 임시 저장은 별도의 세션 테이블 없이, draft가 남은 항목으로 이어서 한다.
6. 스크린샷의 category는 `ORGANIZED`일 때만 값이 있다. 그 전의 선택값은 draft와 analysis_result에만 둔다.
7. 쓰이지 않는 태그는 지우지 않는다.
8. 같은 링크 URL은 중복 저장할 수 있다.
9. 여러 기기 중 한 곳이라도 발송에 성공하면 SENT다. 구독이 없으면 발송 기록을 만들지 않는다.
10. 예전에 알림을 보낸 날짜로 되돌리면 다시 보내지 않는다.
11. '나중에' 항목을 AI 모드로 보내면 `분석 중`·`검토 대기`가 되면서 `later=false`가 된다.
12. 분석 실패 항목에 '나중에'를 적용해도 재시도 횟수와 실패 기록은 남는다. 다시 AI로 보내면 재시도 1회로 센다.
13. applied_at은 `ORGANIZED`로 적용할 때만 기록한다. '나중에'를 적용한 제안은 미적용으로 남아 재사용한다.
14. 이미 확인한 만료일은 다시 정리할 때 '등록'을 누르지 않아도 확인 상태로 남는다.
    - 날짜 칸에는 AI 제안보다 확인한 만료일을 먼저 보여준다.
    - 사용자는 날짜를 수정하거나 '만료일 없음'을 고를 수 있다.
    - 이미 '만료일 없음'인 항목은 그 상태를 유지한다.
15. '올린 총 장수'는 사용자가 업로드한 스크린샷 중 현재 남아 있는 장수다(삭제한 것은 제외). 올린 수와 그중 정리한 수를 보여준다.
16. 사용자 모드에는 제목 입력이 없고, 화면에는 촬영일을 보여준다.
17. 태그는 쉼표로 구분하며, 스크린샷당 최대 7개이고 각 15자까지다.
18. 정리하려면 폴더가 필수다.
    - 아무것도 입력하지 않은 항목은 결과에서 빼고 미정리로 둔다.
    - 태그·메모만 적고 폴더를 고르지 않은 항목이 있으면 "폴더를 골라 주세요"라고 안내하고 적용을 막는다.
    - '나중에'와 삭제는 폴더가 필요 없다.
19. OCR은 AI 동의 후 분석할 때 실행하며, 업로드 때는 하지 않는다.
20. AI 모드 버튼, 폴더 즐겨찾기, 알림 켜기는 12/2에 만들지 않는다.
21. 저장 한도 500장은 현재 저장된 장수 기준이다.
22. 메모는 사용자가 직접 적는다. AI는 메모를 제안하지 않으며 analysis_result에 메모를 두지 않는다.
23. 결과의 '수정'은 사용자 모드의 해당 항목으로 돌아가서 한다.
24. 결과를 본 뒤 임시 저장이 하나라도 바뀌면 아무것도 적용하지 않고 다시 보여준다. 확인 값은 draft.updated_at이다.
25. '나중에'를 적용하면 적어 둔 태그·메모를 스크린샷에 남긴다. 다시 정리할 때 미리 채운다.
26. `analysis_result.failure_reason`은 `NO_TEXT`, `OCR_FAILED`, `AI_FAILED`, `RATE_LIMITED`(429가 계속됨), `DAILY_LIMIT`(앱의 하루 호출 한도 소진), `INVALID_RESPONSE`, `TIMEOUT`이다. 글자가 거의 없어 실패한 경우(`NO_TEXT`)는 다시 분석해도 같으므로 재시도하지 않고 직접 정리만 안내한다. 기준은 공백 제외 10자 미만이다.
27. 재시도 횟수(`retry_count`)는 실패한 기록이 있는 항목을 다시 AI로 보낼 때 올린다. 한 번의 분석 안에서 일시 오류(503, 429)를 다시 호출하는 것은 세지 않는다.
28. 만료일(`expiry_date`)에는 근거 문장(`evidence`)이 반드시 있어야 한다. 이미 적용한 제안은 근거 문장만 지우고 남긴다.
29. 정리 완료 상태에서 폴더 삭제로 미정리·'나중에'가 된 항목에는 적용한 옛 `analysis_result`가 남는다. 다시 분석하면 이 행을 새 결과로 대체하고 `applied_at`을 비운다. 재시도로 세지 않는다.
30. `extracted_text`는 TEXT 컬럼에 맞게 앞 20,000자까지만 저장한다.
