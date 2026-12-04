import Testing
@testable import Makarra

/// Guideline 5.1.1(v): the delete dialog says what goes, what stays, and how the login goes too.
@Suite("Account deletion text")
struct AccountDeletionTextTests {
    @Test func confirmationNamesTheLoginAndHowToDeleteIt() {
        let text = AccountDeletionText.confirmation
        #expect(text.contains("Makarra-Konto"))
        #expect(text.contains("Apple Health"))
        #expect(text.contains("stammkneipe.dev-Login"))
        #expect(text.contains("support@stammkneipe.dev"))
        #expect(!text.contains("!"))
    }

    @Test func noteLinksTheAccountSettings() {
        let note = AccountDeletionText.loginAccountNote
        #expect(note.contains("auth.stammkneipe.dev/settings"))
        #expect(note.contains("support@stammkneipe.dev"))
        #expect(!note.contains("!"))
    }
}
