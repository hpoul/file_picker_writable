// Host tests for WaitingLinks: which links reach Dart, and when.
// Foundation only; run with tool/swift_unit_tests.sh. Exits non-zero on
// the first failure count.

import Foundation

@main
struct WaitingLinksTests {
  static var failures = 0

  static func check(_ condition: Bool, _ label: String) {
    if !condition {
      failures += 1
      print("FAIL: \(label)")
    }
  }

  static func main() {
    let signIn = URL(string: "sample://links/code?code=sample")!
    let other = URL(string: "sample://other")!
    let file = URL(fileURLWithPath: "/tmp/sample.txt")

    let links = WaitingLinks()
    var delivered: [URL] = []

    links.open([signIn])
    links.open([file, other])
    links.start { delivered.append($0) }
    check(delivered == [signIn, other], "links which start the app wait, in order")

    delivered = []
    links.open([signIn])
    check(delivered == [signIn], "later links are delivered at once")

    delivered = []
    links.open([file])
    check(delivered.isEmpty, "files are left out")

    links.start { delivered.append($0) }
    check(delivered.isEmpty, "nothing comes back after a hot restart")
    links.open([other])
    check(delivered == [other], "links are delivered once after a hot restart")

    if failures > 0 {
      print("WaitingLinksTests: \(failures) failed")
      exit(1)
    }
    print("WaitingLinksTests: all passed")
  }
}
