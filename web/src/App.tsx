import { type FormEvent, useEffect, useRef, useState } from 'react'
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

const DAYS = 50
const dayOf = (id: number) => Math.ceil(id / 20)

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

  const [day, setDay] = useStored('day', 1)
  const [known, setKnown] = useState<number[]>([])
  const [hide, setHide] = useStored('hide', false)
  const [onlyUnknown, setOnlyUnknown] = useStored('onlyUnknown', false)
  const [words, setWords] = useState<Word[]>([])
  const [revealed, setRevealed] = useState<number[]>([])
  const [jumpTo, setJumpTo] = useState<number | null>(null)
  const [idx, setIdx] = useState(0)
  const track = useRef<HTMLDivElement>(null)

  useEffect(() => {
    loadKnown()
  }, [session.user.id]) // eslint-disable-line react-hooks/exhaustive-deps

  useEffect(() => {
    setRevealed([])
    track.current?.scrollTo({ left: 0 })
    fetch(`/api/words?day=${day}`).then((r) => r.json()).then(setWords)
  }, [day])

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
  const jump = (id: number) => {
    setDay(dayOf(id))
    setJumpTo(id)
  }
  const shown = onlyUnknown ? words.filter((w) => !known.includes(w.id)) : words
  const go = (d: number) => track.current?.scrollBy({ left: d * track.current.clientWidth, behavior: 'smooth' })

  return (
    <main>
      <header>
        <h1>VOCA 1000</h1>
        <select value={day} onChange={(e) => setDay(+e.target.value)}>
          {Array.from({ length: DAYS }, (_, i) => (
            <option key={i} value={i + 1}>
              DAY {i + 1}
            </option>
          ))}
        </select>
        <label><input type="checkbox" checked={hide} onChange={(e) => setHide(e.target.checked)} /> 뜻 가리기</label>
        <label><input type="checkbox" checked={onlyUnknown} onChange={(e) => setOnlyUnknown(e.target.checked)} /> 안 외운 것만</label>
        <span className="progress">외운 단어 {known.length} / 1000</span>
        <button onClick={() => supabase.auth.signOut()}>로그아웃</button>
      </header>

      <div
        className="track"
        ref={track}
        tabIndex={0}
        onScroll={(e) => setIdx(Math.round(e.currentTarget.scrollLeft / e.currentTarget.clientWidth))}
      >
      {shown.map((w, i) => {
        const covered = hide && !revealed.includes(w.id)
        return (
          <article key={w.id} id={`w${w.id}`} className={`${known.includes(w.id) ? 'known' : ''} ${i === idx ? 'current' : ''}`}>
            <input type="checkbox" aria-label="외움" checked={known.includes(w.id)} onChange={() => toggleKnown(w.id)} />
            <div>
              <h2>
                <small>{String(w.id).padStart(3, '0')}</small> {w.word} <em>{w.pos}</em>
              </h2>
              <div className={covered ? 'covered' : ''} onClick={() => covered && setRevealed([...revealed, w.id])}>
                <p className="meaning">{w.meaning}</p>
                <p className="syn">
                  {w.synonyms.map((s) =>
                    s.ref ? <button key={s.word} onClick={() => jump(s.ref!)}>≈ {s.word}</button> : <span key={s.word}>≈ {s.word}</span>,
                  )}
                </p>
                <ul>{w.collocations.map((c) => <li key={c}>{c}</li>)}</ul>
              </div>
            </div>
          </article>
        )
      })}
      </div>
      <nav className="pager">
        <button onClick={() => go(-1)} disabled={idx <= 0}>◀</button>
        <span>{shown.length ? Math.min(idx + 1, shown.length) : 0} / {shown.length}</span>
        <button onClick={() => go(1)} disabled={idx >= shown.length - 1}>▶</button>
      </nav>
    </main>
  )
}
