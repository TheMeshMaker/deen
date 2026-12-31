import DeenKit
import SwiftUI
import UIKit

/// The reader, verse by verse or as the mushaf's pages (⋮ switches). Remembers where you stopped.
/// ⋮ also has player mode (recites the surah and lights up the word being recited), the surah's tafsir and
/// the reciter. Long-press a verse to listen from it, read its tafsir, bookmark, copy or share it.
struct QuranReaderView: View {
    @Environment(AppModel.self) private var model
    /// Where the reader is; the two views hand over to each other here.
    @State private var place: QuranPosition
    /// This reading has reached the khatmah's place, so it moves the khatmah along.
    @State private var inKhatmah = false
    @State private var copied = false
    @State private var playerMode = false
    @State private var sheet: ReaderSheet?
    @State private var tafsirFrom: QuranPosition?
    @State private var player = QuranPlayer.shared

    init(start: QuranPosition) {
        _place = State(initialValue: start)
    }

    var body: some View {
        if let quran = model.quran, let surah = quran.surah(place.surah) {
            content(quran, surah)
        } else {
            ProgressView().task { await model.loadQuran() }
        }
    }

    private func content(_ quran: Quran, _ surah: Surah) -> some View {
        Group {
            if model.settings.pageView {
                MushafReader(quran: quran, place: $place, marked: markedVerse, reciting: reciting) { sheet = .verse($0) }
            } else {
                VerseReader(quran: quran, surah: surah, place: $place, following: playerMode) { actions(surah, $0) }
            }
        }
        .navigationTitle(surah.title)
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItem(placement: .topBarTrailing) { menu }
        }
        .safeAreaInset(edge: .bottom) {
            if playerMode || (model.settings.pageView && player.active) {
                // The bar follows the surah being recited, which on a page may not be the page's first.
                PlayerBar(surah: (model.settings.pageView ? player.surah.flatMap(quran.surah) : nil) ?? surah) {
                    if player.surah == surah.number || model.settings.pageView { player.stop() }
                    withAnimation(.smooth) { playerMode = false }
                }
                .transition(.move(edge: .bottom).combined(with: .opacity))
            }
        }
        .task(id: place) {
            // Remember the place once scrolling has settled.
            try? await Task.sleep(for: .milliseconds(600))
            guard !Task.isCancelled else { return }
            inKhatmah = model.saveReading(at: place, khatmah: inKhatmah)
        }
        .onChange(of: model.settings.reciterID) { _, _ in
            // Switching voice mid-surah carries on from the same verse.
            if let at = reciting, let reciting = quran.surah(at.surah) { player.play(surah: reciting, from: at.ayah, reciter: reciter) }
        }
        .sheet(item: $sheet) { shown in
            switch shown {
            case .verse(let at): verseSheet(quran, at)
            case .tafsir(let at):
                if let surah = quran.surah(at.surah) {
                    TafsirSheet(surah: surah, ayah: at.ayah) {
                        sheet = nil
                        tafsirFrom = at
                    }
                    .presentationDetents([.medium, .large])
                }
            }
        }
        .navigationDestination(isPresented: Binding(get: { tafsirFrom != nil }, set: { if !$0 { tafsirFrom = nil } })) {
            if let from = tafsirFrom, let surah = quran.surah(from.surah) { SurahTafsirView(surah: surah, startAyah: from.ayah) }
        }
        .overlay(alignment: .bottom) {
            if copied {
                Text(L("core_ui_copied"))
                    .font(.subheadline.weight(.medium))
                    .padding(.horizontal, 18).padding(.vertical, 10)
                    .glassEffect(.regular, in: .capsule)
                    .padding(.bottom, playerMode ? 96 : 24)
                    .transition(.move(edge: .bottom).combined(with: .opacity))
            }
        }
    }

    private var menu: some View {
        Menu {
            Toggle(isOn: $playerMode.animation(.smooth)) { Label(L("feature_quran_player_mode"), systemImage: "waveform") }
            Button { model.update { $0.pageView.toggle() } } label: {
                Label(L(model.settings.pageView ? "feature_quran_verse_view" : "feature_quran_page_view"),
                      systemImage: model.settings.pageView ? "list.bullet" : "book.pages")
            }
            Button { tafsirFrom = place } label: { Label(L("feature_quran_surah_tafsir"), systemImage: "text.book.closed") }
            Picker(selection: model.binding(\.reciterID)) {
                ForEach(Reciter.allCases) { Text($0.name(arabic: isArabicUI)).tag($0.rawValue) }
            } label: {
                Label(L("feature_quran_reciter"), systemImage: "person.wave.2")
            }
            .pickerStyle(.menu)
        } label: {
            Image(systemName: "ellipsis")
        }
        .accessibilityLabel(L("feature_quran_more"))
        .accessibilityIdentifier("readerMenu")
    }

    /// A page's verse, pressed: its words and what to do with it.
    @ViewBuilder
    private func verseSheet(_ quran: Quran, _ at: QuranPosition) -> some View {
        if let surah = quran.surah(at.surah), let ayah = quran.ayahs(of: at.surah).first(where: { $0.number == at.ayah }) {
            NavigationStack {
                List {
                    Text("\(ayah.text)\u{00A0}\(endOfAyah(ayah.number))").font(.custom("AmiriQuran-Regular", size: 22)).lineSpacing(8).arabicBlock()
                    actions(surah, ayah)
                }
                .navigationTitle(L("feature_quran_position", surah.title, "\(ayah.number)"))
                .navigationBarTitleDisplayMode(.inline)
            }
            .presentationDetents([.medium, .large])
        }
    }

    private var reciter: Reciter { Reciter(rawValue: model.settings.reciterID) ?? .alafasy }

    /// The verse being recited (the opening Bismillah counts as the first).
    private var reciting: QuranPosition? {
        player.surah.flatMap { surah in player.ayah.map { QuranPosition(surah: surah, ayah: max($0, 1)) } }
    }

    /// The verse a page tints: the one pressed, or else the one being recited.
    private var markedVerse: QuranPosition? {
        if case .verse(let at) = sheet { return at }
        return player.ayah == 0 ? nil : reciting
    }

    private func actions(_ surah: Surah, _ ayah: Ayah) -> VerseActions {
        let at = QuranPosition(surah: surah.number, ayah: ayah.number)
        return VerseActions(
            surah: surah, ayah: ayah, bookmarked: model.settings.bookmarks.contains(at),
            onListen: {
                sheet = nil
                withAnimation(.smooth) { playerMode = true }
                player.play(surah: surah, from: ayah.number, reciter: reciter)
            },
            onTafsir: { sheet = .tafsir(at) },
            onBookmark: {
                sheet = nil
                model.update { s in
                    if let i = s.bookmarks.firstIndex(of: at) { s.bookmarks.remove(at: i) } else { s.bookmarks.insert(at, at: 0) }
                }
            },
            onCopy: {
                sheet = nil
                UIPasteboard.general.string = "\(ayah.text) ﴿\(surah.arabicName) \(arabicDigits(ayah.number))﴾"
                withAnimation(.spring) { copied = true }
                Task {
                    try? await Task.sleep(for: .seconds(1.6))
                    withAnimation { copied = false }
                }
            }
        )
    }
}

private enum ReaderSheet: Hashable, Identifiable {
    case verse(QuranPosition), tafsir(QuranPosition)
    var id: Self { self }
}

/// What a verse offers: in the verse view's long-press menu and the page view's sheet.
struct VerseActions: View {
    let surah: Surah
    let ayah: Ayah
    let bookmarked: Bool
    var onListen: () -> Void
    var onTafsir: () -> Void
    var onBookmark: () -> Void
    var onCopy: () -> Void

    var body: some View {
        Button(action: onListen) { Label(L("feature_quran_play_from_here"), systemImage: "play.circle") }
        Button(action: onTafsir) { Label(L("feature_quran_tafsir"), systemImage: "text.book.closed") }
        Button(action: onBookmark) {
            Label(L(bookmarked ? "feature_quran_unbookmark" : "feature_quran_bookmark"), systemImage: bookmarked ? "bookmark.slash" : "bookmark")
        }
        Button(action: onCopy) { Label(L("core_ui_copy"), systemImage: "doc.on.doc") }
        ShareLink(item: "\(ayah.text) ﴿\(surah.arabicName) \(arabicDigits(ayah.number))﴾") {
            Label(L("core_ui_share"), systemImage: "square.and.arrow.up")
        }
    }
}

/// A surah verse by verse, in Amiri Quran with the Bismillah as a header.
private struct VerseReader: View {
    let quran: Quran
    let surah: Surah
    @Binding var place: QuranPosition
    /// Scroll along with the recitation.
    let following: Bool
    let actions: (Ayah) -> VerseActions
    @Environment(AppModel.self) private var model
    @State private var visible: Int?
    /// The verse the surah was opened at, until scrolling says which one is at the top; nil before it has appeared.
    @State private var opened: Int?
    @State private var atEnd = false
    @State private var player = QuranPlayer.shared

    var body: some View {
        let ayahs = quran.ayahs(of: surah.number)
        let juz = quran.juzStarts(in: surah.number)
        let playingHere = player.surah == surah.number
        ScrollViewReader { proxy in
            ScrollView {
                LazyVStack(spacing: 0) {
                    header(bismillah: ayahs.first?.bismillah, lit: playingHere && player.ayah == 0)
                    ForEach(ayahs) { ayah in
                        let current = playingHere && player.ayah == ayah.number
                        VerseView(
                            ayah: ayah, juz: juz[ayah.number],
                            bookmarked: model.settings.bookmarks.contains(QuranPosition(surah: surah.number, ayah: ayah.number)),
                            current: current, word: current ? player.word : nil, actions: actions(ayah)
                        )
                        .id(ayah.number)
                        .accessibilityIdentifier("verse-\(ayah.number)")
                    }
                    surahNavigation
                }
                .scrollTargetLayout()
            }
            .scrollPosition(id: $visible, anchor: .top)
            .onAppear {
                let from = place.ayah
                opened = from
                if from > 1 { proxy.scrollTo(from, anchor: .top) }
                // A surah that fits on the screen has been read once it is open.
                if atEnd { remember() }
            }
            .onChange(of: player.ayah) { _, ayah in
                guard following, playingHere, let ayah, ayah > 0 else { return }
                withAnimation(.smooth) { proxy.scrollTo(ayah, anchor: .center) }
            }
            // The last verses never reach the top: at the end of the surah, all of it has been read.
            .onScrollGeometryChange(for: Bool.self) { geometry in
                geometry.contentSize.height > 0
                    && geometry.contentOffset.y + geometry.containerSize.height >= geometry.contentSize.height - 40
            } action: { _, end in
                atEnd = end
                remember()
            }
            .onChange(of: visible) { _, _ in remember() }
        }
        .id(surah.number)
    }

    private func remember() {
        // The scroll view reports before the surah has appeared, when it is still at its start.
        guard let opened else { return }
        place = QuranPosition(surah: surah.number, ayah: atEnd ? surah.ayahCount : visible ?? opened)
    }

    private func header(bismillah: String?, lit: Bool) -> some View {
        VStack(spacing: 10) {
            Text("سُورَةُ \(surah.arabicName)")
                .font(.custom("Amiri-Bold", size: 30))
                .padding(.horizontal, 28).padding(.vertical, 10)
                .glassEffect(.regular.tint(.accentColor.opacity(0.18)), in: .capsule)
            Text("\(L(surah.isMedinan ? "feature_quran_medinan" : "feature_quran_meccan")) · \(LP("feature_quran_verses", surah.ayahCount))")
                .font(.footnote).foregroundStyle(.secondary)
            if let bismillah {
                Text(bismillah)
                    .font(.custom("AmiriQuran-Regular", size: 26))
                    .foregroundStyle(lit ? AnyShapeStyle(Color.recitation) : AnyShapeStyle(.primary))
                    .padding(.top, 12)
            }
        }
        .frame(maxWidth: .infinity)
        .padding(.vertical, 20)
    }

    private var surahNavigation: some View {
        HStack(spacing: 12) {
            if let previous = quran.surah(surah.number - 1) {
                Button { go(to: previous) } label: {
                    Label(L("feature_quran_previous"), systemImage: "chevron.backward").frame(maxWidth: .infinity)
                }
            }
            if let next = quran.surah(surah.number + 1) {
                Button { go(to: next) } label: {
                    Label(L("feature_quran_next"), systemImage: "chevron.forward").frame(maxWidth: .infinity)
                }
            }
        }
        .buttonStyle(.glass)
        .padding(20)
    }

    private func go(to next: Surah) {
        visible = nil
        atEnd = false
        place = QuranPosition(surah: next.number, ayah: 1)
    }
}

extension Color {
    /// The green that marks the word being recited (the same in every theme, as on Android).
    static var recitation: Color {
        Color(UIColor { traits in
            traits.userInterfaceStyle == .dark ? UIColor(red: 0.20, green: 0.83, blue: 0.60, alpha: 1)
                : UIColor(red: 0.04, green: 0.60, blue: 0.40, alpha: 1)
        })
    }
}

private struct VerseView: View {
    let ayah: Ayah
    let juz: Int?
    let bookmarked: Bool
    let current: Bool
    let word: Int?
    let actions: VerseActions

    var body: some View {
        VStack(spacing: 8) {
            if let juz {
                Text(L("feature_quran_juz", Formats.localDigits("\(juz)")))
                    .font(.caption.weight(.semibold))
                    .foregroundStyle(.tint)
                    .frame(maxWidth: .infinity, alignment: .center)
            }
            HStack(alignment: .top) {
                if bookmarked {
                    Image(systemName: "bookmark.fill").foregroundStyle(.tint).font(.footnote)
                }
                // A no-break space keeps the verse sign with the verse's last word.
                Text(current ? highlighted(ayah.text, word: word, green: .recitation) + AttributedString("\u{00A0}\(endOfAyah(ayah.number))")
                             : AttributedString("\(ayah.text)\u{00A0}\(endOfAyah(ayah.number))"))
                    .font(.custom("AmiriQuran-Regular", size: 26))
                    .lineSpacing(14)
                    .arabicBlock()
            }
        }
        .padding(.horizontal, 20)
        .padding(.vertical, 14)
        .background(current ? Color.recitation.opacity(0.07) : .clear)
        .contentShape(Rectangle())
        .contextMenu { actions }
        .accessibilityLabel(L("feature_quran_verse", Formats.localDigits("\(ayah.number)")))
        .accessibilityValue(ayah.text)
        Divider().padding(.horizontal, 20).opacity(0.4)
    }
}

// MARK: - Tafsir

/// The tafsir sources as chips; the chosen one is remembered.
struct TafsirChips: View {
    @Binding var selection: String

    var body: some View {
        ScrollView(.horizontal) {
            GlassEffectContainer(spacing: 8) {
                HStack(spacing: 8) {
                    ForEach(TafsirSource.allCases) { source in
                        let chosen = selection == source.rawValue
                        Button { selection = source.rawValue } label: {
                            Text(source.name(arabic: isArabicUI)).font(.subheadline.weight(chosen ? .semibold : .regular))
                                .padding(.horizontal, 6)
                        }
                        .buttonStyle(.glass)
                        .tint(chosen ? .accentColor : nil)
                    }
                }
                .padding(.horizontal, 20)
            }
        }
        .scrollIndicators(.hidden)
    }
}

/// One verse's tafsir, from the verse's long-press menu.
struct TafsirSheet: View {
    let surah: Surah
    let ayah: Int
    var onWholeSurah: () -> Void
    @Environment(AppModel.self) private var model
    @State private var entries: [TafsirEntry]?
    @State private var meaning: [Int: String] = [:]
    @State private var unavailable = false

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 16) {
                    TafsirChips(selection: model.binding(\.tafsirID)).padding(.horizontal, -20)
                    if let text = model.quran?.ayahs(of: surah.number).first(where: { $0.number == ayah })?.text {
                        ArabicBlock(text: "\(text)\u{00A0}\(endOfAyah(ayah))", size: 24)
                    }
                    if !isArabicUI, let meaning = meaning[ayah] {
                        VStack(alignment: .leading, spacing: 4) {
                            Text(L("feature_quran_meaning")).font(.subheadline.weight(.semibold)).foregroundStyle(.tint)
                            Text(meaning)
                            Text(L("feature_quran_meaning_credit")).font(.caption).foregroundStyle(.secondary)
                        }
                    }
                    TafsirBody(entry: entries?.first { $0.ayah == ayah }, loading: entries == nil && !unavailable, unavailable: unavailable) {
                        Task { await load() }
                    }
                    Button(action: onWholeSurah) { Label(L("feature_quran_tafsir_full"), systemImage: "text.book.closed") }
                        .buttonStyle(.glass)
                }
                .padding(20)
            }
            .navigationTitle(L("feature_quran_tafsir_of", surah.title, Formats.localDigits("\(ayah)")))
            .navigationBarTitleDisplayMode(.inline)
        }
        .task(id: model.settings.tafsirID) { await load() }
    }

    private func load() async {
        entries = nil
        unavailable = false
        meaning = await model.meaning(surah: surah.number)
        entries = await model.tafsir(surah: surah)
        unavailable = entries == nil
    }
}

struct TafsirBody: View {
    let entry: TafsirEntry?
    let loading: Bool
    let unavailable: Bool
    var onRetry: () -> Void

    var body: some View {
        if loading {
            ProgressView().frame(maxWidth: .infinity)
        } else if unavailable {
            VStack(alignment: .leading, spacing: 10) {
                Text(L("feature_quran_tafsir_offline")).foregroundStyle(.secondary)
                Button(L("feature_quran_retry"), action: onRetry).buttonStyle(.glass)
            }
        } else if let entry {
            if let covered = entry.coveredBy {
                Text(L("feature_quran_tafsir_together", Formats.localDigits("\(covered)"))).font(.footnote).foregroundStyle(.secondary)
            }
            ArabicBlock(text: entry.text, size: 20)
        }
    }
}

/// The tafsir of a whole surah, verse by verse.
struct SurahTafsirView: View {
    let surah: Surah
    let startAyah: Int
    @Environment(AppModel.self) private var model
    @State private var entries: [TafsirEntry]?
    @State private var meaning: [Int: String] = [:]
    @State private var unavailable = false

    var body: some View {
        ScrollViewReader { proxy in
            List {
                TafsirChips(selection: model.binding(\.tafsirID))
                    .listRowInsets(EdgeInsets())
                    .listRowBackground(Color.clear)
                if unavailable {
                    TafsirBody(entry: nil, loading: false, unavailable: true) { Task { await load() } }
                } else if let entries {
                    ForEach(model.quran?.ayahs(of: surah.number) ?? []) { ayah in
                        let entry = entries.first { $0.ayah == ayah.number }
                        VStack(alignment: .leading, spacing: 10) {
                            HStack(alignment: .top, spacing: 10) {
                                StarBadge(text: Formats.localDigits("\(ayah.number)"), size: 34)
                                ArabicBlock(text: ayah.text, size: 22)
                            }
                            if !isArabicUI, let m = meaning[ayah.number] { Text(m).font(.subheadline) }
                            if let entry, entry.coveredBy != nil {
                                Text(L("feature_quran_tafsir_together", Formats.localDigits("\(entry.coveredBy ?? 0)")))
                                    .font(.footnote).foregroundStyle(.secondary)
                            } else if let entry {
                                ArabicBlock(text: entry.text, size: 19)
                            }
                        }
                        .padding(.vertical, 6)
                        .id(ayah.number)
                    }
                    .onAppear { if startAyah > 1 { proxy.scrollTo(startAyah, anchor: .top) } }
                } else {
                    ProgressView().frame(maxWidth: .infinity)
                }
            }
        }
        .navigationTitle(L("feature_quran_tafsir_title", surah.title))
        .navigationBarTitleDisplayMode(.inline)
        .task(id: model.settings.tafsirID) { await load() }
    }

    private func load() async {
        entries = nil
        unavailable = false
        meaning = await model.meaning(surah: surah.number)
        entries = await model.tafsir(surah: surah)
        unavailable = entries == nil
    }
}
