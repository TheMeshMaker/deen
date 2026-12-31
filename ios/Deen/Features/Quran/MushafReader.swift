import DeenKit
import SwiftUI
import UIKit

/// The Quran page by page: swipe like turning the pages of the mushaf (right to left, whatever the app's
/// language), long-press a verse for what it offers, tap the page number to go to another page.
struct MushafReader: View {
    let quran: Quran
    @Binding var place: QuranPosition
    /// The verse to tint: the one pressed or being recited.
    let marked: QuranPosition?
    let reciting: QuranPosition?
    let onVerse: (QuranPosition) -> Void
    @Environment(AppModel.self) private var model
    @Environment(\.deenTheme) private var theme
    @Environment(\.colorScheme) private var scheme
    @State private var page: Int?
    @State private var choosingPage = false
    @State private var typed = ""

    init(quran: Quran, place: Binding<QuranPosition>, marked: QuranPosition?, reciting: QuranPosition?, onVerse: @escaping (QuranPosition) -> Void) {
        self.quran = quran
        _place = place
        self.marked = marked
        self.reciting = reciting
        self.onVerse = onVerse
        _page = State(initialValue: quran.pages.page(of: place.wrappedValue))
    }

    var body: some View {
        // A sideways scroll view reaches under the bars, so each page keeps itself between them.
        GeometryReader { screen in
            let bars = screen.safeAreaInsets
            ScrollView(.horizontal) {
                LazyHStack(spacing: 0) {
                    // Page 1 is the rightmost.
                    ForEach((1...quran.pages.count).reversed(), id: \.self) { number in
                        MushafPage(
                            number: number, parts: { quran.page(number) }, accent: theme.accent, dark: scheme == .dark,
                            bookmarks: model.settings.bookmarks, marked: marked, onVerse: onVerse
                        )
                        .frame(width: screen.size.width, height: screen.size.height)
                        .padding(.top, bars.top)
                        .padding(.bottom, bars.bottom)
                    }
                }
                .scrollTargetLayout()
            }
            .scrollTargetBehavior(.paging)
            .scrollPosition(id: $page)
            .scrollIndicators(.hidden)
            .environment(\.layoutDirection, .leftToRight)
            .accessibilityIdentifier("mushaf")
            .ignoresSafeArea(edges: .vertical)
        }
        .ignoresSafeArea(.keyboard)
        .safeAreaInset(edge: .bottom, spacing: 0) { footer }
        .onAppear { arrive(at: page) }
        .onChange(of: page) { _, page in arrive(at: page) }
        .onChange(of: reciting) { _, verse in
            // The recitation turns the page when it reaches the next one, unless the reader is elsewhere.
            if let verse, let page, quran.pages.page(of: verse) == page + 1 { withAnimation(.smooth) { self.page = page + 1 } }
        }
        .alert(L("feature_quran_go_to_page"), isPresented: $choosingPage) {
            TextField(Formats.localDigits("1 – \(quran.pages.count)"), text: $typed).keyboardType(.numberPad)
            Button(L("feature_quran_go")) {
                // Digits of any script (٤٢ as well as 42).
                let number = typed.prefix(4).compactMap(\.wholeNumberValue).reduce(0) { $0 * 10 + $1 }
                if (1...quran.pages.count).contains(number) { page = number }
            }
            Button(role: .cancel, action: {})
        }
    }

    private var footer: some View {
        let number = page ?? 1
        return Button {
            typed = ""
            choosingPage = true
        } label: {
            HStack(spacing: 6) {
                Text(L("feature_quran_page", "\(number)")).fontWeight(.semibold).foregroundStyle(.tint)
                Text("· " + L("feature_quran_juz", "\(quran.juz(ofPage: number))")).foregroundStyle(.secondary)
            }
            .font(.subheadline.monospacedDigit())
            .padding(.horizontal, 20)
            .frame(minHeight: 44)
            .contentShape(.capsule)
        }
        .buttonStyle(.plain)
        .accessibilityHint(L("feature_quran_go_to_page"))
        .accessibilityIdentifier("pageNumber")
        .environment(\.layoutDirection, isArabicUI ? .rightToLeft : .leftToRight)
    }

    /// The place follows the page: its first verse, unless it is on it already. On the last page all has been read.
    private func arrive(at page: Int?) {
        guard let page else { return }
        if page == quran.pages.count {
            place = QuranPosition(surah: 114, ayah: 6)
        } else if quran.pages.page(of: place) != page {
            place = quran.pages.start(of: page)
        }
    }
}

/// One page, in a text view: SwiftUI's Text can't justify lines or tell which verse is under a finger.
private struct MushafPage: UIViewRepresentable {
    let number: Int
    let parts: () -> [PagePart]
    let accent: Color
    let dark: Bool
    let bookmarks: [QuranPosition]
    let marked: QuranPosition?
    let onVerse: (QuranPosition) -> Void

    func makeUIView(context: Context) -> PageTextView { .make() }

    func updateUIView(_ view: PageTextView, context: Context) { view.show(self) }

    func sizeThatFits(_ proposal: ProposedViewSize, uiView: PageTextView, context: Context) -> CGSize? {
        proposal.replacingUnspecifiedDimensions()
    }
}

/// A page's text, with where its verses (and their end marks) and the surahs' headings are in it.
private struct PageText {
    struct Verse {
        let at: QuranPosition
        let text: String
        let range: NSRange
        let mark: NSRange
    }

    let string: String
    let verses: [Verse]
    let headings: [NSRange]
    /// Headings and the Bismillahs under them.
    let centred: [NSRange]

    init(_ parts: [PagePart]) {
        let all = NSMutableString()
        var verses: [Verse] = [], headings: [NSRange] = [], centred: [NSRange] = []
        func add(_ text: String) -> NSRange {
            let start = all.length
            all.append(text)
            return NSRange(location: start, length: all.length - start)
        }
        for part in parts {
            if all.length > 0 { _ = add("\n") }
            if let first = part.ayahs.first, first.number == 1 {
                let heading = add("سُورَةُ \(part.surah.arabicName)")
                headings.append(heading)
                centred.append(heading)
                if let bismillah = first.bismillah {
                    _ = add("\n")
                    centred.append(add(bismillah))
                }
                _ = add("\n")
            }
            for (i, ayah) in part.ayahs.enumerated() {
                if i > 0 { _ = add(" ") }
                // A no-break space keeps the verse sign with the verse's last word.
                let words = add(ayah.text + "\u{00A0}")
                let mark = add(endOfAyah(ayah.number))
                verses.append(Verse(at: QuranPosition(surah: ayah.surah, ayah: ayah.number), text: ayah.text, range: NSUnionRange(words, mark), mark: mark))
            }
        }
        string = all as String
        self.verses = verses
        self.headings = headings
        self.centred = centred
    }

    func styled(size: CGFloat, accent: UIColor) -> NSAttributedString {
        // Tall lines: the font sets the pause marks high above the words, where the line above would touch them.
        let lines = NSMutableParagraphStyle()
        lines.baseWritingDirection = .rightToLeft
        lines.alignment = .justified
        lines.minimumLineHeight = size * 2.25
        lines.maximumLineHeight = size * 2.25
        let middle = NSMutableParagraphStyle()
        middle.setParagraphStyle(lines)
        middle.alignment = .center
        let styled = NSMutableAttributedString(string: string, attributes: [
            .font: UIFont(name: "AmiriQuran-Regular", size: size) ?? .systemFont(ofSize: size),
            .foregroundColor: UIColor.label,
            .paragraphStyle: lines,
        ])
        for range in centred { styled.addAttribute(.paragraphStyle, value: middle, range: range) }
        for range in headings + verses.map(\.mark) { styled.addAttribute(.foregroundColor, value: accent, range: range) }
        return styled
    }

    /// The largest text size at which the whole page fits, within readable bounds (a page that still doesn't, scrolls).
    func size(fitting width: CGFloat, by height: CGFloat) -> CGFloat {
        let smallest: CGFloat = 15
        var size: CGFloat = 30
        while size > smallest {
            let storage = NSTextStorage(attributedString: styled(size: size, accent: .label))
            let layout = NSLayoutManager()
            let container = NSTextContainer(size: CGSize(width: width, height: .greatestFiniteMagnitude))
            container.lineFragmentPadding = 0
            layout.addTextContainer(container)
            storage.addLayoutManager(layout)
            layout.ensureLayout(for: container)
            let needed = layout.usedRect(for: container).height
            if needed <= height { return size }
            // The area text covers grows with the square of its size: jump close, then settle.
            size = max(smallest, min(size - 0.25, size * (height / needed).squareRoot()))
        }
        return smallest
    }
}

private final class PageTextView: UITextView {
    private var page: MushafPage?
    private var content = PageText([])
    private var fitted = CGSize.zero
    /// The bands behind the surahs' names.
    private let bands = CAShapeLayer()
    /// The text view alone doesn't keep the storage of a text stack made by hand.
    private var kept: NSTextStorage?

    static func make() -> PageTextView {
        let storage = NSTextStorage(), layout = NSLayoutManager(), container = NSTextContainer(size: .zero)
        container.lineFragmentPadding = 0
        container.widthTracksTextView = true
        layout.addTextContainer(container)
        storage.addLayoutManager(layout)
        let view = PageTextView(frame: .zero, textContainer: container)
        view.kept = storage
        view.isEditable = false
        view.isSelectable = false
        view.backgroundColor = .clear
        view.showsVerticalScrollIndicator = false
        view.contentInsetAdjustmentBehavior = .never
        view.bands.lineWidth = 1
        view.layer.insertSublayer(view.bands, at: 0)
        view.addGestureRecognizer(UILongPressGestureRecognizer(target: view, action: #selector(PageTextView.pressed)))
        return view
    }

    func show(_ new: MushafPage) {
        let old = page
        page = new
        if old?.number != new.number { content = PageText(new.parts()) }
        if old?.number != new.number || old?.accent != new.accent || old?.dark != new.dark {
            fitted = .zero
            setNeedsLayout()
        } else if old?.marked != new.marked || old?.bookmarks != new.bookmarks {
            tintVerses()
        }
    }

    override func layoutSubviews() {
        if let page, bounds.width > 0, bounds.height > 0, bounds.size != fitted {
            fitted = bounds.size
            fit(page)
        }
        super.layoutSubviews()
    }

    private func fit(_ page: MushafPage) {
        let margin: CGFloat = 6
        let side = max(16, (bounds.width - 620) / 2)
        let width = bounds.width - 2 * side
        let accent = UIColor(page.accent)
        textContainerInset = UIEdgeInsets(top: margin, left: side, bottom: margin, right: side)
        textContainer.size = CGSize(width: width, height: .greatestFiniteMagnitude)
        textStorage.setAttributedString(content.styled(size: content.size(fitting: width, by: bounds.height - 2 * margin), accent: accent))
        layoutManager.ensureLayout(for: textContainer)
        textContainerInset.top = max(margin, (bounds.height - layoutManager.usedRect(for: textContainer).height) / 2)
        contentOffset = .zero

        let path = UIBezierPath()
        for heading in content.headings {
            let line = layoutManager.lineFragmentRect(forGlyphAt: layoutManager.glyphIndexForCharacter(at: heading.location), effectiveRange: nil)
            path.append(UIBezierPath(roundedRect: line.offsetBy(dx: side, dy: textContainerInset.top).insetBy(dx: 1, dy: 4), cornerRadius: 14))
        }
        bands.path = path.cgPath
        bands.fillColor = accent.withAlphaComponent(0.08).cgColor
        bands.strokeColor = accent.withAlphaComponent(0.35).cgColor
        tintVerses()
        describeVerses()
    }

    private func tintVerses() {
        guard let page, textStorage.length > 0 else { return }
        textStorage.beginEditing()
        textStorage.removeAttribute(.backgroundColor, range: NSRange(location: 0, length: textStorage.length))
        for verse in content.verses {
            if page.bookmarks.contains(verse.at) {
                textStorage.addAttribute(.backgroundColor, value: UIColor(page.accent).withAlphaComponent(0.16), range: verse.mark)
            }
            if page.marked == verse.at {
                textStorage.addAttribute(.backgroundColor, value: UIColor(Color.recitation.opacity(0.14)), range: verse.range)
            }
        }
        textStorage.endEditing()
    }

    @objc private func pressed(_ gesture: UILongPressGestureRecognizer) {
        guard gesture.state == .began else { return }
        let point = gesture.location(in: self)
        let index = layoutManager.characterIndex(
            for: CGPoint(x: point.x - textContainerInset.left, y: point.y - textContainerInset.top),
            in: textContainer, fractionOfDistanceBetweenInsertionPoints: nil
        )
        guard let verse = content.verses.first(where: { NSLocationInRange(index, $0.range) }) else { return }
        UIImpactFeedbackGenerator(style: .medium).impactOccurred()
        page?.onVerse(verse.at)
    }

    /// VoiceOver goes verse by verse; activating one is the same as pressing it.
    private func describeVerses() {
        isAccessibilityElement = false
        accessibilityElements = content.verses.map { verse in
            let element = VerseElement(accessibilityContainer: self)
            let glyphs = layoutManager.glyphRange(forCharacterRange: verse.range, actualCharacterRange: nil)
            element.accessibilityFrameInContainerSpace = layoutManager.boundingRect(forGlyphRange: glyphs, in: textContainer)
                .offsetBy(dx: textContainerInset.left, dy: textContainerInset.top)
            element.accessibilityLabel = L("feature_quran_verse", "\(verse.at.ayah)")
            element.accessibilityValue = verse.text
            element.accessibilityTraits = .button
            element.open = { [weak self] in self?.page?.onVerse(verse.at) }
            return element
        }
    }
}

private final class VerseElement: UIAccessibilityElement {
    var open: () -> Void = {}

    override func accessibilityActivate() -> Bool {
        open()
        return true
    }
}
