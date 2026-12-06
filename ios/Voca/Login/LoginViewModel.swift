import Foundation

@MainActor @Observable
final class LoginViewModel {
    var email = ""
    private(set) var sent = false
    private(set) var error = ""

    func sendLink() async {
        do {
            try await supabase.auth.signInWithOTP(email: email, redirectTo: Config.redirect)
            sent = true
        } catch { self.error = error.localizedDescription }
    }
}
