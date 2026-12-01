import AVFoundation

private let appWasSuspendedReason: UInt = 1

func interruptionBeginsPlayback(playIntent: Bool, reasonRaw: UInt?, appWasSuspendedIsReal: Bool) -> Bool {
    guard playIntent else { return false }
    if !appWasSuspendedIsReal && reasonRaw == appWasSuspendedReason { return false }
    return true
}

func resumesAfterInterruption(interrupted: Bool, playIntent: Bool, shouldResume: Bool) -> Bool {
    interrupted && playIntent && shouldResume
}

enum RouteLossAction: Equatable {
    case ignore
    case clearIntentNow
    case clearIntentWhenPaused
}

func routeLossAction(reason: AVAudioSession.RouteChangeReason, playerPaused: Bool) -> RouteLossAction {
    guard reason == .oldDeviceUnavailable else { return .ignore }
    return playerPaused ? .clearIntentNow : .clearIntentWhenPaused
}

func routeLossClearsIntent(pendingRouteLoss: Bool, playerPaused: Bool) -> Bool {
    pendingRouteLoss && playerPaused
}

func routeSharingPolicy(longFormAudio: Bool) -> AVAudioSession.RouteSharingPolicy {
    longFormAudio ? .longFormAudio : .default
}
