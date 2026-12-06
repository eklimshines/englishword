import AVFoundation
import Supabase
import SwiftUI

// Supabase 값은 루트 .env 에서 만든 Secrets.swift (gitignore). 없으면 루트에서:
// set -a; . ./.env; printf 'enum Secrets {\n    static let supabaseURL = "%s"\n    static let supabaseKey = "%s"\n}\n' "$SUPABASE_URL" "$VITE_SUPABASE_PUBLISHABLE_KEY" > ios/Voca/Secrets.swift
// API 는 web(nginx) 주소: /api 를 server 로 프록시함
enum Config {
    static let supabaseURL = URL(string: Secrets.supabaseURL)!
    static let supabaseKey = Secrets.supabaseKey
    static let api = "http://localhost:8080"
    static let redirect = URL(string: "voca://login-callback")! // Supabase > Auth > URL Configuration 의 Redirect URLs 에 추가
}

let supabase = SupabaseClient(
    supabaseURL: Config.supabaseURL, supabaseKey: Config.supabaseKey,
    options: .init(auth: .init(emitLocalSessionAsInitialSession: true)))

struct Word: Decodable, Identifiable {
    struct Synonym: Decodable { let word: String; let ref: Int? }
    let id: Int
    let word: String
    let pos: String
    let meaning: String
    let synonyms: [Synonym]
    let collocations: [String]
}

let perDay = 20
let kinds = [("word", "단어"), ("phrasal", "구동사"), ("sentence", "문장")]
func dayOf(_ id: Int) -> Int { (id + perDay - 1) / perDay } // 단어(id 1~1000) 전용: 유의어 점프에만 씀

let tts = AVSpeechSynthesizer()
func speak(_ text: String) {
    try? AVAudioSession.sharedInstance().setCategory(.playback) // 무음 스위치 켜져 있어도 들리게
    tts.stopSpeaking(at: .immediate)
    let u = AVSpeechUtterance(string: text)
    u.voice = AVSpeechSynthesisVoice(language: "en-US")
    tts.speak(u)
}

func api(_ path: String, _ method: String = "GET") async throws -> Data {
    var req = URLRequest(url: URL(string: "\(Config.api)/api/\(path)")!)
    req.httpMethod = method
    if let token = try? await supabase.auth.session.accessToken { // 게스트(DEBUG)면 토큰 없음: words 만 됨
        req.setValue("Bearer \(token)", forHTTPHeaderField: "Authorization")
    }
    let (data, res) = try await URLSession.shared.data(for: req)
    guard (200..<300).contains((res as? HTTPURLResponse)?.statusCode ?? 0) else { throw URLError(.badServerResponse) }
    return data
}

@main
struct VocaApp: App {
    @State private var session: Session?
    @State private var loaded = false
    @AppStorage("guest") private var guest = false

    var body: some Scene {
        WindowGroup {
            Group {
                if session != nil || guest { StudyView() } else if loaded { LoginView() }
            }
            .task {
                for await (_, s) in supabase.auth.authStateChanges {
                    session = s?.isExpired == false ? s : nil
                    loaded = true
                }
            }
            .onOpenURL { supabase.auth.handle($0) }
        }
    }
}

struct LoginView: View {
    @State private var email = ""
    @State private var sent = false
    @State private var error = ""
    @AppStorage("guest") private var guest = false

    var body: some View {
        VStack(spacing: 12) {
            Text("VOCA 1000").font(.largeTitle.bold())
            if sent {
                Text("메일함에서 로그인 링크를 눌러주세요.")
            } else {
                TextField("email@example.com", text: $email)
                    .textContentType(.emailAddress)
                    .keyboardType(.emailAddress)
                    .textInputAutocapitalization(.never)
                    .autocorrectionDisabled()
                    .textFieldStyle(.roundedBorder)
                Button("로그인 링크 받기") {
                    Task {
                        do {
                            try await supabase.auth.signInWithOTP(email: email, redirectTo: Config.redirect)
                            sent = true
                        } catch { self.error = error.localizedDescription }
                    }
                }
                .buttonStyle(.borderedProminent)
                .disabled(email.isEmpty)
                if !error.isEmpty { Text(error).foregroundStyle(.red) }
            }
            #if DEBUG
            Button("로그인 없이 보기 (DEBUG)") { guest = true }.font(.footnote)
            #endif
        }
        .padding()
        .frame(maxWidth: 320)
    }
}

struct StudyView: View {
    @AppStorage("kind") private var kind = "word"
    @AppStorage("day") private var day = 1
    @AppStorage("mode") private var mode = "study"
    @AppStorage("hide") private var hide = false
    @AppStorage("onlyUnknown") private var onlyUnknown = false
    @AppStorage("onlyMissed") private var onlyMissed = false
    @AppStorage("guest") private var guest = false
    @State private var counts: [String: Int] = [:]
    @State private var words: [Word] = []
    @State private var known: Set<Int> = []
    @State private var mistakes: [Int: Int] = [:] // word id → 틀린 횟수
    @State private var revealed: Set<Int> = []
    @State private var current: Int?
    @State private var jumpTo: Int?

    private var shown: [Word] {
        words.filter { (!onlyUnknown || !known.contains($0.id)) && (!onlyMissed || mistakes[$0.id] != nil) }
    }
    private var idx: Int { shown.firstIndex { $0.id == current } ?? 0 }
    private var days: Int { max(1, ((counts[kind] ?? 0) + perDay - 1) / perDay) }

    var body: some View {
        VStack(spacing: 0) {
            header
            if mode == "quiz" {
                QuizView(words: words) { id, ok in Task { await record(id, ok) } }
            } else if words.isEmpty {
                Text("아직 데이터가 없어요").foregroundStyle(.secondary).frame(maxHeight: .infinity)
            } else {
                ScrollView(.horizontal) {
                    LazyHStack(spacing: 0) {
                        ForEach(shown) { w in
                            card(w)
                                .containerRelativeFrame(.horizontal)
                                .scrollTransition { c, phase in
                                    c.scaleEffect(phase.isIdentity ? 1 : 0.88).opacity(phase.isIdentity ? 1 : 0.3)
                                }
                        }
                    }
                    .scrollTargetLayout()
                }
                .scrollTargetBehavior(.paging)
                .scrollPosition(id: $current)
                .scrollIndicators(.hidden)
                .padding(.top)
            }
            if mode == "study" { pager }
        }
        .task {
            await loadKnown()
            await loadMistakes()
            if let rows = try? JSONSerialization.jsonObject(with: await api("kinds")) as? [[Any]] {
                counts = Dictionary(uniqueKeysWithValues: rows.compactMap { r in (r[0] as? String).map { ($0, r[1] as? Int ?? 0) } })
            }
        }
        .task(id: "\(kind)/\(day)") {
            revealed = []
            words = (try? JSONDecoder().decode([Word].self, from: await api("words?kind=\(kind)&day=\(day)"))) ?? []
            current = jumpTo ?? words.first?.id
            jumpTo = nil
        }
        .onChange(of: "\(kind)/\(day)/\(current ?? 0)") { tts.stopSpeaking(at: .immediate) } // 카드·DAY 이동하면 읽던 음성 끊기
    }

    private var header: some View {
        VStack(spacing: 8) {
            HStack {
                Text("VOCA 1000").font(.headline)
                Spacer()
                Text("외운 것 \(known.count) / \(counts.values.reduce(0, +))").foregroundStyle(.secondary).font(.subheadline)
                Button("로그아웃") { guest = false; Task { try? await supabase.auth.signOut() } }
            }
            // 퀴즈 탭은 마지막으로 보던 단어/구동사/문장 탭의 DAY 로 출제
            Picker("탭", selection: Binding(get: { mode == "quiz" ? "quiz" : kind }, set: { tab in
                if tab == "quiz" { mode = "quiz"; return }
                mode = "study"
                if tab != kind { kind = tab; day = 1 }
            })) {
                ForEach(kinds, id: \.0) { Text($0.1).tag($0.0) }
                Text("퀴즈").tag("quiz")
            }
            .pickerStyle(.segmented)
            HStack {
                Picker("DAY", selection: $day) {
                    ForEach(1...days, id: \.self) { Text("DAY \($0)").tag($0) }
                }
                Spacer()
            }
            if mode == "study" {
                HStack {
                    Toggle("뜻 가리기", isOn: $hide)
                    Toggle("안 외운 것만", isOn: $onlyUnknown)
                    Toggle("틀린 것만", isOn: $onlyMissed)
                }
                .toggleStyle(.button)
                .font(.subheadline)
            }
            Divider()
        }
        .padding(.horizontal)
    }

    private func card(_ w: Word) -> some View {
        let covered = hide && !revealed.contains(w.id)
        let isKnown = known.contains(w.id)
        return VStack(spacing: 12) {
            VStack(spacing: 12) {
                Text(String(format: "%03d ", w.id)).font(.caption).foregroundStyle(.secondary)
                    + Text(w.word).font(.largeTitle.bold())
                    + Text(" \(w.pos)").font(.caption).italic().foregroundStyle(.secondary)
                    + Text(mistakes[w.id].map { " ✗\($0)" } ?? "").font(.subheadline).foregroundStyle(.red)
                Button { speak(w.word) } label: { Image(systemName: "speaker.wave.2.fill").font(.title2) }
                    .accessibilityLabel("발음 듣기")
                VStack(spacing: 8) {
                    Text(w.meaning)
                    HStack {
                        ForEach(w.synonyms, id: \.word) { s in
                            if let ref = s.ref {
                                Button("≈ \(s.word)") { jump(ref) }
                            } else {
                                Text("≈ \(s.word)")
                            }
                        }
                    }
                    ForEach(w.collocations, id: \.self) { c in
                        HStack {
                            Text(c).opacity(0.85)
                            Button { speak(c) } label: { Image(systemName: "speaker.wave.2") }
                                .accessibilityLabel("예문 듣기")
                        }
                    }
                }
                .font(.title3)
                .blur(radius: covered ? 6 : 0)
                .allowsHitTesting(!covered)
                .contentShape(Rectangle())
                .onTapGesture { if covered { revealed.insert(w.id) } }
            }
            .opacity(isKnown ? 0.5 : 1)
            Button { Task { await toggleKnown(w.id) } } label: {
                Image(systemName: isKnown ? "checkmark.square.fill" : "square").font(.largeTitle)
            }
            .accessibilityLabel("외움")
            .padding(.top)
        }
        .multilineTextAlignment(.center)
        .padding(24)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .overlay(RoundedRectangle(cornerRadius: 12).stroke(.gray.opacity(0.3)))
        .padding(.horizontal)
    }

    private var pager: some View {
        HStack(spacing: 16) {
            Button { day -= 1 } label: { Image(systemName: "chevron.left.2") }
                .disabled(day <= 1)
                .accessibilityLabel("이전 DAY")
            Button { go(-1) } label: { Image(systemName: "chevron.left") }
                .disabled(idx <= 0)
            Text("\(shown.isEmpty ? 0 : idx + 1) / \(shown.count)").monospacedDigit().frame(minWidth: 64)
            Button { go(1) } label: { Image(systemName: "chevron.right") }
                .disabled(idx >= shown.count - 1)
            Button { day += 1 } label: { Image(systemName: "chevron.right.2") }
                .disabled(day >= days)
                .accessibilityLabel("다음 DAY")
        }
        .buttonStyle(.bordered)
        .buttonBorderShape(.circle)
        .controlSize(.large)
        .padding(.vertical, 24)
    }

    private func go(_ d: Int) {
        let i = idx + d
        if shown.indices.contains(i) { withAnimation { current = shown[i].id } }
    }

    private func jump(_ id: Int) {
        if kind == "word" && dayOf(id) == day {
            withAnimation { current = id }
        } else {
            jumpTo = id
            kind = "word"
            day = dayOf(id)
        }
    }

    private func loadKnown() async {
        if let ids = try? JSONDecoder().decode([Int].self, from: await api("progress")) { known = Set(ids) }
    }

    private func loadMistakes() async {
        if let rows = try? JSONDecoder().decode([[Int]].self, from: await api("mistakes")) {
            mistakes = Dictionary(uniqueKeysWithValues: rows.map { ($0[0], $0[1]) })
        }
    }

    private func toggleKnown(_ id: Int) async {
        let has = known.contains(id)
        if has { known.remove(id) } else { known.insert(id) } // 낙관적 업데이트
        if (try? await api("progress/\(id)", has ? "DELETE" : "PUT")) == nil { await loadKnown() } // 실패하면 서버 상태로
    }

    // 퀴즈 결과: 틀리면 횟수 +1, 맞히면 틀린 목록에서 뺌
    private func record(_ id: Int, _ ok: Bool) async {
        mistakes[id] = ok ? nil : (mistakes[id] ?? 0) + 1
        if (try? await api("mistakes/\(id)", ok ? "DELETE" : "PUT")) == nil { await loadMistakes() }
    }
}

struct Question {
    let id: Int
    let kind: String
    let prompt: String
    let answer: String
    var choices: [String]
}

/// 문장에서 단어(+어미, abate → abated)를 빈칸으로. 빈칸 말고 남는 게 없으면 nil
func blank(_ sentence: String, _ word: String) -> String? {
    guard let re = try? NSRegularExpression(pattern: "\\b" + NSRegularExpression.escapedPattern(for: word) + "\\w*", options: .caseInsensitive),
          let m = re.firstMatch(in: sentence, range: NSRange(sentence.startIndex..., in: sentence)) else { return nil }
    let ns = sentence as NSString
    if ns.replacingCharacters(in: m.range, with: "").trimmingCharacters(in: .whitespaces).isEmpty { return nil }
    return ns.replacingCharacters(in: m.range, with: "_____")
}

// DAY의 20단어로 단어당 1문제, 유형은 랜덤. 오답 보기는 같은 DAY의 다른 단어에서 뽑음
func makeQuiz(_ words: [Word]) -> [Question] {
    func pick(_ answer: String, _ pool: [String], _ exclude: [String] = []) -> [String] {
        ([answer] + Set(pool).subtracting([answer] + exclude).shuffled().prefix(3)).shuffled()
    }
    return words.shuffled().map { w in
        let others = words.filter { $0.id != w.id }
        let sentence = w.collocations.shuffled().lazy.compactMap { blank($0, w.word) }.first
        let syn = w.synonyms.randomElement()?.word
        var types = ["meaning", "word"]
        if syn != nil { types.append("synonym") }
        if sentence != nil { types.append("sentence") }
        switch types.randomElement()! {
        case "meaning":
            return Question(id: w.id, kind: "알맞은 뜻 고르기", prompt: w.word, answer: w.meaning, choices: pick(w.meaning, others.map(\.meaning)))
        case "synonym":
            return Question(id: w.id, kind: "유의어 고르기", prompt: w.word, answer: syn!,
                            choices: pick(syn!, others.flatMap { [$0.word] + $0.synonyms.map(\.word) }, w.synonyms.map(\.word)))
        case "sentence":
            return Question(id: w.id, kind: "빈칸에 알맞은 단어", prompt: sentence!, answer: w.word, choices: pick(w.word, others.map(\.word)))
        default:
            return Question(id: w.id, kind: "알맞은 영어 단어 고르기", prompt: w.meaning, answer: w.word, choices: pick(w.word, others.map(\.word)))
        }
    }
}

struct QuizView: View {
    let words: [Word]
    let onAnswer: (Int, Bool) -> Void
    @State private var qs: [Question] = []
    @State private var retry = false // 틀린 문제만 다시 풀 때
    @State private var i = 0
    @State private var picked: String?
    @State private var wrong: [Question] = []

    private func start(_ next: [Question], retry r: Bool) {
        qs = next
        retry = r
        i = 0
        picked = nil
        wrong = []
    }

    var body: some View {
        VStack(spacing: 16) {
            if i >= qs.count {
                if !qs.isEmpty {
                    Text("\(qs.count - wrong.count) / \(qs.count)").font(.largeTitle.bold())
                    if !wrong.isEmpty {
                        Button("틀린 문제 다시 풀기 (\(wrong.count))") {
                            start(wrong.shuffled().map { var q = $0; q.choices.shuffle(); return q }, retry: true)
                        }
                    }
                    Button("새로 풀기") { start(makeQuiz(words), retry: false) }
                }
            } else {
                let q = qs[i]
                Text("\(retry ? "오답 · " : "")\(i + 1) / \(qs.count) · \(q.kind)").foregroundStyle(.secondary)
                Text(q.prompt).font(.largeTitle.bold()).multilineTextAlignment(.center)
                if q.prompt.range(of: "[가-힣]", options: .regularExpression) == nil {
                    // 빈칸은 쉬고 넘어감 (정답 안 알려줌)
                    Button { speak(q.prompt.replacingOccurrences(of: "_____", with: "...")) } label: {
                        Image(systemName: "speaker.wave.2.fill").font(.title2)
                    }
                    .accessibilityLabel("문제 듣기")
                }
                ForEach(q.choices, id: \.self) { c in
                    Button {
                        picked = c
                        onAnswer(q.id, c == q.answer)
                        if c != q.answer { wrong.append(q) }
                    } label: {
                        Text(c).frame(maxWidth: .infinity).padding(.vertical, 8)
                    }
                    .tint(picked == nil ? nil : c == q.answer ? .green : c == picked ? .red : .gray)
                }
                .allowsHitTesting(picked == nil)
                if picked != nil {
                    Button("다음") { tts.stopSpeaking(at: .immediate); picked = nil; i += 1 }.buttonStyle(.borderedProminent)
                }
            }
        }
        .buttonStyle(.bordered)
        .padding()
        .frame(maxWidth: 480, maxHeight: .infinity)
        .task(id: words.map(\.id)) { start(makeQuiz(words), retry: false) }
    }
}
