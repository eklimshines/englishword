import Supabase
import SwiftUI

/// 로그인 상태로 어느 화면을 보일지 정함
@MainActor @Observable
final class AppViewModel {
    var session: Session?
    var loaded = false
    var guest = UserDefaults.standard.bool(forKey: "guest") { didSet { UserDefaults.standard.set(guest, forKey: "guest") } }

    func watchAuth() async {
        for await (_, s) in supabase.auth.authStateChanges {
            session = s?.isExpired == false ? s : nil
            loaded = true
        }
    }

    func logout() {
        guest = false
        Task { try? await supabase.auth.signOut() }
    }
}

@main
struct VocaApp: App {
    @State private var vm = AppViewModel()

    var body: some Scene {
        WindowGroup {
            Group {
                if vm.session != nil || vm.guest {
                    StudyView(onLogout: vm.logout)
                } else if vm.loaded {
                    LoginView(onGuest: { vm.guest = true })
                }
            }
            .task { await vm.watchAuth() }
            .onOpenURL { supabase.auth.handle($0) }
        }
    }
}
