import SwiftUI

struct QuizView: View {
    let words: [Word]
    let onAnswer: (Int, Bool) -> Void
    @State private var vm = QuizViewModel()

    var body: some View {
        VStack(spacing: 16) {
            if let q = vm.question {
                Text("\(vm.retry ? "오답 · " : "")\(vm.i + 1) / \(vm.qs.count) · \(q.kind)").foregroundStyle(.secondary)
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
                        if let ok = vm.pick(c) { onAnswer(q.id, ok) }
                    } label: {
                        Text(c).frame(maxWidth: .infinity).padding(.vertical, 8)
                    }
                    .tint(vm.picked == nil ? nil : c == q.answer ? .green : c == vm.picked ? .red : .gray)
                }
                .allowsHitTesting(vm.picked == nil)
                if vm.picked != nil {
                    Button("다음") { tts.stopSpeaking(at: .immediate); vm.next() }.buttonStyle(.borderedProminent)
                }
            } else if !vm.qs.isEmpty {
                Text("\(vm.qs.count - vm.wrong.count) / \(vm.qs.count)").font(.largeTitle.bold())
                if !vm.wrong.isEmpty {
                    Button("틀린 문제 다시 풀기 (\(vm.wrong.count))") { vm.retryWrong() }
                }
                Button("새로 풀기") { vm.restart() }
            }
        }
        .buttonStyle(.bordered)
        .padding()
        .frame(maxWidth: 480, maxHeight: .infinity)
        .task(id: words.map(\.id)) { vm.load(words) }
    }
}
