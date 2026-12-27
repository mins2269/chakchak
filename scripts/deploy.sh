#!/usr/bin/env bash
# 착착 배포: docs/deploy.md 5절(갱신)을 자동으로 실행한다. Mac에서 commit, push를 마친 뒤 실행한다.
#   ./scripts/deploy.sh
# 서버에 접속하기 전에 반드시 y를 입력해야 하며, 대화형 터미널이 아니면 실행하지 않는다.
# 서버의 .env, DB, 볼륨은 건드리지 않는다. 스키마가 바뀐 갱신은 거절한다. (6절)
set -euo pipefail

# ---- 서버 접속 정보 ----
SSH_KEY="${HOME}/.ssh/chakchak-key.pem"
SSH_USER="ubuntu"
SERVER="43.200.238.6"
SITE="https://perky.chakchakstudio.com"      # 퍼키 앱
HUB="https://chakchakstudio.com"             # 통합 페이지(site/)
REMOTE_DIR="chakchak"                       # 서버의 저장소 폴더 (홈 아래)

# ---- 이미지와 파일 ----
IMAGE="chakchak-app:amd64"
ARCHIVE="build/chakchak-app-amd64.tar.gz"
REMOTE_ARCHIVE="chakchak-app-amd64.tar.gz"  # 서버의 홈에 잠시 둔다.
START_WAIT_SECONDS=30
TOKENS_CSS="src/main/resources/static/css/tokens.css"

SSH_OPTS=(-i "${SSH_KEY}" -o BatchMode=yes -o ConnectTimeout=10 -o ServerAliveInterval=15)

STEP="준비"
SERVER_STATE="untouched"   # untouched: 앱 그대로, loaded: 새 이미지를 불러옴, switched: 새 이미지로 바꿈
RESULT="fail"
HEAD=""
OLD_REVISION=""
WARNINGS=""

say() { printf '\n== %s\n' "$1"; }
warn() { printf '경고: %s\n' "$1"; WARNINGS="${WARNINGS}  - $1"$'\n'; }
fail() { printf '\n중단: %s\n' "$1" >&2; exit 1; }

remote() { ssh "${SSH_OPTS[@]}" "${SSH_USER}@${SERVER}" "$@"; }
# 표준 입력으로 받은 스크립트를 서버의 저장소 폴더에서 실행한다. 인수에는 공백을 넣지 않는다.
remote_script() { remote "cd ~/${REMOTE_DIR} && bash -s -- $*"; }

ssh_command() { printf "ssh -i %s %s@%s" "${SSH_KEY}" "${SSH_USER}" "${SERVER}"; }

show_my_ip() {
    local ip
    ip="$(curl -s --max-time 10 https://checkip.amazonaws.com || true)"
    printf '\n서버에 SSH로 접속하지 못했습니다.\n'
    if [ -n "${ip}" ]; then
        printf '  지금 이 Mac의 공인 IP: %s\n' "${ip}"
        printf '  AWS 보안 그룹의 22번 인바운드가 %s/32 인지 확인하세요.\n' "${ip}"
    else
        printf '  현재 IP를 확인하지 못했습니다. 브라우저에서 https://checkip.amazonaws.com 을 여세요.\n'
    fi
    printf '  키 파일도 확인하세요: %s\n' "${SSH_KEY}"
}

summary() {
    local code=$?
    trap - EXIT
    printf '\n==================================================\n'
    case "${RESULT}" in
        success) printf ' ✅ 배포 성공\n' ;;
        current) printf ' ✅ 이미 이 커밋이 배포돼 있습니다 (바꾼 것 없음)\n' ;;
        cancel)  printf ' ⏹  취소했습니다. 서버에는 접속하지 않았습니다.\n' ;;
        *)       printf ' ❌ 배포 실패 — 단계: %s\n' "${STEP}" ;;
    esac
    [ -n "${HEAD}" ] && printf ' 이번 커밋 : %s\n' "${HEAD:0:7}"
    [ -n "${OLD_REVISION}" ] && printf ' 이전 버전 : %s\n' "${OLD_REVISION:0:7}"
    if [ -n "${WARNINGS}" ]; then
        printf ' 경고:\n%s' "${WARNINGS}"
    fi
    if [ "${RESULT}" = "fail" ]; then
        # 앱을 바꾸지 않았으면 롤백 명령을 내지 않는다. 그때의 previous는 더 오래된 버전일 수 있다.
        case "${SERVER_STATE}" in
            untouched)
                printf ' 서버에서 실행 중인 앱은 바꾸지 않았습니다. 롤백할 필요가 없습니다.\n'
                ;;
            loaded)
                printf ' 새 이미지를 불러왔지만 앱은 바꾸지 않았습니다. 롤백할 필요는 없고, 이미지 이름만 되돌립니다:\n'
                printf "   %s 'docker tag chakchak-app:previous %s'\n" "$(ssh_command)" "${IMAGE}"
                ;;
            switched)
                printf ' 새 이미지로 바꾼 뒤 실패했습니다. 롤백 명령 (서버의 ~/%s 에서):\n' "${REMOTE_DIR}"
                printf '   APP_TAG=previous docker compose up -d app\n'
                printf ' Mac에서 한 번에:\n'
                printf "   %s 'cd ~/%s && APP_TAG=previous docker compose up -d app'\n" "$(ssh_command)" "${REMOTE_DIR}"
                ;;
        esac
    fi
    printf '==================================================\n'
    exit "${code}"
}
trap summary EXIT

local_image() {
    docker image inspect "${IMAGE}" \
        -f '{{.Architecture}} {{index .Config.Labels "org.opencontainers.image.revision"}}' 2>/dev/null || true
}

# /login이 200인지, 서버의 tokens.css가 이 커밋의 탭바 높이를 담았는지 확인한다.
check_site() {
    local code="" expected actual attempt
    for attempt in 1 2 3 4 5; do
        code="$(curl -s -o /dev/null -w '%{http_code}' --max-time 10 "${SITE}/login" || true)"
        [ "${code}" = "200" ] && break
        sleep 2
    done
    [ "${code}" = "200" ] || fail "${SITE}/login 응답이 200이 아닙니다: ${code}"
    printf '/login 200\n'
    expected="$(sed -n 's/.*--tabbar-height: *\([^;]*\);.*/\1/p' "${TOKENS_CSS}")"
    actual="$(curl -s --max-time 10 "${SITE}/css/tokens.css" | sed -n 's/.*--tabbar-height: *\([^;]*\);.*/\1/p' || true)"
    [ -n "${expected}" ] || fail "${TOKENS_CSS}에서 --tabbar-height를 찾지 못했습니다."
    [ "${actual}" = "${expected}" ] || fail "tokens.css의 tabbar-height가 다릅니다. 기대 ${expected}, 서버 ${actual:-없음}"
    printf 'tokens.css tabbar-height %s\n' "${actual}"
    check_hub
}

# 통합 페이지: 첫 화면과 소개, 옛 앱 주소의 이동, 옛 주소용 sw.js
check_hub() {
    # curl을 grep -q에 바로 잇지 않는다. grep이 먼저 끝나면 pipefail 때문에 정상이어도 실패할 수 있다.
    local code="" page="" attempt
    local help="통합 페이지(Caddy)를 확인하세요. 되돌리기는 docs/deploy.md 9절입니다."
    for attempt in 1 2 3 4 5; do
        code="$(curl -s -o /dev/null -w '%{http_code}' --max-time 10 "${HUB}/" || true)"
        [ "${code}" = "200" ] && break
        sleep 2
    done
    [ "${code}" = "200" ] || fail "${HUB}/ 응답이 200이 아닙니다: ${code}. ${help}"
    page="$(curl -s --max-time 10 "${HUB}/" || true)"
    case "${page}" in
        *'<title>Chakchak Studio</title>'*) ;;
        *) fail "${HUB}/ 가 통합 페이지가 아닙니다. ${help}" ;;
    esac
    code="$(curl -s -o /dev/null -w '%{http_code}' --max-time 10 "${HUB}/projects/perky/" || true)"
    [ "${code}" = "200" ] || fail "${HUB}/projects/perky/ 응답이 200이 아닙니다: ${code}. ${help}"
    code="$(curl -s -o /dev/null -w '%{http_code} %{redirect_url}' --max-time 10 "${HUB}/login" || true)"
    [ "${code}" = "302 ${SITE}/login" ] || fail "${HUB}/login 이 ${SITE}/login 으로 가지 않습니다: ${code}. ${help}"
    page="$(curl -s --max-time 10 "${HUB}/sw.js" || true)"
    case "${page}" in
        *"'/moved/'"*) ;;
        *) fail "${HUB}/sw.js 가 옛 주소용 파일이 아닙니다. ${help}" ;;
    esac
    printf '통합 페이지 200, 옛 주소 302, sw.js 확인\n'
}

# ---- 서버에서 실행하는 스크립트. $( ) 안에 heredoc을 두면 Mac의 bash 3.2가 잘못 읽을 수 있어 함수로 둔다.
# 출력: 상태|실행 중인 이미지의 revision|이미지 ID
server_running() {
    remote_script <<'REMOTE'
set -euo pipefail
cid="$(docker compose ps -aq app </dev/null)"
[ -n "$cid" ] || { echo "none||"; exit 0; }
docker inspect "$cid" -f '{{.State.Status}}|{{index .Config.Labels "org.opencontainers.image.revision"}}|{{.Image}}' </dev/null
REMOTE
}

# 인수: 실행 중인 이미지 ID. 출력: previous 태그의 revision
server_tag_previous() {
    remote_script "$1" <<'REMOTE'
set -euo pipefail
docker tag "$1" chakchak-app:previous </dev/null
docker image inspect chakchak-app:previous -f '{{index .Config.Labels "org.opencontainers.image.revision"}}' </dev/null
REMOTE
}

# 인수: 기대하는 revision, 기다릴 초. 시작하지 못하면 마지막 로그를 보여주고 실패한다.
server_wait_started() {
    remote_script "$1" "$2" <<'REMOTE'
set -euo pipefail
cid="$(docker compose ps -aq app </dev/null)"
revision="$(docker inspect "$cid" -f '{{index .Config.Labels "org.opencontainers.image.revision"}}' </dev/null)"
[ "$revision" = "$1" ] || { echo "새 컨테이너의 revision이 다릅니다: $revision"; exit 1; }
found="no"
end=$((SECONDS + $2))
while :; do
    logs="$(docker logs "$cid" 2>&1 </dev/null)"
    case "$logs" in *"Started ChakchakApplication"*) found="yes"; break ;; esac
    [ "$SECONDS" -lt "$end" ] || break
    sleep 1
done
errors="$(printf '%s\n' "$logs" | grep -c 'ERROR' || true)"
echo "ERRORS=$errors"
if [ "$errors" != "0" ]; then printf '%s\n' "$logs" | grep 'ERROR' | tail -5; fi
if [ "$found" = "yes" ]; then
    printf '%s\n' "$logs" | grep 'Started ChakchakApplication' | tail -1
else
    echo "--- 마지막 로그"; printf '%s\n' "$logs" | tail -30; exit 1
fi
REMOTE
}

cd "$(dirname "$0")/.."

# ---------------------------------------------------------------- 로컬 준비 (서버에 접속하지 않는다)
STEP="로컬 확인"
say "${STEP}"
for tool in git docker ssh scp curl shasum gzip; do
    command -v "${tool}" >/dev/null 2>&1 || fail "${tool} 명령이 없습니다."
done
[ -f "${SSH_KEY}" ] || fail "SSH 키 파일이 없습니다: ${SSH_KEY}"
docker info >/dev/null 2>&1 || fail "Docker가 실행 중이 아닙니다."
if [ -n "$(git status --porcelain)" ]; then
    git status --short
    fail "커밋하지 않은 변경이 있습니다. 이미지가 push한 코드와 달라지므로 commit, push한 뒤 다시 실행하세요."
fi
[ "$(git rev-parse --abbrev-ref HEAD)" = "main" ] || fail "main 브랜치에서 실행하세요. 서버는 main을 받습니다."
git fetch -q origin main
HEAD="$(git rev-parse HEAD)"
[ "${HEAD}" = "$(git rev-parse origin/main)" ] || fail "로컬 main과 origin/main이 다릅니다. push(또는 pull)한 뒤 다시 실행하세요."
printf '커밋 %s\n' "$(git log -1 --format='%h %s')"

STEP="① amd64 이미지 빌드와 revision 확인"
say "${STEP}"
if [ "$(local_image)" = "amd64 ${HEAD}" ]; then
    printf '이 커밋의 이미지가 이미 있어 빌드를 건너뜁니다.\n'
else
    printf '이미지를 새로 만듭니다.\n'
    docker buildx build --platform linux/amd64 --provenance=false \
        --label "org.opencontainers.image.revision=${HEAD}" -t "${IMAGE}" --load .
fi
[ "$(local_image)" = "amd64 ${HEAD}" ] || fail "이미지의 구조·revision이 HEAD와 다릅니다: $(local_image)"
printf '이미지 확인: amd64 %s\n' "${HEAD:0:7}"

# ---------------------------------------------------------------- 확인
STEP="배포 확인"
[ -t 0 ] || fail "대화형 터미널에서 직접 실행해야 합니다. (자동 실행은 허용하지 않습니다)"
printf '\n대상: %s@%s (%s)\n' "${SSH_USER}" "${SERVER}" "${SITE}"
printf '서버에 배포합니다. 계속할까요? (y/N) '
answer=""
read -r answer || true
case "${answer}" in
    y|Y) ;;
    *) RESULT="cancel"; exit 0 ;;
esac

STEP="SSH 접속"
say "${STEP}"
if ! remote true </dev/null; then
    show_my_ip
    fail "SSH 접속 실패"
fi

# ---------------------------------------------------------------- ② 서버 준비
STEP="② 서버 git pull"
say "${STEP}"
remote_script "${HEAD}" <<'REMOTE'
set -euo pipefail
git pull --ff-only </dev/null
now="$(git rev-parse HEAD)"
[ "$now" = "$1" ] || { echo "서버의 커밋($now)이 Mac의 커밋($1)과 다릅니다."; exit 1; }
REMOTE

STEP="② 실행 중인 버전 확인과 previous 태그"
say "${STEP}"
running="$(server_running)"
IFS='|' read -r status OLD_REVISION old_image <<<"${running}"
printf '실행 중: %s %s\n' "${status}" "${OLD_REVISION:0:7}"

if [ "${OLD_REVISION}" = "${HEAD}" ] && [ "${status}" = "running" ]; then
    # previous 태그를 덮어쓰면 되돌릴 버전을 잃으므로 아무것도 바꾸지 않는다.
    STEP="⑥ 사이트 확인"
    say "${STEP}"
    check_site
    OLD_REVISION=""
    RESULT="current"
    exit 0
fi
[ "${status}" = "running" ] || fail "서버의 app 컨테이너가 정상이 아닙니다(${status}). previous를 덮어쓰지 않습니다. docs/deploy.md의 수동 절차를 쓰세요."
[ -n "${OLD_REVISION}" ] || fail "실행 중인 이미지에 revision이 없습니다. docs/deploy.md의 수동 절차를 쓰세요."
current_code="$(curl -s -o /dev/null -w '%{http_code}' --max-time 10 "${SITE}/login" || true)"
[ "${current_code}" = "200" ] || fail "지금 서비스의 /login이 200이 아닙니다(${current_code}). 정상이 아닌 버전을 previous로 남기지 않습니다."
git cat-file -e "${OLD_REVISION}^{commit}" 2>/dev/null || fail "실행 중인 커밋(${OLD_REVISION:0:7})이 이 저장소에 없습니다."
git diff --quiet "${OLD_REVISION}" "${HEAD}" -- schema.sql deploy/sql \
    || fail "스키마 파일이 바뀐 갱신입니다. docs/deploy.md 6절(백업과 확인)을 따라 직접 배포하세요."
recreate_caddy="no"
git diff --quiet "${OLD_REVISION}" "${HEAD}" -- deploy/Caddyfile || recreate_caddy="yes"

# 태그 이름이 아니라 실행 중인 컨테이너의 이미지에 previous를 붙인다. 이전 시도에서 불러온 이미지가 섞이지 않는다.
previous="$(server_tag_previous "${old_image}")"
[ "${previous}" = "${OLD_REVISION}" ] || fail "previous의 revision(${previous:0:7})이 실행 중인 버전과 다릅니다. previous 태그를 믿을 수 없으니 서버에서 확인하기 전에는 롤백에 쓰지 마세요."
printf 'previous = %s\n' "${previous:0:7}"

# ---------------------------------------------------------------- ③ 전송
STEP="③ 이미지 저장과 전송"
say "${STEP}"
mkdir -p "$(dirname "${ARCHIVE}")"
docker save "${IMAGE}" | gzip > "${ARCHIVE}"
local_sum="$(shasum -a 256 "${ARCHIVE}" | awk '{print $1}')"
printf 'SHA-256 %s\n' "${local_sum}"
scp "${SSH_OPTS[@]}" "${ARCHIVE}" "${SSH_USER}@${SERVER}:${REMOTE_ARCHIVE}"
remote_sum="$(remote "sha256sum ~/${REMOTE_ARCHIVE}" </dev/null | awk '{print $1}')"
[ "${remote_sum}" = "${local_sum}" ] || fail "서버의 파일이 다릅니다(sha256: ${remote_sum}). 다시 실행하세요."
printf '서버의 sha256 일치\n'

STEP="③ 서버에 이미지 불러오기"
say "${STEP}"
SERVER_STATE="loaded"
remote "gunzip -c ~/${REMOTE_ARCHIVE} | docker load" </dev/null
loaded="$(remote "docker image inspect ${IMAGE} -f '{{.Architecture}} {{index .Config.Labels \"org.opencontainers.image.revision\"}}'" </dev/null)"
[ "${loaded}" = "amd64 ${HEAD}" ] || fail "불러온 이미지가 HEAD와 다릅니다: ${loaded}"
printf '불러온 이미지 확인: amd64 %s\n' "${HEAD:0:7}"

# ---------------------------------------------------------------- ④ 교체
STEP="④ 전송 파일 삭제와 컨테이너 교체"
say "${STEP}"
remote "rm -f ~/${REMOTE_ARCHIVE}" </dev/null
SERVER_STATE="switched"
remote "cd ~/${REMOTE_DIR} && docker compose up -d" </dev/null
if [ "${recreate_caddy}" = "yes" ]; then
    printf 'deploy/Caddyfile이 바뀌어 caddy를 다시 만듭니다.\n'
    remote "cd ~/${REMOTE_DIR} && docker compose up -d --force-recreate caddy" </dev/null
fi

# ---------------------------------------------------------------- ⑤ 시작 확인
STEP="⑤ 앱 시작 확인 (최대 ${START_WAIT_SECONDS}초)"
say "${STEP}"
if started="$(server_wait_started "${HEAD}" "${START_WAIT_SECONDS}")"; then
    printf '%s\n' "${started}"
else
    printf '%s\n' "${started}"
    fail "${START_WAIT_SECONDS}초 안에 앱이 시작되지 않았습니다."
fi
case "${started}" in
    *"ERRORS=0"*) ;;
    *) warn "앱 로그에 ERROR가 있습니다. 위 줄과 'docker compose logs app'을 확인하세요." ;;
esac

# ---------------------------------------------------------------- ⑥ 사이트 확인
STEP="⑥ 사이트 확인"
say "${STEP}"
check_site

RESULT="success"
