import SwiftUI
import MuacCore

enum Route: Hashable { case measure, history, settings, about, tools, simulate, distance, objectTest, capture, captureCard, research, models }

/// Shared state of the app: settings, storage, audio, navigation.
final class AppModel: ObservableObject {
    let settings = SettingsStore()
    let store = SecureStore()
    let research = ResearchStore()
    let haptics = Haptics()
    lazy var audio = GuidanceAudio(settings: settings)
    @Published var path: [Route] = []

    func go(_ r: Route) { path.append(r) }
    func back() { if !path.isEmpty { path.removeLast() } }
    func home() { path.removeAll() }

    /// Measurement mode: card when forced (user choice or no LiDAR), depth otherwise.
    var measurementMode: MeasurementMode { settings.mode == .standalone ? .standaloneAruco : settings.forceCard ? .card : .arkit }

    var appVersion: String { Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? "0.1.0" }
}

@main
struct MuacScanApp: App {
    @StateObject private var model = AppModel()
    var body: some Scene {
        WindowGroup {
            RootView().environmentObject(model).environmentObject(model.settings)
        }
    }
}

struct RootView: View {
    @EnvironmentObject var model: AppModel
    @EnvironmentObject var settings: SettingsStore

    var body: some View {
        content
            .environment(\.layoutDirection, settings.uiLanguage.layoutDirection)
            .environment(\.locale, Locale(identifier: settings.uiLanguage.rawValue))
    }

    @ViewBuilder private var content: some View {
        if !settings.onboardingDone {
            OnboardingScreen()
        } else {
            NavigationStack(path: $model.path) {
                HomeScreen().navigationDestination(for: Route.self) { route in
                    switch route {
                    case .measure: MeasurementFlow()
                    case .history: HistoryScreen()
                    case .settings: SettingsScreen()
                    case .about: AboutScreen()
                    case .tools: ToolsScreen()
                    case .models: ModelDiagnosticScreen()
                    case .simulate: SimulationScreen()
                    case .research: ResearchScreen()
                    case .distance: DistanceScreen()
                    case .objectTest: ObjectTestScreen()
                    // Stand-alone guided capture (Android Routes.CAPTURE / CAPTURE_CARD): no measurement afterwards.
                    case .capture: CaptureScreen(mode: ArSupport.depthSupported ? .arkit : .card, config: .default,
                                                 onBack: { model.back() }, onCaptured: nil, titleKey: "menu_capture")
                    case .captureCard: CaptureScreen(mode: .card, config: .default, onBack: { model.back() }, onCaptured: nil,
                                                     titleKey: "menu_capture_card")
                    }
                }
            }
        }
    }
}
