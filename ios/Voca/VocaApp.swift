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

let days = 50
func dayOf(_ id: Int) -> Int { (id + 19) / 20 }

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
    @AppStorage("day") private var day = 1
    @AppStorage("hide") private var hide = false
    @AppStorage("onlyUnknown") private var onlyUnknown = false
    @AppStorage("guest") private var guest = false
    @State private var words: [Word] = []
    @State private var known: Set<Int> = []
    @State private var revealed: Set<Int> = []
    @State private var current: Int?
    @State private var jumpTo: Int?

    private var shown: [Word] { onlyUnknown ? words.filter { !known.contains($0.id) } : words }
    private var idx: Int { shown.firstIndex { $0.id == current } ?? 0 }

    var body: some View {
        VStack(spacing: 0) {
            header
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
            pager
        }
        .task { await loadKnown() }
        .task(id: day) {
            revealed = []
            words = (try? JSONDecoder().decode([Word].self, from: await api("words?day=\(day)"))) ?? []
            current = jumpTo ?? words.first?.id
            jumpTo = nil
        }
    }

    private var header: some View {
        VStack(spacing: 8) {
            HStack {
                Text("VOCA 1000").font(.headline)
                Picker("DAY", selection: $day) {
                    ForEach(1...days, id: \.self) { Text("DAY \($0)").tag($0) }
                }
                Spacer()
                Button("로그아웃") { guest = false; Task { try? await supabase.auth.signOut() } }
            }
            HStack {
                Toggle("뜻 가리기", isOn: $hide).toggleStyle(.button)
                Toggle("안 외운 것만", isOn: $onlyUnknown).toggleStyle(.button)
                Spacer()
                Text("외운 단어 \(known.count) / 1000").foregroundStyle(.secondary)
            }
            .font(.subheadline)
            Divider()
        }
        .padding(.horizontal)
    }

    private func card(_ w: Word) -> some View {
        let covered = hide && !revealed.contains(w.id)
        let isKnown = known.contains(w.id)
        return VStack(spacing: 12) {
            Text(String(format: "%03d ", w.id)).font(.caption).foregroundStyle(.secondary)
                + Text(w.word).font(.largeTitle.bold())
                + Text(" \(w.pos)").font(.caption).italic().foregroundStyle(.secondary)
            VStack(spacing: 8) {
                Text(w.meaning).font(.title3)
                HStack {
                    ForEach(w.synonyms, id: \.word) { s in
                        if let ref = s.ref {
                            Button("≈ \(s.word)") { jump(ref) }
                        } else {
                            Text("≈ \(s.word)")
                        }
                    }
                }
                .font(.subheadline)
                ForEach(w.collocations, id: \.self) { Text($0).font(.subheadline).opacity(0.85) }
            }
            .blur(radius: covered ? 6 : 0)
            .allowsHitTesting(!covered)
            .contentShape(Rectangle())
            .onTapGesture { if covered { revealed.insert(w.id) } }
        }
        .opacity(isKnown ? 0.5 : 1)
        .multilineTextAlignment(.center)
        .padding(24)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .overlay(RoundedRectangle(cornerRadius: 12).stroke(.gray.opacity(0.3)))
        .overlay(alignment: .topLeading) {
            Button { Task { await toggleKnown(w.id) } } label: {
                Image(systemName: isKnown ? "checkmark.square.fill" : "square").font(.title2)
            }
            .accessibilityLabel("외움")
            .padding()
        }
        .padding(.horizontal)
    }

    private var pager: some View {
        HStack(spacing: 32) {
            Button { go(-1) } label: { Image(systemName: "chevron.left") }
                .disabled(idx <= 0)
            Text("\(shown.isEmpty ? 0 : idx + 1) / \(shown.count)").monospacedDigit()
            Button { go(1) } label: { Image(systemName: "chevron.right") }
                .disabled(idx >= shown.count - 1)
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
        if dayOf(id) == day { withAnimation { current = id } } else { jumpTo = id; day = dayOf(id) }
    }

    private func loadKnown() async {
        if let ids = try? JSONDecoder().decode([Int].self, from: await api("progress")) { known = Set(ids) }
    }

    private func toggleKnown(_ id: Int) async {
        let has = known.contains(id)
        if has { known.remove(id) } else { known.insert(id) } // 낙관적 업데이트
        if (try? await api("progress/\(id)", has ? "DELETE" : "PUT")) == nil { await loadKnown() } // 실패하면 서버 상태로
    }
}
