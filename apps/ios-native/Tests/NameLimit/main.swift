import Foundation

var failed = 0
func check(_ what: String, _ got: String, _ want: String) {
    if got != want { failed += 1; print("FAIL \(what): \(got) instead of \(want)") }
}
func check(_ what: String, _ ok: Bool) { if !ok { failed += 1; print("FAIL \(what)") } }

let old = String(repeating: "x", count: 12)

check("below the limit", NameLimit.fit("abcd", after: "abc", max: 5), "abcd")
check("typing stops at the limit", NameLimit.fit("abcdef", after: "abcde", max: 5), "abcde")
check("in the middle the end stays", NameLimit.fit("abXcde", after: "abcde", max: 5), "abcde")
check("the same letter again", NameLimit.fit("aaaaaa", after: "aaaaa", max: 5), "aaaaa")
check("a paste is cut", NameLimit.fit("abcdefgh", after: "ab", max: 5), "abcde")
check("a paste in the middle is cut, not the end", NameLimit.fit("aXYZWVb", after: "ab", max: 5), "aXYZb")
check("a paste over everything", NameLimit.fit("1234567", after: "abcde", max: 5), "12345")
check("a paste in an empty field", NameLimit.fit("1234567", after: "", max: 5), "12345")
check("a family is one", NameLimit.fit("abcd👨‍👩‍👧‍👦", after: "abcd", max: 5), "abcd👨‍👩‍👧‍👦")
check("an emoji goes whole", NameLimit.fit("abcde👨‍👩‍👧‍👦", after: "abcde", max: 5), "abcde")
check("flags are cut whole", NameLimit.fit("🇳🇱🇧🇪🇩🇪🇫🇷", after: "", max: 3), "🇳🇱🇧🇪🇩🇪")
check("a skin tone on the last one", NameLimit.fit("abcd👍🏽", after: "abcd👍", max: 5), "abcd👍🏽")
check("an accent on the last letter", NameLimit.fit("abcde\u{301}", after: "abcde", max: 5), "abcde\u{301}")
check("an old name gets shorter", NameLimit.fit(String(old.dropLast()), after: old, max: 5), String(old.dropLast()))
check("an old name never gets longer", NameLimit.fit(old + "y", after: old, max: 5), old)
check("an old name is not swapped for one as long", NameLimit.fit("y" + old.dropFirst(), after: old, max: 5), old)
check("a part out of the middle of an old name", NameLimit.fit("abcdghij", after: "abcdefghij", max: 5), "abcdghij")
check("a longer paste over an old name is cut", NameLimit.fit("12345678", after: old, max: 5), "12345")
check("a word in an old name is not swapped", NameLimit.fit("abcXghijk", after: "abcdefghijk", max: 5), "abcdefghijk")
check("a paste over the rest of an old name is cut", NameLimit.fit("abXYZWVU", after: "abcdefghij", max: 5), "abXYZ")
check("an old name to nothing", NameLimit.fit("", after: old, max: 5), "")

for name in ["ZomerZwedenVakantie 2026", "ZomerZwedenVakantie 2026 en"] { check("whole on the globe", NameLimit.short(name, max: NameLimit.globe), name) }
check("dots on the globe", NameLimit.short("ZomerZwedenVakantie 2026 met", max: NameLimit.globe), "ZomerZwedenVakantie 2026 m…")
check("no space before the dots", NameLimit.short("ZomerZwedenVakantie 202 en nog meer", max: 24), "ZomerZwedenVakantie 202…")
check("a family is not cut in half", NameLimit.short("ab👨‍👩‍👧‍👦cd", max: 4), "ab👨‍👩‍👧‍👦…")

print(failed == 0 ? "name limit: all good" : "name limit: \(failed) failed")
exit(failed == 0 ? 0 : 1)
