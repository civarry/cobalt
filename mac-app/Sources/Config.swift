import Foundation
import Security

struct CobaltConfig: Codable {
    var port: Int
    var token: String
}

enum CobaltPaths {
    static let home = NSHomeDirectory()
    static let configDir = home + "/.cobalt"
    static let configFile = configDir + "/config.json"
    static let readStateFile = configDir + "/read-state.json"
    static let aliasesFile = configDir + "/aliases.json"
    static let cacheDir = configDir + "/cache"
    static let messagesDir = home + "/Library/Messages"
    static let chatDb = messagesDir + "/chat.db"
    static let chatDbWal = messagesDir + "/chat.db-wal"
    static let attachmentsDir = messagesDir + "/Attachments"
    static let addressBookDir = home + "/Library/Application Support/AddressBook"
    static let uploadDir = NSTemporaryDirectory() + "cobalt-uploads"

    static func ensureDirs() {
        let fm = FileManager.default
        for dir in [configDir, cacheDir] {
            try? fm.createDirectory(
                atPath: dir,
                withIntermediateDirectories: true,
                attributes: [.posixPermissions: 0o700]
            )
        }
        try? fm.createDirectory(
            atPath: uploadDir,
            withIntermediateDirectories: true,
            attributes: [.posixPermissions: 0o755]
        )
    }

    static func randomHexToken(byteCount: Int = 24) -> String {
        var bytes = [UInt8](repeating: 0, count: byteCount)
        let status = SecRandomCopyBytes(kSecRandomDefault, byteCount, &bytes)
        if status == errSecSuccess {
            return bytes.map { String(format: "%02x", $0) }.joined()
        }
        return UUID().uuidString.replacingOccurrences(of: "-", with: "")
            + UUID().uuidString.replacingOccurrences(of: "-", with: "")
    }

    static func loadOrCreateConfig() -> CobaltConfig {
        ensureDirs()
        if let data = FileManager.default.contents(atPath: configFile),
           var cfg = try? JSONDecoder().decode(CobaltConfig.self, from: data),
           !cfg.token.isEmpty {
            if let envPort = ProcessInfo.processInfo.environment["COBALT_PORT"],
               let p = Int(envPort), p > 0 {
                cfg.port = p
            }
            return cfg
        }
        let cfg = CobaltConfig(port: 4862, token: randomHexToken())
        if let data = try? JSONEncoder().encode(cfg) {
            FileManager.default.createFile(
                atPath: configFile,
                contents: data,
                attributes: [.posixPermissions: 0o600]
            )
        }
        if let envPort = ProcessInfo.processInfo.environment["COBALT_PORT"],
           let p = Int(envPort), p > 0 {
            return CobaltConfig(port: p, token: cfg.token)
        }
        return cfg
    }

    static func hasFullDiskAccess() -> Bool {
        if let fh = FileHandle(forReadingAtPath: chatDb) {
            try? fh.close()
            return true
        }
        return false
    }

    static func findTailscaleBinary() -> String? {
        let candidates = [
            "/usr/local/bin/tailscale",
            "/opt/homebrew/bin/tailscale",
            "/Applications/Tailscale.app/Contents/MacOS/Tailscale",
        ]
        for path in candidates where FileManager.default.isExecutableFile(atPath: path) {
            return path
        }
        return nil
    }

    static func isTailscaleInstalled() -> Bool {
        FileManager.default.fileExists(atPath: "/Applications/Tailscale.app") || findTailscaleBinary() != nil
    }

    static func getTailscaleIPv4() -> String? {
        // Primary: inspect network interfaces directly for Tailscale's 100.64.0.0/10 range (instant, no CLI needed).
        var ifaddr: UnsafeMutablePointer<ifaddrs>?
        if getifaddrs(&ifaddr) == 0, let firstAddr = ifaddr {
            defer { freeifaddrs(ifaddr) }
            var ptr: UnsafeMutablePointer<ifaddrs>? = firstAddr
            while let current = ptr {
                let flags = Int32(current.pointee.ifa_flags)
                let isUp = (flags & IFF_UP) != 0
                if isUp, let sa = current.pointee.ifa_addr, sa.pointee.sa_family == UInt8(AF_INET) {
                    var hostBuf = [CChar](repeating: 0, count: Int(NI_MAXHOST))
                    if getnameinfo(
                        sa,
                        socklen_t(sa.pointee.sa_len),
                        &hostBuf,
                        socklen_t(hostBuf.count),
                        nil,
                        0,
                        NI_NUMERICHOST
                    ) == 0 {
                        let ip = String(cString: hostBuf)
                        let parts = ip.split(separator: ".").compactMap { Int($0) }
                        if parts.count == 4 && parts[0] == 100 && parts[1] >= 64 && parts[1] <= 127 {
                            return ip
                        }
                    }
                }
                ptr = current.pointee.ifa_next
            }
        }

        // Fallback: tailscale CLI
        guard let bin = findTailscaleBinary() else { return nil }
        let p = Process()
        p.executableURL = URL(fileURLWithPath: bin)
        p.arguments = ["ip", "-4"]
        let pipe = Pipe()
        p.standardOutput = pipe
        p.standardError = FileHandle.nullDevice
        do {
            try p.run()
            p.waitUntilExit()
            let data = pipe.fileHandleForReading.readDataToEndOfFile()
            let out = String(data: data, encoding: .utf8)?
                .trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
            let first = out.split(separator: "\n").first.map(String.init)
            return (first?.isEmpty == false) ? first : nil
        } catch {
            return nil
        }
    }

    static func bundledApkPath() -> String? {
        if let res = Bundle.main.resourcePath {
            let p = res + "/cobalt.apk"
            if FileManager.default.fileExists(atPath: p) { return p }
        }
        if let env = ProcessInfo.processInfo.environment["COBALT_APK_PATH"],
           FileManager.default.fileExists(atPath: env) {
            return env
        }
        return nil
    }

    static func bundledApkVersion() -> (code: Int, name: String)? {
        guard let res = Bundle.main.resourcePath else { return nil }
        let metaPath = res + "/apk-version.json"
        guard let data = FileManager.default.contents(atPath: metaPath),
              let json = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
              let code = (json["versionCode"] as? NSNumber)?.intValue,
              let name = json["versionName"] as? String else {
            return nil
        }
        return (code, name)
    }
}
