import Foundation

struct TVApp: Identifiable, Hashable {
    let pkg: String
    let label: String
    var id: String { pkg }
}

struct FoundTV: Identifiable, Hashable {
    let name: String
    let host: String
    var id: String { host }
}

enum OakClient {
    static let port = 8765

    static func base(_ host: String) -> String {
        var clean = host.trimmingCharacters(in: .whitespacesAndNewlines)
        for prefix in ["http://", "https://"] where clean.hasPrefix(prefix) {
            clean.removeFirst(prefix.count)
        }
        while clean.hasSuffix("/") { clean.removeLast() }
        return "http://" + (clean.contains(":") ? clean : "\(clean):\(port)")
    }

    static func address(_ host: String, _ path: String, _ items: [URLQueryItem]) -> URL? {
        guard var parts = URLComponents(string: base(host) + path) else { return nil }
        if !items.isEmpty { parts.queryItems = items }
        return parts.url
    }

    static func options(code: String, apply: String, pkg: String?) -> [URLQueryItem] {
        var items = [
            URLQueryItem(name: "code", value: code.trimmingCharacters(in: .whitespaces)),
            URLQueryItem(name: "apply", value: apply),
        ]
        if let pkg, !pkg.isEmpty { items.append(URLQueryItem(name: "pkg", value: pkg)) }
        return items
    }

    static func message(from data: Data) -> String {
        guard let json = try? JSONSerialization.jsonObject(with: data) as? [String: Any] else {
            return "Unexpected answer from the TV"
        }
        if json["ok"] as? Bool == true {
            return json["result"] as? String ?? "Done"
        }
        return json["error"] as? String ?? "The TV refused it"
    }

    static func info(host: String) async -> String? {
        guard let url = address(host, "/info", []) else { return nil }
        var request = URLRequest(url: url)
        request.timeoutInterval = 5
        guard let (data, _) = try? await URLSession.shared.data(for: request),
              let json = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
              json["app"] as? String == "oak" else { return nil }
        return json["name"] as? String ?? "Oak"
    }

    static func apps(host: String, code: String) async -> [TVApp]? {
        guard let url = address(host, "/apps", options(code: code, apply: "none", pkg: nil)) else { return nil }
        guard let (data, _) = try? await URLSession.shared.data(from: url),
              let json = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
              let list = json["apps"] as? [[String: Any]] else { return nil }
        return list.compactMap { item in
            guard let pkg = item["pkg"] as? String, let label = item["label"] as? String else { return nil }
            return TVApp(pkg: pkg, label: label)
        }
    }

    static func upload(host: String, code: String, file: URL, name: String, apply: String, pkg: String?) async -> String {
        var items = options(code: code, apply: apply, pkg: pkg)
        items.append(URLQueryItem(name: "name", value: name))
        guard let url = address(host, "/upload", items) else { return "That TV address does not look right" }
        var request = URLRequest(url: url)
        request.httpMethod = "POST"
        request.timeoutInterval = 300
        request.setValue("application/octet-stream", forHTTPHeaderField: "Content-Type")
        guard let (data, _) = try? await URLSession.shared.upload(for: request, fromFile: file) else {
            return "Could not reach the TV"
        }
        return message(from: data)
    }

    static func fetch(host: String, code: String, link: String, apply: String, pkg: String?) async -> String {
        var items = options(code: code, apply: apply, pkg: pkg)
        items.append(URLQueryItem(name: "url", value: link))
        guard let url = address(host, "/fetch", items) else { return "That TV address does not look right" }
        var request = URLRequest(url: url)
        request.httpMethod = "POST"
        request.timeoutInterval = 300
        guard let (data, _) = try? await URLSession.shared.upload(for: request, from: Data()) else {
            return "Could not reach the TV"
        }
        return message(from: data)
    }

    static func download(link: String) async -> (file: URL, name: String)? {
        let text = link.trimmingCharacters(in: .whitespacesAndNewlines)
        let full = text.hasPrefix("http://") || text.hasPrefix("https://") ? text : "https://" + text
        guard let url = URL(string: full),
              let (temp, response) = try? await URLSession.shared.download(from: url),
              (response as? HTTPURLResponse)?.statusCode == 200 else { return nil }
        let suggested = response.suggestedFilename ?? url.lastPathComponent
        let name = suggested.isEmpty ? "download" : suggested
        let target = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString + "-" + name)
        guard (try? FileManager.default.moveItem(at: temp, to: target)) != nil else { return nil }
        return (target, name)
    }
}

final class TVFinder: NSObject, ObservableObject, NetServiceBrowserDelegate, NetServiceDelegate {
    @Published var found: [FoundTV] = []
    private let browser = NetServiceBrowser()
    private var pending: [NetService] = []

    func start() {
        browser.delegate = self
        browser.searchForServices(ofType: "_oak._tcp.", inDomain: "local.")
    }

    func netServiceBrowser(_ browser: NetServiceBrowser, didFind service: NetService, moreComing: Bool) {
        pending.append(service)
        service.delegate = self
        service.resolve(withTimeout: 5)
    }

    func netServiceDidResolveAddress(_ sender: NetService) {
        guard let host = ipv4(sender.addresses ?? []) else { return }
        let tv = FoundTV(name: sender.name, host: "\(host):\(sender.port)")
        DispatchQueue.main.async {
            if !self.found.contains(tv) { self.found.append(tv) }
        }
    }

    private func ipv4(_ addresses: [Data]) -> String? {
        for data in addresses {
            let text: String? = data.withUnsafeBytes { raw -> String? in
                guard let base = raw.baseAddress else { return nil }
                let generic = base.assumingMemoryBound(to: sockaddr.self)
                guard generic.pointee.sa_family == sa_family_t(AF_INET) else { return nil }
                var address = base.assumingMemoryBound(to: sockaddr_in.self).pointee.sin_addr
                var buffer = [CChar](repeating: 0, count: Int(INET_ADDRSTRLEN))
                guard inet_ntop(AF_INET, &address, &buffer, socklen_t(INET_ADDRSTRLEN)) != nil else { return nil }
                return String(cString: buffer)
            }
            if let text { return text }
        }
        return nil
    }
}
