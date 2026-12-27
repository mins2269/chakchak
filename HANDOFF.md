# 퍼키 리뉴얼 인수인계 (2026-12-27 배포 완료)

**2026-12-27에 배포했다.** https://chakchakstudio.com 에서 `9557758`이 실행 중이고 `main`에 push했다.
(이 문서를 갱신한 커밋은 서버에 반영하지 않았다. 코드 변경은 없다.) 다음 작업은 `main`에서 한다.

## 1. 끝낸 것
- 1일차: 서버 준비(컬럼 2개), 공통 요소, 홈, 직접 정리, 보관함·폴더, 검색
- 2일차: 알림 꺼진 폴더로 옮길 때 안내, 사진 정보, 알림 탭·알림 편집, 설정·방침·약관·로그아웃·탈퇴·5단계 안내,
  첫 화면·로그인·가입, AI 정리(선택·동의·분석 중·취소·실패·제안 목록·고치기·완료), 예전 '사용자 모드' 삭제, 이름·아이콘 '퍼키'
- `./gradlew test` 통과. `deploy/compare-schema.sh` 차이는 원래 있던 `link` 테이블뿐.
- PC의 헤드리스 Chrome(390×844, 375×667)에서 가짜 AI로 동의부터 적용까지, 20장 초과, 하루 한도 부족, 취소를 눌러 확인했다.
- 예전 앱(main)이 새 컬럼이 있는 DB에서 `validate`로 시작하는 것을 로컬에서 확인했다. (DB를 되돌리지 않고 앱만 롤백할 수 있다)

## 2. 확인하지 못한 것
- 운영의 로그인 뒤 화면 전체 (운영에는 계정을 만들지 않았다. 로그인 상태의 방침·약관 탭바는 테스트로만 확인)
- 아이폰 실기기(Safari, 홈 화면 앱, 새 아이콘), 웹 푸시, 서버의 실제 Gemini 분석
- 패널을 손가락으로 끌기, 화면 낭독기, '동작 줄이기', 50장 초과, AI 분석 시간 초과 화면
- 아이폰은 홈 화면 앱을 지웠다가 다시 추가해야 새 이름·아이콘이 보인다. 다시 로그인하고 알림을 다시 허용해야 할 수 있다.

## 3. 알아 둘 것
- 취소해도 **AI에 이미 보낸 사진은 오늘 한도에서 빠진 채**다. 아직 보내지 않은 사진은 세지 않는다. 같은 사진을 다시 보내도 또 세지 않는다.
- '다시 시도' 중에 취소하면 그 사진의 재분석 1회를 쓴 것으로 남는다. (직접 정리는 가능)
- AI가 제안한 태그는 사진에도 `analysis_result`에도 저장하지 않는다. 예전에 저장한 값은 남겨 두고 방침에 적었다. DB 구조는 바꾸지 않았다. (AI 요청·응답 형식의 태그 항목은 그대로이고 받은 값을 버린다)
- 로컬 `.env`에는 VAPID 키가 없어 "서버에 알림 설정이 아직 없습니다"가 뜬다. 서버 `.env`의 3개는 설정돼 있다(2026-12-27 이름만 확인).
- `landing.css`, `landing.js`는 참조가 없는 것을 확인하고 지웠다.
- 링크 없는 예전 화면(`/notifications/{id}/expiry`·`used`, `/archive/screenshots/{id}/delete`)은 남아 있다.
- `docs/handoff/`와 `docs/chakchak-prototype.html`은 `.git/info/exclude`로 제외했다(이 Mac에만 적용).

### 방침·약관
- 푸시에 담기는 폴더 이름, 브라우저 저장소 사용, 남아 있는 예전 AI 태그를 방침에 반영했다.
- 기준일은 배포일인 2026년 12월 27일이다. 내용을 바꿔 다시 배포하면 `privacy.html`, `terms.html`의 날짜를 확인한다.

### 2026-12-27 눌러 보기에서 나온 문제
- 안내가 2번부터 나옴: 화면에 띄우기만 해도 본 것으로 남겼고, 같은 계정 번호의 예전 쿠키를 읽었다. 고쳤다. 쿠키 형식이 바뀌어 가입 7일 이내 계정은 1번부터 다시 본다.
- 설정 500, 폴더 없음: 미리보기 서버와 테스트가 `chakchak_test`를 함께 써서, 테스트가 사용 중인 계정을 지웠다. 계정 행이 없는 세션은 이제 로그인 화면으로 간다.

## 4. 2026-12-27 배포 기록
1. `feat/perky-renewal`을 `main`에 병합(`8cd0c9d`)해 `docs/deploy.md`의 수동 절차로 배포했다.
2. 서버 DB를 백업한 뒤 `deploy/sql/2026-12-26-folder-icon-organized-at.sql`을 적용했다. **다시 실행하지 않는다.**
   - 백업: 서버 `~/backup/chakchak-20261227-0907.sql` (파일 이름의 시각은 UTC)
   - 정리 완료 사진 12장의 `organized_at`을 채웠다. 계정 7, 폴더 33, 사진 25행은 그대로다.
3. 로그인하지 않은 방침·약관에 탭바가 보이던 문제를 고쳐 `9557758`을 다시 배포했다. (전체 테스트 552개, 실패 0, 건너뜀 1)
4. 운영 확인: 공개 화면 응답 200, 로그인 전 방침·약관의 탭바 없음, 정적 파일이 저장소와 같음(1차 배포 때), 앱 시작 로그에 ERROR 없음.

다음 갱신은 스키마가 바뀌지 않으면 `./scripts/deploy.sh`를 사용자가 직접 실행한다.

서버에 `~/chakchak/exit`, `~/chakchak/nano`라는 추적되지 않는 파일이 있다. 열거나 지우지 않았다.

### 되돌리기
서버의 `~/chakchak`에서 실행한다. 새 컬럼은 그대로 둔다.

| 이미지 태그 | 커밋 | 내용 |
|---|---|---|
| `previous` | `8cd0c9d` | 리뉴얼 (탭바 문제 있음) |
| `pre-renewal` | `79411b4` | 리뉴얼 전 앱 |

- 앱만: `APP_TAG=previous docker compose up -d app` (또는 `APP_TAG=pre-renewal`). `APP_TAG` 없이 `docker compose up -d`를 하면 새 앱이 다시 올라온다.
- DB까지(데이터가 잘못됐을 때만, **백업 뒤의 데이터가 사라지므로 확인받고**):
  ```bash
  docker compose stop app
  docker compose exec -T mysql sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" mysql -uroot "$MYSQL_DATABASE"' < ~/backup/chakchak-20261227-0907.sql
  APP_TAG=pre-renewal docker compose up -d app
  ```

## 5. 로컬 실행
```bash
docker compose up -d     # MySQL, 127.0.0.1:3307
./gradlew test
./gradlew bootRun        # http://localhost:8080
```
- 테스트는 `chakchak_test` DB의 테이블을 지웠다가 만든다.
- 눌러 보는 서버는 `DB_NAME=chakchak_preview APP_AI_PROVIDER=fake ./gradlew bootRun`으로 띄운다. 테스트가 이 DB를 건드리지 않는다. (2026-12-27에 로컬에만 만듦)
