import AVFoundation
import Supabase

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
