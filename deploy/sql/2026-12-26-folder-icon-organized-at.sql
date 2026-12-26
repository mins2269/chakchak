-- 2026-12-26 퍼키 리뉴얼: 폴더 아이콘, 정리한 시각. 컬럼 추가만 하며 기존 값은 바꾸지 않는다.
-- 서버 적용은 docs/deploy.md '6. 스키마가 바뀔 때'를 따른다. (백업, 확인 뒤 한 번만 실행)
ALTER TABLE category ADD COLUMN icon VARCHAR(20) NULL;
ALTER TABLE screenshot ADD COLUMN organized_at DATETIME(6) NULL;
-- 새 컬럼만 채운다: 이미 정리한 사진은 올린 시각을 정리 시각으로 본다.
UPDATE screenshot SET organized_at = uploaded_at WHERE status = 'ORGANIZED' AND organized_at IS NULL;
