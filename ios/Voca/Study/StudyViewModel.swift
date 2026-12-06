import Foundation

private let defaults = UserDefaults.standard

@MainActor @Observable
final class StudyViewModel {
    var kind = defaults.string(forKey: "kind") ?? "word" { didSet { defaults.set(kind, forKey: "kind") } }
    var day = defaults.object(forKey: "day") as? Int ?? 1 { didSet { defaults.set(day, forKey: "day") } }
    var mode = defaults.string(forKey: "mode") ?? "study" { didSet { defaults.set(mode, forKey: "mode") } }
    var hide = defaults.bool(forKey: "hide") { didSet { defaults.set(hide, forKey: "hide") } }
    var onlyUnknown = defaults.bool(forKey: "onlyUnknown") { didSet { defaults.set(onlyUnknown, forKey: "onlyUnknown") } }
    var onlyMissed = defaults.bool(forKey: "onlyMissed") { didSet { defaults.set(onlyMissed, forKey: "onlyMissed") } }
    private(set) var counts: [String: Int] = [:]
    private(set) var words: [Word] = []
    private(set) var known: Set<Int> = []
    private(set) var mistakes: [Int: Int] = [:] // word id → 틀린 횟수
    private(set) var revealed: Set<Int> = []
    var current: Int? // 지금 보이는 카드 id (가로 스크롤 위치)
    private var jumpTo: Int?

    var shown: [Word] {
        words.filter { (!onlyUnknown || !known.contains($0.id)) && (!onlyMissed || mistakes[$0.id] != nil) }
    }
    var idx: Int { shown.firstIndex { $0.id == current } ?? 0 }
    var days: Int { max(1, ((counts[kind] ?? 0) + perDay - 1) / perDay) }

    // 퀴즈 탭은 마지막으로 보던 단어/구동사/문장 탭의 DAY 로 출제
    var tab: String {
        get { mode == "quiz" ? "quiz" : kind }
        set {
            if newValue == "quiz" { mode = "quiz"; return }
            mode = "study"
            if newValue != kind { kind = newValue; day = 1 }
        }
    }

    func loadUser() async {
        await loadKnown()
        await loadMistakes()
        if let rows = try? JSONSerialization.jsonObject(with: await api("kinds")) as? [[Any]] {
            counts = Dictionary(uniqueKeysWithValues: rows.compactMap { r in (r[0] as? String).map { ($0, r[1] as? Int ?? 0) } })
        }
    }

    func loadDay() async {
        revealed = []
        words = (try? JSONDecoder().decode([Word].self, from: await api("words?kind=\(kind)&day=\(day)"))) ?? []
        current = jumpTo ?? words.first?.id
        jumpTo = nil
    }

    func reveal(_ id: Int) { revealed.insert(id) }

    /// 필터·외움 체크로 보던 카드가 목록에서 빠지면 그다음 카드로 (번호와 보이는 카드가 어긋나지 않게)
    func keepCurrentShown() {
        guard let c = current, !shown.contains(where: { $0.id == c }) else { return }
        let ids = Set(shown.map(\.id))
        let from = words.firstIndex { $0.id == c } ?? 0
        current = words[from...].first { ids.contains($0.id) }?.id ?? shown.last?.id
    }

    func go(_ d: Int) {
        let i = idx + d
        if shown.indices.contains(i) { current = shown[i].id }
    }

    /// 유의어 점프: 같은 DAY 면 그 카드로, 아니면 그 DAY 를 불러온 뒤 그 카드로
    func jump(_ id: Int) {
        if kind == "word" && dayOf(id) == day {
            current = id
        } else {
            jumpTo = id
            kind = "word"
            day = dayOf(id)
        }
    }

    func toggleKnown(_ id: Int) async {
        let has = known.contains(id)
        if has { known.remove(id) } else { known.insert(id) } // 낙관적 업데이트
        if (try? await api("progress/\(id)", has ? "DELETE" : "PUT")) == nil { await loadKnown() } // 실패하면 서버 상태로
    }

    // 퀴즈 결과: 틀리면 횟수 +1, 맞히면 틀린 목록에서 뺌
    func record(_ id: Int, _ ok: Bool) async {
        mistakes[id] = ok ? nil : (mistakes[id] ?? 0) + 1
        if (try? await api("mistakes/\(id)", ok ? "DELETE" : "PUT")) == nil { await loadMistakes() }
    }

    private func loadKnown() async {
        if let ids = try? JSONDecoder().decode([Int].self, from: await api("progress")) { known = Set(ids) }
    }

    private func loadMistakes() async {
        if let rows = try? JSONDecoder().decode([[Int]].self, from: await api("mistakes")) {
            mistakes = Dictionary(uniqueKeysWithValues: rows.map { ($0[0], $0[1]) })
        }
    }
}
