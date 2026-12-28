import Foundation

/// The links which opened the app. One can also start it, and Flutter drops
/// messages until Dart runs, so links wait here until Dart asks for them.
///
/// Never log one: at the end of a sign-in it contains a code.
final class WaitingLinks {
    private var waiting: [URL] = []
    private var deliver: ((URL) -> Void)?

    /// Files are left out, macOS has no support for opening them yet.
    func open(_ urls: [URL]) {
        let links = urls.filter { !$0.isFileURL }
        if let deliver {
            links.forEach(deliver)
        } else {
            waiting += links
        }
    }

    /// From now on every link goes to `deliver`, first those which waited.
    func start(_ deliver: @escaping (URL) -> Void) {
        self.deliver = deliver
        let links = waiting
        waiting = []
        links.forEach(deliver)
    }
}
