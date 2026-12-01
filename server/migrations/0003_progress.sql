CREATE TABLE progress (
  user_id    uuid NOT NULL,  -- auth.users.id (local Postgres 에서도 돌도록 FK 는 생략)
  word_id    int  NOT NULL REFERENCES words (id),
  created_at timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (user_id, word_id)
);

-- Supabase Data API(anon key)로 직접 읽고 쓰는 것을 막음. 서버는 테이블 소유자라 RLS 영향 없음.
ALTER TABLE words ENABLE ROW LEVEL SECURITY;
ALTER TABLE progress ENABLE ROW LEVEL SECURITY;
