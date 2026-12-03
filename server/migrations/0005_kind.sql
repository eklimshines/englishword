-- 탭 구분: 단어 / 구동사 / 문장. id 는 전체에서 유일 (progress·mistakes 가 word_id 로 참조)
ALTER TABLE words ADD COLUMN kind text NOT NULL DEFAULT 'word' CHECK (kind IN ('word', 'phrasal', 'sentence'));
