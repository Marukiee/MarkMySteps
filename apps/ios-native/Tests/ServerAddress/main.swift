// Checks for ServerAddress, run by Tests/run-server-address.sh.
import Foundation

var failed = 0
func check(_ got: String?, _ want: String?, _ line: Int = #line) {
    if got != want { failed += 1; print("line \(line): got \(got ?? "nil"), want \(want ?? "nil")") }
}

check(ServerAddress.base("httpbin.example.org"), "https://httpbin.example.org")
check(ServerAddress.base(" http-server.example/ "), "https://http-server.example")
check(ServerAddress.base("https://my.server/"), "https://my.server")
check(ServerAddress.base("http://192.168.1.2:3000"), "http://192.168.1.2:3000")

check(ServerAddress.other("https://example.org"), "https://www.example.org")
check(ServerAddress.other("https://www.example.org"), "https://example.org")
check(ServerAddress.other("https://WWW.example.org"), "https://example.org")
check(ServerAddress.other("http://example.org:3000/mms"), "http://www.example.org:3000/mms")
check(ServerAddress.other("http://192.168.1.2:3000"), nil)
check(ServerAddress.other("http://localhost:3921"), nil)
check(ServerAddress.other("http://[::1]:3000"), nil)
check(ServerAddress.other("https://www.com"), nil)
check(ServerAddress.other("example.org"), nil)

if failed > 0 { print("server address: \(failed) failed"); exit(1) }
print("server address: all good")
