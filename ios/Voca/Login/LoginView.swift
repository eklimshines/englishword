import SwiftUI

struct LoginView: View {
    let onGuest: () -> Void
    @State private var vm = LoginViewModel()

    var body: some View {
        VStack(spacing: 12) {
            Text("VOCA 1000").font(.largeTitle.bold())
            if vm.sent {
                Text("메일함에서 로그인 링크를 눌러주세요.")
            } else {
                TextField("email@example.com", text: $vm.email)
                    .textContentType(.emailAddress)
                    .keyboardType(.emailAddress)
                    .textInputAutocapitalization(.never)
                    .autocorrectionDisabled()
                    .textFieldStyle(.roundedBorder)
                Button("로그인 링크 받기") { Task { await vm.sendLink() } }
                    .buttonStyle(.borderedProminent)
                    .disabled(vm.email.isEmpty)
                if !vm.error.isEmpty { Text(vm.error).foregroundStyle(.red) }
            }
            #if DEBUG
            Button("로그인 없이 보기 (DEBUG)", action: onGuest).font(.footnote)
            #endif
        }
        .padding()
        .frame(maxWidth: 320)
    }
}
