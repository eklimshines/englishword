-- 퀴즈에서 틀린 단어. 틀릴 때마다 count +1, 맞히면 삭제
CREATE TABLE mistakes (
  user_id    uuid NOT NULL,
  word_id    int  NOT NULL REFERENCES words (id),
  count      int  NOT NULL DEFAULT 1,
  updated_at timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (user_id, word_id)
);
ALTER TABLE mistakes ENABLE ROW LEVEL SECURITY;
