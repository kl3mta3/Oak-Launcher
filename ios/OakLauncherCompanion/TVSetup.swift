import Foundation
import Network
import Security

enum SetupError: Error {
    case noAnswer
    case notAllowed
    case nobodyAnswered
    case broken
}

private struct DebugPacket {
    let command: UInt32
    let arg0: UInt32
    let arg1: UInt32
    let data: Data
}

private final class DebugLink {
    private static let cnxn: UInt32 = 0x4e58_4e43
    private static let auth: UInt32 = 0x4854_5541
    private static let open: UInt32 = 0x4e45_504f
    private static let okay: UInt32 = 0x5941_4b4f
    private static let clse: UInt32 = 0x4553_4c43
    private static let wrte: UInt32 = 0x4552_5457

    private let connection: NWConnection
    private let queue = DispatchQueue(label: "oak.setup")
    private var nextId: UInt32 = 1
    private var timedOut = false

    init(address: String) {
        connection = NWConnection(host: NWEndpoint.Host(address), port: 5555, using: .tcp)
    }

    func close() {
        connection.cancel()
    }

    private func limited<T>(_ seconds: Double, _ work: () async throws -> T) async throws -> T {
        let timer = DispatchWorkItem { [weak self] in
            self?.timedOut = true
            self?.connection.cancel()
        }
        queue.asyncAfter(deadline: .now() + seconds, execute: timer)
        defer { timer.cancel() }
        return try await work()
    }

    private func start() async throws {
        try await withCheckedThrowingContinuation { (done: CheckedContinuation<Void, Error>) in
            var finished = false
            connection.stateUpdateHandler = { state in
                guard !finished else { return }
                switch state {
                case .ready:
                    finished = true
                    done.resume()
                case .failed, .cancelled:
                    finished = true
                    done.resume(throwing: SetupError.noAnswer)
                default:
                    break
                }
            }
            connection.start(queue: queue)
        }
    }

    func connect(onAsk: @escaping () async -> Void) async throws {
        var asked = false
        do {
            try await limited(8) { try await start() }
            try await send(Self.cnxn, 0x0100_0000, 4096, Data("host::\0".utf8))
            guard let key = SecKeyCreateRandomKey([
                kSecAttrKeyType: kSecAttrKeyTypeRSA,
                kSecAttrKeySizeInBits: 2048,
            ] as CFDictionary, nil) else { throw SetupError.broken }

            let first = try await limited(10) { try await read() }
            if first.command == Self.cnxn { return }
            guard first.command == Self.auth, first.arg0 == 1,
                  let signature = SecKeyCreateSignature(
                      key, .rsaSignatureDigestPKCS1v15SHA1, first.data as CFData, nil
                  ) as Data? else { throw SetupError.broken }
            try await send(Self.auth, 2, 0, signature)

            let second = try await limited(10) { try await read() }
            if second.command == Self.cnxn { return }
            guard second.command == Self.auth, let shared = Self.publicKey(key) else { throw SetupError.broken }
            asked = true
            await onAsk()
            try await send(Self.auth, 3, 0, shared)
            let third = try await limited(90) { try await read() }
            guard third.command == Self.cnxn else { throw SetupError.notAllowed }
        } catch {
            if asked { throw timedOut ? SetupError.nobodyAnswered : SetupError.notAllowed }
            throw error
        }
    }

    func shell(_ command: String) async throws -> String {
        let local = nextId
        nextId += 1
        return try await limited(20) {
            try await send(Self.open, local, 0, Data("shell:\(command)\0".utf8))
            var text = Data()
            while true {
                let packet = try await read()
                guard packet.arg1 == local else { continue }
                if packet.command == Self.wrte {
                    text.append(packet.data)
                    try await send(Self.okay, local, packet.arg0, Data())
                } else if packet.command == Self.clse {
                    try await send(Self.clse, local, packet.arg0, Data())
                    return String(decoding: text, as: UTF8.self)
                }
            }
        }
    }

    private static func word(_ value: UInt32) -> Data {
        withUnsafeBytes(of: value.littleEndian) { Data($0) }
    }

    private func send(_ command: UInt32, _ arg0: UInt32, _ arg1: UInt32, _ data: Data) async throws {
        let sum = data.reduce(UInt32(0)) { $0 &+ UInt32($1) }
        var packet = Data()
        for value in [command, arg0, arg1, UInt32(data.count), sum, ~command] { packet.append(Self.word(value)) }
        packet.append(data)
        try await withCheckedThrowingContinuation { (done: CheckedContinuation<Void, Error>) in
            connection.send(content: packet, completion: .contentProcessed { error in
                if error == nil { done.resume() } else { done.resume(throwing: SetupError.noAnswer) }
            })
        }
    }

    private func bytes(_ count: Int) async throws -> Data {
        if count == 0 { return Data() }
        return try await withCheckedThrowingContinuation { (done: CheckedContinuation<Data, Error>) in
            connection.receive(minimumIncompleteLength: count, maximumLength: count) { data, _, _, _ in
                if let data, data.count == count {
                    done.resume(returning: Data(data))
                } else {
                    done.resume(throwing: SetupError.noAnswer)
                }
            }
        }
    }

    private func read() async throws -> DebugPacket {
        let head = [UInt8](try await bytes(24))
        func value(_ index: Int) -> UInt32 {
            (0..<4).reduce(UInt32(0)) { $0 | UInt32(head[index * 4 + $1]) << UInt32(8 * $1) }
        }
        guard value(5) == ~value(0), value(3) <= 1_048_576 else { throw SetupError.broken }
        return DebugPacket(command: value(0), arg0: value(1), arg1: value(2), data: try await bytes(Int(value(3))))
    }

    private static func modulus(_ der: [UInt8]) -> [UInt8]? {
        var index = 0
        func length() -> Int? {
            guard index < der.count else { return nil }
            let first = Int(der[index])
            index += 1
            if first < 0x80 { return first }
            var total = 0
            for _ in 0..<(first & 0x7f) {
                guard index < der.count else { return nil }
                total = total << 8 | Int(der[index])
                index += 1
            }
            return total
        }
        guard der.first == 0x30 else { return nil }
        index = 1
        guard length() != nil, index < der.count, der[index] == 0x02 else { return nil }
        index += 1
        guard let size = length(), size >= 256, index + size <= der.count else { return nil }
        return Array(der[(index + size - 256)..<(index + size)])
    }

    private static func publicKey(_ key: SecKey) -> Data? {
        guard let shared = SecKeyCopyPublicKey(key),
              let der = SecKeyCopyExternalRepresentation(shared, nil) as Data?,
              let big = modulus([UInt8](der)) else { return nil }
        let little = [UInt8](big.reversed())
        let n: [UInt32] = (0..<64).map { word in
            (0..<4).reduce(UInt32(0)) { $0 | UInt32(little[word * 4 + $1]) << UInt32(8 * $1) }
        }

        func subtract(_ a: [UInt32]) -> [UInt32] {
            var out = a
            var borrow: UInt64 = 0
            for i in 0..<64 {
                let take = UInt64(n[i]) + borrow
                let have = UInt64(a[i])
                borrow = have < take ? 1 : 0
                out[i] = UInt32(truncatingIfNeeded: have &- take)
            }
            return out
        }
        func atLeast(_ a: [UInt32]) -> Bool {
            for i in stride(from: 63, through: 0, by: -1) where a[i] != n[i] { return a[i] > n[i] }
            return true
        }

        var rr = subtract([UInt32](repeating: 0, count: 64))
        for _ in 0..<2048 {
            var carry: UInt32 = 0
            for i in 0..<64 {
                let next = rr[i] >> 31
                rr[i] = rr[i] << 1 | carry
                carry = next
            }
            if carry == 1 || atLeast(rr) { rr = subtract(rr) }
        }

        var inverse: UInt32 = 1
        for _ in 0..<5 { inverse = inverse &* (2 &- n[0] &* inverse) }

        var out = word(64)
        out.append(word(0 &- inverse))
        n.forEach { out.append(word($0)) }
        rr.forEach { out.append(word($0)) }
        out.append(word(65537))
        return Data((out.base64EncodedString() + " oak@phone\0").utf8)
    }
}

struct TVState {
    let homeReady: Bool
    let homeOn: Bool
    let airplay: Bool
    let airplayOpens: Bool
}

enum TVSetup {
    private static let oak = "com.oaklauncher"
    private static let airplayApp = "io.github.jqssun.airplay"
    private static let noAnswer = "The TV did not answer. Turn on ADB debugging in the TV's Developer options, then try again."

    static func state(host: String, code: String) async -> TVState? {
        guard let json = await call(host, "/config", code, "GET"), json["ok"] as? Bool == true else { return nil }
        return TVState(
            homeReady: json["homeReady"] as? Bool ?? false,
            homeOn: json["homeService"] as? Bool ?? false,
            airplay: json["airplay"] as? Bool ?? false,
            airplayOpens: json["airplayOpens"] as? Bool ?? false
        )
    }

    private static func call(_ host: String, _ path: String, _ code: String, _ method: String) async -> [String: Any]? {
        let items = [URLQueryItem(name: "code", value: code.trimmingCharacters(in: .whitespaces))]
        guard let url = OakClient.address(host, path, items) else { return nil }
        var request = URLRequest(url: url)
        request.httpMethod = method
        request.timeoutInterval = 10
        guard let (data, _) = try? await URLSession.shared.data(for: request) else { return nil }
        return try? JSONSerialization.jsonObject(with: data) as? [String: Any]
    }

    static func run(host: String, code: String, airplay: Bool?, onStep: @escaping (String) async -> Void) async -> String {
        _ = await call(host, "/setup/wait", code, "POST")
        let result = await apply(host: host, code: code, airplay: airplay, onStep: onStep)
        _ = await call(host, "/setup/done", code, "POST")
        return result
    }

    private static func apply(
        host: String, code: String, airplay: Bool?, onStep: @escaping (String) async -> Void
    ) async -> String {
        await onStep("Connecting to the TV")
        guard let address = URLComponents(string: OakClient.base(host))?.host else { return noAnswer }
        let link = DebugLink(address: address)
        defer { link.close() }
        do {
            try await link.connect { await onStep("Look at the TV and allow the debugging request") }
            await onStep("Setting up")
            _ = try await link.shell("pm grant \(oak) android.permission.WRITE_SECURE_SETTINGS")
            if let airplay {
                _ = try await link.shell("appops set \(airplayApp) SYSTEM_ALERT_WINDOW \(airplay ? "allow" : "default")")
                let now = try await link.shell("appops get \(airplayApp) SYSTEM_ALERT_WINDOW")
                    .contains("SYSTEM_ALERT_WINDOW: allow")
                if now != airplay { return "The TV did not accept the AirPlay setting" }
            }
        } catch SetupError.noAnswer {
            return noAnswer
        } catch SetupError.nobodyAnswered {
            return "Nobody allowed the request on the TV. Try again."
        } catch SetupError.notAllowed {
            return "The request was not allowed on the TV"
        } catch {
            return "Setup stopped before it finished. Try again."
        }
        let home = await call(host, "/home/enable", code, "POST")
        if let airplay {
            return airplay ? "AirPlay will open when a phone connects" : "AirPlay will no longer open by itself"
        }
        guard let home else { return "Oak did not answer after setup. Check the address and code." }
        return home["result"] as? String ?? home["error"] as? String ?? "Done"
    }
}
