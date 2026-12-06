-- iOS 앱이 서버 없이 Supabase Data API 로 직접 읽고 쓰도록 RLS 정책 추가.
-- 서버는 테이블 소유자라 영향 없음. 로컬 Postgres 에는 Supabase 역할/auth 스키마가 없어서 건너뜀.
DO $$
BEGIN
  IF NOT EXISTS (SELECT FROM pg_roles WHERE rolname = 'authenticated') THEN
    RETURN;
  END IF;

  GRANT SELECT ON words TO anon, authenticated;
  CREATE POLICY words_read ON words FOR SELECT TO anon, authenticated USING (true);

  GRANT SELECT, INSERT, DELETE ON progress TO authenticated;
  ALTER TABLE progress ALTER COLUMN user_id SET DEFAULT auth.uid();
  CREATE POLICY progress_own ON progress FOR ALL TO authenticated
    USING (user_id = auth.uid()) WITH CHECK (user_id = auth.uid());

  GRANT SELECT, INSERT, UPDATE, DELETE ON mistakes TO authenticated;
  ALTER TABLE mistakes ALTER COLUMN user_id SET DEFAULT auth.uid();
  CREATE POLICY mistakes_own ON mistakes FOR ALL TO authenticated
    USING (user_id = auth.uid()) WITH CHECK (user_id = auth.uid());

  -- 틀린 횟수 +1 (Data API 로는 증가 연산을 못 해서 함수로). 호출자 권한으로 돌아서 RLS 적용됨
  CREATE FUNCTION miss(p_word_id int) RETURNS void LANGUAGE sql SECURITY INVOKER SET search_path = public AS $f$
    INSERT INTO mistakes (user_id, word_id) VALUES (auth.uid(), p_word_id)
    ON CONFLICT (user_id, word_id) DO UPDATE SET count = mistakes.count + 1, updated_at = now()
  $f$;
  REVOKE EXECUTE ON FUNCTION miss(int) FROM public, anon;
  GRANT EXECUTE ON FUNCTION miss(int) TO authenticated;
END
$$;
