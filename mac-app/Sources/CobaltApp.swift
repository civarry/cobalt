import AppKit
import CoreImage
import ServiceManagement
import SwiftUI

final class CobaltController: ObservableObject {
    @Published var isRunning = false
    @Published var statusText = "Starting..."
    @Published var tailscaleInstalled = false
    @Published var tailscaleIp: String? = nil
    @Published var hasFullDiskAccess = false
    @Published var messageCount: Int64 = 0
    @Published var contactsCount: Int = 0
    @Published var apkBundled = false
    @Published var connectedClients = 0
    @Published var lastClientAt: Date? = nil
    @Published var launchAtLogin = (SMAppService.mainApp.status == .enabled)

    func toggleLaunchAtLogin() {
        do {
            if SMAppService.mainApp.status == .enabled {
                try SMAppService.mainApp.unregister()
                launchAtLogin = false
            } else {
                try SMAppService.mainApp.register()
                launchAtLogin = true
            }
        } catch {
            NSLog("Cobalt launch at login toggle failed: %@", error.localizedDescription)
        }
    }

    let config: CobaltConfig
    private let contacts = ContactBook()
    private let store: MessagesStore
    private let server: BridgeServer

    init() {
        self.config = CobaltPaths.loadOrCreateConfig()
        self.store = MessagesStore(contacts: contacts)
        self.server = BridgeServer(config: config, store: store)
        self.apkBundled = CobaltPaths.bundledApkPath() != nil
        self.server.onClientsChanged = { [weak self] count, last in
            DispatchQueue.main.async {
                withAnimation(.easeInOut(duration: 0.25)) {
                    self?.connectedClients = count
                    self?.lastClientAt = last
                }
            }
        }
        restart()
    }

    var isPhoneConnected: Bool {
        if connectedClients > 0 { return true }
        if let last = lastClientAt, Date().timeIntervalSince(last) < 60 {
            return true
        }
        return false
    }

    var bridgeUrl: String {
        if let ip = tailscaleIp, !ip.isEmpty {
            return "http://\(ip):\(config.port)"
        }
        return "http://127.0.0.1:\(config.port)"
    }

    var apkDownloadUrl: String {
        guard apkBundled, let ip = tailscaleIp, !ip.isEmpty else { return "" }
        return "http://\(ip):\(config.port)/download/cobalt.apk"
    }

    var pairUri: String {
        guard tailscaleIp != nil else { return "" }
        let encUrl = bridgeUrl.addingPercentEncoding(withAllowedCharacters: .urlQueryAllowed) ?? bridgeUrl
        let encToken = config.token.addingPercentEncoding(withAllowedCharacters: .urlQueryAllowed) ?? config.token
        return "cobalt://pair?url=\(encUrl)&token=\(encToken)"
    }

    func restart() {
        let fda = CobaltPaths.hasFullDiskAccess()
        let tsInstalled = CobaltPaths.isTailscaleInstalled()
        let tsIp = CobaltPaths.getTailscaleIPv4()

        DispatchQueue.main.async {
            self.hasFullDiskAccess = fda
            self.tailscaleInstalled = tsInstalled
            self.tailscaleIp = tsIp
            self.apkBundled = CobaltPaths.bundledApkPath() != nil
        }

        server.start(tailscaleIp: tsIp)

        DispatchQueue.main.async {
            let bound = self.server.boundHostCount > 0
            self.isRunning = bound
            self.messageCount = fda ? self.store.getMessageCount() : 0
            self.contactsCount = self.contacts.count
            if !bound {
                self.statusText = "Port \(self.config.port) in use"
            } else if !fda {
                self.statusText = "Needs Full Disk Access"
            } else if tsIp == nil {
                self.statusText = "Tailscale off"
            } else {
                self.statusText = "Ready on Tailscale"
            }
        }
    }

    func stop() {
        server.stop()
        DispatchQueue.main.async {
            self.isRunning = false
            self.statusText = "Stopped"
        }
    }

    func openFullDiskAccessSettings() {
        if let url = URL(string: "x-apple.systempreferences:com.apple.preference.security?Privacy_AllFiles") {
            NSWorkspace.shared.open(url)
        }
    }

    func openTailscaleApp() {
        let appUrl = URL(fileURLWithPath: "/Applications/Tailscale.app")
        if FileManager.default.fileExists(atPath: appUrl.path) {
            NSWorkspace.shared.openApplication(at: appUrl, configuration: NSWorkspace.OpenConfiguration())
        } else {
            openUrl("https://tailscale.com/download/mac")
        }
    }

    func openUrl(_ string: String) {
        if let url = URL(string: string) {
            NSWorkspace.shared.open(url)
        }
    }
}

func makeQRCodeImage(_ text: String, size: CGFloat = 200) -> NSImage? {
    guard let data = text.data(using: .utf8),
          let filter = CIFilter(name: "CIQRCodeGenerator") else { return nil }
    filter.setValue(data, forKey: "inputMessage")
    filter.setValue("M", forKey: "inputCorrectionLevel")
    guard let output = filter.outputImage else { return nil }
    let scale = size / max(output.extent.width, 1)
    let scaled = output.transformed(by: CGAffineTransform(scaleX: scale, y: scale))
    let rep = NSCIImageRep(ciImage: scaled)
    let img = NSImage(size: rep.size)
    img.addRepresentation(rep)
    return img
}

struct TailscaleGuideSheet: View {
    @ObservedObject var controller: CobaltController
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        VStack(alignment: .leading, spacing: 14) {
            HStack {
                VStack(alignment: .leading, spacing: 2) {
                    Text("Tailscale Setup Guide")
                        .font(.system(size: 19, weight: .bold))
                    Text("Keeps your messages private between your Mac and Android phone.")
                        .font(.system(size: 12))
                        .foregroundColor(.secondary)
                }
                Spacer()
                Button("Done") { dismiss() }
                    .keyboardShortcut(.defaultAction)
            }

            guideStep(
                number: "1",
                title: "Install Tailscale on this Mac",
                detail: "Download Tailscale for macOS, open it, and sign in with your Google, Apple, or GitHub account.",
                buttonTitle: controller.tailscaleInstalled ? "Open Tailscale" : "Download for Mac",
                action: { controller.openTailscaleApp() }
            )

            guideStep(
                number: "2",
                title: "Install Tailscale on your Android phone",
                detail: "Get Tailscale from Google Play, sign in with the exact same account, and turn it on.",
                buttonTitle: "Android Download",
                action: { controller.openUrl("https://tailscale.com/download/android") }
            )

            guideStep(
                number: "3",
                title: "Refresh Cobalt",
                detail: "Once both devices are connected in Tailscale, click Refresh so Cobalt binds to your private Tailscale IP.",
                buttonTitle: "Refresh Status",
                action: { controller.restart() }
            )

            VStack(alignment: .leading, spacing: 4) {
                Text("Why Tailscale?")
                    .font(.system(size: 12, weight: .semibold))
                Text("Cobalt never opens router ports or exposes your messages to local Wi-Fi or the public internet. Only your signed-in Tailscale devices can reach this Mac.")
                    .font(.system(size: 11))
                    .foregroundColor(.secondary)
            }
            .padding(12)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(Color.accentColor.opacity(0.08))
            .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
        }
        .padding(22)
        .frame(width: 500)
    }

    private func guideStep(
        number: String,
        title: String,
        detail: String,
        buttonTitle: String,
        action: @escaping () -> Void
    ) -> some View {
        HStack(alignment: .top, spacing: 12) {
            Text(number)
                .font(.system(size: 13, weight: .bold))
                .foregroundColor(.white)
                .frame(width: 24, height: 24)
                .background(Color.accentColor)
                .clipShape(Circle())
            VStack(alignment: .leading, spacing: 4) {
                Text(title)
                    .font(.system(size: 13, weight: .semibold))
                Text(detail)
                    .font(.system(size: 12))
                    .foregroundColor(.secondary)
                Button(buttonTitle, action: action)
                    .controlSize(.small)
                    .padding(.top, 2)
            }
            Spacer()
        }
        .padding(12)
        .background(Color.primary.opacity(0.04))
        .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
    }
}

struct ContentView: View {
    @ObservedObject var controller: CobaltController
    @State private var copiedField: String? = nil
    @State private var showTailscaleGuide = false
    @State private var showPairingOverride = false
    @State private var qrStep = 1

    private var showingConnectedPage: Bool {
        controller.isPhoneConnected && !showPairingOverride
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 14) {
            // Header
            HStack(spacing: 12) {
                if let appIcon = NSApp.applicationIconImage {
                    Image(nsImage: appIcon)
                        .resizable()
                        .interpolation(.high)
                        .frame(width: 44, height: 44)
                } else {
                    Image(systemName: "bubble.left.and.bubble.right.fill")
                        .font(.system(size: 20))
                        .foregroundColor(.white)
                        .frame(width: 44, height: 44)
                        .background(
                            LinearGradient(
                                colors: [
                                    Color(red: 0.14, green: 0.49, blue: 1.0),
                                    Color(red: 0.02, green: 0.28, blue: 0.78),
                                ],
                                startPoint: .top,
                                endPoint: .bottom
                            )
                        )
                        .clipShape(RoundedRectangle(cornerRadius: 11, style: .continuous))
                }

                VStack(alignment: .leading, spacing: 2) {
                    Text("Cobalt")
                        .font(.system(size: 20, weight: .bold))
                    Text(showingConnectedPage
                        ? "Connected over Tailscale"
                        : "Private Android bridge")
                        .font(.system(size: 11.5))
                        .foregroundColor(.secondary)
                }

                Spacer()

                HStack(spacing: 6) {
                    Circle()
                        .fill(controller.isPhoneConnected || (controller.isRunning && controller.hasFullDiskAccess && controller.tailscaleIp != nil) ? Color.green : Color.orange)
                        .frame(width: 7, height: 7)
                    Text(showingConnectedPage ? "Connected" : controller.statusText)
                        .font(.system(size: 11, weight: .medium))
                        .lineLimit(1)
                }
                .padding(.horizontal, 9)
                .padding(.vertical, 4)
                .background(Color.primary.opacity(0.06))
                .clipShape(Capsule())
            }

            if !controller.hasFullDiskAccess {
                bannerRow(
                    icon: "lock.shield.fill",
                    text: "Enable Full Disk Access for Cobalt.",
                    buttonTitle: "Open Settings",
                    action: { controller.openFullDiskAccessSettings() }
                )
            } else if controller.tailscaleIp == nil {
                bannerRow(
                    icon: "network.slash",
                    text: controller.tailscaleInstalled
                        ? "Turn on Tailscale to connect."
                        : "Install Tailscale for private access.",
                    buttonTitle: "Guide",
                    action: { showTailscaleGuide = true }
                )
            }

            // Center content fills the square evenly
            Group {
                if showingConnectedPage {
                    connectedDashboard
                        .transition(.opacity.combined(with: .scale(scale: 0.98)))
                } else {
                    qrPairingSection
                        .transition(.opacity.combined(with: .scale(scale: 0.98)))
                }
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)

            // Compact footer
            VStack(spacing: 8) {
                HStack(spacing: 6) {
                    if showingConnectedPage {
                        Button("Pair Device") {
                            withAnimation(.easeInOut(duration: 0.2)) {
                                showPairingOverride = true
                            }
                        }
                        .controlSize(.small)
                    } else if controller.isPhoneConnected {
                        Button("Status") {
                            withAnimation(.easeInOut(duration: 0.2)) {
                                showPairingOverride = false
                            }
                        }
                        .controlSize(.small)
                    }

                    Button(copiedField == "url" ? "Copied" : "Copy URL") {
                        copyToClipboard(controller.bridgeUrl, key: "url")
                    }
                    .controlSize(.small)

                    Button(copiedField == "token" ? "Copied" : "Token") {
                        copyToClipboard(controller.config.token, key: "token")
                    }
                    .controlSize(.small)

                    Spacer()

                    Button("Guide") {
                        showTailscaleGuide = true
                    }
                    .controlSize(.small)

                    Button("Refresh") {
                        controller.restart()
                    }
                    .controlSize(.small)
                }

                HStack {
                    if controller.hasFullDiskAccess {
                        Text("\(controller.messageCount) msgs")
                            .font(.system(size: 10.5))
                            .foregroundColor(.secondary)
                    }
                    Spacer()
                    if let ip = controller.tailscaleIp {
                        Text("\(ip):\(String(controller.config.port))")
                            .font(.system(size: 10.5, design: .monospaced))
                            .foregroundColor(.secondary)
                    }
                }
            }
        }
        .padding(18)
        .frame(width: 500, height: 500)
        .animation(.easeInOut(duration: 0.25), value: showingConnectedPage)
        .sheet(isPresented: $showTailscaleGuide) {
            TailscaleGuideSheet(controller: controller)
        }
    }

    private var qrPairingSection: some View {
        VStack(spacing: 12) {
            Picker("Step", selection: $qrStep) {
                Text("1. Install APK").tag(1)
                Text("2. Pair Phone").tag(2)
            }
            .pickerStyle(.segmented)
            .labelsHidden()
            .frame(maxWidth: 260)

            if qrStep == 1 {
                qrCard(
                    step: "STEP 1",
                    title: "Install Android App",
                    subtitle: "Scan with your phone camera to download Cobalt from this Mac.",
                    payload: controller.apkDownloadUrl,
                    emptyHint: controller.apkBundled
                        ? "Turn on Tailscale to generate QR"
                        : "APK not bundled in this build"
                )
            } else {
                qrCard(
                    step: "STEP 2",
                    title: "Scan to Pair",
                    subtitle: "Open Cobalt on Android, tap Scan QR Code, and scan this.",
                    payload: controller.pairUri,
                    emptyHint: "Turn on Tailscale to generate QR"
                )
            }
        }
    }

    private var connectedDashboard: some View {
        VStack(spacing: 12) {
            HStack(spacing: 14) {
                ZStack {
                    Circle()
                        .fill(Color.green.opacity(0.16))
                        .frame(width: 50, height: 50)
                    Image(systemName: "checkmark.circle.fill")
                        .font(.system(size: 26))
                        .foregroundColor(.green)
                }

                VStack(alignment: .leading, spacing: 3) {
                    Text(controller.connectedClients > 1
                        ? "\(controller.connectedClients) devices connected"
                        : "Phone connected")
                        .font(.system(size: 16, weight: .semibold))
                    Text("Live sync is active over Tailscale. You can close this window and Cobalt stays in the menu bar.")
                        .font(.system(size: 11.5))
                        .foregroundColor(.secondary)
                        .fixedSize(horizontal: false, vertical: true)
                }
                Spacer()
            }
            .padding(16)
            .background(Color.primary.opacity(0.04))
            .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))

            HStack(spacing: 10) {
                statCard(
                    title: "Messages",
                    value: controller.hasFullDiskAccess ? "\(controller.messageCount)" : "Pending",
                    icon: "bubble.left.and.bubble.right.fill"
                )
                statCard(
                    title: "Contacts",
                    value: "\(controller.contactsCount)",
                    icon: "person.2.fill"
                )
            }

            statCard(
                title: "Last Activity",
                value: formattedLastActivity,
                icon: "clock.fill"
            )
        }
    }

    private var formattedLastActivity: String {
        guard let date = controller.lastClientAt else { return "Just now" }
        let df = DateFormatter()
        df.timeStyle = .short
        return df.string(from: date)
    }

    private func statCard(title: String, value: String, icon: String) -> some View {
        VStack(alignment: .leading, spacing: 6) {
            HStack(spacing: 6) {
                Image(systemName: icon)
                    .font(.system(size: 11))
                    .foregroundColor(.accentColor)
                Text(title)
                    .font(.system(size: 11, weight: .medium))
                    .foregroundColor(.secondary)
            }
            Text(value)
                .font(.system(size: 20, weight: .bold))
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(14)
        .background(Color.primary.opacity(0.04))
        .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
    }

    private func bannerRow(icon: String, text: String, buttonTitle: String, action: @escaping () -> Void) -> some View {
        HStack(spacing: 10) {
            Image(systemName: icon)
                .foregroundColor(.orange)
            Text(text)
                .font(.system(size: 12))
            Spacer()
            Button(buttonTitle, action: action)
                .controlSize(.small)
        }
        .padding(10)
        .background(Color.orange.opacity(0.12))
        .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
    }

    @ViewBuilder
    private func qrCard(step: String, title: String, subtitle: String, payload: String, emptyHint: String) -> some View {
        VStack(spacing: 5) {
            Text(step)
                .font(.system(size: 10, weight: .bold))
                .foregroundColor(.accentColor)
            Text(title)
                .font(.system(size: 14, weight: .semibold))
            Text(subtitle)
                .font(.system(size: 11))
                .foregroundColor(.secondary)
                .multilineTextAlignment(.center)
                .fixedSize(horizontal: false, vertical: true)

            if !payload.isEmpty, let img = makeQRCodeImage(payload, size: 136) {
                Image(nsImage: img)
                    .interpolation(.none)
                    .resizable()
                    .frame(width: 128, height: 128)
                    .padding(8)
                    .background(Color.white)
                    .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
                    .overlay(
                        RoundedRectangle(cornerRadius: 10, style: .continuous)
                            .stroke(Color.primary.opacity(0.08), lineWidth: 1)
                    )
                    .padding(.top, 2)
            } else {
                VStack(spacing: 6) {
                    Image(systemName: "qrcode")
                        .font(.system(size: 28))
                        .foregroundColor(.secondary.opacity(0.5))
                    Text(emptyHint)
                        .font(.system(size: 11))
                        .foregroundColor(.secondary)
                        .multilineTextAlignment(.center)
                        .padding(.horizontal, 10)
                }
                .frame(width: 144, height: 144)
                .background(Color.primary.opacity(0.03))
                .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
                .padding(.top, 2)
            }
        }
        .padding(10)
        .frame(maxWidth: .infinity)
        .background(Color.primary.opacity(0.04))
        .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
    }

    private func copyToClipboard(_ value: String, key: String) {
        let pb = NSPasteboard.general
        pb.clearContents()
        pb.setString(value, forType: .string)
        copiedField = key
        DispatchQueue.main.asyncAfter(deadline: .now() + 1.6) {
            if copiedField == key { copiedField = nil }
        }
    }
}

final class AppDelegate: NSObject, NSApplicationDelegate {
    private var window: NSWindow?
    private var statusItem: NSStatusItem?
    private let controller = CobaltController()

    func applicationDidFinishLaunching(_ notification: Notification) {
        setupMenuBar()
        showWindow()
    }

    func applicationShouldTerminateAfterLastWindowClosed(_ sender: NSApplication) -> Bool {
        return false
    }

    func applicationWillTerminate(_ notification: Notification) {
        controller.stop()
    }

    private func makeMenuBarIcon() -> NSImage {
        let size = NSSize(width: 18, height: 18)
        let image = NSImage(size: size, flipped: true) { rect in
            guard let ctx = NSGraphicsContext.current?.cgContext else { return false }

            // Scale the SVG bubble artwork (x: 200..816, y: 246..820) cleanly into 18x18 with slight padding
            let scale = 16.0 / 616.0
            let offsetX = (rect.width - 616.0 * scale) / 2.0 - 200.0 * scale
            let offsetY = (rect.height - 574.0 * scale) / 2.0 - 246.0 * scale

            ctx.saveGState()
            ctx.translateBy(x: offsetX, y: offsetY)
            ctx.scaleBy(x: scale, y: scale)

            // Begin a transparency layer so the cutout punches cleanly through the bubbles
            ctx.beginTransparencyLayer(auxiliaryInfo: nil)

            NSColor.black.setFill()

            // Rear bubble (slightly separated silhouette)
            let backPath = NSBezierPath(
                roundedRect: NSRect(x: 416, y: 254, width: 392, height: 344),
                xRadius: 126,
                yRadius: 126
            )
            backPath.fill()
            // Rear bubble tail
            let backTail = NSBezierPath()
            backTail.move(to: NSPoint(x: 796, y: 556))
            backTail.line(to: NSPoint(x: 796, y: 656))
            backTail.line(to: NSPoint(x: 682, y: 576))
            backTail.close()
            backTail.fill()

            // Carve a crisp gap around the front bubble so both bubbles read distinctly
            ctx.setBlendMode(.clear)
            let frontGap = NSBezierPath(
                roundedRect: NSRect(x: 182, y: 338, width: 578, height: 418),
                xRadius: 158,
                yRadius: 158
            )
            frontGap.fill()

            // Front bubble (main Cobalt mark)
            ctx.setBlendMode(.normal)
            NSColor.black.setFill()
            let frontPath = NSBezierPath(
                roundedRect: NSRect(x: 208, y: 364, width: 526, height: 366),
                xRadius: 134,
                yRadius: 134
            )
            frontPath.fill()
            // Front bubble tail (bottom-left)
            let frontTail = NSBezierPath()
            frontTail.move(to: NSPoint(x: 290, y: 688))
            frontTail.line(to: NSPoint(x: 290, y: 806))
            frontTail.line(to: NSPoint(x: 432, y: 716))
            frontTail.close()
            frontTail.fill()

            // Punch out the signature bridge link nodes inside the front bubble
            ctx.setBlendMode(.clear)
            let bar = NSBezierPath(
                roundedRect: NSRect(x: 386, y: 524, width: 170, height: 46),
                xRadius: 23,
                yRadius: 23
            )
            bar.fill()
            let leftNode = NSBezierPath(ovalIn: NSRect(x: 332, y: 493, width: 108, height: 108))
            leftNode.fill()
            let rightNode = NSBezierPath(ovalIn: NSRect(x: 502, y: 493, width: 108, height: 108))
            rightNode.fill()

            ctx.endTransparencyLayer()
            ctx.restoreGState()
            return true
        }
        image.isTemplate = true
        return image
    }

    private func setupMenuBar() {
        let item = NSStatusBar.system.statusItem(withLength: NSStatusItem.squareLength)
        if let btn = item.button {
            btn.image = makeMenuBarIcon()
            btn.image?.accessibilityDescription = "Cobalt"
        }
        let menu = NSMenu()
        menu.addItem(NSMenuItem(title: "Show Cobalt", action: #selector(showWindow), keyEquivalent: "o"))
        let loginItem = NSMenuItem(title: "Launch at Login", action: #selector(toggleLogin), keyEquivalent: "")
        loginItem.state = controller.launchAtLogin ? .on : .off
        menu.addItem(loginItem)
        menu.addItem(NSMenuItem(title: "Refresh Status", action: #selector(refresh), keyEquivalent: "r"))
        menu.addItem(NSMenuItem.separator())
        menu.addItem(NSMenuItem(title: "Quit Cobalt", action: #selector(quitApp), keyEquivalent: "q"))
        item.menu = menu
        self.statusItem = item
    }

    @objc func toggleLogin(_ sender: NSMenuItem) {
        controller.toggleLaunchAtLogin()
        sender.state = controller.launchAtLogin ? .on : .off
    }

    @objc func showWindow() {
        if window == nil {
            let hosting = NSHostingController(rootView: ContentView(controller: controller))
            let win = NSWindow(contentViewController: hosting)
            win.title = "Cobalt"
            win.styleMask = [.titled, .closable, .miniaturizable]
            win.isReleasedWhenClosed = false
            win.center()
            self.window = win
        }
        window?.makeKeyAndOrderFront(nil)
        NSApp.activate(ignoringOtherApps: true)
    }

    @objc func refresh() {
        controller.restart()
    }

    @objc func quitApp() {
        controller.stop()
        NSApp.terminate(nil)
    }
}

@main
enum CobaltMain {
    static func main() {
        let app = NSApplication.shared
        let delegate = AppDelegate()
        app.delegate = delegate
        app.setActivationPolicy(.regular)
        app.run()
    }
}
