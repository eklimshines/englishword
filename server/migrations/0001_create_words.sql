CREATE TABLE words (
  id           int PRIMARY KEY,
  word         text NOT NULL,
  pos          text NOT NULL,
  meaning      text NOT NULL,
  synonyms     jsonb NOT NULL,  -- [{"word": "...", "ref": <word id> | null}]
  collocations text[] NOT NULL
);
