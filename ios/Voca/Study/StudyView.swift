import SwiftUI

struct StudyView: View {
    let onLogout: () -> Void
    @State private var vm = StudyViewModel()

    var body: some View {
        VStack(spacing: 0) {
            header
            if vm.mode == "quiz" {
                QuizView(words: vm.words) { id, ok in Task { await vm.record(id, ok) } }
            } else if vm.words.isEmpty {
                Text("아직 데이터가 없어요").foregroundStyle(.secondary).frame(maxHeight: .infinity)
            } else {
                ScrollView(.horizontal) {
                    LazyHStack(spacing: 0) {
                        ForEach(vm.shown) { w in
                            WordCard(
                                word: w, covered: vm.hide && !vm.revealed.contains(w.id), isKnown: vm.known.contains(w.id),
                                missed: vm.mistakes[w.id],
                                onReveal: { vm.reveal(w.id) },
                                onJump: { id in withAnimation { vm.jump(id) } },
                                onToggle: { Task { await vm.toggleKnown(w.id) } })
                                .containerRelativeFrame(.horizontal)
                                .scrollTransition { c, phase in
                                    c.scaleEffect(phase.isIdentity ? 1 : 0.88).opacity(phase.isIdentity ? 1 : 0.3)
                                }
                        }
                    }
                    .scrollTargetLayout()
                }
                .scrollTargetBehavior(.paging)
                .scrollPosition(id: $vm.current)
                .scrollIndicators(.hidden)
                .padding(.top)
            }
            if vm.mode == "study" { pager }
        }
        .task { await vm.loadUser() }
        .task(id: "\(vm.kind)/\(vm.day)") { await vm.loadDay() }
        .onChange(of: vm.shown.map(\.id)) { vm.keepCurrentShown() }
        .onChange(of: "\(vm.kind)/\(vm.day)/\(vm.current ?? 0)") { tts.stopSpeaking(at: .immediate) } // 카드·DAY 이동하면 읽던 음성 끊기
    }

    private var header: some View {
        VStack(spacing: 8) {
            HStack {
                Text("VOCA 1000").font(.headline)
                Spacer()
                Text("외운 것 \(vm.known.count) / \(vm.counts.values.reduce(0, +))").foregroundStyle(.secondary).font(.subheadline)
                Button("로그아웃", action: onLogout)
            }
            Picker("탭", selection: $vm.tab) {
                ForEach(kinds, id: \.0) { Text($0.1).tag($0.0) }
                Text("퀴즈").tag("quiz")
            }
            .pickerStyle(.segmented)
            HStack {
                Picker("DAY", selection: $vm.day) {
                    ForEach(1...vm.days, id: \.self) { Text("DAY \($0)").tag($0) }
                }
                Spacer()
            }
            if vm.mode == "study" {
                HStack {
                    Toggle("뜻 가리기", isOn: $vm.hide)
                    Toggle("안 외운 것만", isOn: $vm.onlyUnknown)
                    Toggle("틀린 것만", isOn: $vm.onlyMissed)
                }
                .toggleStyle(.button)
                .font(.subheadline)
            }
            Divider()
        }
        .padding(.horizontal)
    }

    private var pager: some View {
        HStack(spacing: 16) {
            Button { vm.day -= 1 } label: { Image(systemName: "chevron.left.2") }
                .disabled(vm.day <= 1)
                .accessibilityLabel("이전 DAY")
            Button { withAnimation { vm.go(-1) } } label: { Image(systemName: "chevron.left") }
                .disabled(vm.idx <= 0)
            Text("\(vm.shown.isEmpty ? 0 : vm.idx + 1) / \(vm.shown.count)").monospacedDigit().frame(minWidth: 64)
            Button { withAnimation { vm.go(1) } } label: { Image(systemName: "chevron.right") }
                .disabled(vm.idx >= vm.shown.count - 1)
            Button { vm.day += 1 } label: { Image(systemName: "chevron.right.2") }
                .disabled(vm.day >= vm.days)
                .accessibilityLabel("다음 DAY")
        }
        .buttonStyle(.bordered)
        .buttonBorderShape(.circle)
        .controlSize(.large)
        .padding(.vertical, 24)
    }
}
