import SwiftUI

struct WordCard: View {
    let word: Word
    let covered: Bool
    let isKnown: Bool
    let missed: Int?
    let onReveal: () -> Void
    let onJump: (Int) -> Void
    let onToggle: () -> Void

    var body: some View {
        let w = word
        VStack(spacing: 12) {
            VStack(spacing: 12) {
                Text(String(format: "%03d ", w.id)).font(.caption).foregroundStyle(.secondary)
                    + Text(w.word).font(.largeTitle.bold())
                    + Text(" \(w.pos)").font(.caption).italic().foregroundStyle(.secondary)
                    + Text(missed.map { " ✗\($0)" } ?? "").font(.subheadline).foregroundStyle(.red)
                Button { speak(w.word) } label: { Image(systemName: "speaker.wave.2.fill").font(.title2) }
                    .accessibilityLabel("발음 듣기")
                VStack(spacing: 8) {
                    Text(w.meaning)
                    HStack {
                        ForEach(w.synonyms, id: \.word) { s in
                            if let ref = s.ref {
                                Button("≈ \(s.word)") { onJump(ref) }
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
                .onTapGesture { if covered { onReveal() } }
            }
            .opacity(isKnown ? 0.5 : 1)
            Button(action: onToggle) {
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
}
