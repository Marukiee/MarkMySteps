// Draws every app icon from the one logo: the MarkMySteps compass (a ring and an open needle, never filled).
//
//   swift tools/make-icons.swift apply              writes the iOS icon and all Android launcher layers
//   swift tools/make-icons.swift preview <dir>      writes how each colour pair looks on a home screen, to compare
//
// Colours: the orange of the app (#E8613C) on its light paper (#FBF7F2), on every platform, as the iPhone always
// had (Mark, December 2026: not the cream needle on dark slate Android had). Android draws the logo smaller than
// iOS: an adaptive icon shows only the middle two thirds of its layer, and at the old size the ring fell outside
// it, so a phone showed just the needle (Mark's home screen).
import CoreGraphics
import Foundation
import ImageIO
import UniformTypeIdentifiers

struct Pair { let name: String; let back: (Int, Int, Int); let line: (Int, Int, Int) }
let slate = (0x20, 0x30, 0x3B), orange = (0xE8, 0x61, 0x3C), paper = (0xFB, 0xF7, 0xF2), cream = (0xF6, 0xEC, 0xDE)
let chosen = Pair(name: "orange-on-paper", back: paper, line: orange)
let pairs = [
    chosen,
    Pair(name: "orange-on-slate", back: slate, line: orange),
    Pair(name: "slate-on-orange", back: orange, line: slate),
    Pair(name: "now-android", back: slate, line: cream),
]

func color(_ c: (Int, Int, Int), _ a: CGFloat = 1) -> CGColor {
    CGColor(srgbRed: CGFloat(c.0) / 255, green: CGFloat(c.1) / 255, blue: CGFloat(c.2) / 255, alpha: a)
}

enum Mask { case none, square(CGFloat), circle }

/// One square picture `size` px wide: the background (or none), then the logo `logo` of the width, in `line`.
func draw(size: Int, back: (Int, Int, Int)?, line: CGColor, logo: CGFloat, mask: Mask = .none, inset: CGFloat = 0) -> CGImage {
    let space = CGColorSpace(name: CGColorSpace.sRGB)!
    // A full square with a background has no alpha channel at all: the App Store refuses an icon that has one.
    let opaque: Bool = { if case .none = mask { return back != nil } else { return false } }()
    let ctx = CGContext(data: nil, width: size, height: size, bitsPerComponent: 8, bytesPerRow: 0, space: space,
                        bitmapInfo: (opaque ? CGImageAlphaInfo.noneSkipLast : CGImageAlphaInfo.premultipliedLast).rawValue)!
    let s = CGFloat(size)
    let box = CGRect(x: inset, y: inset, width: s - 2 * inset, height: s - 2 * inset)
    switch mask {
    case .none: break
    case .square(let r): ctx.addPath(CGPath(roundedRect: box, cornerWidth: box.width * r, cornerHeight: box.width * r, transform: nil)); ctx.clip()
    case .circle: ctx.addEllipse(in: box); ctx.clip()
    }
    if let back { ctx.setFillColor(color(back)); ctx.fill(box) }
    // The logo lives in a 24 x 24 box.
    let scale = s * logo / 24
    let offset = (s - 24 * scale) / 2
    ctx.translateBy(x: 0, y: s)
    ctx.scaleBy(x: 1, y: -1)
    ctx.translateBy(x: offset, y: offset)
    ctx.scaleBy(x: scale, y: scale)
    ctx.setStrokeColor(line)
    ctx.setLineWidth(2.1)
    ctx.setLineCap(.round)
    ctx.setLineJoin(.round)
    ctx.addEllipse(in: CGRect(x: 12 - 9.4, y: 12 - 9.4, width: 18.8, height: 18.8))
    ctx.strokePath()
    ctx.move(to: CGPoint(x: 16.4, y: 7.6))
    ctx.addLine(to: CGPoint(x: 13.9, y: 13.9))
    ctx.addLine(to: CGPoint(x: 7.6, y: 16.4))
    ctx.addLine(to: CGPoint(x: 10.1, y: 10.1))
    ctx.closePath()
    ctx.strokePath()
    return ctx.makeImage()!
}

func write(_ image: CGImage, _ path: String) {
    try? FileManager.default.createDirectory(atPath: (path as NSString).deletingLastPathComponent, withIntermediateDirectories: true)
    let dest = CGImageDestinationCreateWithURL(URL(fileURLWithPath: path) as CFURL, UTType.png.identifier as CFString, 1, nil)!
    CGImageDestinationAddImage(dest, image, nil)
    CGImageDestinationFinalize(dest)
}

/// Share of the icon the logo fills where it is seen: 62 percent on iOS, as before.
let iosLogo: CGFloat = 0.62
/// Of an Android layer (108 dp), only the middle 72 dp shows, and launchers may cut that to a 66 dp circle.
/// 0.54 of the layer puts the ring at 51 dp across, 70 percent of the visible circle and inside the 66 dp
/// safe zone (Mark, December 2026: 0.42 looked small in its round icon).
let androidLogo: CGFloat = 0.54

let args = CommandLine.arguments
let root = URL(fileURLWithPath: #filePath).deletingLastPathComponent().deletingLastPathComponent().path
switch args.count > 1 ? args[1] : "" {
case "apply":
    let p = chosen
    write(draw(size: 1024, back: p.back, line: color(p.line), logo: iosLogo),
          "\(root)/apps/ios-native/MarkMySteps/Assets.xcassets/AppIcon.appiconset/AppIcon.png")
    let res = "\(root)/apps/android-native/app/src/main/res"
    for (dpi, k) in [("mdpi", 1.0), ("hdpi", 1.5), ("xhdpi", 2.0), ("xxhdpi", 3.0), ("xxxhdpi", 4.0)] as [(String, CGFloat)] {
        let layer = Int(108 * k), legacy = Int(48 * k)
        write(draw(size: layer, back: nil, line: color(p.line), logo: androidLogo), "\(res)/mipmap-\(dpi)/ic_launcher_foreground.png")
        // Themed icons take only the shape; the phone colours it.
        write(draw(size: layer, back: nil, line: color((255, 255, 255)), logo: androidLogo), "\(res)/mipmap-\(dpi)/ic_launcher_monochrome.png")
        // Older launchers that ignore the adaptive icon.
        write(draw(size: legacy, back: p.back, line: color(p.line), logo: iosLogo * 0.92, mask: .square(0.22), inset: 2 * k), "\(res)/mipmap-\(dpi)/ic_launcher.png")
        write(draw(size: legacy, back: p.back, line: color(p.line), logo: iosLogo * 0.92, mask: .circle, inset: 2 * k), "\(res)/mipmap-\(dpi)/ic_launcher_round.png")
    }
    let hex = String(format: "#%02X%02X%02X", p.back.0, p.back.1, p.back.2)
    try! """
    <?xml version="1.0" encoding="utf-8"?>
    <resources>
        <color name="ic_launcher_background">\(hex)</color>
    </resources>

    """.write(toFile: "\(res)/values/ic_launcher_background.xml", atomically: true, encoding: .utf8)
    print("wrote the", p.name, "icons")
case "preview":
    let dir = args.count > 2 ? args[2] : "."
    for p in pairs {
        // As a phone shows them: iOS full bleed in a rounded square; Android the middle of its layer, here as a
        // rounded square too (ColorOS, Pixel launchers vary).
        write(draw(size: 512, back: p.back, line: color(p.line), logo: iosLogo, mask: .square(0.225)), "\(dir)/\(p.name)-ios.png")
        write(draw(size: 512, back: p.back, line: color(p.line), logo: androidLogo / (72.0 / 108.0), mask: .square(0.3)), "\(dir)/\(p.name)-android.png")
    }
    print("wrote previews to", dir)
default:
    print("usage: swift tools/make-icons.swift apply | preview <dir>")
}
