import ImageIO
import SwiftUI

/*
 * Your profile photo, as on Android: cutting it to the circle others see (move and pinch), and looking at it large.
 * Both lie over the whole app, in the PanelLayer.
 */

/// A photo to cut, and what to do with the result (512 by 512, a JPEG).
struct CropAsk: Identifiable {
    let id = UUID()
    let image: UIImage
    let onDone: (Data) -> Void
}

/// The photo to look at, and where its face sits on the screen: it grows out of it and goes back into it.
struct PeekPhoto {
    let image: UIImage
    let from: CGRect
}

enum PickedPhoto {
    /// A picked photo, upright and at most 2000 pixels on its longest side, read off the main thread.
    @concurrent nonisolated static func read(_ data: Data) async -> UIImage? {
        let options: [CFString: Any] = [
            kCGImageSourceCreateThumbnailFromImageAlways: true,
            kCGImageSourceCreateThumbnailWithTransform: true,
            kCGImageSourceShouldCacheImmediately: true,
            kCGImageSourceThumbnailMaxPixelSize: 2000,
        ]
        guard let source = CGImageSourceCreateWithData(data as CFData, nil),
              let image = CGImageSourceCreateThumbnailAtIndex(source, 0, options as CFDictionary) else { return nil }
        return UIImage(cgImage: image)
    }
}

// MARK: Cutting

/// Move and pinch the photo inside the circle; what is inside becomes the profile photo.
struct CropPanel: View {
    let ask: CropAsk
    let onClose: () -> Void
    @State private var area = CropScroll()

    var body: some View {
        FloatingPanel(title: "Foto bijsnijden", onClose: onClose) {
            VStack(alignment: .leading, spacing: 14) {
                CropArea(scroll: area, image: ask.image)
                    .aspectRatio(1, contentMode: .fit)
                    // Darker outside the circle, so you see what stays.
                    .overlay {
                        ZStack {
                            OutsideCircle().fill(.black.opacity(0.55), style: FillStyle(eoFill: true))
                            Circle().strokeBorder(.white.opacity(0.8), lineWidth: 2)
                        }
                        .allowsHitTesting(false)
                    }
                    .background(.black)
                    .clipShape(.rect(cornerRadius: 20))
                    .accessibilityElement()
                    .accessibilityLabel("Je foto in de cirkel")
                Text("Sleep en knijp om de foto in de cirkel te zetten.")
                    .font(.inter(14)).foregroundStyle(Brand.inkSoft)
                    .fixedSize(horizontal: false, vertical: true)
            }
        } buttons: {
            ActionButton(title: "Annuleren", kind: .second, action: onClose)
            ActionButton(title: "Opslaan") {
                guard let jpeg = area.cut() else { return }
                onClose()
                ask.onDone(jpeg)
            }
        }
    }
}

private struct OutsideCircle: Shape {
    nonisolated func path(in rect: CGRect) -> Path {
        var path = Path(rect)
        path.addEllipse(in: rect)
        return path
    }
}

private struct CropArea: UIViewRepresentable {
    let scroll: CropScroll
    let image: UIImage

    func makeUIView(context: Context) -> CropScroll {
        scroll.show(image)
        return scroll
    }

    func updateUIView(_ view: CropScroll, context: Context) {}
}

/// The system's own moving and pinching, with its bounce at the edges. The photo always covers the square, so nothing
/// empty can end up in the circle.
private final class CropScroll: UIScrollView, UIScrollViewDelegate {
    private let picture = UIImageView()
    /// The width the photo was laid out for.
    private var laidOut: CGFloat = 0

    init() {
        super.init(frame: .zero)
        delegate = self
        minimumZoomScale = 1
        maximumZoomScale = 6
        showsVerticalScrollIndicator = false
        showsHorizontalScrollIndicator = false
        contentInsetAdjustmentBehavior = .never
        scrollsToTop = false
        addSubview(picture)
    }

    required init?(coder: NSCoder) { nil }

    func show(_ image: UIImage) { picture.image = image }

    override func layoutSubviews() {
        super.layoutSubviews()
        guard let size = picture.image?.size, size.width > 0, size.height > 0, bounds.width > 0, bounds.width != laidOut else { return }
        laidOut = bounds.width
        zoomScale = 1
        let k = max(bounds.width / size.width, bounds.height / size.height)
        picture.frame = CGRect(x: 0, y: 0, width: size.width * k, height: size.height * k)
        contentSize = picture.frame.size
        contentOffset = CGPoint(x: (contentSize.width - bounds.width) / 2, y: (contentSize.height - bounds.height) / 2)
    }

    func viewForZooming(in scrollView: UIScrollView) -> UIView? { picture }

    /// The square on screen, 512 by 512, as a JPEG.
    func cut() -> Data? {
        guard let image = picture.image, bounds.width > 0, picture.frame.width > 0 else { return nil }
        // Saved halfway a bounce: the nearest place where the photo still covers the square.
        let x = min(max(0, contentOffset.x), max(0, picture.frame.width - bounds.width))
        let y = min(max(0, contentOffset.y), max(0, picture.frame.height - bounds.height))
        let k = 512 / bounds.width
        let format = UIGraphicsImageRendererFormat()
        format.scale = 1
        format.opaque = true
        format.preferredRange = .standard
        let square = UIGraphicsImageRenderer(size: CGSize(width: 512, height: 512), format: format).image { _ in
            image.draw(in: CGRect(x: -x * k, y: -y * k, width: picture.frame.width * k, height: picture.frame.height * k))
        }
        return square.jpegData(compressionQuality: 0.88)
    }
}

/// The small camera on the face: it can be changed. A ring of the card's colour keeps it apart from the face.
struct CameraBadge: View {
    var busy = false

    var body: some View {
        // Busy shows in the camera's place: over the face it turned right through the letter.
        Group {
            if busy { ProgressView().controlSize(.mini).tint(ButtonPair.app.ink) }
            else { Image(systemName: "camera").font(.system(size: 13, weight: .semibold)) }
        }
        .foregroundStyle(ButtonPair.app.ink)
        .frame(width: 28, height: 28)
        .background(ButtonPair.app.tint, in: .circle)
        .padding(3)
        .background(Brand.raised, in: .circle)
        .offset(x: 4, y: 4)
    }
}

// MARK: Looking

/// The photo large in the middle: it grows out of the face on the page and goes back into it, with a tap or a pull.
struct PeekLayer: View {
    private let panels = Panels.shared
    /// The photo on screen; it outlives the question until it is back in its place.
    @State private var shown: PeekPhoto?
    @State private var open = false
    @State private var drag: CGSize = .zero
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        GeometryReader { geo in
            if let shown {
                let large = open || reduceMotion
                let side = large ? min(geo.size.width, geo.size.height) - 32 : shown.from.width
                ZStack {
                    Color.black.opacity(open ? 0.6 * max(0.3, 1 - abs(drag.height) / 400) : 0)
                    Image(uiImage: shown.image)
                        .resizable()
                        .scaledToFill()
                        .frame(width: side, height: side)
                        .clipShape(.rect(cornerRadius: large ? 32 : shown.from.width / 2, style: .circular))
                        // The face's own camera, so it does not pop back in once the photo is in its place.
                        .overlay(alignment: .bottomTrailing) { CameraBadge().opacity(large ? 0 : 1).accessibilityHidden(true) }
                        .position(large ? CGPoint(x: geo.size.width / 2, y: geo.size.height / 2) : CGPoint(x: shown.from.midX, y: shown.from.midY))
                        .offset(drag)
                        .opacity(reduceMotion && !open ? 0 : 1)
                        .accessibilityLabel("Profielfoto")
                }
                .contentShape(.rect)
                .onTapGesture { panels.peek = nil }
                .gesture(pull)
                .allowsHitTesting(open)
                .accessibilityAddTraits(.isModal)
                .accessibilityAction(.escape) { panels.peek = nil }
            }
        }
        .ignoresSafeArea()
        .onChange(of: panels.peek != nil) { _, wanted in
            if wanted {
                shown = panels.peek
                drag = .zero
                // A moment later, so it starts on the face.
                Task { withAnimation(.smooth(duration: 0.35)) { open = true } }
            } else if shown != nil {
                withAnimation(.smooth(duration: 0.3)) { open = false; drag = .zero } completion: {
                    if panels.peek == nil { shown = nil }
                }
            }
        }
    }

    private var pull: some Gesture {
        DragGesture(minimumDistance: 8)
            .onChanged { drag = $0.translation }
            .onEnded { value in
                if abs(value.translation.height) > 70 || abs(value.predictedEndTranslation.height) > 180 {
                    panels.peek = nil
                } else {
                    withAnimation(.smooth(duration: 0.3)) { drag = .zero }
                }
            }
    }
}
