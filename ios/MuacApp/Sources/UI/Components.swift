import SwiftUI

/// Signature motif: the WHO MUAC tape (red | yellow | green) with millimetre ticks.
struct TapeStripe: View {
    var height: CGFloat = 10
    var ticks = true
    var body: some View {
        GeometryReader { g in
            let w = g.size.width
            ZStack(alignment: .topLeading) {
                Brand.tapeRed.frame(width: w * 0.30, height: height)
                Brand.tapeYellow.frame(width: w * 0.22, height: height).offset(x: w * 0.30)
                Brand.tapeGreen.frame(width: w * 0.48, height: height).offset(x: w * 0.52)
                if ticks {
                    Canvas { ctx, size in
                        for i in 1..<40 {
                            let x = size.width * CGFloat(i) / 40
                            let h = i % 5 == 0 ? size.height * 0.75 : size.height * 0.4
                            var p = Path(); p.move(to: CGPoint(x: x, y: 0)); p.addLine(to: CGPoint(x: x, y: h))
                            ctx.stroke(p, with: .color(.white.opacity(0.7)), lineWidth: 1)
                        }
                    }.frame(height: height)
                }
            }
        }.frame(height: height)
    }
}

/// Green gradient header with rounded bottom corners and the tape motif.
struct HeroHeader<Extra: View>: View {
    let title: String
    var subtitle: String?
    var onBack: (() -> Void)?
    var backLabel: String?
    var symbol: String?
    @ViewBuilder var extra: () -> Extra

    var body: some View {
        VStack(spacing: 0) {
            VStack(alignment: .leading, spacing: 8) {
                HStack(alignment: .center, spacing: 4) {
                    if let onBack {
                        Button(action: onBack) {
                            Image(systemName: "chevron.backward").font(.system(size: 22, weight: .bold)).foregroundColor(.white)
                                .frame(width: 56, height: 56)
                        }.accessibilityLabel(backLabel ?? "")
                    }
                    VStack(alignment: .leading, spacing: 2) {
                        Text(title).font(Fonts.headline).foregroundColor(.white)
                        if let subtitle { Text(subtitle).font(Fonts.bodyMedium).foregroundColor(.white.opacity(0.88)) }
                    }
                    Spacer(minLength: 8)
                    if let symbol {
                        Image(systemName: symbol).font(.system(size: 30)).foregroundColor(.white)
                            .frame(width: 64, height: 64).background(Circle().fill(Color.white.opacity(0.18)))
                    }
                }
                extra()
            }
            .padding(.horizontal, 20).padding(.top, 12).padding(.bottom, 18)
            TapeStripe(height: 8)
        }
        .background(LinearGradient(colors: [Brand.greenDark, Brand.green, Brand.greenMid], startPoint: .topLeading, endPoint: .bottomTrailing))
        .clipShape(RoundedCorner(radius: 32, corners: [.bottomLeft, .bottomRight]))
    }
}

extension HeroHeader where Extra == EmptyView {
    init(title: String, subtitle: String? = nil, onBack: (() -> Void)? = nil, backLabel: String? = nil, symbol: String? = nil) {
        self.init(title: title, subtitle: subtitle, onBack: onBack, backLabel: backLabel, symbol: symbol) { EmptyView() }
    }
}

struct RoundedCorner: Shape {
    var radius: CGFloat
    var corners: UIRectCorner
    func path(in rect: CGRect) -> Path {
        Path(UIBezierPath(roundedRect: rect, byRoundingCorners: corners, cornerRadii: CGSize(width: radius, height: radius)).cgPath)
    }
}

/// White card with a soft shadow.
struct Card<Content: View>: View {
    @ViewBuilder var content: () -> Content
    var body: some View {
        content().padding(18).frame(maxWidth: .infinity, alignment: .leading)
            .background(RoundedRectangle(cornerRadius: 24).fill(Color.white))
            .overlay(RoundedRectangle(cornerRadius: 24).stroke(Brand.line, lineWidth: 1))
            .shadow(color: .black.opacity(0.06), radius: 6, y: 3)
    }
}

/// Large tappable tile: icon in a soft circle, title, subtitle, chevron. `primary` = filled green (main action).
struct ActionTile: View {
    let symbol: String
    let title: String
    let subtitle: String
    var primary = false
    let action: () -> Void
    @Environment(\.layoutDirection) private var direction

    var body: some View {
        Button(action: action) {
            HStack(spacing: 16) {
                Image(systemName: symbol).font(.system(size: 28)).foregroundColor(primary ? .white : Brand.green)
                    .frame(width: 64, height: 64).background(Circle().fill(primary ? Color.white.opacity(0.18) : Brand.greenSoft))
                VStack(alignment: .leading, spacing: 4) {
                    Text(title).font(Fonts.title).foregroundColor(primary ? .white : Brand.ink)
                    Text(subtitle).font(Fonts.bodyMedium).foregroundColor(primary ? .white.opacity(0.9) : Brand.inkSoft)
                        .multilineTextAlignment(.leading)
                }
                Spacer(minLength: 4)
                Image(systemName: direction == .rightToLeft ? "chevron.left" : "chevron.right")
                    .foregroundColor(primary ? .white : Brand.inkSoft)
            }
            .padding(18).frame(minHeight: 96).frame(maxWidth: .infinity)
            .background(RoundedRectangle(cornerRadius: 28).fill(primary ? Brand.green : Color.white))
            .overlay(RoundedRectangle(cornerRadius: 28).stroke(primary ? Color.clear : Brand.line, lineWidth: 1))
            .shadow(color: .black.opacity(0.07), radius: 6, y: 3)
        }.buttonStyle(.plain)
    }
}

struct PrimaryButton: View {
    let title: String
    var enabled = true
    var destructive = false
    let action: () -> Void
    var body: some View {
        Button(action: action) {
            Text(title).font(Fonts.label).foregroundColor(.white).frame(maxWidth: .infinity, minHeight: 56)
                .background(RoundedRectangle(cornerRadius: 28).fill(enabled ? (destructive ? Brand.error : Brand.green) : Brand.inkSoft.opacity(0.35)))
        }.disabled(!enabled)
    }
}

struct SecondaryButton: View {
    let title: String
    let action: () -> Void
    var body: some View {
        Button(action: action) {
            Text(title).font(Fonts.label).foregroundColor(Brand.green).frame(maxWidth: .infinity, minHeight: 56)
                .background(RoundedRectangle(cornerRadius: 28).fill(Color.white))
                .overlay(RoundedRectangle(cornerRadius: 28).stroke(Brand.green, lineWidth: 2))
        }
    }
}

/// Selectable chip (language, sex, ...). Selected = filled with a check mark.
struct ChoiceChip: View {
    let title: String
    let selected: Bool
    let action: () -> Void
    var body: some View {
        Button(action: action) {
            Text((selected ? "✓ " : "") + title).font(Fonts.label)
                .lineLimit(1).minimumScaleFactor(0.75)   // never wrap the check mark onto its own line
                .foregroundColor(selected ? .white : Brand.ink)
                .padding(.horizontal, 20).frame(minHeight: 56)
                .background(Capsule().fill(selected ? Brand.green : Color.white))
                .overlay(Capsule().stroke(selected ? Color.clear : Brand.line, lineWidth: 2))
        }
    }
}

struct ToggleRow: View {
    let title: String
    @Binding var isOn: Bool
    var body: some View {
        Toggle(isOn: $isOn) { Text(title).font(Fonts.body).foregroundColor(Brand.ink) }
            .tint(Brand.green).frame(minHeight: 56)
    }
}

/// Screen scaffold: hero header + scrolling content on the sand background.
struct Screen<Content: View, Extra: View>: View {
    let title: String
    var subtitle: String?
    var onBack: (() -> Void)?
    var backLabel: String?
    var symbol: String?
    @ViewBuilder var extra: () -> Extra
    @ViewBuilder var content: () -> Content

    var body: some View {
        VStack(spacing: 0) {
            HeroHeader(title: title, subtitle: subtitle, onBack: onBack, backLabel: backLabel, symbol: symbol, extra: extra)
            ScrollView { VStack(alignment: .leading, spacing: 16) { content() }.padding(20) }
        }
        .background(Brand.sand.ignoresSafeArea())
        .navigationBarBackButtonHidden(true)
        .toolbar(.hidden, for: .navigationBar)
    }
}

extension Screen where Extra == EmptyView {
    init(title: String, subtitle: String? = nil, onBack: (() -> Void)? = nil, backLabel: String? = nil, symbol: String? = nil,
         @ViewBuilder content: @escaping () -> Content) {
        self.init(title: title, subtitle: subtitle, onBack: onBack, backLabel: backLabel, symbol: symbol, extra: { EmptyView() }, content: content)
    }
}

/// Small pill, e.g. "Hors ligne OK".
struct Pill: View {
    let text: String
    let symbol: String
    var body: some View {
        Label(text, systemImage: symbol).font(.system(size: 18, weight: .bold)).foregroundColor(Brand.green)
            .padding(.horizontal, 16).frame(minHeight: 44).background(Capsule().fill(Color.white))
    }
}
