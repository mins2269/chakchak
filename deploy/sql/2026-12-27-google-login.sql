-- 구글 로그인만 쓴다. users가 빈 상태에서만 적용한다. (데이터 초기화 뒤, docs/deploy.md 10절)
-- 서버 적용은 백업과 복원 확인, 초기화 승인을 받은 뒤 한 번만 한다.
ALTER TABLE users
  DROP COLUMN password_hash,
  ADD COLUMN google_sub VARCHAR(255) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  ADD CONSTRAINT uk_users_google_sub UNIQUE (google_sub);
