import { type FormEvent, useEffect, useMemo, useRef, useState } from 'react'
import { type Session, createClient } from '@supabase/supabase-js'

const supabase = createClient(import.meta.env.VITE_SUPABASE_URL, import.meta.env.VITE_SUPABASE_PUBLISHABLE_KEY)

type Word = {
  id: number
  word: string
  pos: string
  meaning: string
  synonyms: { word: string; ref: number | null }[]
  collocations: string[]
}

const PER_DAY = 20
const KINDS = { word: '단어', phrasal: '구동사', sentence: '문장' }
type Kind = keyof typeof KINDS
const dayOf = (id: number) => Math.ceil(id / PER_DAY) // 단어(id 1~1000) 전용: 유의어 점프에만 씀

// 브라우저 내장 TTS
const speak = (text: string) => {
  speechSynthesis.cancel()
  speechSynthesis.speak(Object.assign(new SpeechSynthesisUtterance(text), { lang: 'en-US' }))
}

const isKorean = (s: string) => /[가-힣]/.test(s)
const sayPrompt = (s: string) => speak(s.replace('_____', '...')) // 빈칸은 쉬고 넘어감 (정답 안 알려줌)

const shuffle = <T,>(a: T[]) => a.map((x) => [Math.random(), x] as const).sort((p, q) => p[0] - q[0]).map((p) => p[1])

type Question = { id: number; kind: string; prompt: string; answer: string; choices: string[] }

// DAY의 20단어로 단어당 1문제, 유형은 랜덤. 오답 보기는 같은 DAY의 다른 단어에서 뽑음
function makeQuiz(words: Word[]): Question[] {
  const pick = (answer: string, pool: string[], exclude: string[] = []) =>
    shuffle([answer, ...shuffle([...new Set(pool)].filter((x) => x !== answer && !exclude.includes(x))).slice(0, 3)])
  return shuffle(words).map((w) => {
    const others = words.filter((o) => o !== w)
    const re = new RegExp('\\b' + w.word.replace(/[.*+?^${}()|[\]\\]/g, '\\$&') + '\\w*', 'i') // abate → abated 도 매칭
    const sentence = shuffle(w.collocations).find((c) => re.test(c) && c.replace(re, '').trim())
    const syn = shuffle(w.synonyms)[0]?.word
    const kinds = ['meaning', 'word', ...(syn ? ['synonym'] : []), ...(sentence ? ['sentence'] : [])]
    switch (shuffle(kinds)[0]) {
      case 'meaning':
        return { id: w.id, kind: '알맞은 뜻 고르기', prompt: w.word, answer: w.meaning, choices: pick(w.meaning, others.map((o) => o.meaning)) }
      case 'synonym':
        return {
          id: w.id,
          kind: '유의어 고르기',
          prompt: w.word,
          answer: syn!,
          choices: pick(syn!, others.flatMap((o) => [o.word, ...o.synonyms.map((s) => s.word)]), w.synonyms.map((s) => s.word)),
        }
      case 'sentence':
        return { id: w.id, kind: '빈칸에 알맞은 단어', prompt: sentence!.replace(re, '_____'), answer: w.word, choices: pick(w.word, others.map((o) => o.word)) }
      default:
        return { id: w.id, kind: '알맞은 영어 단어 고르기', prompt: w.meaning, answer: w.word, choices: pick(w.word, others.map((o) => o.word)) }
    }
  })
}

// 화면 설정(DAY, 가리기 등)은 브라우저에, 외운 단어는 서버(progress 테이블)에 저장
function useStored<T>(key: string, init: T) {
  const [v, setV] = useState<T>(() => JSON.parse(localStorage.getItem(key) ?? 'null') ?? init)
  useEffect(() => localStorage.setItem(key, JSON.stringify(v)), [key, v])
  return [v, setV] as const
}

export default function App() {
  const [session, setSession] = useState<Session | null>()
  useEffect(() => {
    supabase.auth.getSession().then(({ data }) => setSession(data.session))
    const { data } = supabase.auth.onAuthStateChange((_event, s) => setSession(s))
    return () => data.subscription.unsubscribe()
  }, [])
  if (session === undefined) return null
  return session ? <Study session={session} /> : <Login />
}

function Login() {
  const [sent, setSent] = useState(false)
  const [error, setError] = useState('')
  async function submit(e: FormEvent<HTMLFormElement>) {
    e.preventDefault()
    const email = String(new FormData(e.currentTarget).get('email'))
    const { error } = await supabase.auth.signInWithOtp({ email, options: { emailRedirectTo: location.origin } })
    if (error) setError(error.message)
    else setSent(true)
  }
  return (
    <main className="login">
      <h1>VOCA 1000</h1>
      {sent ? (
        <p>메일함에서 로그인 링크를 눌러주세요.</p>
      ) : (
        <form onSubmit={submit}>
          <input name="email" type="email" required placeholder="email@example.com" autoComplete="email" />
          <button>로그인 링크 받기</button>
          {error && <p role="alert">{error}</p>}
        </form>
      )}
    </main>
  )
}

function Study({ session }: { session: Session }) {
  const api = (path: string, method = 'GET') =>
    fetch(path, { method, headers: { Authorization: `Bearer ${session.access_token}` } })
  const loadKnown = () => api('/api/progress').then((r) => r.json()).then(setKnown)
  const loadMistakes = () =>
    api('/api/mistakes').then((r) => r.json()).then((rows: [number, number][]) => setMistakes(Object.fromEntries(rows)))

  const [kind, setKind] = useStored<Kind>('kind', 'word')
  const [counts, setCounts] = useState<Partial<Record<Kind, number>>>({})
  const [day, setDay] = useStored('day', 1)
  const [known, setKnown] = useState<number[]>([])
  const [mistakes, setMistakes] = useState<Record<number, number>>({}) // word id → 틀린 횟수
  const [onlyMissed, setOnlyMissed] = useStored('onlyMissed', false)
  const [mode, setMode] = useStored<'study' | 'quiz'>('mode', 'study')
  const [hide, setHide] = useStored('hide', false)
  const [onlyUnknown, setOnlyUnknown] = useStored('onlyUnknown', false)
  const [words, setWords] = useState<Word[]>([])
  const [revealed, setRevealed] = useState<number[]>([])
  const [jumpTo, setJumpTo] = useState<number | null>(null)
  const [idx, setIdx] = useState(0)
  const track = useRef<HTMLDivElement>(null)

  useEffect(() => {
    loadKnown()
    loadMistakes()
    fetch('/api/kinds').then((r) => r.json()).then((rows: [Kind, number][]) => setCounts(Object.fromEntries(rows)))
  }, [session.user.id]) // eslint-disable-line react-hooks/exhaustive-deps

  useEffect(() => {
    setRevealed([])
    track.current?.scrollTo({ left: 0 })
    fetch(`/api/words?kind=${kind}&day=${day}`).then((r) => r.json()).then(setWords)
  }, [kind, day])

  useEffect(() => () => speechSynthesis.cancel(), [idx, kind, day]) // 카드·DAY 이동하거나 화면 떠나면 읽던 음성 끊기

  useEffect(() => {
    if (jumpTo && words.some((w) => w.id === jumpTo)) {
      document.getElementById(`w${jumpTo}`)?.scrollIntoView({ behavior: 'smooth', block: 'nearest', inline: 'start' })
      setJumpTo(null)
    }
  }, [jumpTo, words])

  const toggleKnown = async (id: number) => {
    const has = known.includes(id)
    setKnown(has ? known.filter((x) => x !== id) : [...known, id]) // 낙관적 업데이트
    const r = await api(`/api/progress/${id}`, has ? 'DELETE' : 'PUT')
    if (!r.ok) loadKnown() // 실패하면 서버 상태로 되돌림
  }
  // 퀴즈 결과: 틀리면 횟수 +1, 맞히면 틀린 목록에서 뺌
  const record = async (id: number, ok: boolean) => {
    setMistakes(({ [id]: n = 0, ...rest }) => (ok ? rest : { ...rest, [id]: n + 1 }))
    const r = await api(`/api/mistakes/${id}`, ok ? 'DELETE' : 'PUT')
    if (!r.ok) loadMistakes()
  }
  const jump = (id: number) => {
    setKind('word')
    setDay(dayOf(id))
    setJumpTo(id)
  }
  const shown = words.filter((w) => (!onlyUnknown || !known.includes(w.id)) && (!onlyMissed || mistakes[w.id]))
  const days = Math.max(1, Math.ceil((counts[kind] ?? 0) / PER_DAY))
  const go = (d: number) => track.current?.scrollBy({ left: d * track.current.clientWidth, behavior: 'smooth' })

  return (
    <main>
      <header>
        <h1>VOCA 1000</h1>
        <nav className="tabs">
          {Object.entries(KINDS).map(([k, label]) => (
            <button key={k} className={k === kind ? 'on' : ''} onClick={() => { setKind(k as Kind); setDay(1) }}>
              {label}
            </button>
          ))}
        </nav>
        <select value={day} onChange={(e) => setDay(+e.target.value)}>
          {Array.from({ length: days }, (_, i) => (
            <option key={i} value={i + 1}>
              DAY {i + 1}
            </option>
          ))}
        </select>
        <button onClick={() => setMode(mode === 'quiz' ? 'study' : 'quiz')}>{mode === 'quiz' ? '단어장' : '퀴즈'}</button>
        {mode === 'study' && <>
          <label><input type="checkbox" checked={hide} onChange={(e) => setHide(e.target.checked)} /> 뜻 가리기</label>
          <label><input type="checkbox" checked={onlyUnknown} onChange={(e) => setOnlyUnknown(e.target.checked)} /> 안 외운 것만</label>
          <label><input type="checkbox" checked={onlyMissed} onChange={(e) => setOnlyMissed(e.target.checked)} /> 틀린 것만</label>
        </>}
        <span className="progress">외운 것 {known.length} / {Object.values(counts).reduce((a, b) => a + b, 0)}</span>
        <button onClick={() => supabase.auth.signOut()}>로그아웃</button>
      </header>

      {mode === 'quiz' ? <Quiz key={`${kind}${day}`} words={words} onAnswer={record} /> : <>
      <div
        className="track"
        ref={track}
        tabIndex={0}
        onScroll={(e) => setIdx(Math.round(e.currentTarget.scrollLeft / e.currentTarget.clientWidth))}
      >
      {!words.length && <p className="empty">아직 데이터가 없어요</p>}
      {shown.map((w, i) => {
        const covered = hide && !revealed.includes(w.id)
        return (
          <article key={w.id} id={`w${w.id}`} className={`${known.includes(w.id) ? 'known' : ''} ${i === idx ? 'current' : ''}`}>
            <div>
              <h2>
                <small>{String(w.id).padStart(3, '0')}</small> {w.word} <button className="say" onClick={() => speak(w.word)} aria-label="발음 듣기">🔊</button> <em>{w.pos}</em>
                {mistakes[w.id] && <span className="missed">✗{mistakes[w.id]}</span>}
              </h2>
              <div className={covered ? 'covered' : ''} onClick={() => covered && setRevealed([...revealed, w.id])}>
                <p className="meaning">{w.meaning}</p>
                <p className="syn">
                  {w.synonyms.map((s) =>
                    s.ref ? <button key={s.word} onClick={() => jump(s.ref!)}>≈ {s.word}</button> : <span key={s.word}>≈ {s.word}</span>,
                  )}
                </p>
                <ul>{w.collocations.map((c) => <li key={c}>{c} <button className="say" onClick={() => speak(c)} aria-label="예문 듣기">🔊</button></li>)}</ul>
              </div>
            </div>
            <input type="checkbox" aria-label="외움" checked={known.includes(w.id)} onChange={() => toggleKnown(w.id)} />
          </article>
        )
      })}
      </div>
      <nav className="pager">
        <button onClick={() => setDay(day - 1)} disabled={day <= 1} title="이전 DAY">«</button>
        <button onClick={() => go(-1)} disabled={idx <= 0}>◀</button>
        <span>{shown.length ? Math.min(idx + 1, shown.length) : 0} / {shown.length}</span>
        <button onClick={() => go(1)} disabled={idx >= shown.length - 1}>▶</button>
        <button onClick={() => setDay(day + 1)} disabled={day >= days} title="다음 DAY">»</button>
      </nav>
      </>}
    </main>
  )
}

function Quiz({ words, onAnswer }: { words: Word[]; onAnswer: (id: number, ok: boolean) => void }) {
  const [round, setRound] = useState(0)
  const fresh = useMemo(() => makeQuiz(words), [words, round]) // eslint-disable-line react-hooks/exhaustive-deps
  const [retry, setRetry] = useState<Question[] | null>(null) // 틀린 문제만 다시 풀 때
  const qs = retry ?? fresh
  const [i, setI] = useState(0)
  const [picked, setPicked] = useState<string | null>(null)
  const [wrong, setWrong] = useState<Question[]>([])
  const q = qs[i]
  useEffect(() => () => speechSynthesis.cancel(), [i])
  const start = (next: Question[] | null) => { setRetry(next); setI(0); setWrong([]) }

  if (!qs.length) return null
  if (!q)
    return (
      <section className="quiz">
        <h2>{qs.length - wrong.length} / {qs.length}</h2>
        {wrong.length > 0 && (
          <button className="next" onClick={() => start(shuffle(wrong).map((w) => ({ ...w, choices: shuffle(w.choices) })))}>
            틀린 문제 다시 풀기 ({wrong.length})
          </button>
        )}
        <button className="next" onClick={() => { setRound(round + 1); start(null) }}>새로 풀기</button>
      </section>
    )
  return (
    <section className="quiz">
      <p className="kind">{retry && '오답 · '}{i + 1} / {qs.length} · {q.kind}</p>
      <h2>{q.prompt} {!isKorean(q.prompt) && <button className="say" onClick={() => sayPrompt(q.prompt)} aria-label="문제 듣기">🔊</button>}</h2>
      <div className="choices">
        {q.choices.map((c) => (
          <button
            key={c}
            disabled={!!picked}
            className={picked ? (c === q.answer ? 'right' : c === picked ? 'wrong' : '') : ''}
            onClick={() => {
              setPicked(c)
              onAnswer(q.id, c === q.answer)
              if (c !== q.answer) setWrong([...wrong, q])
            }}
          >
            {c}
          </button>
        ))}
      </div>
      {picked && <button className="next" onClick={() => { setPicked(null); setI(i + 1) }}>다음</button>}
    </section>
  )
}
