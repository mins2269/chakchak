# 운영 안내서 (숫자만 확인하기)

서비스 운영자가 서버에서 **개인정보를 보지 않고** 상태를 확인하는 방법이다.
서버 구성과 배포 절차는 `docs/deploy.md`를 따른다. 컬럼 기준은 `schema.sql`이다.

## 1. 접속

### 서버와 프로젝트 폴더
Mac에서 실행한다. 키 파일 경로는 자신의 것으로 바꾼다. 접속 주소는 `docs/deploy.md` 4-1과 같다.
```bash
ssh -i ~/.ssh/chakchak-key.pem ubuntu@43.200.238.6
```
접속한 서버에서:
```bash
cd ~/chakchak
```
서버의 `.env`에는 `COMPOSE_FILE=compose.prod.yaml`이 있어 `docker compose`가 배포 구성을 쓴다.

### MySQL (읽기 전용 세션)
```bash
docker compose exec mysql sh -c 'MYSQL_PWD="$MYSQL_PASSWORD" mysql -u"$MYSQL_USER" --default-character-set=utf8mb4 --init-command="SET SESSION TRANSACTION READ ONLY" "$MYSQL_DATABASE"'
```
- 비밀번호를 입력하거나 적을 필요가 없다. 컨테이너가 서버 `.env`의 값을 받아 쓴다.

| 컨테이너 환경 변수 | 서버 `.env`의 항목 |
|---|---|
| `MYSQL_USER` | `DB_USER` |
| `MYSQL_PASSWORD` | `DB_PASSWORD` |
| `MYSQL_DATABASE` | `DB_NAME` |

- root(`DB_ROOT_PASSWORD`)는 조회에 쓰지 않는다.
- `--init-command`는 실수로 쓰는 것을 막는 장치다. 계정 자체에는 쓰기 권한이 있으므로 이 옵션을 빼거나 `SET SESSION TRANSACTION READ WRITE`를 실행하지 않는다.
- 나갈 때는 `exit`.

## 2. 조회 쿼리

### 지킬 것
- 아래 컬럼은 **조회하지 않는다.** `SELECT *`도 쓰지 않는다.

| 테이블 | 개인정보이거나 비밀인 컬럼 |
|---|---|
| `users` | `email`, `password_hash` |
| `category` | `name` |
| `screenshot` | `file_path`, `file_hash`, `title`, `extracted_text`, `memo` |
| `draft` | `title`, `memo`, `tags` |
| `analysis_result` | `title`, `tags`, `evidence` |
| `tag` | `name` |
| `link` | `url`, `title`, `description` |
| `push_subscription` | `endpoint`, `endpoint_hash`, `p256dh`, `auth` |
| `persistent_logins` | `series`, `username`(이메일), `token` |

- 시각 컬럼(`DATETIME`)은 **UTC**로 저장한다(`hibernate.jdbc.time_zone=UTC`). 한국 날짜는 9시간을 더해 구한다.
- `DATE` 컬럼(`expiry_date`, `taken_on`, `target_expiry_date`)은 한국 날짜 그대로다.
- 사용자가 적으면 숫자만으로도 누구인지 짐작할 수 있다. 결과를 밖에 공유할 때는 합계만 쓴다.

### 2-1. 계정 수
지금 있는 계정이다. 탈퇴한 계정은 행이 지워져 세지 않는다.
```sql
SELECT COUNT(*) AS accounts FROM users;
```
사진을 1장 이상 가진 계정:
```sql
SELECT COUNT(DISTINCT user_id) AS accounts_with_photos FROM screenshot;
```
최근 7일 안에 사진을 올린 계정:
```sql
SELECT COUNT(DISTINCT user_id) AS uploaded_last_7_days
FROM screenshot
WHERE uploaded_at >= UTC_TIMESTAMP() - INTERVAL 7 DAY;
```
마지막 접속 시각은 저장하지 않으므로 "접속한 계정 수"는 알 수 없다.

### 2-2. 날짜별 가입 수 (한국 날짜)
```sql
SELECT DATE(created_at + INTERVAL 9 HOUR) AS signup_date, COUNT(*) AS signups
FROM users
GROUP BY signup_date
ORDER BY signup_date;
```
남아 있는 계정만 센다.

### 2-3. 계정당 사진 수 분포
계정 식별자 대신 많은 순서의 순번만 보여준다.
```sql
SELECT ROW_NUMBER() OVER (ORDER BY photos DESC) AS no, photos
FROM (SELECT COUNT(s.id) AS photos
      FROM users u LEFT JOIN screenshot s ON s.user_id = u.id
      GROUP BY u.id) AS per_user
ORDER BY no;
```
구간별 계정 수:
```sql
SELECT CASE WHEN photos = 0 THEN '0'
            WHEN photos <= 10 THEN '1-10'
            WHEN photos <= 50 THEN '11-50'
            WHEN photos <= 200 THEN '51-200'
            ELSE '201-500' END AS photo_range,
       COUNT(*) AS accounts
FROM (SELECT COUNT(s.id) AS photos
      FROM users u LEFT JOIN screenshot s ON s.user_id = u.id
      GROUP BY u.id) AS per_user
GROUP BY photo_range
ORDER BY MIN(photos);
```

### 2-4. AI 분석 사진 수
`analysis_result`는 **사진마다 최신 결과 한 행**이다. `failure_reason`이 비어 있으면 AI 제안, 값이 있으면 실패 기록이다.
```sql
-- 오늘 (한국 날짜)
SELECT COALESCE(failure_reason, 'SUGGESTED') AS result, COUNT(*) AS photos
FROM analysis_result
WHERE DATE(created_at + INTERVAL 9 HOUR) = DATE(UTC_TIMESTAMP() + INTERVAL 9 HOUR)
GROUP BY result;

-- 전체
SELECT COALESCE(failure_reason, 'SUGGESTED') AS result, COUNT(*) AS photos
FROM analysis_result
GROUP BY result;
```
| `result` | 뜻 |
|---|---|
| `SUGGESTED` | AI 제안을 받았다 |
| `NO_TEXT` | 글자가 거의 없다 (AI에 보내지 않음) |
| `OCR_FAILED` | 글자 읽기 실패 (AI에 보내지 않음) |
| `DAILY_LIMIT` | 앱의 하루 호출 한도 소진 |
| `RATE_LIMITED` | 429가 계속됨 |
| `AI_FAILED`, `INVALID_RESPONSE` | AI 호출 실패, 응답 형식 오류 |
| `TIMEOUT` | 시간 안에 끝나지 않음 |

**이 숫자는 AI 호출 수나 한도 사용량이 아니다.** 사진을 지우거나 탈퇴하면 행이 사라지고, AI 동의를 철회하면 적용하지 않은 결과가 지워지며, 다시 분석하면 같은 행을 덮어쓴다.

지금 분석 중이거나 확인을 기다리는 사진:
```sql
SELECT status, COUNT(*) AS photos
FROM screenshot
WHERE status IN ('ANALYZING', 'REVIEW_PENDING', 'ANALYSIS_FAILED')
GROUP BY status;
```

### 2-5. 알림 발송 (최근 7일)
```sql
SELECT status, COUNT(*) AS notifications, SUM(attempt_count) AS attempts
FROM notification_log
WHERE last_attempted_at >= UTC_TIMESTAMP() - INTERVAL 7 DAY
GROUP BY status;
```
| `status` | 뜻 |
|---|---|
| `SENT` | 기기 한 곳 이상에 보냈다 (푸시 서비스가 받았다는 뜻이며, 화면에 보였는지는 알 수 없다) |
| `FAILED` | 모두 실패했다. 같은 만료일은 다시 보내지 않는다 |
| `PENDING` | 보내는 중. 오래 남아 있으면 처리 도중 멈춘 것이다 |

- 한 행은 사진의 만료일 하나다. 기기 수가 아니다.
- 구독한 기기가 없으면 기록을 만들지 않는다. 모든 기기의 구독이 만료된 경우에는 기록을 지운다.
- 사진을 지우거나 탈퇴하면 그 기록도 지워진다.

### 2-6. 알림이 켜진 폴더 수
```sql
SELECT SUM(alert_enabled = 1) AS alert_on, SUM(alert_enabled = 0) AS alert_off
FROM category;
```
알림을 구독한 계정과 기기 수:
```sql
SELECT COUNT(DISTINCT user_id) AS accounts, COUNT(*) AS devices
FROM push_subscription;
```

### 2-7. 가입 제한과 현재 인원
- **가입 인원 상한:** `app.signup.max-users`(기본 5). 계정 수가 이 값 이상이면 새 가입을 막는다. 로그인과 기존 계정에는 영향이 없고, 탈퇴하면 자리가 생긴다. 시험용 계정도 센다.
- 현재 인원:
```sql
SELECT COUNT(*) AS accounts FROM users;
```
- **같은 IP의 가입 요청 제한:** 1시간에 10번(`SignupLimiter.MAX_REQUESTS`, 코드의 상수). 실패한 요청도 세고, 앱을 다시 시작하면 사라진다.

#### 상한 바꾸기 (이미지를 다시 만들지 않음)
서버의 `~/chakchak/.env`에 `APP_SIGNUP_MAX_USERS=20`처럼 한 줄을 추가하거나 있는 줄의 숫자를 고치고(같은 이름의 줄은 하나만 둔다), `docker compose up -d app`을 실행한다. `compose.prod.yaml`이 이 값을 앱 컨테이너의 환경 변수로 넘기고, 값이 바뀌었으므로 같은 이미지로 앱 컨테이너만 다시 만든다. `docker compose restart app`은 `.env`를 다시 읽지 않으므로 쓰지 않는다. 줄이 없거나 값이 비어 있으면 5이고, 숫자가 아닌 값을 넣으면 앱이 시작되지 않는다. 적용은 `docker compose exec app printenv APP_SIGNUP_MAX_USERS`로 확인하고 `docker compose logs --since 2m app | grep -E "Started|ERROR"`로 시작을 확인한다. 앱이 다시 시작되는 동안 잠시 접속이 안 되고, 메모리에 있는 1인당 AI 하루 사용량 등이 0으로 돌아가며, 이전 앱 로그는 볼 수 없게 된다. 상한을 현재 인원보다 낮춰도 기존 계정은 그대로다. 이 방식은 가입 상한 기능이 들어간 버전을 한 번 배포한 뒤부터 쓸 수 있다.

그 밖의 한도(`application.properties`):

| 항목 | 설정 | 값 |
|---|---|---|
| 1인당 하루 AI 분석 | `app.ai.user-daily-limit` | 20장 (서울 자정 초기화) |
| 서비스 전체 AI 하루 호출 | `app.ai.daily-call-limit` | 300회 |
| 서비스 전체 AI 분당 호출 | `app.ai.per-minute-limit` | 10회 |
| 1인당 저장 | 코드 | 500장 |

AI 한도의 사용량은 서버 메모리에만 있다(`known-issues.md` 16, 25).

## 3. 로그
`~/chakchak`에서 실행한다.
```bash
docker compose logs --since 1h app          # 앱
docker compose logs --since 1h caddy        # HTTPS, 프록시
docker compose logs -f --tail 100 app       # 이어서 보기 (Ctrl+C로 종료)
docker compose logs app | grep -E "Started|ERROR"
```
알림 실패 찾기:
```bash
docker compose logs --since 24h app | grep -E "푸시를 보내지 못했습니다|푸시 서비스가 거절했습니다|만료 알림을 처리하지 못했습니다"
```
| 로그 | 뜻 | 남는 값 |
|---|---|---|
| `푸시를 보내지 못했습니다` | 연결 오류, 시간 초과 등 | 푸시 서비스 호스트, 오류 종류 |
| `푸시 서비스가 거절했습니다` | 푸시 서비스의 거절 응답 | 호스트, 상태 코드, 이유 |
| `만료 알림을 처리하지 못했습니다` | 앱의 처리 오류 | 사진 번호, 오류 종류 |

분석 실패 찾기:
```bash
docker compose logs --since 24h app | grep -E "분석 처리 중 오류|분석 실패를 기록하지 못했습니다|분석 작업을 처리하지 못했습니다|멈춘 분석"
```
Caddy 오류 찾기:
```bash
docker compose logs --since 24h caddy | grep '"level":"error"'
```
- 성공한 발송은 로그로 확인하지 않는다. 2-5의 쿼리를 쓴다.
- 로그는 컨테이너마다 10MB 파일 3개까지만 남고, 컨테이너를 새로 만드는 배포를 하면 이전 로그는 볼 수 없다.
- 가입·로그인 제한 로그에는 **IP 주소**가 있고, 오류 로그에도 접속 정보가 섞일 수 있다. 로그를 채팅이나 저장소에 그대로 붙이지 않는다.

## 4. 하면 안 되는 것
- **사진 파일을 열거나 복사하지 않는다.** `uploads` 볼륨(앱 컨테이너의 `/app/uploads`)의 파일은 보지 않는다.
- 2의 표에 있는 개인정보 컬럼을 조회하지 않는다. DB 덤프를 열어 보지 않는다.
- **사용자 데이터를 직접 `INSERT`, `UPDATE`, `DELETE` 하지 않는다.** 앱은 파일, 발송 기록, 연결된 행을 함께 처리하므로 SQL로 지우면 어긋난다.
- `docker compose down -v`, `docker volume rm`, `docker volume prune`을 쓰지 않는다.
- `docker compose config`(옵션 없음), `cat .env`, `env`처럼 비밀 값이 출력되는 명령을 쓰지 않는다.

### 꼭 고쳐야 할 때
1. EBS 스냅샷을 만든다(AWS 콘솔 → EC2 → 볼륨 → 스냅샷 생성). 완료를 확인한다. 스냅샷에는 개인정보가 들어 있으므로 공유하지 않고, 필요 없어지면 지운다.
2. 실행할 쿼리와 이유를 **이 절의 아래 표에 먼저 기록한다.** 이메일 등 개인정보는 적지 않는다.
3. 같은 조건의 `SELECT COUNT(*)`로 바뀔 행 수를 확인한다.
4. 트랜잭션 안에서 실행하고, 행 수가 예상과 같을 때만 `COMMIT`한다. 다르면 `ROLLBACK`한다.
5. 스키마 변경은 `docs/deploy.md`의 '스키마가 바뀔 때'를 따른다.

| 날짜 | 이유 | 스냅샷 ID | 실행한 쿼리 | 바뀐 행 수 |
|---|---|---|---|---|
| | | | | |

## 5. 상태 점검
`~/chakchak`에서 실행한다.
```bash
docker compose ps          # caddy, app, mysql이 실행 중이고 mysql은 healthy
df -h /                    # 디스크
free -h                    # 메모리와 스왑
docker stats --no-stream   # 컨테이너별 메모리
docker system df           # 이미지·볼륨이 쓰는 공간
curl -sI https://perky.chakchakstudio.com/login | head -1    # 앱
curl -sI https://chakchakstudio.com/ | head -1               # 통합 페이지
```
- 메모리 한도(`compose.prod.yaml`): app 700MB, mysql 600MB, caddy 128MB.
- 디스크가 차면 업로드, MySQL 쓰기, 인증서 갱신이 실패할 수 있다. 부족하면 `docker image prune`(이름 없는 이전 이미지)을 먼저 쓴다. 볼륨은 지우지 않는다.

## 6. 향후 과제
- 관리자 화면은 발표 후에 검토한다.

## 확인 필요
- **"활성 계정"의 정의**: 접속 기록이 없어 2-1은 계정 수와 사진 업로드 기준만 제공한다.
- **AI에 실제로 보낸 사진 수와 남은 한도**: 메모리에만 있어 DB 쿼리로 정확히 알 수 없다.
- **서버에서의 실행**: 2의 쿼리는 개발 Mac의 테스트 DB(MySQL 8.4)에서 확인했다. 1·3·5의 명령은 배포 서버에서 이 문서대로 실행해 확인하지 않았다.
