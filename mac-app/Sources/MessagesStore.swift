import Contacts
import Foundation
import SQLite3

final class ContactBook {
    private var byEmail: [String: String] = [:]
    private var byPhone: [String: String] = [:]
    private var aliases: [String: String] = [:]
    private var loadedAt: TimeInterval = 0
    private(set) var count: Int = 0
    private let lock = NSLock()

    private func loadAliasesLocked() {
        if let data = FileManager.default.contents(atPath: CobaltPaths.aliasesFile),
           let dict = try? JSONDecoder().decode([String: String].self, from: data) {
            self.aliases = dict
        }
    }

    func setAlias(handle: String, name: String) {
        let trimmedHandle = handle.trimmingCharacters(in: .whitespacesAndNewlines)
        let trimmedName = name.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmedHandle.isEmpty else { return }
        let key = trimmedHandle.contains("@") ? trimmedHandle.lowercased() : normalizePhone(trimmedHandle)
        guard !key.isEmpty else { return }

        CobaltPaths.ensureDirs()
        lock.lock()
        if trimmedName.isEmpty {
            aliases.removeValue(forKey: key)
        } else {
            aliases[key] = trimmedName
        }
        let snapshot = aliases
        lock.unlock()

        if let data = try? JSONEncoder().encode(snapshot) {
            FileManager.default.createFile(
                atPath: CobaltPaths.aliasesFile,
                contents: data,
                attributes: [.posixPermissions: 0o600]
            )
        }
    }

    func saveToAppleContacts(handle: String, name: String) -> (saved: Bool, error: String?) {
        let trimmedHandle = handle.trimmingCharacters(in: .whitespacesAndNewlines)
        let trimmedName = name.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmedHandle.isEmpty, !trimmedName.isEmpty else {
            return (false, "Handle and name are required")
        }

        let parts = trimmedName.split(separator: " ", maxSplits: 1, omittingEmptySubsequences: true)
        let given = parts.first.map(String.init) ?? trimmedName
        let family = parts.count > 1 ? String(parts[1]) : ""

        let store = CNContactStore()
        var granted = false
        let status = CNContactStore.authorizationStatus(for: .contacts)
        if status == .authorized {
            granted = true
        } else if status == .notDetermined {
            let sem = DispatchSemaphore(value: 0)
            store.requestAccess(for: .contacts) { ok, _ in
                granted = ok
                sem.signal()
            }
            _ = sem.wait(timeout: .now() + 20)
        }
        guard granted else {
            return (false, "Allow Contacts access for Cobalt in System Settings")
        }

        let keys: [CNKeyDescriptor] = [
            CNContactGivenNameKey as CNKeyDescriptor,
            CNContactFamilyNameKey as CNKeyDescriptor,
            CNContactEmailAddressesKey as CNKeyDescriptor,
            CNContactPhoneNumbersKey as CNKeyDescriptor,
        ]
        let isEmail = trimmedHandle.contains("@")
        let needlePhone = normalizePhone(trimmedHandle)
        var existing: CNContact? = nil

        let req = CNContactFetchRequest(keysToFetch: keys)
        try? store.enumerateContacts(with: req) { contact, stop in
            if isEmail {
                let target = trimmedHandle.lowercased()
                if contact.emailAddresses.contains(where: { ($0.value as String).lowercased() == target }) {
                    existing = contact
                    stop.pointee = true
                }
            } else if needlePhone.count >= 7 {
                if contact.phoneNumbers.contains(where: { self.normalizePhone($0.value.stringValue) == needlePhone }) {
                    existing = contact
                    stop.pointee = true
                }
            }
        }

        let saveReq = CNSaveRequest()
        if let found = existing, let mutable = found.mutableCopy() as? CNMutableContact {
            mutable.givenName = given
            mutable.familyName = family
            saveReq.update(mutable)
        } else {
            let contact = CNMutableContact()
            contact.givenName = given
            contact.familyName = family
            if isEmail {
                contact.emailAddresses = [CNLabeledValue(label: CNLabelOther, value: trimmedHandle as NSString)]
            } else {
                contact.phoneNumbers = [CNLabeledValue(label: CNLabelPhoneNumberMobile, value: CNPhoneNumber(stringValue: trimmedHandle))]
            }
            saveReq.add(contact, toContainerWithIdentifier: nil)
        }

        do {
            try store.execute(saveReq)
            self.load()
            return (true, nil)
        } catch {
            return (false, error.localizedDescription)
        }
    }

    func allEntries() -> [[String: String]] {
        if Date().timeIntervalSince1970 - loadedAt > 300 {
            load()
        }
        lock.lock()
        defer { lock.unlock() }
        var out: [[String: String]] = []
        var seen = Set<String>()
        for (k, v) in aliases {
            if seen.insert(k).inserted {
                out.append(["handle": k, "displayName": v])
            }
        }
        for (k, v) in byEmail where !seen.contains(k) {
            seen.insert(k)
            out.append(["handle": k, "displayName": v])
        }
        for (k, v) in byPhone where !seen.contains(k) {
            seen.insert(k)
            out.append(["handle": k, "displayName": v])
        }
        return out.sorted { ($0["displayName"] ?? "").localizedCaseInsensitiveCompare($1["displayName"] ?? "") == .orderedAscending }
    }

    private func normalizePhone(_ raw: String) -> String {
        let digits = raw.filter { $0.isNumber }
        if digits.count >= 10 {
            return String(digits.suffix(10))
        }
        return digits
    }

    private func findContactDbs() -> [String] {
        var results: [String] = []
        let fm = FileManager.default
        let mainDb = CobaltPaths.addressBookDir + "/AddressBook-v22.abcddb"
        if fm.fileExists(atPath: mainDb) { results.append(mainDb) }

        let sources = CobaltPaths.addressBookDir + "/Sources"
        if let entries = try? fm.contentsOfDirectory(atPath: sources) {
            for entry in entries {
                let dbPath = sources + "/" + entry + "/AddressBook-v22.abcddb"
                if fm.fileExists(atPath: dbPath) { results.append(dbPath) }
            }
        }
        return results
    }

    func load() {
        var newEmails: [String: String] = [:]
        var newPhones: [String: String] = [:]
        var total = 0

        for dbPath in findContactDbs() {
            var db: OpaquePointer?
            guard sqlite3_open_v2(dbPath, &db, SQLITE_OPEN_READONLY, nil) == SQLITE_OK,
                  let handle = db else {
                if db != nil { sqlite3_close(db) }
                continue
            }
            defer { sqlite3_close(handle) }

            var namesByPk: [Int64: String] = [:]
            var stmt: OpaquePointer?
            let nameSql = "SELECT Z_PK, ZFIRSTNAME, ZLASTNAME, ZNICKNAME, ZORGANIZATION FROM ZABCDRECORD"
            if sqlite3_prepare_v2(handle, nameSql, -1, &stmt, nil) == SQLITE_OK, let s = stmt {
                while sqlite3_step(s) == SQLITE_ROW {
                    let pk = sqlite3_column_int64(s, 0)
                    let first = colString(s, 1) ?? ""
                    let last = colString(s, 2) ?? ""
                    let nick = colString(s, 3) ?? ""
                    let org = colString(s, 4) ?? ""
                    let full = [first, last].filter { !$0.isEmpty }.joined(separator: " ")
                    let display = !full.isEmpty ? full : (!nick.isEmpty ? nick : org)
                    if !display.isEmpty {
                        namesByPk[pk] = display
                        total += 1
                    }
                }
                sqlite3_finalize(s)
            }

            let emailSql = "SELECT ZOWNER, ZADDRESS FROM ZABCDEMAILADDRESS WHERE ZADDRESS IS NOT NULL"
            if sqlite3_prepare_v2(handle, emailSql, -1, &stmt, nil) == SQLITE_OK, let s = stmt {
                while sqlite3_step(s) == SQLITE_ROW {
                    let owner = sqlite3_column_int64(s, 0)
                    if let name = namesByPk[owner], let addr = colString(s, 1) {
                        let key = addr.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
                        if !key.isEmpty { newEmails[key] = name }
                    }
                }
                sqlite3_finalize(s)
            }

            let phoneSql = "SELECT ZOWNER, ZFULLNUMBER FROM ZABCDPHONENUMBER WHERE ZFULLNUMBER IS NOT NULL"
            if sqlite3_prepare_v2(handle, phoneSql, -1, &stmt, nil) == SQLITE_OK, let s = stmt {
                while sqlite3_step(s) == SQLITE_ROW {
                    let owner = sqlite3_column_int64(s, 0)
                    if let name = namesByPk[owner], let num = colString(s, 1) {
                        let key = normalizePhone(num)
                        if key.count >= 7 { newPhones[key] = name }
                    }
                }
                sqlite3_finalize(s)
            }
        }

        lock.lock()
        loadAliasesLocked()
        self.byEmail = newEmails
        self.byPhone = newPhones
        self.count = total
        self.loadedAt = Date().timeIntervalSince1970
        lock.unlock()
    }

    func resolve(_ handle: String?) -> String? {
        guard let raw = handle?.trimmingCharacters(in: .whitespacesAndNewlines), !raw.isEmpty else {
            return nil
        }
        if Date().timeIntervalSince1970 - loadedAt > 300 {
            load()
        }
        lock.lock()
        defer { lock.unlock() }
        if raw.contains("@") {
            let key = raw.lowercased()
            return aliases[key] ?? byEmail[key]
        }
        let key = normalizePhone(raw)
        if key.count >= 7 {
            return aliases[key] ?? byPhone[key]
        }
        return nil
    }
}

private func colString(_ stmt: OpaquePointer, _ idx: Int32) -> String? {
    guard sqlite3_column_type(stmt, idx) != SQLITE_NULL,
          let ptr = sqlite3_column_text(stmt, idx) else { return nil }
    return String(cString: ptr)
}

private func colData(_ stmt: OpaquePointer, _ idx: Int32) -> Data? {
    guard sqlite3_column_type(stmt, idx) != SQLITE_NULL,
          let ptr = sqlite3_column_blob(stmt, idx) else { return nil }
    let len = Int(sqlite3_column_bytes(stmt, idx))
    guard len > 0 else { return nil }
    return Data(bytes: ptr, count: len)
}

private let appleEpochMs: Int64 = 978_307_200_000

private func appleDateToMs(_ raw: Int64) -> Int64 {
    if raw == 0 { return 0 }
    let mag = abs(raw)
    if mag > 100_000_000_000_000 {
        return appleEpochMs + raw / 1_000_000
    } else if mag > 100_000_000_000 {
        return appleEpochMs + raw / 1_000
    } else {
        return appleEpochMs + raw * 1_000
    }
}

private let tapbackLabels: [Int64: String] = [
    2000: "Loved a message",
    2001: "Liked a message",
    2002: "Disliked a message",
    2003: "Laughed at a message",
    2004: "Emphasized a message",
    2005: "Questioned a message",
    3000: "Removed heart reaction",
    3001: "Removed like reaction",
    3002: "Removed dislike reaction",
    3003: "Removed laugh reaction",
    3004: "Removed emphasis reaction",
    3005: "Removed question reaction",
]

func decodeAttributedBody(_ data: Data?) -> String? {
    guard let data, data.count >= 8 else { return nil }
    let bytes = [UInt8](data)
    let dictMarker = Data("NSDictionary".utf8)
    let markers = [Data("NSMutableString".utf8), Data("NSString".utf8)]

    func isUsable(_ s: String) -> Bool {
        !s.isEmpty && s.unicodeScalars.contains { !CharacterSet.controlCharacters.contains($0) }
    }

    func decodeLengthPrefixed(at prefixIndex: Int) -> String? {
        var lenPos = prefixIndex + 1
        guard lenPos < bytes.count else { return nil }
        let first = Int(bytes[lenPos])
        let strLen: Int
        if first < 0x80 {
            strLen = first
            lenPos += 1
        } else if first == 0x81, lenPos + 3 <= bytes.count {
            strLen = Int(bytes[lenPos + 1]) | (Int(bytes[lenPos + 2]) << 8)
            lenPos += 3
        } else if first == 0x82, lenPos + 4 <= bytes.count {
            strLen = Int(bytes[lenPos + 1])
                | (Int(bytes[lenPos + 2]) << 8)
                | (Int(bytes[lenPos + 3]) << 16)
            lenPos += 4
        } else if first == 0x83, lenPos + 5 <= bytes.count {
            strLen = Int(bytes[lenPos + 1])
                | (Int(bytes[lenPos + 2]) << 8)
                | (Int(bytes[lenPos + 3]) << 16)
                | (Int(bytes[lenPos + 4]) << 24)
            lenPos += 5
        } else {
            return nil
        }
        guard strLen > 0, strLen <= bytes.count - lenPos else { return nil }
        let slice = Data(bytes[lenPos..<(lenPos + strLen)])
        guard let decoded = String(data: slice, encoding: .utf8), isUsable(decoded) else {
            return nil
        }
        return decoded
    }

    for marker in markers {
        var searchStart = data.startIndex
        while let range = data.range(of: marker, options: [], in: searchStart..<data.endIndex) {
            let start = range.upperBound
            var limit = min(bytes.count, start + 64)
            if let dictRange = data.range(of: dictMarker, options: [], in: start..<limit) {
                limit = dictRange.lowerBound
            }

            // Prefer 0x2b ('+') length-prefixed UTF-8 payload, then fall back to 0x2a ('*').
            for prefixByte: UInt8 in [0x2b, 0x2a] {
                var i = start
                while i < limit {
                    if bytes[i] == prefixByte, let decoded = decodeLengthPrefixed(at: i) {
                        return decoded
                    }
                    i += 1
                }
            }

            searchStart = range.upperBound
        }
    }

    return nil
}

private func cleanMessageText(text: String?, attrBody: Data?, associatedType: Int64) -> String {
    var result = text ?? ""
    if result.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
        result = decodeAttributedBody(attrBody) ?? ""
    }
    if !result.isEmpty {
        result = result
            .replacingOccurrences(of: "\u{FFFC}", with: "")
            .replacingOccurrences(of: "\u{FFFD}", with: "")
            .trimmingCharacters(in: .whitespacesAndNewlines)
    }
    if result.isEmpty, let label = tapbackLabels[associatedType] {
        return label
    }
    return result
}

final class MessagesStore {
    let contacts: ContactBook
    private var db: OpaquePointer?
    private let queue = DispatchQueue(label: "app.cobalt.sqlite")
    private var readState: [String: Int64] = [:]
    private var hasDateEditedColumn: Bool? = nil

    init(contacts: ContactBook) {
        self.contacts = contacts
        if let data = FileManager.default.contents(atPath: CobaltPaths.readStateFile),
           let dict = try? JSONDecoder().decode([String: Int64].self, from: data) {
            self.readState = dict
        }
        _ = openIfNeeded()
    }

    func markChatRead(chatId: Int64, lastRowId: Int64) {
        queue.sync {
            let key = String(chatId)
            var target = lastRowId
            if target <= 0, let h = openIfNeeded() {
                var stmt: OpaquePointer?
                if sqlite3_prepare_v2(h, "SELECT MAX(message_id) FROM chat_message_join WHERE chat_id = ?", -1, &stmt, nil) == SQLITE_OK,
                   let s = stmt {
                    sqlite3_bind_int64(s, 1, chatId)
                    if sqlite3_step(s) == SQLITE_ROW {
                        target = sqlite3_column_int64(s, 0)
                    }
                    sqlite3_finalize(s)
                }
            }
            let current = readState[key] ?? 0
            if target > current {
                readState[key] = target
                CobaltPaths.ensureDirs()
                if let data = try? JSONEncoder().encode(readState) {
                    FileManager.default.createFile(
                        atPath: CobaltPaths.readStateFile,
                        contents: data,
                        attributes: [.posixPermissions: 0o600]
                    )
                }
            }
        }
    }

    deinit {
        if let db { sqlite3_close(db) }
    }

    private func openIfNeeded() -> OpaquePointer? {
        if let db { return db }
        var handle: OpaquePointer?
        if sqlite3_open_v2(CobaltPaths.chatDb, &handle, SQLITE_OPEN_READONLY, nil) == SQLITE_OK,
           let h = handle {
            sqlite3_busy_timeout(h, 3000)
            self.db = h
            return h
        }
        if handle != nil { sqlite3_close(handle) }
        return nil
    }

    var isReadable: Bool {
        queue.sync { openIfNeeded() != nil }
    }

    func getLastRowId() -> Int64 {
        queue.sync {
            guard let h = openIfNeeded() else { return 0 }
            var stmt: OpaquePointer?
            defer { sqlite3_finalize(stmt) }
            guard sqlite3_prepare_v2(h, "SELECT MAX(ROWID) FROM message", -1, &stmt, nil) == SQLITE_OK,
                  let s = stmt, sqlite3_step(s) == SQLITE_ROW else { return 0 }
            return sqlite3_column_int64(s, 0)
        }
    }

    func getMessageCount() -> Int64 {
        queue.sync {
            guard let h = openIfNeeded() else { return 0 }
            var stmt: OpaquePointer?
            defer { sqlite3_finalize(stmt) }
            guard sqlite3_prepare_v2(h, "SELECT COUNT(*) FROM message", -1, &stmt, nil) == SQLITE_OK,
                  let s = stmt, sqlite3_step(s) == SQLITE_ROW else { return 0 }
            return sqlite3_column_int64(s, 0)
        }
    }

    private func participantsForChats(_ h: OpaquePointer, chatIds: [Int64]) -> [Int64: [[String: Any]]] {
        var map: [Int64: [[String: Any]]] = [:]
        guard !chatIds.isEmpty else { return map }
        let placeholders = Array(repeating: "?", count: chatIds.count).joined(separator: ",")
        let sql = """
            SELECT chj.chat_id, h.id, h.service
            FROM chat_handle_join chj
            JOIN handle h ON h.ROWID = chj.handle_id
            WHERE chj.chat_id IN (\(placeholders))
            """
        var stmt: OpaquePointer?
        defer { sqlite3_finalize(stmt) }
        guard sqlite3_prepare_v2(h, sql, -1, &stmt, nil) == SQLITE_OK, let s = stmt else { return map }
        for (idx, id) in chatIds.enumerated() {
            sqlite3_bind_int64(s, Int32(idx + 1), id)
        }
        while sqlite3_step(s) == SQLITE_ROW {
            let cid = sqlite3_column_int64(s, 0)
            let handle = colString(s, 1) ?? ""
            let service = colString(s, 2) ?? "iMessage"
            let display = contacts.resolve(handle) ?? handle
            map[cid, default: []].append([
                "handle": handle,
                "displayName": display,
                "service": service,
            ])
        }
        return map
    }

    private func attachmentsForMessages(_ h: OpaquePointer, messageIds: [Int64]) -> [Int64: [[String: Any]]] {
        var map: [Int64: [[String: Any]]] = [:]
        guard !messageIds.isEmpty else { return map }
        let placeholders = Array(repeating: "?", count: messageIds.count).joined(separator: ",")
        let sql = """
            SELECT maj.message_id, a.ROWID, a.guid, a.filename, a.mime_type, a.transfer_name, a.total_bytes
            FROM message_attachment_join maj
            JOIN attachment a ON a.ROWID = maj.attachment_id
            WHERE maj.message_id IN (\(placeholders))
            ORDER BY a.ROWID ASC
            """
        var stmt: OpaquePointer?
        defer { sqlite3_finalize(stmt) }
        guard sqlite3_prepare_v2(h, sql, -1, &stmt, nil) == SQLITE_OK, let s = stmt else { return map }
        for (idx, id) in messageIds.enumerated() {
            sqlite3_bind_int64(s, Int32(idx + 1), id)
        }
        while sqlite3_step(s) == SQLITE_ROW {
            let msgId = sqlite3_column_int64(s, 0)
            let attId = sqlite3_column_int64(s, 1)
            let guid = colString(s, 2) ?? ""
            let rawFile = colString(s, 3) ?? ""
            let mime = colString(s, 4) ?? ""
            let transfer = colString(s, 5) ?? ""
            let totalBytes = sqlite3_column_int64(s, 6)
            let filename = !transfer.isEmpty ? transfer : ((rawFile as NSString).lastPathComponent)
            let lower = (transfer + rawFile).lowercased()
            let isImage = mime.hasPrefix("image/")
                || lower.hasSuffix(".jpg") || lower.hasSuffix(".jpeg")
                || lower.hasSuffix(".png") || lower.hasSuffix(".gif")
                || lower.hasSuffix(".webp") || lower.hasSuffix(".heic")
                || lower.hasSuffix(".heif") || lower.hasSuffix(".tif")
                || lower.hasSuffix(".tiff")
            map[msgId, default: []].append([
                "id": attId,
                "guid": guid,
                "filename": filename.isEmpty ? "attachment" : filename,
                "mimeType": mime.isEmpty ? "application/octet-stream" : mime,
                "totalBytes": totalBytes,
                "isImage": isImage,
                "url": "/api/attachments/\(attId)",
            ])
        }
        return map
    }

    func listChats(limit: Int = 60, search: String = "") -> [[String: Any]] {
        queue.sync {
            guard let h = openIfNeeded() else { return [] }
            let needle = search.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
            let safeLimit = max(1, min(200, limit))
            let sqlLimit = needle.isEmpty ? safeLimit : 500
            let sql = """
                WITH last_msg AS (
                  SELECT cmj.chat_id, MAX(m.ROWID) AS last_rowid
                  FROM chat_message_join cmj
                  JOIN message m ON m.ROWID = cmj.message_id
                  WHERE m.associated_message_type = 0 OR m.associated_message_type IS NULL
                  GROUP BY cmj.chat_id
                ),
                unread AS (
                  SELECT cmj.chat_id, COUNT(*) AS unread_count
                  FROM chat_message_join cmj
                  JOIN message m ON m.ROWID = cmj.message_id
                  WHERE m.is_from_me = 0
                    AND m.is_read = 0
                    AND m.item_type = 0
                    AND (m.associated_message_type = 0 OR m.associated_message_type IS NULL)
                  GROUP BY cmj.chat_id
                )
                SELECT c.ROWID, c.guid, c.chat_identifier, c.display_name, c.style, c.service_name,
                       m.ROWID, m.text, m.attributedBody, m.date, m.is_from_me,
                       m.cache_has_attachments, m.associated_message_type,
                       COALESCE(u.unread_count, 0)
                FROM chat c
                JOIN last_msg lm ON lm.chat_id = c.ROWID
                JOIN message m ON m.ROWID = lm.last_rowid
                LEFT JOIN unread u ON u.chat_id = c.ROWID
                ORDER BY m.date DESC
                LIMIT ?
                """
            var stmt: OpaquePointer?
            defer { sqlite3_finalize(stmt) }
            guard sqlite3_prepare_v2(h, sql, -1, &stmt, nil) == SQLITE_OK, let s = stmt else { return [] }
            sqlite3_bind_int(s, 1, Int32(sqlLimit))

            struct RawChat {
                let id: Int64
                let guid: String
                let identifier: String
                let displayName: String
                let style: Int64
                let service: String
                let lastId: Int64
                let text: String
                let dateMs: Int64
                let isFromMe: Bool
                let hasAttachment: Bool
                let unread: Int64
            }
            var raw: [RawChat] = []
            while sqlite3_step(s) == SQLITE_ROW {
                let text = cleanMessageText(
                    text: colString(s, 7),
                    attrBody: colData(s, 8),
                    associatedType: sqlite3_column_int64(s, 12)
                )
                raw.append(RawChat(
                    id: sqlite3_column_int64(s, 0),
                    guid: colString(s, 1) ?? "",
                    identifier: colString(s, 2) ?? "",
                    displayName: colString(s, 3) ?? "",
                    style: sqlite3_column_int64(s, 4),
                    service: colString(s, 5) ?? "iMessage",
                    lastId: sqlite3_column_int64(s, 6),
                    text: text,
                    dateMs: appleDateToMs(sqlite3_column_int64(s, 9)),
                    isFromMe: sqlite3_column_int64(s, 10) != 0,
                    hasAttachment: sqlite3_column_int64(s, 11) != 0,
                    unread: sqlite3_column_int64(s, 13)
                ))
            }

            let participantsMap = participantsForChats(h, chatIds: raw.map(\.id))

            var chats: [[String: Any]] = []
            for r in raw {
                if chats.count >= safeLimit { break }
                let readUpTo = readState[String(r.id)] ?? 0
                let effectiveUnread: Int64 = (!r.isFromMe && r.lastId <= readUpTo) ? 0 : (readUpTo > 0 && r.lastId <= readUpTo ? 0 : r.unread)
                let parts = participantsMap[r.id] ?? []
                let isGroup = r.style == 43 || parts.count > 1
                var name = r.displayName.trimmingCharacters(in: .whitespacesAndNewlines)
                if name.isEmpty {
                    if parts.count == 1, let first = parts[0]["displayName"] as? String {
                        name = first
                    } else if parts.count > 1 {
                        name = parts.compactMap { ($0["displayName"] as? String)?.split(separator: " ").first.map(String.init) }.joined(separator: ", ")
                    } else {
                        name = contacts.resolve(r.identifier) ?? r.identifier
                    }
                }
                if name.isEmpty { name = "Unknown" }

                let preview = r.text.isEmpty && r.hasAttachment ? "Photo" : r.text
                if !needle.isEmpty {
                    let matchName = name.lowercased().contains(needle)
                    let matchId = r.identifier.lowercased().contains(needle)
                    let matchPreview = preview.lowercased().contains(needle)
                    let matchPart = parts.contains { p in
                        let dn = (p["displayName"] as? String ?? "").lowercased()
                        let hd = (p["handle"] as? String ?? "").lowercased()
                        return dn.contains(needle) || hd.contains(needle)
                    }
                    if !(matchName || matchId || matchPreview || matchPart) { continue }
                }

                chats.append([
                    "id": r.id,
                    "guid": r.guid,
                    "identifier": r.identifier,
                    "displayName": name,
                    "isGroup": isGroup,
                    "participants": parts,
                    "service": r.service,
                    "lastMessageId": r.lastId,
                    "lastMessageText": preview,
                    "lastMessageDate": r.dateMs,
                    "lastMessageIsFromMe": r.isFromMe,
                    "lastMessageHasAttachment": r.hasAttachment,
                    "unreadCount": effectiveUnread,
                ])
            }
            return chats
        }
    }

    func getChatById(_ chatId: Int64) -> (guid: String, identifier: String, isGroup: Bool, service: String)? {
        queue.sync {
            guard let h = openIfNeeded() else { return nil }
            let sql = "SELECT guid, chat_identifier, style, service_name FROM chat WHERE ROWID = ?"
            var stmt: OpaquePointer?
            defer { sqlite3_finalize(stmt) }
            guard sqlite3_prepare_v2(h, sql, -1, &stmt, nil) == SQLITE_OK, let s = stmt else { return nil }
            sqlite3_bind_int64(s, 1, chatId)
            guard sqlite3_step(s) == SQLITE_ROW else { return nil }
            let guid = colString(s, 0) ?? ""
            let identifier = colString(s, 1) ?? ""
            let style = sqlite3_column_int64(s, 2)
            let service = colString(s, 3) ?? "iMessage"
            return (guid, identifier, style == 43, service)
        }
    }

    func getChatMessages(chatId: Int64, limit: Int = 60, before: Int64 = 0) -> ([String: Any]) {
        queue.sync {
            guard let h = openIfNeeded() else { return ["messages": [], "hasMore": false] }
            let safeLimit = max(1, min(200, limit))
            let beforeSql = before > 0 ? "AND m.ROWID < ?" : ""
            let sql = """
                SELECT m.ROWID, m.guid, cmj.chat_id, m.text, m.attributedBody, m.date,
                       m.is_from_me, m.service, m.is_read, m.is_delivered, m.error,
                       m.associated_message_type, h.id
                FROM chat_message_join cmj
                JOIN message m ON m.ROWID = cmj.message_id
                LEFT JOIN handle h ON h.ROWID = m.handle_id
                WHERE cmj.chat_id = ?
                  AND (m.associated_message_type = 0 OR m.associated_message_type IS NULL)
                  AND m.item_type = 0
                  \(beforeSql)
                ORDER BY m.ROWID DESC
                LIMIT ?
                """
            var stmt: OpaquePointer?
            defer { sqlite3_finalize(stmt) }
            guard sqlite3_prepare_v2(h, sql, -1, &stmt, nil) == SQLITE_OK, let s = stmt else {
                return ["messages": [], "hasMore": false]
            }
            var bindIdx: Int32 = 1
            sqlite3_bind_int64(s, bindIdx, chatId); bindIdx += 1
            if before > 0 {
                sqlite3_bind_int64(s, bindIdx, before); bindIdx += 1
            }
            sqlite3_bind_int(s, bindIdx, Int32(safeLimit + 1))

            var rows: [[String: Any]] = []
            var ids: [Int64] = []
            while sqlite3_step(s) == SQLITE_ROW {
                let id = sqlite3_column_int64(s, 0)
                let isFromMe = sqlite3_column_int64(s, 6) != 0
                let senderHandle = isFromMe ? nil : colString(s, 12)
                let senderName = isFromMe ? "Me" : (contacts.resolve(senderHandle) ?? senderHandle ?? "Unknown")
                let text = cleanMessageText(
                    text: colString(s, 3),
                    attrBody: colData(s, 4),
                    associatedType: sqlite3_column_int64(s, 11)
                )
                ids.append(id)
                rows.append([
                    "id": id,
                    "guid": colString(s, 1) ?? "",
                    "chatId": chatId,
                    "chatGuid": NSNull(),
                    "text": text,
                    "date": appleDateToMs(sqlite3_column_int64(s, 5)),
                    "isFromMe": isFromMe,
                    "senderHandle": senderHandle ?? NSNull(),
                    "senderName": senderName,
                    "service": colString(s, 7) ?? "iMessage",
                    "isRead": sqlite3_column_int64(s, 8) != 0,
                    "isDelivered": sqlite3_column_int64(s, 9) != 0,
                    "error": sqlite3_column_int64(s, 10),
                    "associatedMessageType": sqlite3_column_int64(s, 11),
                ])
            }
            let hasMore = rows.count > safeLimit
            if hasMore {
                rows = Array(rows.prefix(safeLimit))
                ids = Array(ids.prefix(safeLimit))
            }
            rows.reverse()
            let attMap = attachmentsForMessages(h, messageIds: ids)
            let reactionMap = reactionsForMessages(h, chatId: chatId, parentGuids: rows.compactMap { $0["guid"] as? String })
            for i in rows.indices {
                let id = rows[i]["id"] as! Int64
                let guid = rows[i]["guid"] as? String ?? ""
                rows[i]["attachments"] = attMap[id] ?? []
                rows[i]["reactions"] = reactionMap[guid] ?? []
            }
            return ["messages": rows, "hasMore": hasMore]
        }
    }

    private func reactionKey(for type: Int64) -> (kind: String, isAdd: Bool)? {
        switch type {
        case 2000: return ("love", true)
        case 2001: return ("like", true)
        case 2002: return ("dislike", true)
        case 2003: return ("laugh", true)
        case 2004: return ("emphasize", true)
        case 2005: return ("question", true)
        case 3000: return ("love", false)
        case 3001: return ("like", false)
        case 3002: return ("dislike", false)
        case 3003: return ("laugh", false)
        case 3004: return ("emphasize", false)
        case 3005: return ("question", false)
        default: return nil
        }
    }

    private func normalizeAssociatedGuid(_ raw: String) -> String {
        if let slash = raw.range(of: "/"), raw.hasPrefix("p:") {
            return String(raw[slash.upperBound...])
        }
        if raw.hasPrefix("bp:") {
            return String(raw.dropFirst(3))
        }
        return raw
    }

    private func reactionsForMessages(_ h: OpaquePointer, chatId: Int64, parentGuids: [String]) -> [String: [[String: Any]]] {
        let wanted = Set(parentGuids.filter { !$0.isEmpty })
        guard !wanted.isEmpty else { return [:] }
        let sql = """
            SELECT m.associated_message_guid, m.associated_message_type, m.is_from_me, h.id
            FROM chat_message_join cmj
            JOIN message m ON m.ROWID = cmj.message_id
            LEFT JOIN handle h ON h.ROWID = m.handle_id
            WHERE cmj.chat_id = ?
              AND m.associated_message_type BETWEEN 2000 AND 3005
              AND m.associated_message_guid IS NOT NULL
            ORDER BY m.ROWID ASC
            """
        var stmt: OpaquePointer?
        defer { sqlite3_finalize(stmt) }
        guard sqlite3_prepare_v2(h, sql, -1, &stmt, nil) == SQLITE_OK, let s = stmt else { return [:] }
        sqlite3_bind_int64(s, 1, chatId)

        // parentGuid -> (senderKey -> reactionDict)
        var state: [String: [String: [String: Any]]] = [:]
        while sqlite3_step(s) == SQLITE_ROW {
            guard let rawGuid = colString(s, 0) else { continue }
            let targetGuid = normalizeAssociatedGuid(rawGuid)
            guard wanted.contains(targetGuid) else { continue }
            let assocType = sqlite3_column_int64(s, 1)
            guard let (kind, isAdd) = reactionKey(for: assocType) else { continue }
            let isFromMe = sqlite3_column_int64(s, 2) != 0
            let handle = isFromMe ? nil : colString(s, 3)
            let senderKey = isFromMe ? "__me__" : (handle ?? "unknown")
            let senderName = isFromMe ? "Me" : (contacts.resolve(handle) ?? handle ?? "Unknown")

            var mapForMsg = state[targetGuid] ?? [:]
            if isAdd {
                mapForMsg[senderKey] = [
                    "type": kind,
                    "isFromMe": isFromMe,
                    "senderName": senderName,
                ]
            } else {
                mapForMsg.removeValue(forKey: senderKey)
            }
            state[targetGuid] = mapForMsg
        }

        var result: [String: [[String: Any]]] = [:]
        for (guid, senderMap) in state where !senderMap.isEmpty {
            result[guid] = Array(senderMap.values)
        }
        return result
    }

    func getNewTapbackChatsSince(_ lastRowId: Int64) -> (maxRowId: Int64, chatIds: Set<Int64>) {
        queue.sync {
            guard let h = openIfNeeded() else { return (lastRowId, []) }
            let sql = """
                SELECT m.ROWID, cmj.chat_id
                FROM message m
                LEFT JOIN chat_message_join cmj ON cmj.message_id = m.ROWID
                WHERE m.ROWID > ?
                  AND m.associated_message_type BETWEEN 2000 AND 3005
                ORDER BY m.ROWID ASC
                """
            var stmt: OpaquePointer?
            defer { sqlite3_finalize(stmt) }
            guard sqlite3_prepare_v2(h, sql, -1, &stmt, nil) == SQLITE_OK, let s = stmt else {
                return (lastRowId, [])
            }
            sqlite3_bind_int64(s, 1, lastRowId)
            var maxId = lastRowId
            var cids = Set<Int64>()
            while sqlite3_step(s) == SQLITE_ROW {
                let rid = sqlite3_column_int64(s, 0)
                let cid = sqlite3_column_int64(s, 1)
                if rid > maxId { maxId = rid }
                if cid > 0 { cids.insert(cid) }
            }
            return (maxId, cids)
        }
    }

    private func hasDateEdited(_ h: OpaquePointer) -> Bool {
        if let cached = hasDateEditedColumn { return cached }
        var stmt: OpaquePointer?
        defer { sqlite3_finalize(stmt) }
        var found = false
        if sqlite3_prepare_v2(h, "PRAGMA table_info(message)", -1, &stmt, nil) == SQLITE_OK, let s = stmt {
            while sqlite3_step(s) == SQLITE_ROW {
                if colString(s, 1) == "date_edited" {
                    found = true
                    break
                }
            }
        }
        hasDateEditedColumn = found
        return found
    }

    func getRecentMessageStates(limit: Int = 40) -> [[String: Any]] {
        queue.sync {
            guard let h = openIfNeeded() else { return [] }
            let safeLimit = max(1, min(200, limit))
            let dateEditedExpr = hasDateEdited(h) ? "COALESCE(m.date_edited, 0)" : "0"
            let sql = """
                SELECT m.ROWID, cmj.chat_id, m.is_read, m.is_delivered, m.error, \(dateEditedExpr)
                FROM message m
                LEFT JOIN chat_message_join cmj ON cmj.message_id = m.ROWID
                WHERE m.item_type = 0
                  AND (m.associated_message_type = 0 OR m.associated_message_type IS NULL)
                ORDER BY m.ROWID DESC
                LIMIT ?
                """
            var stmt: OpaquePointer?
            defer { sqlite3_finalize(stmt) }
            guard sqlite3_prepare_v2(h, sql, -1, &stmt, nil) == SQLITE_OK, let s = stmt else { return [] }
            sqlite3_bind_int(s, 1, Int32(safeLimit))

            var rows: [[String: Any]] = []
            while sqlite3_step(s) == SQLITE_ROW {
                rows.append([
                    "id": sqlite3_column_int64(s, 0),
                    "chatId": sqlite3_column_int64(s, 1),
                    "isRead": sqlite3_column_int64(s, 2) != 0,
                    "isDelivered": sqlite3_column_int64(s, 3) != 0,
                    "error": sqlite3_column_int64(s, 4),
                    "dateEdited": sqlite3_column_int64(s, 5),
                ])
            }
            return rows
        }
    }

    func getMessagesSince(_ lastRowId: Int64) -> [[String: Any]] {
        queue.sync {
            guard let h = openIfNeeded() else { return [] }
            let sql = """
                SELECT m.ROWID, m.guid, cmj.chat_id, c.guid, m.text, m.attributedBody, m.date,
                       m.is_from_me, m.service, m.is_read, m.is_delivered, m.error,
                       m.associated_message_type, h.id
                FROM message m
                LEFT JOIN chat_message_join cmj ON cmj.message_id = m.ROWID
                LEFT JOIN chat c ON c.ROWID = cmj.chat_id
                LEFT JOIN handle h ON h.ROWID = m.handle_id
                WHERE m.ROWID > ?
                  AND (m.associated_message_type = 0 OR m.associated_message_type IS NULL)
                  AND m.item_type = 0
                ORDER BY m.ROWID ASC
                """
            var stmt: OpaquePointer?
            defer { sqlite3_finalize(stmt) }
            guard sqlite3_prepare_v2(h, sql, -1, &stmt, nil) == SQLITE_OK, let s = stmt else { return [] }
            sqlite3_bind_int64(s, 1, lastRowId)

            var rows: [[String: Any]] = []
            var ids: [Int64] = []
            while sqlite3_step(s) == SQLITE_ROW {
                let id = sqlite3_column_int64(s, 0)
                let isFromMe = sqlite3_column_int64(s, 7) != 0
                let senderHandle = isFromMe ? nil : colString(s, 13)
                let senderName = isFromMe ? "Me" : (contacts.resolve(senderHandle) ?? senderHandle ?? "Unknown")
                let text = cleanMessageText(
                    text: colString(s, 4),
                    attrBody: colData(s, 5),
                    associatedType: sqlite3_column_int64(s, 12)
                )
                ids.append(id)
                rows.append([
                    "id": id,
                    "guid": colString(s, 1) ?? "",
                    "chatId": sqlite3_column_int64(s, 2),
                    "chatGuid": colString(s, 3) ?? NSNull(),
                    "text": text,
                    "date": appleDateToMs(sqlite3_column_int64(s, 6)),
                    "isFromMe": isFromMe,
                    "senderHandle": senderHandle ?? NSNull(),
                    "senderName": senderName,
                    "service": colString(s, 8) ?? "iMessage",
                    "isRead": sqlite3_column_int64(s, 9) != 0,
                    "isDelivered": sqlite3_column_int64(s, 10) != 0,
                    "error": sqlite3_column_int64(s, 11),
                    "associatedMessageType": sqlite3_column_int64(s, 12),
                ])
            }
            let attMap = attachmentsForMessages(h, messageIds: ids)
            for i in rows.indices {
                let id = rows[i]["id"] as! Int64
                rows[i]["attachments"] = attMap[id] ?? []
            }
            return rows
        }
    }

    func prepareAttachmentFile(id: Int64) -> (filePath: String, mimeType: String)? {
        let row: (String, String)? = queue.sync {
            guard let h = openIfNeeded() else { return nil }
            let sql = "SELECT filename, mime_type FROM attachment WHERE ROWID = ?"
            var stmt: OpaquePointer?
            defer { sqlite3_finalize(stmt) }
            guard sqlite3_prepare_v2(h, sql, -1, &stmt, nil) == SQLITE_OK, let s = stmt else { return nil }
            sqlite3_bind_int64(s, 1, id)
            guard sqlite3_step(s) == SQLITE_ROW else { return nil }
            let raw = colString(s, 0) ?? ""
            let mime = colString(s, 1) ?? "application/octet-stream"
            return (raw, mime)
        }
        guard let (raw, mime) = row, !raw.isEmpty else { return nil }
        let expanded = raw.hasPrefix("~/")
            ? CobaltPaths.home + String(raw.dropFirst())
            : raw
        let rootReal = URL(fileURLWithPath: CobaltPaths.attachmentsDir).resolvingSymlinksInPath().path
        let fileReal = URL(fileURLWithPath: expanded).resolvingSymlinksInPath().path
        guard fileReal.hasPrefix(rootReal + "/"),
              FileManager.default.fileExists(atPath: fileReal) else { return nil }

        let lower = fileReal.lowercased()
        let lowerMime = mime.lowercased()
        let shouldTranscode = lowerMime == "image/heic" || lowerMime == "image/heif"
            || lowerMime == "image/tiff" || lower.hasSuffix(".heic")
            || lower.hasSuffix(".heif") || lower.hasSuffix(".tif")
            || lower.hasSuffix(".tiff")

        if shouldTranscode {
            let outPath = CobaltPaths.cacheDir + "/att-\(id).jpg"
            if FileManager.default.fileExists(atPath: outPath) {
                return (outPath, "image/jpeg")
            }
            let p = Process()
            p.executableURL = URL(fileURLWithPath: "/usr/bin/sips")
            p.arguments = ["-s", "format", "jpeg", "-s", "formatOptions", "82", fileReal, "--out", outPath]
            p.standardOutput = FileHandle.nullDevice
            p.standardError = FileHandle.nullDevice
            try? p.run()
            p.waitUntilExit()
            if FileManager.default.fileExists(atPath: outPath) {
                return (outPath, "image/jpeg")
            }
        }
        return (fileReal, mime)
    }
}
