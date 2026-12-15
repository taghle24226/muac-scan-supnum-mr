import SwiftUI
import MuacCore

enum Route: Hashable { case measure, adultTest, history, settings, about, tools, simulate }

/// Shared state of the app: settings, storage, audio, navigation.
final class AppModel: ObservableObject {
    let settings = SettingsStore()
    let store = SecureStore()
    let adultLog = AdultTestLog()
    let haptics = Haptics()
    lazy var audio = GuidanceAudio(settings: settings)
    @Published var path: [Route] = []

    func go(_ r: Route) { path.append(r) }
    func back() { if !path.isEmpty { path.removeLast() } }
    func home() { path.removeAll() }

    /// Measurement mode: card when forced (user choice or no LiDAR), depth otherwise.
    var measurementMode: MeasurementMode { settings.forceCard ? .card : .arkit }

    var appVersion: String { Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? "0.1.0" }
    var deviceName: String { UIDevice.current.model + " " + (UIDevice.current.systemVersion) }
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
                    case .measure: MeasurementFlow(adult: false)
                    case .adultTest: MeasurementFlow(adult: true)
                    case .history: HistoryScreen()
                    case .settings: SettingsScreen()
                    case .about: AboutScreen()
                    case .tools: ToolsScreen()
                    case .simulate: SimulationScreen()
                    }
                }
            }
        }
    }
}
