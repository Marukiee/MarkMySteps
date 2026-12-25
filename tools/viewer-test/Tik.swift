import XCTest
/// Double taps, single taps and swipes on a photo of the app under test, with what is on screen after each.
final class Tik: XCTestCase {
    let app = XCUIApplication(bundleIdentifier: "nl.markmaaktmedia.markmysteps.next")
    func at(_ x: CGFloat, _ y: CGFloat) -> XCUICoordinate { app.coordinate(withNormalizedOffset: CGVector(dx: x, dy: y)) }
    func nr() -> String { app.staticTexts.matching(NSPredicate(format: "label CONTAINS '/24'")).allElementsBoundByIndex.first?.label ?? "(geen nummer)" }
    func say(_ s: String) { print("TIK " + s) }
    func strip() -> String { app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'Foto ' AND label CONTAINS ' van '")).allElementsBoundByIndex.first { $0.isSelected }?.label ?? "" }
    func state(_ what: String) {
        let close = app.buttons["Sluiten"].exists, n = nr()
        say(String(format: "%.2f ", Date().timeIntervalSince1970) + what + ": " + n + ", kruisje " + (close ? "zichtbaar" : "weg"))
    }
    func mark(_ what: String) { say(String(format: "%.2f start ", Date().timeIntervalSince1970) + what) }
    func swipe() { at(0.85, 0.5).press(forDuration: 0.01, thenDragTo: at(0.1, 0.5), withVelocity: .fast, thenHoldForDuration: 0); sleep(1) }
    func testMore() throws {
        continueAfterFailure = true
        app.terminate(); app.launch(); sleep(3)
        let card = app.staticTexts["Rondreis Armenië"].firstMatch
        if card.waitForExistence(timeout: 5) { card.tap() }
        sleep(3); app.swipeUp(); sleep(1)
        let photo = app.buttons.matching(NSPredicate(format: "label == 'Foto'")).element(boundBy: 0)
        XCTAssertTrue(photo.waitForExistence(timeout: 5)); photo.tap(); sleep(3)
        let mid = at(0.5, 0.5), view = app.scrollViews.firstMatch
        state("open")
        for k in [1.06, 1.12, 1.4] as [CGFloat] { mark("knijp \(k)"); view.pinch(withScale: k, velocity: 1); sleep(1); state("na knijp \(k)"); swipe(); state("veeg na knijp \(k)") }
        mark("dubbel terug"); mid.doubleTap(); sleep(1); state("dubbel"); swipe(); state("veeg")
        mark("vier tikken"); mid.doubleTap(); mid.doubleTap(); sleep(2); state("vier tikken")
    }
    func testHearts() throws {
        continueAfterFailure = true
        app.terminate(); app.launch(); sleep(3); let mid = at(0.5, 0.5)
        let card = app.staticTexts["Rondreis Armenië"].firstMatch
        if card.waitForExistence(timeout: 5) { card.tap() }
        sleep(3); app.swipeUp(); sleep(1)
        let photo = app.buttons.matching(NSPredicate(format: "label == 'Foto'")).element(boundBy: 0)
        XCTAssertTrue(photo.waitForExistence(timeout: 5)); photo.tap(); sleep(3); state("open")
        mark("hartjes open"); at(0.1, 0.925).tap(); sleep(1); state("hartjes open")
        mark("tik ernaast"); mid.tap(); sleep(2); state("na tik ernaast")
        mark("nog een tik"); mid.tap(); sleep(2); state("na nog een tik")
        mark("terug"); mid.tap(); sleep(2); state("terug")
        mark("omlaag"); at(0.5, 0.45).press(forDuration: 0.01, thenDragTo: at(0.5, 0.85), withVelocity: .fast, thenHoldForDuration: 0); sleep(2); state("na omlaag vegen")
    }
}
