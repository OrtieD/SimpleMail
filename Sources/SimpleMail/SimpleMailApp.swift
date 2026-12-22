import SwiftUI
import AppKit

@main
struct SimpleMailApp: App {
    @NSApplicationDelegateAdaptor(AppDelegate.self) var appDelegate
    @StateObject private var store = MailStore()
    @StateObject private var calendar = CalendarService()

    var body: some Scene {
        WindowGroup("SimpleMail") {
            ContentView()
                .environmentObject(store)
                .environmentObject(calendar)
                .frame(minWidth: 1000, minHeight: 600)
        }
        .commands {
            CommandGroup(after: .toolbar) {
                Picker("Zeilen je E-Mail", selection: $store.listLines) {
                    Text("1 Zeile (kompakt)").tag(1)
                    Text("2 Zeilen").tag(2)
                    Text("3 Zeilen (mit Textvorschau)").tag(3)
                }
                Picker("Sortierung nach Datum", selection: $store.sortAscending) {
                    Text("Neueste oben (absteigend)").tag(false)
                    Text("Älteste oben (aufsteigend)").tag(true)
                }
            }
            CommandGroup(replacing: .printItem) { }
            CommandGroup(replacing: .newItem) {
                Button("Neue E-Mail") { store.composeDraft = store.newDraft() }
                    .keyboardShortcut("n")
                    .disabled(store.accounts.isEmpty)
                // 2.49: speichert die gerade verfasste E-Mail im Ordner „Entwürfe“
                Button("Als Entwurf speichern") {
                    NotificationCenter.default.post(name: .simpleMailSaveDraft, object: nil)
                }
                .keyboardShortcut("s")
                .disabled(store.composeDraft == nil)
                Button("Neuer Termin / Online-Meeting …") { calendar.newMeetingOpen = true }
                    .keyboardShortcut("m", modifiers: [.command, .shift])
                Button("E-Mails abrufen") { Task { await store.refresh() } }
                    .keyboardShortcut("n", modifiers: [.command, .shift])
                Divider()
                Button("Drucken …") {
                    if let m = store.selectedMessage { MailPrinter.print(m, store: store) }
                }
                .keyboardShortcut("p")
                .disabled(store.selectedMessage == nil || store.selection.count > 1)
                // 2.51: gesendete/eigene Mail erneut senden
                Button("Erneut senden") {
                    if let m = store.selectedMessage { Task { await store.resendMessage(m) } }
                }
                .keyboardShortcut("d", modifiers: [.command, .shift])
                .disabled(store.selectedMessage == nil || store.selection.count > 1 || store.composeDraft != nil)
            }
            CommandGroup(replacing: .textEditing) {
                // ersetzt „Suchen“ des Textsystems, damit ⌘F immer die Mailsuche öffnet
                Button("E-Mails suchen") { MailSearch.focus(store: store) }
                    .keyboardShortcut("f")
            }
        }

        WindowGroup("E-Mail", for: MailMessage.self) { $message in
            MessageWindowView(message: message)
                .environmentObject(store)
                .environmentObject(calendar)
        }
        .defaultSize(width: 780, height: 820)

        Settings {
            SettingsView()
                .environmentObject(store)
        }
    }
}

final class AppDelegate: NSObject, NSApplicationDelegate {
    // 2.55: Links (mailto:, simplemail:) selbst annehmen – sonst öffnet SwiftUI dafür ein weiteres Hauptfenster
    func applicationWillFinishLaunching(_ notification: Notification) {
        registerURLHandler()
    }

    /// 2.56: SwiftUI setzt beim Start seinen eigenen URL-Handler und überschreibt unseren –
    /// daher nach dem Start nochmals registrieren (sonst neues Hauptfenster statt Verfassen-Fenster).
    private func registerURLHandler() {
        NSAppleEventManager.shared().setEventHandler(self, andSelector: #selector(handleURLEvent(_:withReply:)),
                                                     forEventClass: AEEventClass(kInternetEventClass), andEventID: AEEventID(kAEGetURL))
    }

    @objc func handleURLEvent(_ event: NSAppleEventDescriptor, withReply reply: NSAppleEventDescriptor) {
        guard let s = event.paramDescriptor(forKeyword: AEKeyword(keyDirectObject))?.stringValue,
              s.count < 12000, let url = URL(string: s) else { return }
        let scheme = (url.scheme ?? "").lowercased()
        guard scheme == "mailto" || scheme == WebShare.scheme else { return }
        ExternalURLs.receive([url])
    }

    func applicationDidFinishLaunching(_ notification: Notification) {
        // Nötig, wenn per `swift run` ohne .app-Bundle gestartet wird
        NSApp.setActivationPolicy(.regular)
        NSApp.activate(ignoringOtherApps: true)
        registerURLHandler()
        DispatchQueue.main.async { self.registerURLHandler() }
    }

    func applicationShouldTerminateAfterLastWindowClosed(_ sender: NSApplication) -> Bool { true }
}
