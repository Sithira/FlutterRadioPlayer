import Foundation

struct FailureClassification: Equatable {
    let code: RadioPlayerErrorCode
    let retryable: Bool
    let httpStatus: Int?

    init(_ code: RadioPlayerErrorCode, retryable: Bool, httpStatus: Int? = nil) {
        self.code = code
        self.retryable = retryable
        self.httpStatus = httpStatus
    }
}

private let coreMediaDomain = "CoreMediaErrorDomain"
private let avFoundationDomain = "AVFoundationErrorDomain"

private let osStatusToHTTPStatus: [Int: Int] = [
    -16840: 401, -12938: 404, -12668: 410, -16845: 429,
    -16847: 500, -16846: 501, -16848: 502, -16849: 503, -16850: 504,
]

private let networkURLErrors: Set<Int> = [
    NSURLErrorNotConnectedToInternet,
    NSURLErrorNetworkConnectionLost,
    NSURLErrorCannotConnectToHost,
    NSURLErrorCannotFindHost,
    NSURLErrorDNSLookupFailed,
]

private let htmlBodyStatus = -12939
private let unreadableForbiddenStatus = -12847
private let neverAnsweredStatus = -12792
private let cannotOpenCode = -11828
private let operationFailedCode = -11800

private let httpStatusPattern = try! NSRegularExpression(pattern: #"HTTP (\d{3})"#)

func failureClassification(of error: Error?) -> FailureClassification {
    let chain = errorChain(error)
    if let status = httpStatus(in: chain) {
        return FailureClassification(.httpStatus, retryable: !(400...499).contains(status), httpStatus: status)
    }
    if chain.contains(where: { $0.domain == avFoundationDomain && $0.code == cannotOpenCode })
        && chain.contains(where: { $0.code == unreadableForbiddenStatus }) {
        return FailureClassification(.httpStatus, retryable: false)
    }
    if chain.contains(where: { $0.domain == coreMediaDomain && $0.code == htmlBodyStatus }) {
        return FailureClassification(.unsupportedFormat, retryable: false)
    }
    if chain.contains(where: { $0.domain == NSURLErrorDomain && $0.code == NSURLErrorTimedOut })
        || (chain.contains(where: { $0.domain == avFoundationDomain && $0.code == operationFailedCode })
            && chain.contains(where: { $0.code == neverAnsweredStatus })) {
        return FailureClassification(.timeout, retryable: true)
    }
    if chain.contains(where: { $0.domain == NSURLErrorDomain && networkURLErrors.contains($0.code) }) {
        return FailureClassification(.network, retryable: true)
    }
    return FailureClassification(.unknown, retryable: true)
}

func failureClassification(httpStatus status: Int) -> FailureClassification {
    FailureClassification(.httpStatus, retryable: !(400...499).contains(status), httpStatus: status)
}

private func errorChain(_ error: Error?) -> [NSError] {
    var chain: [NSError] = []
    var current = error as NSError?
    while let candidate = current, chain.count < 16 {
        chain.append(candidate)
        current = candidate.userInfo[NSUnderlyingErrorKey] as? NSError
    }
    return chain
}

private func httpStatus(in chain: [NSError]) -> Int? {
    for error in chain where error.domain == coreMediaDomain {
        let texts = [error.userInfo["NSDescription"] as? String, error.localizedDescription].compactMap { $0 }
        for text in texts {
            let range = NSRange(text.startIndex..., in: text)
            if let match = httpStatusPattern.firstMatch(in: text, range: range),
               let digits = Range(match.range(at: 1), in: text) {
                return Int(text[digits])
            }
        }
    }
    return chain.lazy.compactMap { osStatusToHTTPStatus[$0.code] }.first
}
