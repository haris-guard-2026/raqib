import AppKit
import CoreML
import ScreenCaptureKit
import CoreVideo
import Vision

/// Runs the NSFW model on a frame. Frames live only in memory and are dropped after scoring.
final class Classifier {
    private let model: MLModel
    private static let side = 224

    init() throws {
        guard let source = Bundle.main.url(forResource: "NSFW", withExtension: "mlpackage") else {
            throw NSError(domain: "Raqib", code: 1, userInfo: [NSLocalizedDescriptionKey: "ملف النموذج غير موجود"])
        }
        let compiled = try MLModel.compileModel(at: source)
        let config = MLModelConfiguration()
        config.computeUnits = .all
        model = try MLModel(contentsOf: compiled, configuration: config)
    }

    /// Stretches the frame to 224x224 in sRGB with a high-quality downscale (closest to the
    /// reference PIL resize the model was checked against).
    static func pixelBuffer(_ image: CGImage) -> CVPixelBuffer? {
        var buffer: CVPixelBuffer?
        let attrs = [kCVPixelBufferCGImageCompatibilityKey: true, kCVPixelBufferCGBitmapContextCompatibilityKey: true] as CFDictionary
        guard CVPixelBufferCreate(nil, side, side, kCVPixelFormatType_32BGRA, attrs, &buffer) == kCVReturnSuccess, let buffer else { return nil }
        CVPixelBufferLockBaseAddress(buffer, [])
        defer { CVPixelBufferUnlockBaseAddress(buffer, []) }
        guard let ctx = CGContext(data: CVPixelBufferGetBaseAddress(buffer), width: side, height: side, bitsPerComponent: 8,
                                  bytesPerRow: CVPixelBufferGetBytesPerRow(buffer), space: CGColorSpace(name: CGColorSpace.sRGB)!,
                                  bitmapInfo: CGImageAlphaInfo.noneSkipFirst.rawValue | CGBitmapInfo.byteOrder32Little.rawValue) else { return nil }
        ctx.interpolationQuality = .high
        ctx.draw(image, in: CGRect(x: 0, y: 0, width: side, height: side))
        return buffer
    }

    /// Set from the settings.
    static let rules = Grades.Rules()

    private static func load(_ slot: Int32, _ name: String) -> Bool {
        guard let path = Bundle.main.url(forResource: name, withExtension: "onnx")?.path else { return false }
        return model_open(slot, path) == 0
    }
    /// Second layer, loaded once; nil if it could not load (then the first model decides alone).
    /// The small NudeNet reads the region grid; the larger, more accurate one (compressed) reads the
    /// whole frame and the prominent pictures, where it matters most. Either one alone still works.
    static let nudeSmall = load(Int32(NUDE_SMALL), "nudenet_320n")
    static let nudeLarge = load(Int32(NUDE_LARGE), "nudenet_640m_int8")
    static var nude: Bool { nudeSmall || nudeLarge }
    /// A second first-layer model (Marqo, compressed) that only opens the gate; it reads swimwear as safe, so the other model stays.
    static let marqo = load(Int32(MARQO), "marqo384_int8")

    /// First layer over the whole frame and its regions; frames either first-layer model suspects go
    /// to NudeNet, which must find a specific body part.
    func classifyRegions(_ image: CGImage) throws -> Scores {
        // Everything is cut from one smaller copy: a 224 px model gains nothing from a 5K source.
        let image = Classifier.shrink(image, longest: 1440) ?? image
        var large: [CGImage] = [image], small: [CGImage] = []
        var worst: Scores = try classify(image)
        let salient = Classifier.salient(image)
        for (i, t) in (salient + ScanPolicy.tiles(width: image.width, height: image.height)).enumerated() {
            guard let crop = image.cropping(to: CGRect(x: t.x, y: t.y, width: t.side, height: t.side)) else { continue }
            if i < salient.count { large.append(crop) } else { small.append(crop) }
            let s = try classify(crop)
            if s.suspicion > worst.suspicion { worst = s }
        }
        guard Classifier.nude else { return worst }
        let gate = Classifier.rules.gate
        if worst.suspicion < gate && (Classifier.marqoScore(image) ?? 0) < gate { return worst }
        var parts = [Float](repeating: 0, count: 18)
        for crop in large + small {
            let useLarge = Classifier.nudeLarge && (!Classifier.nudeSmall || large.contains { $0 === crop })
            guard let p = Classifier.detect(crop, large: useLarge) else { continue }
            for k in 0..<18 { parts[k] = max(parts[k], p[k]) }
        }
        worst.reading = Grades.read(parts, explicit: worst.explicit, rules: Classifier.rules)
        return worst
    }

    /// Marqo's NSFW probability for the frame, stretched to 384x384 and normalised to -1..1.
    static func marqoScore(_ image: CGImage) -> Float? {
        guard marqo else { return nil }
        let side = 384
        var rgba = [UInt8](repeating: 0, count: side * side * 4)
        let drawn: Bool = rgba.withUnsafeMutableBytes { buf in
            guard let ctx = CGContext(data: buf.baseAddress, width: side, height: side, bitsPerComponent: 8, bytesPerRow: side * 4,
                                      space: CGColorSpace(name: CGColorSpace.sRGB)!, bitmapInfo: CGImageAlphaInfo.noneSkipLast.rawValue) else { return false }
            ctx.interpolationQuality = .high
            ctx.draw(image, in: CGRect(x: 0, y: 0, width: side, height: side))
            return true
        }
        guard drawn else { return nil }
        let plane = side * side
        var input = [Float](repeating: 0, count: 3 * plane)
        for i in 0..<plane {
            input[i] = (Float(rgba[i * 4]) / 255 - 0.5) / 0.5
            input[plane + i] = (Float(rgba[i * 4 + 1]) / 255 - 0.5) / 0.5
            input[2 * plane + i] = (Float(rgba[i * 4 + 2]) / 255 - 0.5) / 0.5
        }
        var nsfw: Float = 0
        return marqo_run(input, &nsfw) == 0 ? nsfw : nil
    }

    /// NudeNet on one image, padded (never stretched) to a square at the top left: 640 px for the large model, 320 for the small.
    static func detect(_ image: CGImage, large: Bool = false) -> [Float]? {
        let useLarge = large && nudeLarge || !nudeSmall
        let side = useLarge ? 640 : 320
        var rgba = [UInt8](repeating: 0, count: side * side * 4)
        let scale = Double(side) / Double(max(image.width, image.height))
        let w = Int(Double(image.width) * scale), h = Int(Double(image.height) * scale)
        let drawn: Bool = rgba.withUnsafeMutableBytes { buf in
            guard let ctx = CGContext(data: buf.baseAddress, width: side, height: side, bitsPerComponent: 8, bytesPerRow: side * 4,
                                      space: CGColorSpace(name: CGColorSpace.sRGB)!, bitmapInfo: CGImageAlphaInfo.noneSkipLast.rawValue) else { return false }
            ctx.setFillColor(CGColor(red: 0, green: 0, blue: 0, alpha: 1)); ctx.fill(CGRect(x: 0, y: 0, width: side, height: side))
            ctx.interpolationQuality = .high
            ctx.draw(image, in: CGRect(x: 0, y: side - h, width: w, height: h))
            return true
        }
        guard drawn else { return nil }
        let plane = side * side
        var input = [Float](repeating: 0, count: 3 * plane)
        for i in 0..<plane {
            input[i] = Float(rgba[i * 4]) / 255; input[plane + i] = Float(rgba[i * 4 + 1]) / 255; input[2 * plane + i] = Float(rgba[i * 4 + 2]) / 255
        }
        var out = [Float](repeating: 0, count: 18)
        return nudenet_run(Int32(useLarge ? NUDE_LARGE : NUDE_SMALL), input, Int32(side), &out) == 0 ? out : nil
    }

    static func shrink(_ image: CGImage, longest: Int) -> CGImage? {
        let scale = Double(longest) / Double(max(image.width, image.height))
        guard scale < 1 else { return image }
        let w = Int(Double(image.width) * scale), h = Int(Double(image.height) * scale)
        guard let ctx = CGContext(data: nil, width: w, height: h, bitsPerComponent: 8, bytesPerRow: 0, space: CGColorSpace(name: CGColorSpace.sRGB)!,
                                  bitmapInfo: CGImageAlphaInfo.premultipliedFirst.rawValue | CGBitmapInfo.byteOrder32Little.rawValue) else { return nil }
        ctx.interpolationQuality = .high
        ctx.draw(image, in: CGRect(x: 0, y: 0, width: w, height: h))
        return ctx.makeImage()
    }

    /// Prominent regions found by the system's Vision framework (usually photos on a page), as square
    /// crops, so a picture in a third of a large screen is judged on its own.
    static func salient(_ image: CGImage) -> [(x: Int, y: Int, side: Int)] {
        let request = VNGenerateObjectnessBasedSaliencyImageRequest()
        guard (try? VNImageRequestHandler(cgImage: image).perform([request])) != nil,
              let objects = (request.results?.first as? VNSaliencyImageObservation)?.salientObjects else { return [] }
        let w = image.width, h = image.height
        return objects.prefix(6).compactMap { o in
            let b = o.boundingBox  // normalized, bottom-left origin
            let r = (x: Int(b.minX * CGFloat(w)), y: Int((1 - b.maxY) * CGFloat(h)), w: Int(b.width * CGFloat(w)), h: Int(b.height * CGFloat(h)))
            return ScanPolicy.square(around: r, width: w, height: h)
        }
    }

    func classify(_ image: CGImage) throws -> Scores {
        guard let buffer = Classifier.pixelBuffer(image) else {
            throw NSError(domain: "Raqib", code: 2, userInfo: [NSLocalizedDescriptionKey: "تعذر تجهيز الصورة للفحص"])
        }
        let out = try model.prediction(from: MLDictionaryFeatureProvider(dictionary: ["input": MLFeatureValue(pixelBuffer: buffer)]))
        // The model also returns a raw "Identity" array; read the named probabilities output.
        let name = model.modelDescription.predictedProbabilitiesName ?? "classLabel_probs"
        if let probs = out.featureValue(for: name)?.dictionaryValue as? [String: NSNumber], probs.count == 5 {
            return Scores(labels: probs.mapValues { $0.floatValue })
        }
        throw NSError(domain: "Raqib", code: 3, userInfo: [NSLocalizedDescriptionKey: "النموذج لم يُرجع نتائج"])
    }
}

enum Screen {
    static var permitted: Bool { CGPreflightScreenCaptureAccess() }

    static var locked: Bool {
        guard let session = CGSessionCopyCurrentDictionary() as? [String: Any] else { return false }
        return (session["CGSSessionScreenIsLocked"] as? Bool) ?? false
    }

    /// Whether this account is the one on the screen. With fast user switching the others keep running.
    static var onConsole: Bool {
        guard let session = CGSessionCopyCurrentDictionary() as? [String: Any] else { return false }
        return (session["kCGSSessionOnConsoleKey"] as? Bool) ?? false
    }

    /// The app whose window fills the display with this frame, front first.
    static func owner(_ s: CGRect) -> NSRunningApplication? {
        let all = CGWindowListCopyWindowInfo([.optionOnScreenOnly, .excludeDesktopElements], kCGNullWindowID) as? [[String: Any]] ?? []
        let wins = all.compactMap { w -> Owner.Win? in
            guard w[kCGWindowLayer as String] as? Int == 0, let pid = w[kCGWindowOwnerPID as String] as? Int32, let b = w[kCGWindowBounds as String] as? [String: Double],
                  let x = b["X"], let y = b["Y"], let width = b["Width"], let height = b["Height"] else { return nil }
            return .init(pid: pid, x: x, y: y, w: width, h: height)
        }
        return Owner.pick(wins, screen: (s.minX, s.minY, s.width, s.height)) { LockPolicy.lockable(NSRunningApplication(processIdentifier: $0)?.bundleIdentifier) }.flatMap { NSRunningApplication(processIdentifier: $0) }
    }

    /// One small frame per display; nothing is written to disk.
    static func capture() async throws -> [(image: CGImage, frame: CGRect)] {
        let content = try await SCShareableContent.excludingDesktopWindows(false, onScreenWindowsOnly: true)
        // Raqib's own warning banner is left out, so the scan sees what is under it.
        let mine = content.applications.filter { $0.processID == ProcessInfo.processInfo.processIdentifier }
        var frames: [(image: CGImage, frame: CGRect)] = []
        for display in content.displays {
            let filter = SCContentFilter(display: display, excludingApplications: mine, exceptingWindows: [])
            let config = SCStreamConfiguration()
            let scale = min(1, 672.0 / Double(max(display.width, 1)))
            config.width = max(224, Int(Double(display.width) * scale))
            config.height = max(224, Int(Double(display.height) * scale))
            config.showsCursor = false
            frames.append((try await SCScreenshotManager.captureImage(contentFilter: filter, configuration: config), display.frame))
        }
        return frames
    }
}
