# 배포 절차 (EC2 한 대, Docker Compose, HTTPS)

서버: Ubuntu 24.04 x86, 서울. 도메인: `chakchakstudio.com`(통합 페이지), `perky.chakchakstudio.com`(퍼키 앱), `www` → 탄력적 IP. (9절)
컨테이너는 `caddy`(80·443), `app`, `mysql` 세 개이고 구성은 `compose.prod.yaml`에 있다.

## 주의
- **`docker compose down -v`, `docker volume rm`, `docker volume prune`은 쓰지 않는다.** DB, 업로드 사진, 인증서가 지워진다.
- `docker compose config`(옵션 없음)는 `.env`의 값을 출력한다. 확인할 때는 `docker compose config --quiet`를 쓴다.
- 서버의 `.env`는 서버에만 둔다. 값은 채팅이나 저장소에 붙이지 않는다.

## 1. 서버 준비
```bash
df -h /          # 20GB 이상, 가능하면 30GB
free -h          # 메모리 2GB + 스왑 2GB
```
- 보안 그룹 인바운드: 22(내 IP만), 80, 443만 연다.
- Docker는 [Docker 공식 문서의 Ubuntu apt 저장소 방식](https://docs.docker.com/engine/install/ubuntu/)으로 설치한다. (`docker-buildx-plugin`, `docker-compose-plugin` 포함)
- `sudo usermod -aG docker $USER` 뒤 다시 접속한다.
- 2026-12-03 확인: 디스크 29G(24G 남음), Docker 29.10.1, Compose v5.8.1.

## 2. 읽기 전용 배포 키
```bash
ssh-keygen -t ed25519 -f ~/.ssh/chakchak_deploy -N "" -C "chakchak-server"
cat ~/.ssh/chakchak_deploy.pub      # .pub만 복사
```
1. GitHub 저장소 → Settings → Deploy keys → Add deploy key. **Allow write access는 체크하지 않는다.**
2. `~/.ssh/config`에 추가하고 `chmod 600 ~/.ssh/config`를 실행한다.
   ```
   Host github-chakchak
     HostName github.com
     User git
     IdentityFile ~/.ssh/chakchak_deploy
     IdentitiesOnly yes
   ```
3. `ssh -T github-chakchak`. 처음 나오는 호스트 지문은 GitHub 공식 문서와 비교한 뒤 `yes`를 입력한다.

## 3. 코드와 `.env`
```bash
git clone git@github-chakchak:mins2269/chakchak.git ~/chakchak
cd ~/chakchak
```
`.env`는 **한 번만** 만든다. DB를 만든 뒤 비밀번호를 바꾸면 앱이 DB에 접속하지 못한다.
아래는 파일이 이미 있으면 덮어쓰지 않고 실패한다.
```bash
(umask 077; set -o noclobber; cat > .env <<END
COMPOSE_FILE=compose.prod.yaml
DB_NAME=chakchak
DB_USER=chakchak
DB_PASSWORD=$(openssl rand -hex 24)
DB_ROOT_PASSWORD=$(openssl rand -hex 24)
SITE_DOMAIN=chakchakstudio.com
ACME_CA=https://acme-staging-v02.api.letsencrypt.org/directory
APP_AI_PROVIDER=gemini
GOOGLE_CLIENT_ID=
GOOGLE_CLIENT_SECRET=
VAPID_PUBLIC_KEY=
VAPID_PRIVATE_KEY=
VAPID_SUBJECT=https://chakchakstudio.com
END
)
```
Gemini API 키를 넣는다. 입력은 화면에 보이지 않는다. **한 번만** 실행한다.
```bash
read -rs -p "Gemini API 키: " KEY; echo; printf 'GEMINI_API_KEY=%s\n' "$KEY" >> .env; unset KEY
```
VAPID 키를 만든다. 비밀키는 `.env`에만 쓰고 공개키와 길이만 출력한다. 길이는 87자와 43자다.
```bash
docker run --rm --user "$(id -u):$(id -g)" -v "$PWD":/w -w /w eclipse-temurin:21-jdk-noble \
  java deploy/GenerateVapid.java .env
```
확인(값은 나오지 않는다):
```bash
ls -l .env                          # -rw-------
sed -E 's/=.+/=(설정됨)/' .env
docker compose config --quiet && echo OK
```

## 4. Mac에서 이미지를 만들어 서버로 옮기기
서버에서는 앱을 빌드하지 않는다. 첫 배포와 갱신 때 같은 순서로 한다. (전송 약 180MB)
모두 **Mac의 저장소 폴더**에서 실행한다.

**4-1. 접속 정보** (터미널을 새로 열 때마다. 키 파일 경로는 자신의 것으로 바꾼다)
```bash
KEY=~/.ssh/chakchak-key.pem
SERVER=ubuntu@43.200.238.6
```
**4-2. 올린 커밋과 같은지 확인.** 두 명령 모두 아무것도 나오지 않아야 한다.
```bash
git status --short
git fetch && git log --oneline origin/main..HEAD
```
**4-3. x86 이미지 만들기**
```bash
docker buildx build --platform linux/amd64 --provenance=false --label org.opencontainers.image.revision=$(git rev-parse HEAD) -t chakchak-app:amd64 --load .
docker image inspect chakchak-app:amd64 -f '{{.Architecture}} {{index .Config.Labels "org.opencontainers.image.revision"}}'
```
`amd64`와 현재 커밋이 나와야 한다.

**4-4. 파일로 저장** (`build/`는 Git에서 제외된다)
```bash
mkdir -p build
docker save chakchak-app:amd64 | gzip > build/chakchak-app-amd64.tar.gz
shasum -a 256 build/chakchak-app-amd64.tar.gz
```
**4-5. 서버로 복사하고 같은 파일인지 확인.** 4-4의 값과 같아야 한다.
```bash
scp -i "$KEY" build/chakchak-app-amd64.tar.gz "$SERVER":~/
ssh -i "$KEY" "$SERVER" 'sha256sum ~/chakchak-app-amd64.tar.gz'
```
**4-6. 서버에 불러오기.** 갱신이면 먼저 5의 1번(이전 이미지 이름 남기기)을 한다.
```bash
ssh -i "$KEY" "$SERVER" 'gunzip -c ~/chakchak-app-amd64.tar.gz | docker load'
ssh -i "$KEY" "$SERVER" "docker image inspect chakchak-app:amd64 -f '{{.Architecture}} {{index .Config.Labels \"org.opencontainers.image.revision\"}}'"
```
`amd64`와 4-3의 커밋이 나오면 옮긴 파일을 지운다.
```bash
ssh -i "$KEY" "$SERVER" 'rm ~/chakchak-app-amd64.tar.gz'
```

### 첫 실행 (스테이징 인증서)
**서버의** `~/chakchak`에서 실행한다.
```bash
docker compose up -d                # mysql과 caddy 이미지는 이때 받는다
docker compose ps                   # 세 컨테이너, 서버에 연 포트는 caddy의 80·443만
docker compose logs caddy | grep -E "certificate obtained|\"error\""
docker compose logs app | grep -E "Started|ERROR"
curl -skI https://perky.chakchakstudio.com/login | head -1
```
- `No such image: chakchak-app:amd64`가 나오면 4-6이 끝나지 않은 것이다. `docker compose build`는 쓰지 않는다.
- 스테이징 인증서는 브라우저가 믿지 않는다. 경고가 나오는 것이 정상이며, 이 상태에서 가입하거나 홈 화면에 추가하지 않는다.
- MySQL은 데이터 볼륨이 비어 있는 첫 시작에 `schema.sql`을 실행한다. 이 단계가 실패하면 다시 시작해도 실행되지 않으므로 로그를 확인하고 알린다.

### 정식 인증서로 바꾸기
DNS와 80·443이 확인되면 바꾼다.
```bash
sed -i 's|^ACME_CA=.*|ACME_CA=|' .env
docker compose up -d caddy
docker compose logs caddy | grep "certificate obtained" | tail -2
curl -sI https://perky.chakchakstudio.com/login | head -1     # -k 없이 성공해야 한다
```
- 인증서는 `caddy-data` 볼륨에 남아 재시작·재배포에도 다시 발급받지 않는다.
- Let's Encrypt는 같은 도메인의 발급과 실패 횟수를 제한한다. 발급이 안 되면 `ACME_CA`를 스테이징 주소로 되돌려 원인을 찾는다.

## 5. 갱신
스키마가 바뀐 갱신이면 6을 먼저 본다.

### 스크립트로 배포 (기본)
순서는 두 단계다. **Mac의 저장소 폴더에서 직접 실행한다.**
```bash
git push                 # commit한 뒤
./scripts/deploy.sh
```
- 서버에 접속하기 전에 "서버에 배포합니다. 계속할까요? (y/N)"에 `y`를 입력해야 한다. 대화형 터미널이 아니면 실행하지 않는다.
- 접속 정보(키 경로, 사용자, 서버, 도메인)는 스크립트 위쪽의 변수다.
- 하는 일: 커밋하지 않은 변경·push 여부 확인 → 이 커밋의 amd64 이미지가 없으면 빌드 → 확인(y) → ① 이미지 revision 확인 ② 서버 `git pull`, 실행 중인 이미지에 `previous` 태그와 revision 확인 ③ 전송, sha256 비교, `docker load`, revision 확인 ④ 전송 파일 삭제, `docker compose up -d`(`Caddyfile`이 바뀌었으면 caddy 다시 만들기) ⑤ 30초 안에 `Started` 확인, `ERROR`가 있으면 경고 ⑥ `/login` 200과 `tokens.css`의 `tabbar-height` 확인
- 다음이면 서버의 앱을 바꾸지 않고 중단한다: 실행 중인 앱이나 `/login`이 정상이 아님, `schema.sql`·`deploy/sql`이 실행 중인 버전과 다름(6을 따른다).
- 이미 같은 커밋이 실행 중이면 `previous`를 덮어쓰지 않고 사이트만 확인한다.
- `previous`는 `amd64` 이름이 아니라 **실행 중인 컨테이너의 이미지**에 붙인다. 중간에 실패한 뒤 다시 실행해도 되돌릴 버전이 바뀌지 않는다.
- 새 이미지로 앱을 바꾼 뒤에 실패하면 마지막 요약에 롤백 명령이 나온다. 바꾸기 전의 실패에는 롤백 명령을 내지 않는다(그때 `previous`는 더 오래된 버전일 수 있어 실행하면 안 된다). SSH 접속이 안 되면 지금의 공인 IP(`checkip.amazonaws.com`)를 알려주므로 보안 그룹 22번을 확인한다.
- Mac의 `build/chakchak-app-amd64.tar.gz`는 남는다(`build/`는 Git 제외).

### 수동 절차 (비상용)
스크립트를 쓸 수 없을 때만 쓴다.

1. **서버:** 코드를 받고 지금 이미지에 이름을 남긴다.
   ```bash
   cd ~/chakchak && git pull
   docker tag chakchak-app:amd64 chakchak-app:previous
   ```
2. **Mac:** 4-1 ~ 4-6
3. **서버:** 새 이미지로 바꾼다.
   ```bash
   docker compose up -d
   docker compose up -d --force-recreate caddy   # deploy/Caddyfile이 바뀐 경우만
   docker compose logs --since 2m app | grep -E "Started|ERROR"
   ```
- 문제가 있으면 이전 이미지로 되돌린다: `APP_TAG=previous docker compose up -d app`. 스키마를 바꾼 뒤에는 이전 이미지가 시작되지 않을 수 있다.

## 6. 스키마가 바뀔 때
`schema.sql`은 **빈 DB의 첫 시작에만** 실행된다. 이미 만들어진 서버 DB는 바뀌지 않는다.

### 대조 (Mac)
엔티티를 추가하거나 바꾸면(예: 푸시 구독) 실행한다. 개발 DB는 쓰지 않는다.
```bash
sh deploy/compare-schema.sh
```
- `<`(엔티티에만 있음)가 있으면 `schema.sql`이 부족하거나 다르다.
- `>`(`schema.sql`에만 있음)는 아직 엔티티가 없는 테이블이면 정상이다. 2026-12-04 기준으로 `link`다.
- `push_subscription` 엔티티는 `schema.sql`과 같다(2026-12-03 대조). 이 테이블 때문에 **서버 DB에 할 일은 없다.**

### 서버 DB에 적용
ERD 자체를 바꿔야 할 때만 한다.
1. `schema.sql`(새 DB용)과 `docs/erd.md`를 고치고, 기존 DB용 변경문을 `deploy/sql/날짜-내용.sql`에 따로 쓴다. 테이블을 새로 만드는 경우도 `CREATE TABLE`을 여기에 쓴다.
2. 대조해 차이가 없는지 확인하고 commit, push한다.
3. **서버:** 백업한다. 크기가 0이 아니고 마지막 줄이 `-- Dump completed`여야 한다.
   ```bash
   cd ~/chakchak && git pull
   mkdir -p ~/backup && chmod 700 ~/backup
   docker compose stop app
   FILE=~/backup/chakchak-$(date +%Y%m%d-%H%M).sql
   (umask 077; docker compose exec -T mysql sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" mysqldump -uroot --single-transaction --no-tablespaces "$MYSQL_DATABASE"' > "$FILE")
   ls -l "$FILE" && tail -1 "$FILE"
   ```
4. **사용자의 확인을 받은 뒤** 적용한다.
   ```bash
   docker compose exec -T mysql sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" mysql -uroot "$MYSQL_DATABASE"' < deploy/sql/날짜-내용.sql
   ```
5. 5의 순서로 새 이미지를 올리고 로그를 확인한다. 앱은 `validate`로 시작하므로 테이블이나 컬럼이 맞지 않으면 `Schema-validation` 오류로 멈춘다. (인덱스와 제약은 확인하지 않는다.)
- 오류가 나면 변경문의 어디까지 적용됐는지 확인한다. 백업으로 되돌리면 백업 뒤의 데이터가 사라지므로 확인받고 한다.
- 백업 파일에는 사용자 정보가 있다. 서버 밖으로 옮기거나 저장소에 넣지 않는다.

## 7. 웹 푸시 확인
서버 `.env`의 `VAPID_PUBLIC_KEY`, `VAPID_PRIVATE_KEY`, `VAPID_SUBJECT`가 모두 있어야 한다(3의 확인 명령). 모두 비어 있으면 푸시만 꺼지고, 일부만 있거나 키 짝이 맞지 않으면 앱이 시작하지 않는다. 키를 바꾸면 기존 구독은 쓸 수 없다.

`compose.prod.yaml`이 바뀐 갱신이므로 서버에서 `git pull`을 먼저 한다(5의 1번).

아이폰(iOS 16.4+):
1. Safari로 `https://perky.chakchakstudio.com`을 열고 공유 → '홈 화면에 추가'.
2. 홈 화면의 착착을 연다. iOS 버전에 따라 로그인이 이어질 수도, 다시 로그인해야 할 수도 있다(iOS 27.01에서는 이어졌다).
3. 홈 → '알림 시험' → '이 기기에서 알림 허용' → 허용.
4. '내 기기로 테스트 알림 보내기'를 누르고 알림이 오는지 본다. 앱을 닫은 상태에서도 확인하려면 누른 직후 홈 화면으로 나간다.
5. 로그아웃한 뒤 다시 로그인해 '알림 시험'의 등록 기기 수가 줄었는지 본다.

실패하면 서버에서 `docker compose logs --since 10m app | grep 푸시`를 본다. 상태 코드와 푸시 서비스가 알려준 이유가 남고, 구독 주소는 남지 않는다.

## 정적 파일 캐시
화면의 CSS·JS·아이콘 주소에는 내용의 MD5가 붙고, 그 주소만 브라우저가 1년 보관한다. 화면은 보관하지 않으므로 새로 배포하면 화면이 새 주소를 가리킨다. (`known-issues.md` 29)

### 배포 뒤 옛 파일이 남지 않았는지 확인
Mac의 저장소 폴더에서, 배포한 커밋을 checkout한 상태로 실행한다. `SITE`는 배포 주소다.
```bash
SITE=https://perky.chakchakstudio.com
curl -s "$SITE/login" | grep -oE '/(css|js|icons)/[^"]+-[0-9a-f]{32}\.[a-z]+' | sort -u | while read -r u; do
    h=$(echo "$u" | grep -oE '[0-9a-f]{32}')
    f="src/main/resources/static$(echo "$u" | sed "s/-$h//")"
    server=다름; [ "$(curl -s "$SITE$u" | md5)" = "$h" ] && server=같음
    repo=다름; [ "$(md5 -q "$f")" = "$h" ] && repo=같음
    echo "$u 서버=$server 저장소=$repo $(curl -sI "$SITE$u" | grep -i '^cache-control' | tr -d '\r')"
done
curl -sI "$SITE/login" | grep -i '^cache-control'
```
- 모든 줄이 `서버=같음 저장소=같음`이고 `max-age=31536000, private, immutable`이어야 한다. `저장소=다름`이면 서버가 이 커밋의 파일이 아니다.
- 마지막 줄(화면)은 `no-store`여야 한다.
- 로그인 화면에는 CSS와 홈 화면 아이콘만 있다. JS는 로그인한 브라우저의 개발자 도구에서 주소의 해시와 응답 헤더를 본다.
- 아이폰에서는 홈 화면 앱을 닫았다가 다시 열어 바뀐 화면을 확인한다.

### 이 변경만 되돌리기
Mac에서 커밋 "perf: 정적 파일에 내용 해시 주소와 장기 캐시 적용"을 되돌리고 다시 배포한다.
```bash
git log --oneline --grep "정적 파일에 내용 해시"   # 커밋 확인
git revert <커밋>
git push && ./scripts/deploy.sh
```
- 되돌리면 화면이 해시 없는 주소(`no-store`)를 다시 쓴다. 브라우저에 남은 해시 파일은 아무 화면도 가리키지 않으므로 지울 필요가 없다.
- 급하면 5의 롤백(`APP_TAG=previous docker compose up -d app`)을 쓴다. 이때는 같은 배포의 다른 변경도 함께 되돌아간다.
- DB 변경은 없다.

## 8. 상태 확인
```bash
docker compose ps
free -h
docker stats --no-stream
df -h /
docker system df
```
- 디스크가 부족하면 `docker image prune`(이름 없는 이전 이미지)을 먼저 쓴다. 볼륨은 지우지 않는다.

## 9. 주소 이전 (퍼키 → perky.chakchakstudio.com)
`chakchakstudio.com`은 통합 페이지(`site/`, 정적 파일), `perky.chakchakstudio.com`은 퍼키 앱이 된다. 두 번에 나눠 옮긴다.

### 1단계: 새 주소 추가 (두 주소 모두 퍼키)
1. **DNS 먼저:** 가비아에 `A` 레코드 `perky` → `43.200.238.6`. `dig +short perky.chakchakstudio.com`이 이 주소를 낸 **뒤에** 배포한다. 먼저 배포하면 인증서 발급이 실패하고, Let's Encrypt의 실패 횟수 제한에 걸릴 수 있다.
2. 배포하면 `deploy/Caddyfile`이 바뀌었으므로 caddy를 다시 만든다(`docker compose up -d --force-recreate caddy`). `.env`, VAPID 키, DB는 바꾸지 않는다.
3. 확인: `curl -sI https://perky.chakchakstudio.com/login | head -1`, 아이폰에서 새 주소의 로그인·홈 화면 추가·알림 허용·테스트 알림.
4. 되돌리기: Caddyfile을 이전 커밋으로 되돌리고 caddy를 다시 만든다.

### 2단계: 기존 주소를 통합 페이지로 (1단계를 확인하고 사용자에게 안내한 뒤)
- 배포 전에 안내: 주소가 바뀜, 비밀번호 확인(찾기 기능 없음), 옛 홈 화면 아이콘 삭제, 새 주소를 홈 화면에 추가, 다시 로그인하고 알림 허용.
- `compose.prod.yaml`의 caddy가 `./site:/srv/site:ro`를 읽는다. `deploy/Caddyfile`의 `{$SITE_DOMAIN}` 블록은 `site/`를 내려주고, 앱의 옛 주소(`/login` `/signup` `/logout` `/privacy` `/terms` `/ai` `/archive` `/categories` `/guide` `/notifications` `/organize` `/pick` `/push` `/screenshots` `/search` `/settings` `/welcome`와 그 아래)는 perky의 같은 주소로 **302**. `/sw.js`는 넘기지 않고 `site/sw.js`를 내려준다(service worker는 리다이렉트로 갱신되지 않는다). HSTS를 유지한다.
- `./scripts/deploy.sh`는 앱을 perky 주소로, 통합 페이지·옛 주소 이동·`sw.js`를 기본 주소로 확인한다. 서버 `.env`, VAPID 키, DB는 바꾸지 않는다.
- `site/`의 파일만 바꾼 갱신도 `./scripts/deploy.sh`로 올린다(서버가 `git pull`하면 바로 반영된다).

#### 2단계 되돌리기
기본 주소를 다시 앱으로 연결한다. **perky 블록은 남긴다**(이미 옮긴 사용자). 인증서 볼륨과 DNS 레코드는 지우지 않는다. 앱의 `sw.js`가 다시 내려가 임시 파일을 덮는다.

급하면 **서버의** `~/chakchak`에서 1단계 설정을 잠시 되살린다. (DB와 앱 이미지는 그대로다)
```bash
git show 584c6c0:deploy/Caddyfile > deploy/Caddyfile
docker compose up -d --force-recreate caddy
curl -sI https://chakchakstudio.com/login | head -1     # 200이면 앱
git checkout deploy/Caddyfile                           # 바로 정리한다. 남기면 다음 git pull이 멈춘다
```
`git checkout`은 파일만 되돌리고 실행 중인 caddy는 바꾸지 않는다. 그 뒤 **caddy를 다시 만들면 2단계 설정이 돌아오므로**, Mac에서 2단계 커밋을 `git revert`해 push하고 `./scripts/deploy.sh`로 확정한다. 이때 `deploy.sh`의 확인 주소도 함께 되돌아간다.

### 3단계: 2~4주 뒤
`site/sw.js`를 스스로 해제(`self.registration.unregister()`)하는 것으로 바꾼다.

### 통합 페이지 로컬 미리보기
```bash
python3 -m http.server 8090 --bind 127.0.0.1 --directory site
```
'퍼키 시작하기'는 실제 주소(`https://perky.chakchakstudio.com/`)로 간다.

## 10. 구글 로그인 전환 (한 번만, 데이터 초기화)
**2026-12-27에 실행했다. 다시 실행하지 않는다.** 아래는 기록이며 되돌리기(10-6)에 쓴다.
이메일 계정을 없애고 구글 로그인만 남긴다. **모든 계정·사진·파일이 지워진다.** 스키마가 바뀌므로 `deploy.sh`를 쓰지 않는다.
명령은 순서대로 한 묶음씩 실행하고, 결과가 다르면 멈춘다. **초기화(10-4)는 승인받은 뒤에만 한다.**

### 10-0. 앱을 멈추기 전에
- Google 콘솔: 동의 화면 '프로덕션' 게시, 리디렉션 URI `https://perky.chakchakstudio.com/login/oauth2/code/google`.
- 서버 `.env`: `GOOGLE_CLIENT_ID`, `GOOGLE_CLIENT_SECRET`이 있고 `APP_SIGNUP_MAX_USERS=20`.
- 서버: `cd ~/chakchak && git pull && docker tag chakchak-app:amd64 chakchak-app:previous` (이름을 먼저 남긴다)
- Mac: 4-1 ~ 4-6으로 새 이미지를 서버에 불러온다. 실행 중인 앱은 아직 옛 버전이다.

### 10-1. 서버에서 쓸 함수 (`cd ~/chakchak`, 같은 터미널에서 계속한다)
<!-- setup -->
```bash
M() { docker compose exec -T mysql sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" exec "$@"' sh "$@"; }
F() { docker compose run --rm --no-deps -T --entrypoint sh app -c "$1"; }
DB=$(docker compose exec -T mysql sh -c 'printf %s "$MYSQL_DATABASE"' </dev/null)
B=~/backup/google-$(date +%Y%m%d-%H%M); (umask 077; mkdir -p "$B/check"); echo "$DB $B"
```

### 10-2. 앱 중지와 백업
<!-- backup -->
```bash
docker compose stop app
(umask 077; M mysqldump -uroot --single-transaction --no-tablespaces "$DB" </dev/null > "$B/db.sql")
(umask 077; F 'tar -C /app/uploads -cf - .' </dev/null > "$B/uploads.tar")
ls -l "$B"; tail -1 "$B/db.sql"      # 마지막 줄은 -- Dump completed
```

### 10-3. 백업이 복원되는지 확인
DB는 임시 DB `restore_check`에 복원해 테이블마다 체크섬을 비교하고, 파일은 풀어서 파일마다 해시를 비교한다.
<!-- verify -->
```bash
sums() { M mysql -uroot -N -e "SELECT table_name FROM information_schema.tables WHERE table_schema='$1' ORDER BY 1" </dev/null |
  while read -r t; do M mysql -uroot -N -e "CHECKSUM TABLE \`$1\`.\`$t\`" </dev/null | awk -v t="$t" '{print t, $2}'; done; }
M mysql -uroot -e "CREATE DATABASE restore_check" </dev/null
M mysql -uroot restore_check < "$B/db.sql"
sums "$DB" > "$B/live.sums"; sums restore_check > "$B/restored.sums"
wc -l < "$B/live.sums"; diff "$B/live.sums" "$B/restored.sums" && echo "DB 복원 확인"
M mysql -uroot -e "DROP DATABASE restore_check" </dev/null
LIST='find . -type f -exec sha256sum {} + | LC_ALL=C sort -k2'
F "cd /app/uploads && $LIST" </dev/null > "$B/live.files"
tar -xf "$B/uploads.tar" -C "$B/check" && (cd "$B/check" && eval "$LIST") > "$B/restored.files"
wc -l < "$B/live.files"; diff "$B/live.files" "$B/restored.files" && echo "파일 복원 확인"
rm -rf "$B/check"
```
`DB 복원 확인`(테이블 11개)과 `파일 복원 확인`이 모두 나와야 한다. 하나라도 없으면 `docker compose up -d app`을 **하지 말고**(새 이미지는 옛 스키마에서 시작하지 않는다) `APP_TAG=previous docker compose up -d app`으로 되돌리고 멈춘다.

### 10-4. 초기화와 스키마 변경 — **승인받은 뒤**
<!-- reset -->
```bash
{ echo "SET FOREIGN_KEY_CHECKS=0;"
  M mysql -uroot -N -e "SELECT CONCAT('TRUNCATE TABLE \`', table_name, '\`;') FROM information_schema.tables WHERE table_schema='$DB'" </dev/null
} | M mysql -uroot "$DB"
F 'find /app/uploads -mindepth 1 -delete' </dev/null
M mysql -uroot "$DB" < deploy/sql/2026-12-27-google-login.sql
M mysql -uroot -N "$DB" -e "SELECT COUNT(*) FROM users; SELECT COUNT(*) FROM screenshot; SHOW COLUMNS FROM users" </dev/null
F 'find /app/uploads -type f | wc -l' </dev/null
```
계정 0, 사진 0, 파일 0이고 `users`에 `google_sub`가 있고 `password_hash`가 없어야 한다.

### 10-5. 새 앱 시작과 확인
```bash
docker compose up -d app
docker compose logs --since 2m app | grep -E "Started|ERROR"
curl -s https://perky.chakchakstudio.com/login | grep -c "Google로 계속하기"      # 1
```
확인이 끝나면 Mac에서 `./scripts/deploy.sh`를 한 번 실행해도 된다(같은 커밋이면 사이트만 확인한다).

### 10-6. 되돌리기 (배포 뒤에 가입한 데이터는 사라진다. 확인받고 한다)
10-1의 함수를 다시 정의하고 `B`를 백업 폴더로 지정한다.
<!-- rollback -->
```bash
docker compose stop app
M mysql -uroot "$DB" < "$B/db.sql"
F 'find /app/uploads -mindepth 1 -delete' </dev/null
F 'tar -C /app/uploads -xf -' < "$B/uploads.tar"
```
```bash
APP_TAG=previous docker compose up -d app
```

### 10-7. 배포 7일 뒤
백업(`~/backup`)에는 옛 사용자 정보가 있다. 문제가 없으면 사용자의 확인을 받고 지운다.
