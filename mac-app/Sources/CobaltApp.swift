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

private struct V2Theme {
    let colorScheme: ColorScheme

    var isDark: Bool { colorScheme == .dark }

    var cobalt: Color { Color(red: 0x21 / 255.0, green: 0x47 / 255.0, blue: 0xC2 / 255.0) }
    var windowBg: Color { isDark ? Color(red: 0x0F / 255.0, green: 0x10 / 255.0, blue: 0x14 / 255.0) : Color(red: 0xF5 / 255.0, green: 0xF6 / 255.0, blue: 0xFA / 255.0) }
    var primaryText: Color { isDark ? Color(red: 0xF5 / 255.0, green: 0xF6 / 255.0, blue: 0xF8 / 255.0) : Color(red: 0x11 / 255.0, green: 0x13 / 255.0, blue: 0x1A / 255.0) }
    var secondaryText: Color { isDark ? Color(red: 0xA8 / 255.0, green: 0xAD / 255.0, blue: 0xBA / 255.0) : Color(red: 0x52 / 255.0, green: 0x58 / 255.0, blue: 0x66 / 255.0) }
    var footerButtonText: Color { isDark ? Color(red: 0xC9 / 255.0, green: 0xCC / 255.0, blue: 0xD6 / 255.0) : Color(red: 0x3B / 255.0, green: 0x40 / 255.0, blue: 0x4E / 255.0) }
    var tertiaryText: Color { isDark ? Color(red: 0x8E / 255.0, green: 0x93 / 255.0, blue: 0xA1 / 255.0) : Color(red: 0x66 / 255.0, green: 0x6C / 255.0, blue: 0x7A / 255.0) }
    var accentLabel: Color { isDark ? Color(red: 0x9D / 255.0, green: 0xB8 / 255.0, blue: 0xFF / 255.0) : cobalt }
    var selectedStepFill: Color { isDark ? Color(red: 0x1A / 255.0, green: 0x21 / 255.0, blue: 0x40 / 255.0) : Color(red: 0xEA / 255.0, green: 0xF0 / 255.0, blue: 0xFF / 255.0) }
    var selectedStepBorder: Color { isDark ? Color(red: 0x6F / 255.0, green: 0x86 / 255.0, blue: 0xD6 / 255.0) : cobalt }
    var selectedCircleNumeral: Color { isDark ? Color(red: 0x0F / 255.0, green: 0x10 / 255.0, blue: 0x14 / 255.0) : Color.white }
    var divider: Color { isDark ? Color(red: 0x23 / 255.0, green: 0x25 / 255.0, blue: 0x2D / 255.0) : Color(red: 0xDD / 255.0, green: 0xE1 / 255.0, blue: 0xEA / 255.0) }
    var cobaltCaption: Color { Color(red: 0xE3 / 255.0, green: 0xEA / 255.0, blue: 0xFF / 255.0) }
    var statusReady: Color { isDark ? Color(red: 0x4A / 255.0, green: 0xDE / 255.0, blue: 0x80 / 255.0) : Color(red: 0x16 / 255.0, green: 0xA3 / 255.0, blue: 0x4A / 255.0) }
    var statusWaiting: Color { isDark ? Color(red: 0xFB / 255.0, green: 0xBF / 255.0, blue: 0x24 / 255.0) : Color(red: 0xD9 / 255.0, green: 0x77 / 255.0, blue: 0x06 / 255.0) }
    var statusError: Color { isDark ? Color(red: 0xF8 / 255.0, green: 0x71 / 255.0, blue: 0x71 / 255.0) : Color(red: 0xDC / 255.0, green: 0x26 / 255.0, blue: 0x26 / 255.0) }
    var hoverFill: Color { isDark ? Color.white.opacity(0.06) : Color.black.opacity(0.05) }
    var pressedFill: Color { isDark ? Color.white.opacity(0.12) : Color.black.opacity(0.10) }
}

private struct V2FooterButtonStyle: ButtonStyle {
    let theme: V2Theme
    let isHovered: Bool
    let isFocused: Bool

    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .font(.system(size: 13, weight: .medium))
            .foregroundColor(theme.footerButtonText)
            .padding(.horizontal, 10)
            .frame(minHeight: 44)
            .background(
                RoundedRectangle(cornerRadius: 8, style: .continuous)
                    .fill(configuration.isPressed ? theme.pressedFill : (isHovered ? theme.hoverFill : Color.clear))
            )
            .overlay(
                RoundedRectangle(cornerRadius: 8, style: .continuous)
                    .stroke(isFocused ? theme.accentLabel : Color.clear, lineWidth: 2)
            )
            .contentShape(RoundedRectangle(cornerRadius: 8, style: .continuous))
    }
}

private struct V2FooterButton: View {
    let title: String
    let theme: V2Theme
    let action: () -> Void
    @State private var isHovered = false
    @FocusState private var isFocused: Bool

    var body: some View {
        Button(action: action) {
            Text(title)
        }
        .buttonStyle(V2FooterButtonStyle(theme: theme, isHovered: isHovered, isFocused: isFocused))
        .focusable()
        .focused($isFocused)
        .onHover { isHovered = $0 }
    }
}

private struct V2StepCard: View {
    let number: String
    let title: String
    let description: String
    let isSelected: Bool
    let theme: V2Theme
    let action: () -> Void
    @FocusState private var isFocused: Bool

    var body: some View {
        Button(action: action) {
            HStack(alignment: .center, spacing: 14) {
                Text(number)
                    .font(.system(size: 12, weight: .bold))
                    .foregroundColor(isSelected ? theme.selectedCircleNumeral : theme.secondaryText)
                    .frame(width: 24, height: 24)
                    .background(
                        Circle()
                            .fill(isSelected ? theme.accentLabel : Color.clear)
                    )
                    .overlay(
                        Circle()
                            .stroke(isSelected ? Color.clear : theme.divider, lineWidth: 1.5)
                    )

                VStack(alignment: .leading, spacing: 3) {
                    Text(title)
                        .font(.system(size: 15, weight: .semibold))
                        .foregroundColor(theme.primaryText)
                    Text(description)
                        .font(.system(size: 12.5))
                        .foregroundColor(theme.secondaryText)
                        .fixedSize(horizontal: false, vertical: true)
                }

                Spacer(minLength: 0)
            }
            .padding(14)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(
                RoundedRectangle(cornerRadius: 14, style: .continuous)
                    .fill(isSelected ? theme.selectedStepFill : Color.clear)
            )
            .overlay(
                RoundedRectangle(cornerRadius: 14, style: .continuous)
                    .stroke(
                        isFocused ? theme.accentLabel : (isSelected ? theme.selectedStepBorder : theme.divider),
                        lineWidth: (isSelected || isFocused) ? 2 : 1
                    )
            )
            .contentShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
        }
        .buttonStyle(.plain)
        .focusable()
        .focused($isFocused)
        .accessibilityElement(children: .combine)
        .accessibilityAddTraits(isSelected ? [.isButton, .isSelected] : [.isButton])
    }
}

private struct V2WindowOcclusionReader: NSViewRepresentable {
    @Binding var isVisible: Bool

    func makeNSView(context: Context) -> NSView {
        let view = NSView()
        DispatchQueue.main.async {
            context.coordinator.observe(view.window)
        }
        return view
    }

    func updateNSView(_ nsView: NSView, context: Context) {
        DispatchQueue.main.async {
            context.coordinator.observe(nsView.window)
        }
    }

    func makeCoordinator() -> Coordinator {
        Coordinator(isVisible: $isVisible)
    }

    final class Coordinator: NSObject {
        @Binding var isVisible: Bool
        private weak var observedWindow: NSWindow?

        init(isVisible: Binding<Bool>) {
            self._isVisible = isVisible
        }

        func observe(_ window: NSWindow?) {
            guard observedWindow !== window else { return }
            if let old = observedWindow {
                NotificationCenter.default.removeObserver(self, name: NSWindow.didChangeOcclusionStateNotification, object: old)
            }
            observedWindow = window
            if let win = window {
                updateVisibility(win)
                NotificationCenter.default.addObserver(
                    self,
                    selector: #selector(occlusionChanged(_:)),
                    name: NSWindow.didChangeOcclusionStateNotification,
                    object: win
                )
            } else {
                isVisible = false
            }
        }

        @objc private func occlusionChanged(_ note: Notification) {
            if let win = note.object as? NSWindow {
                updateVisibility(win)
            }
        }

        private func updateVisibility(_ window: NSWindow) {
            let visible = window.occlusionState.contains(.visible)
            if isVisible != visible {
                isVisible = visible
            }
        }

        deinit {
            NotificationCenter.default.removeObserver(self)
        }
    }
}

private struct V2ConnectedIllustration: View {
    let isConnected: Bool
    let isWindowVisible: Bool
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var dotProgress: CGFloat = 0.0

    private var shouldAnimate: Bool {
        isConnected && isWindowVisible && !reduceMotion
    }

    var body: some View {
        HStack(alignment: .center, spacing: 16) {
            laptopGlyph
            connectorLine
                .overlay(alignment: .bottom) {
                    if isConnected {
                        Text("Live over Tailscale")
                            .font(.system(size: 12.5, weight: .medium))
                            .foregroundColor(Color(red: 0xE3 / 255.0, green: 0xEA / 255.0, blue: 0xFF / 255.0))
                            .fixedSize()
                            .offset(y: 26)
                    }
                }
            phoneGlyph
        }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel("Connected between Mac and Android over Tailscale")
        .onAppear { syncAnimation() }
        .onChange(of: shouldAnimate) { _, _ in syncAnimation() }
    }

    private func syncAnimation() {
        if shouldAnimate {
            dotProgress = 0.0
            withAnimation(.easeInOut(duration: 2.4).repeatForever(autoreverses: true)) {
                dotProgress = 1.0
            }
        } else {
            withAnimation(.easeInOut(duration: 0.2)) {
                dotProgress = 0.5
            }
        }
    }

    private var laptopGlyph: some View {
        VStack(spacing: 8) {
            ZStack {
                RoundedRectangle(cornerRadius: 8, style: .continuous)
                    .stroke(Color.white, lineWidth: 2.5)
                    .frame(width: 96, height: 64)
                chatBubbleGlyph(width: 44, height: 28)
            }
            Capsule()
                .fill(Color.white)
                .frame(width: 118, height: 2.5)
        }
        .frame(height: 82)
    }

    private var phoneGlyph: some View {
        ZStack(alignment: .top) {
            RoundedRectangle(cornerRadius: 12, style: .continuous)
                .stroke(Color.white, lineWidth: 2.5)
                .frame(width: 58, height: 102)
            Circle()
                .fill(Color.white)
                .frame(width: 4, height: 4)
                .padding(.top, 9)
            chatBubbleGlyph(width: 32, height: 22)
                .padding(.top, 38)
        }
        .frame(height: 102)
    }

    private func chatBubbleGlyph(width: CGFloat, height: CGFloat) -> some View {
        Canvas { ctx, size in
            let w = size.width
            let h = size.height
            let r: CGFloat = min(w, h) * 0.26
            let tailH: CGFloat = h * 0.24
            let bodyH = h - tailH
            var path = Path()
            path.move(to: CGPoint(x: r, y: 0))
            path.addLine(to: CGPoint(x: w - r, y: 0))
            path.addArc(center: CGPoint(x: w - r, y: r), radius: r, startAngle: .degrees(-90), endAngle: .degrees(0), clockwise: false)
            path.addLine(to: CGPoint(x: w, y: bodyH - r))
            path.addArc(center: CGPoint(x: w - r, y: bodyH - r), radius: r, startAngle: .degrees(0), endAngle: .degrees(90), clockwise: false)
            path.addLine(to: CGPoint(x: w * 0.36, y: bodyH))
            path.addLine(to: CGPoint(x: w * 0.18, y: h))
            path.addLine(to: CGPoint(x: w * 0.20, y: bodyH))
            path.addLine(to: CGPoint(x: r, y: bodyH))
            path.addArc(center: CGPoint(x: r, y: bodyH - r), radius: r, startAngle: .degrees(90), endAngle: .degrees(180), clockwise: false)
            path.addLine(to: CGPoint(x: 0, y: r))
            path.addArc(center: CGPoint(x: r, y: r), radius: r, startAngle: .degrees(180), endAngle: .degrees(270), clockwise: false)
            path.closeSubpath()
            ctx.stroke(path, with: .color(.white), lineWidth: 2.5)
        }
        .frame(width: width, height: height)
    }

    private var connectorLine: some View {
        ZStack(alignment: .leading) {
            Rectangle()
                .fill(Color.white.opacity(0.65))
                .frame(width: 220, height: 1.5)
            Circle()
                .fill(Color.white)
                .frame(width: 10, height: 10)
                .offset(x: (220 - 10) * (reduceMotion || !shouldAnimate ? 0.5 : dotProgress))
                .accessibilityHidden(true)
        }
        .frame(width: 220, height: 14)
    }
}

struct ContentView: View {
    @ObservedObject var controller: CobaltController
    @Environment(\.colorScheme) private var colorScheme
    @State private var copiedField: String? = nil
    @State private var showTailscaleGuide = false
    @State private var showPairingOverride = false
    @State private var qrStep = 1
    @State private var isWindowVisible = true

    private var theme: V2Theme { V2Theme(colorScheme: colorScheme) }

    private var showingConnectedPage: Bool {
        controller.isPhoneConnected && !showPairingOverride
    }

    private var statusDotColor: Color {
        if !controller.isRunning || !controller.hasFullDiskAccess {
            return theme.statusError
        }
        if controller.tailscaleIp == nil {
            return theme.statusWaiting
        }
        return theme.statusReady
    }

    private var currentQrPayload: String {
        qrStep == 1 ? controller.apkDownloadUrl : controller.pairUri
    }

    private var currentQrEmptyHint: String {
        if qrStep == 1 {
            return controller.apkBundled
                ? "Turn on Tailscale to generate QR"
                : "APK not bundled in this build"
        }
        return "Turn on Tailscale to generate QR"
    }

    private var currentQrCaption: String {
        qrStep == 1
            ? "Step 1 · Downloads from this Mac"
            : "Step 2 · Scan inside the app"
    }

    private var currentQrA11yLabel: String {
        qrStep == 1
            ? "Step 1 QR code: Install the Android app"
            : "Step 2 QR code: Pair your phone"
    }

    var body: some View {
        Group {
            if showingConnectedPage {
                connectedLayout
                    .transition(.opacity)
            } else {
                setupLayout
                    .transition(.opacity)
            }
        }
        .frame(minWidth: 760, idealWidth: 760, maxWidth: .infinity, minHeight: 520, idealHeight: 520, maxHeight: .infinity)
        .background(theme.windowBg)
        .background(V2WindowOcclusionReader(isVisible: $isWindowVisible))
        .animation(.easeInOut(duration: 0.25), value: showingConnectedPage)
        .sheet(isPresented: $showTailscaleGuide) {
            TailscaleGuideSheet(controller: controller)
        }
    }

    private var setupLayout: some View {
        HStack(spacing: 0) {
            // Left solid Cobalt panel (320 pt, full height)
            ZStack {
                theme.cobalt
                VStack(spacing: 18) {
                    if !currentQrPayload.isEmpty, let img = makeQRCodeImage(currentQrPayload, size: 200) {
                        Image(nsImage: img)
                            .interpolation(.none)
                            .resizable()
                            .frame(width: 200, height: 200)
                            .padding(28)
                            .background(Color.white)
                            .clipShape(RoundedRectangle(cornerRadius: 22, style: .continuous))
                            .shadow(color: Color.black.opacity(0.24), radius: 20, x: 0, y: 10)
                            .accessibilityLabel(currentQrA11yLabel)
                    } else {
                        VStack(spacing: 10) {
                            Image(systemName: "qrcode")
                                .font(.system(size: 36))
                                .foregroundColor(Color(red: 0x66 / 255.0, green: 0x6C / 255.0, blue: 0x7A / 255.0))
                            Text(currentQrEmptyHint)
                                .font(.system(size: 12.5, weight: .medium))
                                .foregroundColor(Color(red: 0x3B / 255.0, green: 0x40 / 255.0, blue: 0x4E / 255.0))
                                .multilineTextAlignment(.center)
                                .padding(.horizontal, 16)
                        }
                        .frame(width: 200, height: 200)
                        .padding(28)
                        .background(Color.white)
                        .clipShape(RoundedRectangle(cornerRadius: 22, style: .continuous))
                        .shadow(color: Color.black.opacity(0.24), radius: 20, x: 0, y: 10)
                        .accessibilityElement(children: .combine)
                        .accessibilityLabel("\(currentQrA11yLabel). \(currentQrEmptyHint)")
                    }

                    Text(currentQrCaption)
                        .font(.system(size: 12))
                        .foregroundColor(theme.cobaltCaption)
                }
            }
            .frame(width: 320)
            .frame(maxHeight: .infinity)

            // Right setup panel
            VStack(alignment: .leading, spacing: 0) {
                Text("Cobalt")
                    .font(.system(size: 13, weight: .semibold))
                    .foregroundColor(theme.accentLabel)

                Text("Your Mac messages,\non Android.")
                    .font(.system(size: 30, weight: .bold))
                    .foregroundColor(theme.primaryText)
                    .lineSpacing(2)
                    .fixedSize(horizontal: false, vertical: true)
                    .padding(.top, 8)

                if !controller.hasFullDiskAccess {
                    bannerRow(
                        icon: "lock.shield.fill",
                        text: "Enable Full Disk Access for Cobalt.",
                        buttonTitle: "Open Settings",
                        action: { controller.openFullDiskAccessSettings() }
                    )
                    .padding(.top, 16)
                } else if controller.tailscaleIp == nil {
                    bannerRow(
                        icon: "network.slash",
                        text: controller.tailscaleInstalled
                            ? "Turn on Tailscale to connect."
                            : "Install Tailscale for private access.",
                        buttonTitle: "Guide",
                        action: { showTailscaleGuide = true }
                    )
                    .padding(.top, 16)
                }

                VStack(spacing: 10) {
                    V2StepCard(
                        number: "1",
                        title: "Install the Android app",
                        description: "Turn on Tailscale, then scan with your camera.",
                        isSelected: qrStep == 1,
                        theme: theme,
                        action: { qrStep = 1 }
                    )
                    V2StepCard(
                        number: "2",
                        title: "Pair your phone",
                        description: "In Cobalt, tap Scan QR Code.",
                        isSelected: qrStep == 2,
                        theme: theme,
                        action: { qrStep = 2 }
                    )
                }
                .padding(.top, 24)

                Spacer(minLength: 12)

                // Status row
                HStack(spacing: 8) {
                    HStack(spacing: 7) {
                        Circle()
                            .fill(statusDotColor)
                            .frame(width: 7, height: 7)
                            .accessibilityHidden(true)
                        Text(controller.statusText)
                            .font(.system(size: 12, weight: .medium))
                            .foregroundColor(theme.primaryText)
                            .lineLimit(1)
                    }
                    .accessibilityElement(children: .combine)

                    Spacer()

                    if let ip = controller.tailscaleIp {
                        Text("\(ip):\(String(controller.config.port))")
                            .font(.system(size: 11.5, design: .monospaced))
                            .foregroundColor(theme.tertiaryText)
                    }
                }
                .padding(.bottom, 10)

                Rectangle()
                    .fill(theme.divider)
                    .frame(height: 1)

                // Footer buttons
                HStack(spacing: 2) {
                    if controller.isPhoneConnected {
                        V2FooterButton(title: "Status", theme: theme) {
                            withAnimation(.easeInOut(duration: 0.2)) {
                                showPairingOverride = false
                            }
                        }
                    }

                    V2FooterButton(title: copiedField == "url" ? "Copied" : "Copy URL", theme: theme) {
                        copyToClipboard(controller.bridgeUrl, key: "url")
                    }

                    V2FooterButton(title: copiedField == "token" ? "Copied" : "Token", theme: theme) {
                        copyToClipboard(controller.config.token, key: "token")
                    }

                    V2FooterButton(title: "Guide", theme: theme) {
                        showTailscaleGuide = true
                    }

                    V2FooterButton(title: "Refresh", theme: theme) {
                        controller.restart()
                    }
                }
                .frame(maxWidth: .infinity, alignment: .leading)

                if controller.hasFullDiskAccess {
                    Text("\(controller.messageCount) msgs")
                        .font(.system(size: 11))
                        .foregroundColor(theme.tertiaryText)
                        .monospacedDigit()
                        .padding(.leading, 10)
                }
            }
            .padding(.top, 40)
            .padding(.horizontal, 36)
            .padding(.bottom, 12)
            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
        }
        .ignoresSafeArea(.container, edges: .top)
    }

    private var connectedLayout: some View {
        VStack(spacing: 0) {
            // Top Cobalt panel (270 pt)
            ZStack {
                theme.cobalt
                V2ConnectedIllustration(
                    isConnected: controller.isPhoneConnected,
                    isWindowVisible: isWindowVisible
                )
            }
            .frame(height: 270)
            .frame(maxWidth: .infinity)

            // Middle info & stats row
            VStack(alignment: .leading, spacing: 14) {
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

                HStack(alignment: .center, spacing: 24) {
                    VStack(alignment: .leading, spacing: 6) {
                        Text(controller.connectedClients > 1
                            ? "\(controller.connectedClients) devices connected"
                            : "Phone connected")
                            .font(.system(size: 30, weight: .bold))
                            .foregroundColor(theme.primaryText)
                            .lineLimit(1)
                            .minimumScaleFactor(0.8)
                        Text("Close this window anytime.\nCobalt stays in the menu bar.")
                            .font(.system(size: 12.5))
                            .foregroundColor(theme.secondaryText)
                            .lineSpacing(2)
                            .fixedSize(horizontal: false, vertical: true)
                    }

                    Spacer(minLength: 16)

                    HStack(alignment: .top, spacing: 28) {
                        statItem(
                            value: controller.hasFullDiskAccess ? "\(controller.messageCount)" : "Pending",
                            label: "Messages"
                        )
                        statItem(
                            value: "\(controller.contactsCount)",
                            label: "Contacts"
                        )
                        statItem(
                            value: formattedLastActivity,
                            label: "Last activity"
                        )
                    }
                }
            }
            .padding(.horizontal, 36)
            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .center)

            Rectangle()
                .fill(theme.divider)
                .frame(height: 1)

            // Footer
            HStack(spacing: 4) {
                HStack(spacing: 2) {
                    V2FooterButton(title: "Pair Device", theme: theme) {
                        withAnimation(.easeInOut(duration: 0.2)) {
                            showPairingOverride = true
                        }
                    }

                    V2FooterButton(title: copiedField == "url" ? "Copied" : "Copy URL", theme: theme) {
                        copyToClipboard(controller.bridgeUrl, key: "url")
                    }

                    V2FooterButton(title: copiedField == "token" ? "Copied" : "Token", theme: theme) {
                        copyToClipboard(controller.config.token, key: "token")
                    }
                }

                Spacer()

                if let ip = controller.tailscaleIp {
                    Text("\(ip):\(String(controller.config.port))")
                        .font(.system(size: 11.5, design: .monospaced))
                        .foregroundColor(theme.tertiaryText)
                }

                Spacer()

                HStack(spacing: 2) {
                    V2FooterButton(title: "Guide", theme: theme) {
                        showTailscaleGuide = true
                    }

                    V2FooterButton(title: "Refresh", theme: theme) {
                        controller.restart()
                    }
                }
            }
            .padding(.horizontal, 26)
            .padding(.vertical, 6)
        }
        .ignoresSafeArea(.container, edges: .top)
    }

    private func statItem(value: String, label: String) -> some View {
        VStack(alignment: .leading, spacing: 3) {
            Text(value)
                .font(.system(size: 26, weight: .semibold))
                .monospacedDigit()
                .foregroundColor(theme.primaryText)
                .lineLimit(1)
                .minimumScaleFactor(0.8)
            Text(label)
                .font(.system(size: 12))
                .foregroundColor(theme.secondaryText)
                .lineLimit(1)
        }
        .accessibilityElement(children: .combine)
        .accessibilityLabel("\(label): \(value)")
    }

    private var formattedLastActivity: String {
        guard let date = controller.lastClientAt else { return "Just now" }
        let df = DateFormatter()
        df.timeStyle = .short
        return df.string(from: date)
    }

    private func bannerRow(icon: String, text: String, buttonTitle: String, action: @escaping () -> Void) -> some View {
        HStack(spacing: 10) {
            Image(systemName: icon)
                .foregroundColor(theme.statusWaiting)
            Text(text)
                .font(.system(size: 12, weight: .medium))
                .foregroundColor(theme.primaryText)
                .lineLimit(2)
            Spacer(minLength: 8)
            Button(buttonTitle, action: action)
                .controlSize(.small)
        }
        .padding(.horizontal, 12)
        .padding(.vertical, 9)
        .background(theme.statusWaiting.opacity(0.14))
        .overlay(
            RoundedRectangle(cornerRadius: 10, style: .continuous)
                .stroke(theme.statusWaiting.opacity(0.35), lineWidth: 1)
        )
        .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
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
            win.styleMask = [.titled, .closable, .miniaturizable, .fullSizeContentView]
            win.titleVisibility = .hidden
            win.titlebarAppearsTransparent = true
            win.isMovableByWindowBackground = true
            win.isReleasedWhenClosed = false
            win.setContentSize(NSSize(width: 760, height: 520))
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
