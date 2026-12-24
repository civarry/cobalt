import Foundation

enum MessageSender {
    private static let sendByChatGuid = """
        on run argv
          set chatGuid to item 1 of argv
          set msgText to item 2 of argv
          tell application "Messages"
            set targetChat to chat id chatGuid
            send msgText to targetChat
          end tell
        end run
        """

    private static let sendByHandle = """
        on run argv
          set targetHandle to item 1 of argv
          set msgText to item 2 of argv
          set wantedService to item 3 of argv
          tell application "Messages"
            if wantedService is "SMS" then
              set targetService to 1st account whose service type = SMS
            else
              set targetService to 1st account whose service type = iMessage
            end if
            set targetBuddy to participant targetHandle of targetService
            send msgText to targetBuddy
          end tell
        end run
        """

    private static let sendFileByChatGuid = """
        on run argv
          set chatGuid to item 1 of argv
          set filePath to item 2 of argv
          tell application "Messages"
            set targetChat to chat id chatGuid
            set imageFile to (POSIX file filePath) as alias
            send imageFile to targetChat
          end tell
        end run
        """

    private static let sendFileByHandle = """
        on run argv
          set targetHandle to item 1 of argv
          set filePath to item 2 of argv
          tell application "Messages"
            set targetService to 1st account whose service type = iMessage
            set targetBuddy to participant targetHandle of targetService
            set imageFile to (POSIX file filePath) as alias
            send imageFile to targetBuddy
          end tell
        end run
        """

    private static func runOsascript(_ script: String, args: [String]) throws {
        let p = Process()
        p.executableURL = URL(fileURLWithPath: "/usr/bin/osascript")
        p.arguments = ["-e", script] + args
        let errPipe = Pipe()
        p.standardOutput = FileHandle.nullDevice
        p.standardError = errPipe
        try p.run()
        p.waitUntilExit()
        if p.terminationStatus != 0 {
            let errData = errPipe.fileHandleForReading.readDataToEndOfFile()
            let errText = String(data: errData, encoding: .utf8)?
                .trimmingCharacters(in: .whitespacesAndNewlines) ?? "AppleScript failed"
            throw NSError(domain: "CobaltSender", code: Int(p.terminationStatus), userInfo: [
                NSLocalizedDescriptionKey: errText
            ])
        }
    }

    static func sendText(chat: (guid: String, identifier: String, isGroup: Bool, service: String), text: String) throws {
        let body = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !body.isEmpty else {
            throw NSError(domain: "CobaltSender", code: 400, userInfo: [NSLocalizedDescriptionKey: "Message text cannot be empty"])
        }
        if !chat.guid.isEmpty {
            do {
                try runOsascript(sendByChatGuid, args: [chat.guid, body])
                return
            } catch {
                if !chat.isGroup && !chat.identifier.isEmpty {
                    try sendTextToHandle(chat.identifier, text: body, service: chat.service)
                    return
                }
                throw error
            }
        }
        if !chat.identifier.isEmpty {
            try sendTextToHandle(chat.identifier, text: body, service: chat.service)
            return
        }
        throw NSError(domain: "CobaltSender", code: 400, userInfo: [NSLocalizedDescriptionKey: "Chat has no identifier"])
    }

    static func sendTextToHandle(_ handle: String, text: String, service: String = "iMessage") throws {
        let target = handle.trimmingCharacters(in: .whitespacesAndNewlines)
        let body = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !target.isEmpty, !body.isEmpty else {
            throw NSError(domain: "CobaltSender", code: 400, userInfo: [NSLocalizedDescriptionKey: "Recipient and message are required"])
        }
        try runOsascript(sendByHandle, args: [target, body, service == "SMS" ? "SMS" : "iMessage"])
    }

    private static func pruneOldUploads() {
        let fm = FileManager.default
        guard let entries = try? fm.contentsOfDirectory(atPath: CobaltPaths.uploadDir) else { return }
        let cutoff = Date().addingTimeInterval(-7200)
        for entry in entries {
            let full = CobaltPaths.uploadDir + "/" + entry
            if let attrs = try? fm.attributesOfItem(atPath: full),
               let mtime = attrs[.modificationDate] as? Date,
               mtime < cutoff {
                try? fm.removeItem(atPath: full)
            }
        }
    }

    static func sendAttachment(
        chat: (guid: String, identifier: String, isGroup: Bool, service: String),
        filename: String,
        dataBase64: String,
        caption: String?
    ) throws {
        guard let data = Data(base64Encoded: dataBase64, options: .ignoreUnknownCharacters), !data.isEmpty else {
            throw NSError(domain: "CobaltSender", code: 400, userInfo: [NSLocalizedDescriptionKey: "Invalid attachment data"])
        }
        if data.count > 25 * 1024 * 1024 {
            throw NSError(domain: "CobaltSender", code: 413, userInfo: [NSLocalizedDescriptionKey: "Attachment exceeds 25 MB limit"])
        }

        CobaltPaths.ensureDirs()
        pruneOldUploads()

        let base = (filename as NSString).lastPathComponent
        let ext = (base as NSString).pathExtension.isEmpty ? "jpg" : (base as NSString).pathExtension
        let shortId = String(Int64(Date().timeIntervalSince1970 * 1000) % 1_000_000)
        let tempPath = CobaltPaths.uploadDir + "/photo-\(shortId).\(ext)"
        let ok = FileManager.default.createFile(
            atPath: tempPath,
            contents: data,
            attributes: [.posixPermissions: 0o644]
        )
        guard ok else {
            throw NSError(domain: "CobaltSender", code: 500, userInfo: [NSLocalizedDescriptionKey: "Could not save temp upload"])
        }

        if !chat.guid.isEmpty {
            do {
                try runOsascript(sendFileByChatGuid, args: [chat.guid, tempPath])
            } catch {
                if !chat.isGroup && !chat.identifier.isEmpty {
                    try runOsascript(sendFileByHandle, args: [chat.identifier, tempPath])
                } else {
                    throw error
                }
            }
        } else if !chat.identifier.isEmpty {
            try runOsascript(sendFileByHandle, args: [chat.identifier, tempPath])
        } else {
            throw NSError(domain: "CobaltSender", code: 400, userInfo: [NSLocalizedDescriptionKey: "Chat has no identifier"])
        }

        if let cap = caption?.trimmingCharacters(in: .whitespacesAndNewlines), !cap.isEmpty {
            try sendText(chat: chat, text: cap)
        }
    }
}
