# 퍼키 리뉴얼 인수인계 (2일차까지, 2026-12-27)

브랜치는 `feat/perky-renewal`. **`main`에 합치지 않았고 push·배포하지 않았다.** 배포는 사용자의 승인 뒤에 한다.

## 1. 끝낸 것
- 1일차: 서버 준비(컬럼 2개), 공통 요소, 홈, 직접 정리, 보관함·폴더, 검색
- 2일차: 알림 꺼진 폴더로 옮길 때 안내, 사진 정보, 알림 탭·알림 편집, 설정·방침·약관·로그아웃·탈퇴·5단계 안내,
  첫 화면·로그인·가입, AI 정리(선택·동의·분석 중·취소·실패·제안 목록·고치기·완료), 예전 '사용자 모드' 삭제, 이름·아이콘 '퍼키'
- `./gradlew test` 통과. `deploy/compare-schema.sh` 차이는 원래 있던 `link` 테이블뿐.
- PC의 헤드리스 Chrome(390×844, 375×667)에서 가짜 AI로 동의부터 적용까지, 20장 초과, 하루 한도 부족, 취소를 눌러 확인했다.
- 예전 앱(main)이 새 컬럼이 있는 DB에서 `validate`로 시작하는 것을 로컬에서 확인했다. (DB를 되돌리지 않고 앱만 롤백할 수 있다)

## 2. 확인하지 못한 것
- 아이폰 실기기(Safari, 홈 화면 앱, 새 아이콘), 웹 푸시, 서버의 실제 Gemini 분석
- 패널을 손가락으로 끌기, 화면 낭독기, '동작 줄이기', 50장 초과, AI 분석 시간 초과 화면

## 3. 알아 둘 것
- 취소해도 **AI에 이미 보낸 사진은 오늘 한도에서 빠진 채**다. 아직 보내지 않은 사진은 세지 않는다. 같은 사진을 다시 보내도 또 세지 않는다.
- '다시 시도' 중에 취소하면 그 사진의 재분석 1회를 쓴 것으로 남는다. (직접 정리는 가능)
- AI가 제안한 태그는 사진에도 `analysis_result`에도 저장하지 않는다. 예전에 저장한 값은 남겨 두고 방침에 적었다. DB 구조는 바꾸지 않았다. (AI 요청·응답 형식의 태그 항목은 그대로이고 받은 값을 버린다)
- 로컬 `.env`에는 VAPID 키가 없어 "서버에 알림 설정이 아직 없습니다"가 뜬다. 서버 `.env`는 배포 전에 확인한다.
- `landing.css`, `landing.js`는 참조가 없는 것을 확인하고 지웠다.
- 링크 없는 예전 화면(`/notifications/{id}/expiry`·`used`, `/archive/screenshots/{id}/delete`)은 남아 있다.
- `docs/handoff/`와 `docs/chakchak-prototype.html`은 `.git/info/exclude`로 제외했다(이 Mac에만 적용).

### 방침·약관
- 푸시에 담기는 폴더 이름, 브라우저 저장소 사용, 남아 있는 예전 AI 태그를 방침에 반영했다.
- 기준일은 2026년 12월 27일이다. **배포하는 날이 다르면** `privacy.html`, `terms.html`의 날짜를 그날로 바꾼 뒤 배포한다.

### 2026-12-27 눌러 보기에서 나온 문제
- 안내가 2번부터 나옴: 화면에 띄우기만 해도 본 것으로 남겼고, 같은 계정 번호의 예전 쿠키를 읽었다. 고쳤다. 쿠키 형식이 바뀌어 가입 7일 이내 계정은 1번부터 다시 본다.
- 설정 500, 폴더 없음: 미리보기 서버와 테스트가 `chakchak_test`를 함께 써서, 테스트가 사용 중인 계정을 지웠다. 계정 행이 없는 세션은 이제 로그인 화면으로 간다.

## 4. 배포 순서 (승인 뒤)
스키마가 바뀌어 `scripts/deploy.sh`는 거절한다. `docs/deploy.md` 4~6절의 수동 절차를 쓴다.

실행할 SQL: `deploy/sql/2026-12-26-folder-icon-organized-at.sql` (한 번만)

1. Mac: 방침·약관의 기준일이 배포일인지 확인 → `main`에 병합 → push.
2. 서버: `.env`의 VAPID 3개가 (설정됨)인지 본다. `sed -E 's/=.+/=(설정됨)/' .env`
3. 서버: `cd ~/chakchak && git pull && docker tag chakchak-app:amd64 chakchak-app:previous`
4. Mac: `deploy.md` 4-1~4-6 (이미지 빌드·전송·불러오기. 실행 중인 앱은 그대로)
5. 서버: 앱을 멈추고 백업
   ```bash
   docker compose stop app
   mkdir -p ~/backup && chmod 700 ~/backup
   FILE=~/backup/chakchak-$(date +%Y%m%d-%H%M).sql
   (umask 077; docker compose exec -T mysql sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" mysqldump -uroot --single-transaction --no-tablespaces "$MYSQL_DATABASE"' > "$FILE")
   ls -l "$FILE" && tail -1 "$FILE"     # 0바이트가 아니고 '-- Dump completed'
   ```
6. 서버: SQL 적용
   ```bash
   docker compose exec -T mysql sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" mysql -uroot "$MYSQL_DATABASE"' < deploy/sql/2026-12-26-folder-icon-organized-at.sql
   ```
7. 서버: `docker compose up -d` → `docker compose logs --since 2m app | grep -E "Started|ERROR"`
8. 확인: `/login` 200, `deploy.md`의 정적 파일 확인, 아이폰(홈 화면 앱을 지웠다가 다시 추가해야 새 이름·아이콘이 보인다. 다시 로그인하고 알림을 다시 허용해야 할 수 있다)

### 되돌리기
- 앱만: `APP_TAG=previous docker compose up -d app`. 새 컬럼은 그대로 둔다. 이 상태에서 `APP_TAG` 없이 `docker compose up -d`를 하면 새 앱이 다시 올라온다.
- DB까지(SQL 적용이 잘못됐을 때만, **백업 뒤의 데이터가 사라지므로 확인받고**):
  ```bash
  docker compose stop app
  docker compose exec -T mysql sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" mysql -uroot "$MYSQL_DATABASE"' < "$FILE"
  APP_TAG=previous docker compose up -d app
  ```

## 5. 로컬 실행
```bash
docker compose up -d     # MySQL, 127.0.0.1:3307
./gradlew test
./gradlew bootRun        # http://localhost:8080
```
- 테스트는 `chakchak_test` DB의 테이블을 지웠다가 만든다.
- 눌러 보는 서버는 `DB_NAME=chakchak_preview APP_AI_PROVIDER=fake ./gradlew bootRun`으로 띄운다. 테스트가 이 DB를 건드리지 않는다. (2026-12-27에 로컬에만 만듦)
