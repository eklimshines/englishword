import Foundation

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

@MainActor @Observable
final class QuizViewModel {
    private var words: [Word] = []
    private(set) var qs: [Question] = []
    private(set) var retry = false // 틀린 문제만 다시 풀 때
    private(set) var i = 0
    private(set) var picked: String?
    private(set) var wrong: [Question] = []

    var question: Question? { qs.indices.contains(i) ? qs[i] : nil }

    func load(_ words: [Word]) {
        self.words = words
        restart()
    }

    func restart() { start(makeQuiz(words), retry: false) }
    func retryWrong() { start(wrong.shuffled().map { var q = $0; q.choices.shuffle(); return q }, retry: true) }

    private func start(_ next: [Question], retry r: Bool) {
        qs = next
        retry = r
        i = 0
        picked = nil
        wrong = []
    }

    /// 보기 고르기. 이미 골랐으면 nil, 아니면 정답 여부
    func pick(_ choice: String) -> Bool? {
        guard let q = question, picked == nil else { return nil }
        picked = choice
        let ok = choice == q.answer
        if !ok { wrong.append(q) }
        return ok
    }

    func next() {
        picked = nil
        i += 1
    }
}
