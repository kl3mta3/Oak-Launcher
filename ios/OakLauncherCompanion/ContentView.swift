import PhotosUI
import SwiftUI
import UniformTypeIdentifiers
import WebKit

struct PickedMedia: Transferable {
    let url: URL
    let name: String

    static func keep(_ received: ReceivedTransferredFile) throws -> PickedMedia {
        let name = received.file.lastPathComponent
        let target = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString + "-" + name)
        try FileManager.default.copyItem(at: received.file, to: target)
        return PickedMedia(url: target, name: name)
    }

    static var transferRepresentation: some TransferRepresentation {
        FileRepresentation(importedContentType: .movie) { try keep($0) }
        FileRepresentation(importedContentType: .image) { try keep($0) }
    }
}

extension Color {
    static let oakGold = Color(red: 0.886, green: 0.804, blue: 0.471)
}

extension View {
    func glassRow() -> some View {
        listRowBackground(
            LinearGradient(
                colors: [Color(red: 0.75, green: 0.88, blue: 0.63).opacity(0.18), Color.white.opacity(0.05)],
                startPoint: .topLeading,
                endPoint: .bottomTrailing
            )
        )
    }
}

struct OakBackground: View {
    var body: some View {
        ZStack {
            LinearGradient(
                colors: [Color(red: 0.02, green: 0.09, blue: 0.055), Color(red: 0.04, green: 0.13, blue: 0.08), Color(red: 0.06, green: 0.17, blue: 0.10)],
                startPoint: .topLeading,
                endPoint: .bottomTrailing
            )
            RadialGradient(
                colors: [Color(red: 0.59, green: 0.59, blue: 0.20).opacity(0.6), Color.clear],
                center: .topTrailing,
                startRadius: 0,
                endRadius: 420
            )
        }
        .ignoresSafeArea()
    }
}

struct GlassButtonStyle: ButtonStyle {
    var primary: Bool = true

    func makeBody(configuration: Configuration) -> some View {
        let shape = RoundedRectangle(cornerRadius: 15, style: .continuous)
        let fill: [Color] = primary
            ? [Color(red: 0.95, green: 0.88, blue: 0.58), Color(red: 0.85, green: 0.73, blue: 0.35), Color(red: 0.66, green: 0.53, blue: 0.19)]
            : [Color(red: 0.49, green: 0.62, blue: 0.42), Color(red: 0.25, green: 0.42, blue: 0.29), Color(red: 0.12, green: 0.27, blue: 0.19)]
        return configuration.label
            .font(.headline)
            .foregroundStyle(primary ? Color(red: 0.12, green: 0.11, blue: 0.02) : Color.white)
            .frame(maxWidth: .infinity)
            .padding(.vertical, 13)
            .padding(.horizontal, 14)
            .background(LinearGradient(colors: fill, startPoint: .top, endPoint: .bottom))
            .overlay(
                LinearGradient(colors: [Color.white.opacity(0.45), Color.white.opacity(0.0)], startPoint: .top, endPoint: .center)
            )
            .clipShape(shape)
            .overlay(shape.stroke(primary ? Color(red: 0.96, green: 0.91, blue: 0.68) : Color.white.opacity(0.35), lineWidth: 1))
            .shadow(color: .black.opacity(0.45), radius: configuration.isPressed ? 2 : 8, y: configuration.isPressed ? 1 : 5)
            .offset(y: configuration.isPressed ? 2 : 0)
    }
}

struct PanelView: UIViewRepresentable {
    let url: URL

    func makeUIView(context: Context) -> WKWebView {
        let view = WKWebView()
        view.isOpaque = false
        view.backgroundColor = UIColor(red: 0.08, green: 0.07, blue: 0.06, alpha: 1)
        view.load(URLRequest(url: url))
        return view
    }

    func updateUIView(_ view: WKWebView, context: Context) {}
}

struct ConnectionNote {
    let host: String
    let text: String
    let good: Bool
}

struct ContentView: View {
    @AppStorage("host") private var host = ""
    @AppStorage("code") private var code = ""
    @StateObject private var finder = TVFinder()
    @State private var apply = "none"
    @State private var apps: [TVApp] = []
    @State private var chosenApp: TVApp?
    @State private var link = ""
    @State private var busy = false
    @State private var log: [String] = []
    @State private var photos: [PhotosPickerItem] = []
    @State private var showFiles = false
    @State private var showPanel = false
    @State private var note: ConnectionNote?
    @State private var checking = false
    @State private var tv: TVState?
    @State private var setupText: String?
    @State private var settingUp = false

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    HStack(spacing: 14) {
                        Image("OakIcon")
                            .resizable()
                            .frame(width: 64, height: 64)
                            .clipShape(RoundedRectangle(cornerRadius: 16))
                            .overlay(RoundedRectangle(cornerRadius: 16).stroke(Color.oakGold.opacity(0.55), lineWidth: 1))
                            .shadow(color: .black.opacity(0.5), radius: 8, y: 5)
                        Text("Works on your home network only")
                            .font(.subheadline)
                            .foregroundStyle(.secondary)
                    }
                    Text("Easiest: on the TV open Oak settings, Pair a phone, and scan the QR code with the Camera app. The phone and TV must be on the same home network.")
                        .font(.footnote)
                        .foregroundStyle(.secondary)
                }
                .glassRow()
                Section("Your TV") {
                    ForEach(finder.found) { tv in
                        Button {
                            host = tv.host
                        } label: {
                            HStack {
                                Text(tv.name)
                                Spacer()
                                Text(tv.host).foregroundStyle(.secondary)
                                if tv.host == host { Image(systemName: "checkmark") }
                            }
                        }
                    }
                    TextField("TV address, for example 192.168.1.50", text: $host)
                        .textInputAutocapitalization(.never)
                        .autocorrectionDisabled()
                        .keyboardType(.URL)
                    TextField("Code from Oak settings, Phone link", text: $code)
                        .keyboardType(.numberPad)
                    Button("Check connection") { checkConnection() }
                        .disabled(checking)
                    if checking {
                        HStack(spacing: 10) {
                            ProgressView()
                            Text("Checking").font(.subheadline)
                        }
                    } else if let note, note.host == host {
                        HStack(spacing: 10) {
                            Image(systemName: note.good ? "checkmark.circle.fill" : "exclamationmark.triangle.fill")
                                .accessibilityHidden(true)
                            Text(note.text).font(.subheadline)
                        }
                        .foregroundStyle(note.good ? Color.oakGold : Color.orange)
                    }
                }
                .glassRow()

                if let tv { setupSection(tv) }

                Section("What Oak should do with it") {
                    Picker("Action", selection: $apply) {
                        Text("Just save").tag("none")
                        Text("Wallpaper").tag("wallpaper")
                        Text("Card art").tag("card")
                    }
                    .pickerStyle(.segmented)
                    if apply == "card" {
                        Picker("App", selection: $chosenApp) {
                            Text("Choose an app").tag(TVApp?.none)
                            ForEach(apps) { app in
                                Text(app.label).tag(TVApp?.some(app))
                            }
                        }
                    }
                }
                .glassRow()

                Section("Customize the TV") {
                    Button("Open the editor") {
                        if ready() { showPanel = true }
                    }
                    .buttonStyle(GlassButtonStyle(primary: true))
                }
                .glassRow()

                Section("Files") {
                    PhotosPicker("Pick photos and videos", selection: $photos, matching: .any(of: [.images, .videos]))
                    Button("Pick other files") { showFiles = true }
                }
                .glassRow()
                .disabled(busy)

                Section("Web link") {
                    TextField("https://", text: $link)
                        .textInputAutocapitalization(.never)
                        .autocorrectionDisabled()
                        .keyboardType(.URL)
                    Button("Download here, then send to TV") { sendLink(viaPhone: true) }
                        .buttonStyle(GlassButtonStyle(primary: true))
                    Button("Let the TV download it") { sendLink(viaPhone: false) }
                }
                .glassRow()
                .disabled(busy)

                if busy || !log.isEmpty {
                    Section("Activity") {
                        if busy { ProgressView() }
                        ForEach(Array(log.enumerated()), id: \.offset) { _, line in
                            Text(line).font(.footnote)
                        }
                    }
                .glassRow()
                }

                if let policy = URL(string: "https://oaklauncher.app/privacy.html") {
                    Section {
                        Link("Privacy policy", destination: policy)
                    }
                    .glassRow()
                }
            }
            .navigationTitle("Oak Launcher Companion")
            .scrollContentBackground(.hidden)
            .background(OakBackground())
            .buttonStyle(GlassButtonStyle(primary: false))
            .tint(Color.oakGold)
        }
        .sheet(isPresented: $showPanel) {
            if let page = OakClient.address(host, "/", [URLQueryItem(name: "code", value: code)]) {
                PanelView(url: page)
            }
        }
        .onAppear { finder.start() }
        .task(id: "\(host) \(code) \(note?.text ?? "")") { await readTV() }
        .onOpenURL { url in
            guard url.scheme == "oaklaunchercompanion",
                  let items = URLComponents(url: url, resolvingAgainstBaseURL: false)?.queryItems,
                  let scannedHost = items.first(where: { $0.name == "host" })?.value,
                  !scannedHost.isEmpty else { return }
            host = scannedHost
            if let scannedCode = items.first(where: { $0.name == "code" })?.value, !scannedCode.isEmpty {
                code = scannedCode
            }
            note = ConnectionNote(host: scannedHost, text: "Paired with the TV at \(scannedHost)", good: true)
        }
        .onChange(of: apply) { value in
            if value == "card" && apps.isEmpty {
                Task {
                    if let list = await OakClient.apps(host: host, code: code) {
                        apps = list
                    } else {
                        say("Could not read the app list. Check the address and code.")
                    }
                }
            }
        }
        .onChange(of: photos) { items in
            guard !items.isEmpty else { return }
            photos = []
            Task { await sendPhotos(items) }
        }
        .fileImporter(isPresented: $showFiles, allowedContentTypes: [.item], allowsMultipleSelection: true) { result in
            if case .success(let urls) = result {
                Task { await sendFiles(urls) }
            }
        }
    }

    private func setupSection(_ state: TVState) -> some View {
        Section("TV setup") {
            Text("Needs ADB debugging turned on in the TV's Developer options. The TV then asks you to allow this phone.")
                .font(.footnote)
                .foregroundStyle(.secondary)
            if state.homeReady && state.homeOn {
                Text("The Home button is set up.").font(.footnote).foregroundStyle(.secondary)
            } else {
                Button("Set up the Home button") { setUpTV(airplay: nil) }
            }
            if state.airplay {
                Toggle("Open AirPlay when a phone connects", isOn: Binding(
                    get: { state.airplayOpens },
                    set: { setUpTV(airplay: $0) }
                ))
            }
            if let setupText {
                Text(setupText).font(.subheadline).foregroundStyle(Color.oakGold)
            }
        }
        .glassRow()
        .disabled(settingUp)
    }

    private func readTV() async {
        guard !host.trimmingCharacters(in: .whitespaces).isEmpty, code.count == 4 else {
            tv = nil
            return
        }
        let state = await TVSetup.state(host: host, code: code)
        if !Task.isCancelled { tv = state }
    }

    private func setUpTV(airplay: Bool?) {
        guard !settingUp else { return }
        settingUp = true
        Task {
            let result = await TVSetup.run(host: host, code: code, airplay: airplay) { step in
                await MainActor.run { setupText = step }
            }
            await readTV()
            setupText = result
            settingUp = false
        }
    }

    private func checkConnection() {
        UIApplication.shared.sendAction(#selector(UIResponder.resignFirstResponder), to: nil, from: nil, for: nil)
        let asked = host
        checking = true
        Task {
            if let name = await OakClient.info(host: asked) {
                note = ConnectionNote(host: asked, text: "Connected to Oak on \(name)", good: true)
            } else {
                note = ConnectionNote(host: asked, text: "No answer from the TV. Check the address, that this phone is on the same Wi-Fi, and that Oak Launcher Companion is turned on in Settings, Privacy & Security, Local Network.", good: false)
            }
            checking = false
        }
    }

    private func say(_ text: String) {
        log.insert(text, at: 0)
    }

    private func ready() -> Bool {
        if host.trimmingCharacters(in: .whitespaces).isEmpty || code.isEmpty {
            say("Enter the TV address and the code first")
            return false
        }
        if apply == "card" && chosenApp == nil {
            say("Choose which app's card to change")
            return false
        }
        return true
    }

    private func send(file: URL, name: String) async {
        let result = await OakClient.upload(
            host: host, code: code, file: file, name: name, apply: apply, pkg: chosenApp?.pkg
        )
        say("\(name): \(result)")
    }

    private func sendPhotos(_ items: [PhotosPickerItem]) async {
        guard ready() else { return }
        busy = true
        for item in items {
            if let picked = try? await item.loadTransferable(type: PickedMedia.self) {
                await send(file: picked.url, name: picked.name)
                try? FileManager.default.removeItem(at: picked.url)
            } else {
                say("Could not read one of the items")
            }
        }
        busy = false
    }

    private func sendFiles(_ urls: [URL]) async {
        guard ready() else { return }
        busy = true
        for url in urls {
            let scoped = url.startAccessingSecurityScopedResource()
            await send(file: url, name: url.lastPathComponent)
            if scoped { url.stopAccessingSecurityScopedResource() }
        }
        busy = false
    }

    private func sendLink(viaPhone: Bool) {
        let text = link.trimmingCharacters(in: .whitespacesAndNewlines)
        if text.isEmpty {
            say("Paste a link first")
            return
        }
        guard ready() else { return }
        busy = true
        Task {
            if viaPhone {
                if let downloaded = await OakClient.download(link: text) {
                    await send(file: downloaded.file, name: downloaded.name)
                    try? FileManager.default.removeItem(at: downloaded.file)
                } else {
                    say("This phone could not download that link")
                }
            } else {
                let result = await OakClient.fetch(
                    host: host, code: code, link: text, apply: apply, pkg: chosenApp?.pkg
                )
                say("Link: \(result)")
            }
            busy = false
        }
    }
}
