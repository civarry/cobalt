import CryptoKit
import Darwin
import Foundation

final class SocketConnection {
    private let fd: Int32
    private let sendLock = NSLock()
    private var closed = false

    init(fd: Int32) {
        self.fd = fd
        var one: Int32 = 1
        setsockopt(fd, SOL_SOCKET, SO_NOSIGPIPE, &one, socklen_t(MemoryLayout<Int32>.size))
        var tv = timeval(tv_sec: 30, tv_usec: 0)
        setsockopt(fd, SOL_SOCKET, SO_RCVTIMEO, &tv, socklen_t(MemoryLayout<timeval>.size))
    }

    deinit {
        close()
    }

    func receive(maxBytes: Int = 65536) -> Data? {
        var buffer = [UInt8](repeating: 0, count: maxBytes)
        let n = Darwin.recv(fd, &buffer, maxBytes, 0)
        if n <= 0 { return nil }
        return Data(buffer[0..<n])
    }

    @discardableResult
    func send(_ data: Data) -> Bool {
        sendLock.lock()
        defer { sendLock.unlock() }
        if closed { return false }
        return data.withUnsafeBytes { rawBuf -> Bool in
            guard let base = rawBuf.baseAddress else { return true }
            var totalSent = 0
            let total = data.count
            while totalSent < total {
                let sent = Darwin.send(fd, base.advanced(by: totalSent), total - totalSent, 0)
                if sent <= 0 { return false }
                totalSent += sent
            }
            return true
        }
    }

    func close() {
        sendLock.lock()
        defer { sendLock.unlock() }
        if !closed {
            closed = true
            Darwin.shutdown(fd, SHUT_RDWR)
            Darwin.close(fd)
        }
    }
}

final class BridgeServer {
    let config: CobaltConfig
    let store: MessagesStore
    private var listenFds: [Int32] = []
    private var running = false
    private var wsClients: [ObjectIdentifier: SocketConnection] = [:]
    private let wsLock = NSLock()
    private let queue = DispatchQueue(label: "app.cobalt.server", attributes: .concurrent)
    private var pollTimer: DispatchSourceTimer?
    private var pingTimer: DispatchSourceTimer?
    private var lastRowId: Int64 = 0
    private var lastWalMtime: Date? = nil
    private var lastStateByRowId: [Int64: String] = [:]
    private let stateLock = NSLock()
    private(set) var activeHosts: [String] = []
    private(set) var boundHostCount: Int = 0
    private(set) var lastClientAt: Date? = nil
    var onClientsChanged: ((Int, Date?) -> Void)?

    init(config: CobaltConfig, store: MessagesStore) {
        self.config = config
        self.store = store
        self.lastRowId = store.getLastRowId()
        self.lastWalMtime = Self.currentWalMtime()
    }

    private static func currentWalMtime() -> Date? {
        let fm = FileManager.default
        if let attrs = try? fm.attributesOfItem(atPath: CobaltPaths.chatDbWal),
           let d = attrs[.modificationDate] as? Date {
            return d
        }
        if let attrs = try? fm.attributesOfItem(atPath: CobaltPaths.chatDb),
           let d = attrs[.modificationDate] as? Date {
            return d
        }
        return nil
    }

    private func createListeningSocket(host: String, port: Int) -> Int32? {
        let fd = Darwin.socket(AF_INET, SOCK_STREAM, 0)
        guard fd >= 0 else { return nil }

        var yes: Int32 = 1
        setsockopt(fd, SOL_SOCKET, SO_REUSEADDR, &yes, socklen_t(MemoryLayout<Int32>.size))

        var addr = sockaddr_in()
        addr.sin_len = UInt8(MemoryLayout<sockaddr_in>.size)
        addr.sin_family = sa_family_t(AF_INET)
        addr.sin_port = UInt16(port).bigEndian

        guard host.withCString({ inet_pton(AF_INET, $0, &addr.sin_addr) }) == 1 else {
            Darwin.close(fd)
            return nil
        }

        let bindResult = withUnsafePointer(to: &addr) {
            $0.withMemoryRebound(to: sockaddr.self, capacity: 1) {
                Darwin.bind(fd, $0, socklen_t(MemoryLayout<sockaddr_in>.size))
            }
        }
        guard bindResult == 0 else {
            NSLog("Cobalt bind failed on %@:%d errno=%d", host, port, errno)
            Darwin.close(fd)
            return nil
        }

        guard Darwin.listen(fd, 64) == 0 else {
            Darwin.close(fd)
            return nil
        }
        return fd
    }

    func start(tailscaleIp: String?) {
        stop()
        store.contacts.load()
        lastRowId = store.getLastRowId()
        lastWalMtime = Self.currentWalMtime()
        seedRecentMessageStates()
        running = true

        var hosts: [String] = ["127.0.0.1"]
        if let ip = tailscaleIp, !ip.isEmpty, ip != "127.0.0.1" {
            hosts.append(ip)
        }
        activeHosts = hosts

        var boundCount = 0
        for hostStr in hosts {
            guard let fd = createListeningSocket(host: hostStr, port: config.port) else { continue }
            listenFds.append(fd)
            boundCount += 1
            queue.async { [weak self] in
                self?.acceptLoop(listenFd: fd)
            }
        }
        boundHostCount = boundCount

        startPolling()
    }

    func stop() {
        running = false
        pollTimer?.cancel()
        pollTimer = nil
        pingTimer?.cancel()
        pingTimer = nil
        for fd in listenFds {
            Darwin.shutdown(fd, SHUT_RDWR)
            Darwin.close(fd)
        }
        listenFds.removeAll()
        wsLock.lock()
        let existing = Array(wsClients.values)
        wsClients.removeAll()
        wsLock.unlock()
        for conn in existing { conn.close() }
    }

    private func acceptLoop(listenFd: Int32) {
        while running {
            var clientAddr = sockaddr_in()
            var clientLen = socklen_t(MemoryLayout<sockaddr_in>.size)
            let clientFd = withUnsafeMutablePointer(to: &clientAddr) {
                $0.withMemoryRebound(to: sockaddr.self, capacity: 1) {
                    Darwin.accept(listenFd, $0, &clientLen)
                }
            }
            if clientFd < 0 {
                if !running { break }
                continue
            }
            let conn = SocketConnection(fd: clientFd)
            queue.async { [weak self] in
                self?.handleConnection(conn)
            }
        }
    }

    private func startPolling() {
        let timer = DispatchSource.makeTimerSource(queue: queue)
        timer.schedule(deadline: .now() + 1.0, repeating: 1.0)
        timer.setEventHandler { [weak self] in
            self?.pollForNewMessages()
        }
        timer.resume()
        self.pollTimer = timer

        let pinger = DispatchSource.makeTimerSource(queue: queue)
        pinger.schedule(deadline: .now() + 25.0, repeating: 25.0)
        pinger.setEventHandler { [weak self] in
            self?.sendWsPing()
        }
        pinger.resume()
        self.pingTimer = pinger
    }

    private func messageStateKey(isRead: Bool, isDelivered: Bool, error: Int64, dateEdited: Int64) -> String {
        "\(isRead)|\(isDelivered)|\(error)|\(dateEdited)"
    }

    private func seedRecentMessageStates() {
        let states = store.getRecentMessageStates(limit: 40)
        var initial: [Int64: String] = [:]
        for row in states {
            guard let id = row["id"] as? Int64 else { continue }
            let isRead = row["isRead"] as? Bool ?? false
            let isDelivered = row["isDelivered"] as? Bool ?? false
            let error = row["error"] as? Int64 ?? 0
            let dateEdited = row["dateEdited"] as? Int64 ?? 0
            initial[id] = messageStateKey(isRead: isRead, isDelivered: isDelivered, error: error, dateEdited: dateEdited)
        }
        stateLock.lock()
        lastStateByRowId = initial
        stateLock.unlock()
    }

    private func pollForNewMessages() {
        let mtime = Self.currentWalMtime()
        if mtime == lastWalMtime { return }
        lastWalMtime = mtime

        let newMessages = store.getMessagesSince(lastRowId)
        let tapbackUpdates = store.getNewTapbackChatsSince(lastRowId)
        let recentStates = store.getRecentMessageStates(limit: 40)

        var touchedChats = Set<Int64>()
        if !newMessages.isEmpty {
            for msg in newMessages {
                if let id = msg["id"] as? Int64, id > lastRowId {
                    lastRowId = id
                }
                if let cid = msg["chatId"] as? Int64, cid > 0 {
                    touchedChats.insert(cid)
                }
                broadcastJson([
                    "type": "message",
                    "chatId": msg["chatId"] ?? 0,
                    "chatGuid": msg["chatGuid"] ?? NSNull(),
                    "message": msg,
                ])
            }
        }

        if tapbackUpdates.maxRowId > lastRowId {
            lastRowId = tapbackUpdates.maxRowId
        }
        for cid in tapbackUpdates.chatIds {
            touchedChats.insert(cid)
            broadcastJson(["type": "reactions_updated", "chatId": cid])
        }

        var stateChanges: [[String: Any]] = []
        stateLock.lock()
        var nextStates = lastStateByRowId
        var seenIds = Set<Int64>()
        for row in recentStates {
            guard let id = row["id"] as? Int64 else { continue }
            seenIds.insert(id)
            let chatId = row["chatId"] as? Int64 ?? 0
            let isRead = row["isRead"] as? Bool ?? false
            let isDelivered = row["isDelivered"] as? Bool ?? false
            let error = row["error"] as? Int64 ?? 0
            let dateEdited = row["dateEdited"] as? Int64 ?? 0
            let key = messageStateKey(isRead: isRead, isDelivered: isDelivered, error: error, dateEdited: dateEdited)
            if let prev = lastStateByRowId[id], prev != key {
                stateChanges.append([
                    "type": "message_updated",
                    "chatId": chatId,
                    "messageId": id,
                    "isRead": isRead,
                    "isDelivered": isDelivered,
                    "error": error,
                    "isEdited": dateEdited > 0,
                ])
            }
            nextStates[id] = key
        }
        if nextStates.count > 80 {
            nextStates = nextStates.filter { seenIds.contains($0.key) }
        }
        lastStateByRowId = nextStates
        stateLock.unlock()

        for payload in stateChanges {
            broadcastJson(payload)
        }

        if !touchedChats.isEmpty {
            let chats = store.listChats(limit: 40)
            for chat in chats {
                if let cid = chat["id"] as? Int64, touchedChats.contains(cid) {
                    broadcastJson(["type": "chat_updated", "chat": chat])
                }
            }
        }
    }

    private func handleConnection(_ conn: SocketConnection) {
        var acc = Data()
        let sep = Data("\r\n\r\n".utf8)
        var headerEnd: Range<Data.Index>? = nil

        while headerEnd == nil {
            guard let chunk = conn.receive(maxBytes: 65536) else {
                conn.close()
                return
            }
            acc.append(chunk)
            headerEnd = acc.range(of: sep)
            if acc.count > 64 * 1024 && headerEnd == nil {
                conn.close()
                return
            }
        }

        guard let range = headerEnd else { conn.close(); return }
        let headerData = acc.subdata(in: 0..<range.lowerBound)
        guard let headerText = String(data: headerData, encoding: .utf8) else {
            sendHttpError(conn, status: 400, message: "Bad Request")
            return
        }

        let lines = headerText.components(separatedBy: "\r\n")
        guard let requestLine = lines.first else {
            sendHttpError(conn, status: 400, message: "Bad Request")
            return
        }
        let parts = requestLine.split(separator: " ")
        guard parts.count >= 2 else {
            sendHttpError(conn, status: 400, message: "Bad Request")
            return
        }
        let method = String(parts[0])
        let target = String(parts[1])

        var headers: [String: String] = [:]
        for line in lines.dropFirst() {
            if let colon = line.firstIndex(of: ":") {
                let key = line[..<colon].trimmingCharacters(in: .whitespaces).lowercased()
                let val = line[line.index(after: colon)...].trimmingCharacters(in: .whitespaces)
                headers[key] = val
            }
        }

        var body = acc.subdata(in: range.upperBound..<acc.count)
        let contentLength = Int(headers["content-length"] ?? "0") ?? 0
        if contentLength > 35 * 1024 * 1024 {
            sendHttpError(conn, status: 413, message: "Payload too large")
            return
        }
        while body.count < contentLength {
            guard let chunk = conn.receive(maxBytes: 131072) else {
                conn.close()
                return
            }
            body.append(chunk)
        }
        if body.count > contentLength {
            body = body.subdata(in: 0..<contentLength)
        }

        routeRequest(conn, method: method, target: target, headers: headers, body: body)
    }

    private func isAuthorized(_ headers: [String: String], query: [String: String]) -> Bool {
        if let auth = headers["authorization"], auth.hasPrefix("Bearer ") {
            let candidate = String(auth.dropFirst(7)).trimmingCharacters(in: .whitespaces)
            if constantTimeEquals(candidate, config.token) { return true }
        }
        if let qToken = query["token"], constantTimeEquals(qToken, config.token) {
            return true
        }
        return false
    }

    private func constantTimeEquals(_ a: String, _ b: String) -> Bool {
        let ab = [UInt8](a.utf8)
        let bb = [UInt8](b.utf8)
        guard ab.count == bb.count, !ab.isEmpty else { return false }
        var diff: UInt8 = 0
        for i in 0..<ab.count {
            diff |= ab[i] ^ bb[i]
        }
        return diff == 0
    }

    private func routeRequest(
        _ conn: SocketConnection,
        method: String,
        target: String,
        headers: [String: String],
        body: Data
    ) {
        let comps = URLComponents(string: "http://localhost" + target)
        let path = comps?.path ?? "/"
        var query: [String: String] = [:]
        for item in comps?.queryItems ?? [] {
            query[item.name] = item.value ?? ""
        }

        // WebSocket upgrade
        if path == "/ws" && (headers["upgrade"]?.lowercased() == "websocket") {
            guard isAuthorized(headers, query: query),
                  let wsKey = headers["sec-websocket-key"] else {
                sendHttpError(conn, status: 401, message: "Unauthorized")
                return
            }
            upgradeToWebSocket(conn, key: wsKey)
            return
        }

        // Public health check
        if method == "GET" && path == "/api/health" {
            var resp: [String: Any] = [
                "ok": true,
                "service": "cobalt",
                "apiVersion": 1,
                "time": Int64(Date().timeIntervalSince1970 * 1000),
            ]
            if let apkVer = CobaltPaths.bundledApkVersion() {
                resp["androidVersionCode"] = apkVer.code
                resp["androidVersionName"] = apkVer.name
            }
            sendJson(conn, status: 200, object: resp)
            return
        }

        // Bundled Android APK over Tailscale
        if method == "GET" && path == "/download/cobalt.apk" {
            guard let apkPath = CobaltPaths.bundledApkPath() else {
                sendJson(conn, status: 404, object: ["error": "APK not bundled"])
                return
            }
            streamFile(
                conn,
                filePath: apkPath,
                contentType: "application/vnd.android.package-archive",
                extraHeaders: [
                    "Content-Disposition: attachment; filename=\"cobalt.apk\"",
                    "Cache-Control: no-store",
                ]
            )
            return
        }

        // All remaining endpoints require bearer token auth
        guard isAuthorized(headers, query: query) else {
            sendJson(conn, status: 401, object: ["error": "Unauthorized"])
            return
        }

        lastClientAt = Date()
        notifyClientsChanged()

        if method == "GET" && path == "/api/status" {
            let readable = store.isReadable
            var statusObj: [String: Any] = [
                "ok": true,
                "chatDbReadable": readable,
                "messageCount": readable ? store.getMessageCount() : 0,
                "contactsCount": store.contacts.count,
                "lastRowId": lastRowId,
                "tailscaleIp": CobaltPaths.getTailscaleIPv4() ?? NSNull(),
                "macName": Host.current().localizedName ?? "Mac",
                "version": "1.0.0",
                "apiVersion": 1,
                "minAndroidApiVersion": 1,
            ]
            if let apkVer = CobaltPaths.bundledApkVersion() {
                statusObj["androidVersionCode"] = apkVer.code
                statusObj["androidVersionName"] = apkVer.name
            }
            sendJson(conn, status: 200, object: statusObj)
            return
        }

        if method == "GET" && path == "/api/chats" {
            let limit = Int(query["limit"] ?? "60") ?? 60
            let search = query["search"] ?? ""
            sendJson(conn, status: 200, object: ["chats": store.listChats(limit: limit, search: search)])
            return
        }

        if method == "GET", let chatId = matchIntPath(path, prefix: "/api/chats/", suffix: "/messages") {
            let limit = Int(query["limit"] ?? "60") ?? 60
            let before = Int64(query["before"] ?? "0") ?? 0
            sendJson(conn, status: 200, object: store.getChatMessages(chatId: chatId, limit: limit, before: before))
            return
        }

        if method == "POST", let chatId = matchIntPath(path, prefix: "/api/chats/", suffix: "/read") {
            let json = (try? JSONSerialization.jsonObject(with: body) as? [String: Any]) ?? [:]
            let lastId = (json["lastMessageId"] as? NSNumber)?.int64Value ?? 0
            store.markChatRead(chatId: chatId, lastRowId: lastId)
            let updatedChats = store.listChats(limit: 40)
            if let updated = updatedChats.first(where: { ($0["id"] as? Int64) == chatId }) {
                broadcastJson(["type": "chat_updated", "chat": updated])
            }
            sendJson(conn, status: 200, object: ["ok": true])
            return
        }

        if method == "GET" && path == "/api/contacts" {
            sendJson(conn, status: 200, object: ["contacts": store.contacts.allEntries()])
            return
        }

        if method == "POST" && path == "/api/contacts/alias" {
            guard let json = try? JSONSerialization.jsonObject(with: body) as? [String: Any],
                  let handle = json["handle"] as? String,
                  let name = json["name"] as? String else {
                sendJson(conn, status: 400, object: ["error": "Invalid JSON body"])
                return
            }
            store.contacts.setAlias(handle: handle, name: name)
            let appleResult = name.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
                ? (saved: false, error: nil)
                : store.contacts.saveToAppleContacts(handle: handle, name: name)
            let chats = store.listChats(limit: 40)
            for chat in chats {
                broadcastJson(["type": "chat_updated", "chat": chat])
            }
            var resp: [String: Any] = [
                "ok": true,
                "savedToAppleContacts": appleResult.saved,
            ]
            if let err = appleResult.error {
                resp["contactsError"] = err
            }
            sendJson(conn, status: 200, object: resp)
            return
        }

        if method == "POST", let chatId = matchIntPath(path, prefix: "/api/chats/", suffix: "/send") {
            guard let chat = store.getChatById(chatId) else {
                sendJson(conn, status: 404, object: ["error": "Chat not found"])
                return
            }
            guard let json = try? JSONSerialization.jsonObject(with: body) as? [String: Any],
                  let text = json["text"] as? String else {
                sendJson(conn, status: 400, object: ["error": "Invalid JSON body"])
                return
            }
            do {
                try MessageSender.sendText(chat: chat, text: text)
                queue.asyncAfter(deadline: .now() + 0.3) { [weak self] in self?.pollForNewMessages() }
                sendJson(conn, status: 200, object: ["ok": true, "queued": true])
            } catch {
                sendJson(conn, status: 500, object: ["error": error.localizedDescription])
            }
            return
        }

        if method == "POST", let chatId = matchIntPath(path, prefix: "/api/chats/", suffix: "/send-attachment") {
            guard let chat = store.getChatById(chatId) else {
                sendJson(conn, status: 404, object: ["error": "Chat not found"])
                return
            }
            guard let json = try? JSONSerialization.jsonObject(with: body) as? [String: Any],
                  let b64 = json["dataBase64"] as? String else {
                sendJson(conn, status: 400, object: ["error": "Invalid JSON body"])
                return
            }
            let filename = (json["filename"] as? String) ?? "photo.jpg"
            let caption = json["text"] as? String
            do {
                try MessageSender.sendAttachment(chat: chat, filename: filename, dataBase64: b64, caption: caption)
                queue.asyncAfter(deadline: .now() + 0.5) { [weak self] in self?.pollForNewMessages() }
                sendJson(conn, status: 200, object: ["ok": true, "queued": true])
            } catch {
                sendJson(conn, status: 500, object: ["error": error.localizedDescription])
            }
            return
        }

        if method == "POST" && path == "/api/send" {
            guard let json = try? JSONSerialization.jsonObject(with: body) as? [String: Any],
                  let to = json["to"] as? String,
                  let text = json["text"] as? String else {
                sendJson(conn, status: 400, object: ["error": "Invalid JSON body"])
                return
            }
            let service = (json["service"] as? String) ?? "iMessage"
            do {
                try MessageSender.sendTextToHandle(to, text: text, service: service)
                queue.asyncAfter(deadline: .now() + 0.35) { [weak self] in self?.pollForNewMessages() }
                sendJson(conn, status: 200, object: ["ok": true, "queued": true])
            } catch {
                sendJson(conn, status: 500, object: ["error": error.localizedDescription])
            }
            return
        }

        if method == "GET", path.hasPrefix("/api/attachments/"),
           let attId = Int64(path.dropFirst("/api/attachments/".count)) {
            guard let prepared = store.prepareAttachmentFile(id: attId) else {
                sendJson(conn, status: 404, object: ["error": "Attachment unavailable"])
                return
            }
            streamFile(
                conn,
                filePath: prepared.filePath,
                contentType: prepared.mimeType,
                extraHeaders: [
                    "Cache-Control: private, max-age=86400",
                ]
            )
            return
        }

        sendJson(conn, status: 404, object: ["error": "Not found"])
    }

    private func matchIntPath(_ path: String, prefix: String, suffix: String) -> Int64? {
        guard path.hasPrefix(prefix), path.hasSuffix(suffix) else { return nil }
        let start = path.index(path.startIndex, offsetBy: prefix.count)
        let end = path.index(path.endIndex, offsetBy: -suffix.count)
        guard start < end else { return nil }
        return Int64(path[start..<end])
    }

    private func streamFile(
        _ conn: SocketConnection,
        filePath: String,
        contentType: String,
        extraHeaders: [String] = []
    ) {
        guard let attrs = try? FileManager.default.attributesOfItem(atPath: filePath),
              let fileSize = (attrs[.size] as? NSNumber)?.int64Value,
              let handle = FileHandle(forReadingAtPath: filePath) else {
            sendJson(conn, status: 404, object: ["error": "File unavailable"])
            return
        }
        defer {
            try? handle.close()
            conn.close()
        }

        var lines = [
            "HTTP/1.1 200 OK",
            "Content-Type: \(contentType)",
            "Content-Length: \(fileSize)",
        ]
        lines.append(contentsOf: extraHeaders)
        lines.append("Connection: close")
        lines.append("")
        lines.append("")
        let hdr = lines.joined(separator: "\r\n")
        guard conn.send(Data(hdr.utf8)) else { return }

        while true {
            let keepGoing = autoreleasepool { () -> Bool in
                guard let chunk = try? handle.read(upToCount: 65536), !chunk.isEmpty else {
                    return false
                }
                return conn.send(chunk)
            }
            if !keepGoing { break }
        }
    }

    private func sendJson(_ conn: SocketConnection, status: Int, object: Any) {
        let data = (try? JSONSerialization.data(withJSONObject: object, options: [])) ?? Data("{}".utf8)
        let reason = statusReason(status)
        let hdr = [
            "HTTP/1.1 \(status) \(reason)",
            "Content-Type: application/json; charset=utf-8",
            "Content-Length: \(data.count)",
            "Cache-Control: no-store",
            "Connection: close",
            "",
            "",
        ].joined(separator: "\r\n")
        var packet = Data(hdr.utf8)
        packet.append(data)
        conn.send(packet)
        conn.close()
    }

    private func sendHttpError(_ conn: SocketConnection, status: Int, message: String) {
        sendJson(conn, status: status, object: ["error": message])
    }

    private func statusReason(_ status: Int) -> String {
        switch status {
        case 200: return "OK"
        case 400: return "Bad Request"
        case 401: return "Unauthorized"
        case 403: return "Forbidden"
        case 404: return "Not Found"
        case 413: return "Payload Too Large"
        default: return "Internal Server Error"
        }
    }

    // MARK: - Minimal RFC 6455 WebSocket

    private func upgradeToWebSocket(_ conn: SocketConnection, key: String) {
        let magic = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11"
        let digest = Insecure.SHA1.hash(data: Data((key + magic).utf8))
        let accept = Data(digest).base64EncodedString()
        let resp = [
            "HTTP/1.1 101 Switching Protocols",
            "Upgrade: websocket",
            "Connection: Upgrade",
            "Sec-WebSocket-Accept: \(accept)",
            "",
            "",
        ].joined(separator: "\r\n")

        guard conn.send(Data(resp.utf8)) else {
            conn.close()
            return
        }

        let cid = ObjectIdentifier(conn)
        wsLock.lock()
        wsClients[cid] = conn
        wsLock.unlock()
        lastClientAt = Date()
        notifyClientsChanged()

        sendWsJson(conn, [
            "type": "connected",
            "lastRowId": lastRowId,
            "time": Int64(Date().timeIntervalSince1970 * 1000),
        ])

        while running {
            guard let data = conn.receive(maxBytes: 65536) else { break }
            if data.count >= 2 {
                let opcode = data[0] & 0x0F
                if opcode == 0x08 {
                    break
                } else if opcode == 0x09 {
                    conn.send(Data([0x8A, 0x00]))
                }
            }
        }

        wsLock.lock()
        wsClients.removeValue(forKey: cid)
        wsLock.unlock()
        notifyClientsChanged()
        conn.close()
    }

    private func notifyClientsChanged() {
        wsLock.lock()
        let count = wsClients.count
        let last = lastClientAt
        wsLock.unlock()
        onClientsChanged?(count, last)
    }

    private func makeWsTextFrame(_ data: Data) -> Data {
        var frame = Data()
        frame.append(0x81)
        let len = data.count
        if len < 126 {
            frame.append(UInt8(len))
        } else if len <= 0xFFFF {
            frame.append(126)
            frame.append(UInt8((len >> 8) & 0xFF))
            frame.append(UInt8(len & 0xFF))
        } else {
            frame.append(127)
            for shift in stride(from: 56, through: 0, by: -8) {
                frame.append(UInt8((UInt64(len) >> UInt64(shift)) & 0xFF))
            }
        }
        frame.append(data)
        return frame
    }

    private func sendWsJson(_ conn: SocketConnection, _ obj: [String: Any]) {
        guard let data = try? JSONSerialization.data(withJSONObject: obj, options: []) else { return }
        conn.send(makeWsTextFrame(data))
    }

    private func broadcastJson(_ obj: [String: Any]) {
        guard let data = try? JSONSerialization.data(withJSONObject: obj, options: []) else { return }
        let frame = makeWsTextFrame(data)
        wsLock.lock()
        let targets = Array(wsClients.values)
        wsLock.unlock()
        for conn in targets {
            conn.send(frame)
        }
    }

    private func sendWsPing() {
        let pingFrame = Data([0x89, 0x00])
        wsLock.lock()
        let targets = Array(wsClients.values)
        wsLock.unlock()
        for conn in targets {
            conn.send(pingFrame)
        }
    }
}
