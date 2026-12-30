import XCTest

final class DemoTests: XCTestCase {
    private let app = XCUIApplication()
    private var started = Date()

    override func setUp() {
        continueAfterFailure = true
    }

    private func mark(_ name: String) {
        print(String(format: "DEMO_MARK %.2f %.2f %@", Date().timeIntervalSince1970, Date().timeIntervalSince(started), name))
    }

    private func pause(_ seconds: Double) {
        Thread.sleep(forTimeInterval: seconds)
    }

    private func typeSlowly(_ text: String, into field: XCUIElement) {
        field.tap()
        pause(0.5)
        for character in text {
            field.typeText(String(character))
            pause(0.11)
        }
    }

    private func dump(_ label: String) {
        print("DEMO_TREE_BEGIN \(label)")
        print(app.debugDescription)
        print("DEMO_TREE_END \(label)")
    }

    private func reveal(_ element: XCUIElement, in area: XCUIElement) {
        let screen = app.windows.firstMatch.frame
        for _ in 0..<10 {
            guard element.exists else { return }
            let frame = element.frame
            let top = screen.minY + screen.height * 0.22
            let bottom = screen.minY + screen.height * 0.80
            if frame.midY > bottom {
                let from = area.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.70))
                let to = area.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.40))
                from.press(forDuration: 0.05, thenDragTo: to, withVelocity: .slow, thenHoldForDuration: 0.2)
            } else if frame.midY < top {
                let from = area.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.40))
                let to = area.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.70))
                from.press(forDuration: 0.05, thenDragTo: to, withVelocity: .slow, thenHoldForDuration: 0.2)
            } else {
                return
            }
            pause(0.4)
        }
    }

    private func drag(_ slider: XCUIElement, from start: Double, to end: Double) {
        let begin = slider.coordinate(withNormalizedOffset: CGVector(dx: start, dy: 0.5))
        let finish = slider.coordinate(withNormalizedOffset: CGVector(dx: end, dy: 0.5))
        begin.press(forDuration: 0.25, thenDragTo: finish, withVelocity: .slow, thenHoldForDuration: 0.3)
    }

    private func allowSystemAlerts() {
        let springboard = XCUIApplication(bundleIdentifier: "com.apple.springboard")
        for title in ["Allow", "OK", "Allow While Using App"] {
            let button = springboard.buttons[title]
            if button.waitForExistence(timeout: 1.0) {
                button.tap()
                pause(0.5)
                return
            }
        }
    }

    func testReviewDemo() {
        let address = ProcessInfo.processInfo.environment["DEMO_HOST"] ?? "10.0.0.159"
        let code = ProcessInfo.processInfo.environment["DEMO_CODE"] ?? "4153"

        app.launch()
        started = Date()
        mark("app launched")
        allowSystemAlerts()
        pause(2.5)

        let addressField = app.textFields["TV address, for example 192.168.1.50"]
        XCTAssertTrue(addressField.waitForExistence(timeout: 15), "address field")
        mark("type address")
        typeSlowly(address, into: addressField)
        pause(0.6)

        let codeField = app.textFields["Code from Oak settings, Phone link"]
        XCTAssertTrue(codeField.waitForExistence(timeout: 5), "code field")
        mark("type code")
        typeSlowly(code, into: codeField)
        pause(0.8)

        let check = app.buttons["Check connection"]
        XCTAssertTrue(check.waitForExistence(timeout: 5), "check button")
        mark("check connection")
        check.tap()
        allowSystemAlerts()
        pause(1.5)

        let connected = app.staticTexts.matching(NSPredicate(format: "label BEGINSWITH 'Connected to Oak'")).firstMatch
        if !connected.waitForExistence(timeout: 8) {
            XCTFail("did not connect")
            dump("after check")
        }
        if app.keyboards.firstMatch.exists {
            app.navigationBars.firstMatch.tap()
            pause(0.4)
        }
        let form = app.collectionViews.firstMatch.exists ? app.collectionViews.firstMatch : app.tables.firstMatch
        reveal(connected, in: form)
        mark("connected shown")
        pause(2.5)

        let open = app.buttons["Open the editor"]
        XCTAssertTrue(open.waitForExistence(timeout: 5), "open editor")
        reveal(open, in: form)
        pause(0.8)
        mark("open editor")
        open.tap()

        let web = app.webViews.firstMatch
        XCTAssertTrue(web.waitForExistence(timeout: 15), "web view")
        let ready = web.staticTexts["Connected to the TV"]
        if !ready.waitForExistence(timeout: 15) {
            XCTFail("panel did not connect")
            dump("panel")
        }
        mark("panel connected")
        pause(2.0)

        mark("wallpaper tab")
        web.buttons["Wallpaper"].tap()
        pause(1.5)
        let wallName = web.staticTexts["neon-lights.mp4"]
        if wallName.waitForExistence(timeout: 8) {
            reveal(wallName, in: web)
            pause(0.8)
            mark("wallpaper apply")
            wallName.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.0)).withOffset(CGVector(dx: 0, dy: -45)).tap()
        } else {
            XCTFail("library missing")
            dump("wallpaper")
        }
        pause(4.5)

        let live = web.buttons["Show my edits live on the TV"]
        reveal(live, in: web)
        pause(0.6)
        mark("edit start")
        live.tap()
        pause(2.5)

        mark("rows tab")
        let rowsTab = web.buttons["Rows"]
        reveal(rowsTab, in: web)
        rowsTab.tap()
        pause(1.5)
        dump("rows")

        let sliders = web.sliders
        if sliders.count >= 2 {
            let leftRight = sliders.element(boundBy: 0)
            reveal(leftRight, in: web)
            pause(0.6)
            mark("margin slider")
            drag(leftRight, from: 0.17, to: 0.40)
            pause(2.0)
            let upDown = sliders.element(boundBy: 1)
            reveal(upDown, in: web)
            mark("up/down slider")
            drag(upDown, from: 0.15, to: 0.40)
            pause(2.0)
        } else {
            XCTFail("sliders not found")
        }

        let chip = web.staticTexts["Tubi"]
        if chip.waitForExistence(timeout: 5) {
            reveal(chip, in: web)
            pause(0.6)
            mark("select app")
            chip.tap()
            pause(2.0)
            let choose = web.buttons["Choose an icon"]
            if choose.waitForExistence(timeout: 5) {
                reveal(choose, in: web)
                pause(0.5)
                choose.tap()
                pause(2.2)
                let icon = web.staticTexts["tubi"]
                if icon.waitForExistence(timeout: 8) {
                    reveal(icon, in: web)
                    pause(0.8)
                    mark("icon apply")
                    icon.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.0)).withOffset(CGVector(dx: 0, dy: -30)).tap()
                } else {
                    XCTFail("icon missing")
                    dump("icons")
                }
            } else {
                XCTFail("choose icon missing")
            }
        } else {
            XCTFail("chip missing")
        }
        pause(3.5)

        let lookTab = web.buttons["Look"]
        reveal(lookTab, in: web)
        pause(0.5)
        mark("look tab")
        lookTab.tap()
        pause(1.5)
        if web.sliders.count >= 1 {
            let size = web.sliders.element(boundBy: 0)
            reveal(size, in: web)
            pause(0.6)
            mark("card size slider")
            drag(size, from: 0.31, to: 0.52)
        } else {
            XCTFail("look sliders not found")
            dump("look")
        }
        pause(3.0)

        let stop = web.buttons["Stop showing edits on the TV"]
        if stop.waitForExistence(timeout: 5) {
            reveal(stop, in: web)
            pause(0.6)
            mark("edit stop")
            stop.tap()
        } else {
            XCTFail("stop button missing")
        }
        pause(3.5)
        mark("end")
    }
}
