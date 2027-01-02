-- 작업을 꺼내는 조회는 PENDING뿐 아니라 마감이 지난 RUNNING도 본다.
-- 기존 부분 인덱스(PENDING만)를 PENDING·RUNNING을 모두 담는 인덱스로 바꾼다. 끝난 작업(COMPLETED, FAILED)은 담지 않는다.
DROP INDEX IF EXISTS idx_jobs_pending;

CREATE INDEX idx_jobs_active ON jobs (priority, run_after) WHERE status IN ('PENDING', 'RUNNING');
