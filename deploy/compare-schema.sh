#!/bin/sh
# 엔티티가 만드는 스키마와 schema.sql을 비교한다. Mac의 저장소 폴더에서 실행: sh deploy/compare-schema.sh
# 임시 MySQL은 데이터를 메모리(tmpfs)에 두어 볼륨을 만들지 않고, 끝나면 임시 컨테이너와 네트워크를 지운다.
# 개발 DB에는 접속하지 않는다. 비교 대상: 컬럼, 인덱스(유니크 여부와 컬럼), 외래 키와 삭제 규칙. 이름은 비교하지 않는다.
set -eu
cd "$(dirname "$0")/.."

NAME="chakchak-schemacheck-$$"
IMAGE="chakchak-app:schema-check"
OUT="$(mktemp -d)"
PASSWORD="$(openssl rand -hex 16)"

cleanup() {
    docker rm -f "$NAME-app" "$NAME-mysql" >/dev/null 2>&1 || true
    docker network rm "$NAME" >/dev/null 2>&1 || true
    rm -rf "$OUT"
}
trap cleanup EXIT INT TERM

echo "현재 코드로 이미지를 만드는 중..."
docker build -q -t "$IMAGE" . >/dev/null

docker network create "$NAME" >/dev/null
docker run -d --name "$NAME-mysql" --network "$NAME" --tmpfs /var/lib/mysql \
    -e MYSQL_ROOT_PASSWORD="$PASSWORD" -e MYSQL_DATABASE=from_entity \
    mysql:8.4 --character-set-server=utf8mb4 --collation-server=utf8mb4_0900_ai_ci >/dev/null

sql() {
    docker exec -i "$NAME-mysql" sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" exec mysql -h127.0.0.1 -uroot -N "$@"' sh "$@"
}

echo "임시 MySQL을 기다리는 중..."
tries=0
until sql -e "select 1" >/dev/null 2>&1; do
    tries=$((tries + 1))
    [ "$tries" -lt 60 ] || { echo "MySQL이 시작되지 않았습니다."; exit 2; }
    sleep 2
done

sql -e "create database from_file character set utf8mb4 collate utf8mb4_0900_ai_ci"
sql from_file < schema.sql

docker run -d --name "$NAME-app" --network "$NAME" \
    -e SPRING_PROFILES_ACTIVE=prod -e DB_NAME=from_entity -e DB_USER=root -e DB_PASSWORD="$PASSWORD" \
    -e SPRING_DATASOURCE_URL="jdbc:mysql://$NAME-mysql:3306/from_entity" \
    -e SPRING_JPA_HIBERNATE_DDL_AUTO=create \
    -e GOOGLE_CLIENT_ID=schema-check -e GOOGLE_CLIENT_SECRET=schema-check \
    "$IMAGE" >/dev/null

echo "엔티티로 스키마를 만드는 중..."
tries=0
until docker logs "$NAME-app" 2>&1 | grep -q "Started ChakchakApplication"; do
    tries=$((tries + 1))
    if [ "$tries" -ge 60 ] || [ "$(docker inspect -f '{{.State.Running}}' "$NAME-app")" != "true" ]; then
        docker logs "$NAME-app" 2>&1 | tail -20
        exit 2
    fi
    sleep 2
done

describe() {
    sql -e "
select 'column', table_name, column_name, column_type, is_nullable, ifnull(column_default, '-'), extra
  from information_schema.columns where table_schema = '$1' order by 2, 3;
select 'index', table_name, group_concat(column_name order by seq_in_index) as cols, if(non_unique = 0, 'unique', '')
  from information_schema.statistics where table_schema = '$1' group by table_name, index_name, non_unique order by 2, 3, 4;
select 'foreign-key', k.table_name, k.column_name, k.referenced_table_name, r.delete_rule
  from information_schema.key_column_usage k
  join information_schema.referential_constraints r
    on r.constraint_schema = k.constraint_schema and r.constraint_name = k.constraint_name
 where k.constraint_schema = '$1' order by 2, 3"
}
describe from_entity > "$OUT/entity.txt"
describe from_file > "$OUT/file.txt"

echo "--- 비교 결과 ('<' 엔티티에만 있음, '>' schema.sql에만 있음)"
if diff "$OUT/entity.txt" "$OUT/file.txt"; then
    echo "차이 없음"
fi
