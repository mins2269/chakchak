# 배포 절차 (EC2 한 대, Docker Compose, HTTPS)

서버: Ubuntu 24.04 x86, 서울. 도메인: `chakchakstudio.com`, `www` → 탄력적 IP.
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

## 4. 빌드와 첫 실행 (스테이징 인증서)
```bash
docker compose build app
docker compose up -d
docker compose ps                   # 세 컨테이너, 서버에 연 포트는 caddy의 80·443만
docker compose logs caddy | grep -E "certificate obtained|\"error\""
docker compose logs app | grep -E "Started|ERROR"
curl -skI https://chakchakstudio.com/login | head -1
```
- 스테이징 인증서는 브라우저가 믿지 않는다. 경고가 나오는 것이 정상이며, 이 상태에서 가입하거나 홈 화면에 추가하지 않는다.
- MySQL은 데이터 볼륨이 비어 있는 첫 시작에 `schema.sql`을 실행한다. 이 단계가 실패하면 다시 시작해도 실행되지 않으므로 로그를 확인하고 알린다.

### 정식 인증서로 바꾸기
DNS와 80·443이 확인되면 바꾼다.
```bash
sed -i 's|^ACME_CA=.*|ACME_CA=|' .env
docker compose up -d caddy
docker compose logs caddy | grep "certificate obtained" | tail -2
curl -sI https://chakchakstudio.com/login | head -1     # -k 없이 성공해야 한다
```
- 인증서는 `caddy-data` 볼륨에 남아 재시작·재배포에도 다시 발급받지 않는다.
- Let's Encrypt는 같은 도메인의 발급과 실패 횟수를 제한한다. 발급이 안 되면 `ACME_CA`를 스테이징 주소로 되돌려 원인을 찾는다.

## 5. 갱신
메모리가 2GB라 앱을 내리고 빌드한다. (빌드 컨테이너의 최대 메모리 약 1.3GB, 파일 캐시 포함, Mac 측정)
```bash
cd ~/chakchak && git pull
docker compose stop caddy app
docker compose build app
docker compose up -d
docker compose up -d --force-recreate caddy   # deploy/Caddyfile이 바뀐 경우
```
- `schema.sql`은 기존 DB에 다시 적용되지 않는다. 스키마를 바꾸면 ALTER SQL 파일을 따로 만들고, 백업과 확인 뒤 적용한다.

## 6. 서버 빌드가 메모리 때문에 실패하면
Mac에서 x86 이미지를 만들어 옮긴다. (전송 약 180MB)
```bash
# Mac, 저장소 폴더에서. 서버와 같은 커밋이어야 한다.
docker buildx build --platform linux/amd64 -t chakchak-app:latest --load .
docker save chakchak-app:latest | gzip | ssh <서버> 'gunzip | docker load'
# 서버에서
docker compose up -d --no-build
```
Mac에서 같은 태그로 만들면 Mac용 이미지를 덮어쓴다. Mac에서 다시 실행하려면 `--platform` 없이 새로 빌드한다.

## 7. 상태 확인
```bash
docker compose ps
free -h
docker stats --no-stream
df -h /
docker system df
```
- 디스크가 부족하면 `docker builder prune`(빌드 캐시)과 `docker image prune`(태그 없는 이미지)을 먼저 쓴다. 볼륨은 지우지 않는다.
