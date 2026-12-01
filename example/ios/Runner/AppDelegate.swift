import AVFoundation
import CarPlay
import Flutter
import MediaPlayer
import UIKit
import flutter_radio_player_ios

@main
@objc class AppDelegate: FlutterAppDelegate, FlutterImplicitEngineDelegate {
  private let engineGroup = FlutterEngineGroup(name: "frp-test", project: nil)
  private var secondEngine: FlutterEngine?

  override func application(
    _ application: UIApplication,
    didFinishLaunchingWithOptions launchOptions: [UIApplication.LaunchOptionsKey: Any]?
  ) -> Bool {
    RadioPlayerCore.setRestoreProvider(ExampleRestoreProvider())
    RadioPlayerCore.setAssetPathResolver { asset in
      Bundle.main.path(forResource: FlutterDartProject.lookupKey(forAsset: asset), ofType: nil)
    }
    CPNowPlayingTemplate.shared.isUpNextButtonEnabled = false
    CPNowPlayingTemplate.shared.isAlbumArtistButtonEnabled = false
    return super.application(application, didFinishLaunchingWithOptions: launchOptions)
  }

  func didInitializeImplicitFlutterEngine(_ engineBridge: FlutterImplicitEngineBridge) {
    GeneratedPluginRegistrant.register(with: engineBridge.pluginRegistry)
    guard let registrar = engineBridge.pluginRegistry.registrar(forPlugin: "FrpTestHost") else { return }
    FlutterMethodChannel(name: "frp_example_store", binaryMessenger: registrar.messenger())
      .setMethodCallHandler { call, result in
        guard call.method == "directory" else { return result(FlutterMethodNotImplemented) }
        result(RestoreStore.directory()?.path)
      }
    // Lets the conformance tests run a second engine against the shared player (C11).
    let channel = FlutterMethodChannel(name: "frp_test_host", binaryMessenger: registrar.messenger())
    channel.setMethodCallHandler { [weak self] call, result in
      guard let self else { return }
      switch call.method {
      case "spawnSecondEngine":
        self.secondEngine?.destroyContext()
        guard let handle = (call.arguments as? NSNumber)?.int64Value,
              let callback = FlutterCallbackCache.lookupCallbackInformation(handle) else {
          result(FlutterError(code: "no_callback", message: nil, details: nil))
          return
        }
        let engine = self.engineGroup.makeEngine(
          withEntrypoint: callback.callbackName, libraryURI: callback.callbackLibraryPath)
        GeneratedPluginRegistrant.register(with: engine)
        self.secondEngine = engine
        result(nil)
      case "coreExists":
        result(RadioPlayerCore.existing != nil)
      case "playerNotification":
        result(Self.playerNotification())
      case "postInterruption":
        let arguments = call.arguments as? [String: Any] ?? [:]
        let began = arguments["began"] as? Bool ?? true
        var info: [AnyHashable: Any] = [
          AVAudioSessionInterruptionTypeKey: (began
            ? AVAudioSession.InterruptionType.began : .ended).rawValue,
        ]
        if !began, arguments["shouldResume"] as? Bool == true {
          info[AVAudioSessionInterruptionOptionKey] = AVAudioSession.InterruptionOptions.shouldResume.rawValue
        }
        NotificationCenter.default.post(
          name: AVAudioSession.interruptionNotification, object: AVAudioSession.sharedInstance(), userInfo: info)
        result(nil)
      case "postMediaServicesReset":
        NotificationCenter.default.post(
          name: AVAudioSession.mediaServicesWereResetNotification, object: AVAudioSession.sharedInstance())
        result(nil)
      case "destroySecondEngine":
        self.secondEngine?.destroyContext()
        self.secondEngine = nil
        result(nil)
      default:
        result(FlutterMethodNotImplemented)
      }
    }
  }

  private static func playerNotification() -> [String: String?]? {
    guard let info = MPNowPlayingInfoCenter.default().nowPlayingInfo else { return nil }
    let title = info[MPMediaItemPropertyTitle] as? String
    let artist = info[MPMediaItemPropertyArtist] as? String
    return [
      "title": title,
      "text": artist,
      "sessionTitle": title,
      "sessionArtist": artist,
      "hasArtwork": String(info[MPMediaItemPropertyArtwork] != nil),
      "rate": (info[MPNowPlayingInfoPropertyPlaybackRate] as? Double).map { String($0) },
      "isLiveStream": (info[MPNowPlayingInfoPropertyIsLiveStream] as? Bool).map { String($0) },
    ]
  }
}
