using System.Drawing;
using System.Drawing.Drawing2D;
using System.Drawing.Imaging;
using System.Runtime.InteropServices;
using Microsoft.ML.OnnxRuntime;
using Microsoft.ML.OnnxRuntime.Tensors;

namespace Raqib;

/// <summary>
/// Two layers, on this PC only. The first models read the whole screen and square regions; only a
/// suspicious frame goes to NudeNet, which must find a specific body part for the frame to count.
/// </summary>
sealed class Detector : IDisposable {
    readonly InferenceSession first, marqo, small, large;
    static readonly Rules Rules = new();
    public Detector(string folder) {
        InferenceSession Open(string name) { using var o = new SessionOptions { IntraOpNumThreads = 2, LogSeverityLevel = OrtLoggingLevel.ORT_LOGGING_LEVEL_ERROR }; return new(Path.Combine(folder, name), o); }
        first = Open("nsfw_mobilenet_v2.onnx"); marqo = Open("marqo384_int8.onnx"); small = Open("nudenet_320n.onnx"); large = Open("nudenet_640m_int8.onnx");
    }
    public void Dispose() { first.Dispose(); marqo.Dispose(); small.Dispose(); large.Dispose(); }

    /// <summary>The first model's suspicion, and its two clearly explicit classes.</summary>
    public (float Suspicion, float Explicit) First(Bitmap b) {
        const int S = 224; var px = Pixels(b, S, S, S, S); var t = new DenseTensor<float>([1, S, S, 3]); var d = t.Buffer.Span;
        for (int i = 0; i < S * S; i++) { d[i * 3] = px[i * 4 + 2] / 255f; d[i * 3 + 1] = px[i * 4 + 1] / 255f; d[i * 3 + 2] = px[i * 4] / 255f; }
        // Classes: drawings, hentai, neutral, porn, sexy.
        var o = Run(first, t); return (o[1] + o[3] + o[4], o[1] + o[3]);
    }
    public float Marqo(Bitmap b) {
        const int S = 384; var o = Run(marqo, Planes(Pixels(b, S, S, S, S), S, v => (v - .5f) / .5f));
        var m = Math.Max(o[0], o[1]); float x = MathF.Exp(o[0] - m), y = MathF.Exp(o[1] - m); return x / (x + y);
    }
    /// <summary>The strongest score of each of NudeNet's 18 classes; the image is padded, never stretched.</summary>
    public float[] Parts(Bitmap b, bool big) {
        int s = big ? 640 : 320; var k = s / (double)Math.Max(b.Width, b.Height);
        using var r = (big ? large : small).Run([NamedOnnxValue.CreateFromTensor((big ? large : small).InputNames[0], Planes(Pixels(b, s, s, (int)(b.Width * k), (int)(b.Height * k)), s, v => v))]);
        var o = (DenseTensor<float>)r[0].AsTensor<float>(); var d = o.Buffer.Span; int n = o.Dimensions[2]; var best = new float[18];
        for (int c = 0; c < 18; c++) { var row = d.Slice((4 + c) * n, n); foreach (var v in row) if (v > best[c]) best[c] = v; }
        return best;
    }

    public (float Suspicion, Reading? Reading) Check(Bitmap frame) {
        var (suspicion, isExplicit) = First(frame); var tiles = Scan.Tiles(frame.Width, frame.Height);
        foreach (var t in tiles) { using var c = Crop(frame, t); var f = First(c); if (f.Suspicion > suspicion) (suspicion, isExplicit) = f; }
        if (suspicion < Rules.Gate && Marqo(frame) < Rules.Gate) return (suspicion, null);
        var parts = Parts(frame, true);
        foreach (var t in tiles) { using var c = Crop(frame, t); var p = Parts(c, false); for (int i = 0; i < 18; i++) parts[i] = Math.Max(parts[i], p[i]); }
        return (suspicion, Grades.Read(parts, isExplicit, Rules));
    }

    static float[] Run(InferenceSession s, DenseTensor<float> t) { using var r = s.Run([NamedOnnxValue.CreateFromTensor(s.InputNames[0], t)]); return r[0].AsEnumerable<float>().ToArray(); }
    static Bitmap Crop(Bitmap b, (int X, int Y, int Side) t) => b.Clone(new Rectangle(t.X, t.Y, t.Side, t.Side), PixelFormat.Format32bppRgb);
    static DenseTensor<float> Planes(byte[] px, int s, Func<float, float> scale) {
        var t = new DenseTensor<float>([1, 3, s, s]); var d = t.Buffer.Span; int n = s * s;
        for (int i = 0; i < n; i++) { d[i] = scale(px[i * 4 + 2] / 255f); d[n + i] = scale(px[i * 4 + 1] / 255f); d[2 * n + i] = scale(px[i * 4] / 255f); }
        return t;
    }
    /// <summary>Draws the image at w×h into the top left of a black canvas, as BGRA bytes.</summary>
    static byte[] Pixels(Bitmap b, int cw, int ch, int w, int h) {
        using var o = new Bitmap(cw, ch, PixelFormat.Format32bppRgb);
        using (var g = Graphics.FromImage(o)) {
            g.Clear(Color.Black); g.InterpolationMode = InterpolationMode.HighQualityBilinear; g.PixelOffsetMode = PixelOffsetMode.HighQuality;
            using var a = new ImageAttributes(); a.SetWrapMode(WrapMode.TileFlipXY); g.DrawImage(b, new Rectangle(0, 0, w, h), 0, 0, b.Width, b.Height, GraphicsUnit.Pixel, a);
        }
        var l = o.LockBits(new(0, 0, cw, ch), ImageLockMode.ReadOnly, PixelFormat.Format32bppRgb); var px = new byte[cw * ch * 4]; Marshal.Copy(l.Scan0, px, 0, px.Length); o.UnlockBits(l); return px;
    }

    /// <summary>One small frame per screen, in memory only. Raqib's own cards are excluded by the system.</summary>
    public static List<(Bitmap Image, Rectangle Screen)> Screens() {
        var all = new List<(Bitmap, Rectangle)>();
        foreach (var s in System.Windows.Forms.Screen.AllScreens) {
            var r = s.Bounds; using var full = new Bitmap(r.Width, r.Height, PixelFormat.Format32bppRgb);
            using (var g = Graphics.FromImage(full)) g.CopyFromScreen(r.Location, Point.Empty, r.Size);
            var k = Math.Min(1, 672.0 / r.Width); var o = new Bitmap(Math.Max(224, (int)(r.Width * k)), Math.Max(224, (int)(r.Height * k)), PixelFormat.Format32bppRgb);
            using (var g = Graphics.FromImage(o)) { g.InterpolationMode = InterpolationMode.HighQualityBilinear; g.DrawImage(full, 0, 0, o.Width, o.Height); }
            all.Add((o, r));
        }
        return all;
    }
}
